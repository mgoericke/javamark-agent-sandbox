# Codex und OpenCode in sbx – Testergebnis

Stand: 17.12.2026, geprüft auf Marks Mac mit sbx v0.57.0, Policy `balanced`.
Getestet mit Wegwerf-Sandboxen auf leeren Ordnern unter `~/agent-sandbox/workspaces/`, einem
**Dummy-Key** (`sk-proj-…CANARY`, pro Sandbox gesetzt) und `--static-mcp idea-safe`.
Sandboxen, Test-Secrets und Ordner sind danach wieder entfernt.

## Kurzfassung

| | Codex | OpenCode |
| --- | --- | --- |
| Kit / Version | `docker.io/sbx/codex`, codex-cli 0.177.4 | `docker.io/sbx/opencode`, opencode v2.6.1 |
| Startet in sbx | ja, TUI kommt direkt zum Prompt (mit API-Key kein Login-Dialog) | ja |
| Zugang | OpenAI-API-Key (`sbx secret set openai`) **oder** ChatGPT-Login (`sbx secret set openai --oauth`, nur global) | API-Key je Anbieter: OpenAI, Anthropic, Google, Groq, OpenRouter, xAI |
| Echter Key im Container | nein, nur `proxy-managed` | nein, nur `proxy-managed` |
| Key kommt beim Anbieter an | ja (OpenAI meldet `sk-proj-…NARY`, auch über WebSocket) | ja für OpenAI |
| `idea-safe` | verbunden, nur freigegebene Tools, Filter greift | verbunden, nur freigegebene Tools, Filter greift |
| Zusätzliche Domains nötig | keine (alles in `balanced` enthalten) | keine für OpenAI/Anthropic |

Beide Agents sind damit in sbx einsatzfähig. Einschränkung: **OpenCode kann das Claude-Abo (OAuth) nicht nutzen**,
für Claude-Modelle braucht es einen echten Anthropic-API-Key.

## Secrets: Canary-Test

- `printf %s "$KEY" | sbx secret set openai --sandbox NAME` (Wert über stdin; ein `--value-stdin` gibt es bei `secret set` nicht).
  Sandbox-gebundene Secrets verschwinden mit `sbx rm` automatisch.
- Im Container: `OPENAI_API_KEY=proxy-managed`. Volltextsuche nach dem Dummy-Key über das ganze Dateisystem: kein Treffer.
  Keine `~/.codex/auth.json`, keine `~/.local/share/opencode/auth.json`.
- `curl https://api.openai.com/v1/models -H "Authorization: Bearer $OPENAI_API_KEY"` aus der Sandbox →
  OpenAI antwortet „Incorrect API key provided: sk-proj-…NARY“. Der Proxy ersetzt den Platzhalter also auf dem Host.
- OpenCode bekommt von sbx Platzhalter für **alle** bekannten Anbieter (`ANTHROPIC_API_KEY`, `OPENAI_API_KEY`,
  `GOOGLE_GENERATIVE_AI_API_KEY`, `GROQ_API_KEY`, `OPENROUTER_API_KEY`, `XAI_API_KEY`, `GITHUB_TOKEN`),
  auch wenn dafür kein Secret hinterlegt ist. `opencode auth list` zeigt sie als „environment“.

## Codex im Detail

- `sbx run --name …` startet die TUI ohne Login-Abfrage, wenn ein OpenAI-Secret existiert (`sbx inspect` zeigt `Auth mode: api_key · openai`).
- `codex exec` (nicht interaktiv) meldet dagegen „Not logged in“. Abhilfe: `CODEX_API_KEY=$OPENAI_API_KEY codex exec …`,
  der Platzhalter wird vom Proxy ersetzt. Relevant, falls die UI Codex später nicht interaktiv startet.
- Ohne Secret startet Codex ausgeloggt. `codex login` (Device-Code) in der Sandbox funktioniert laut sbx, das Token
  liegt dann aber **im Container** und gilt nur für diese Sandbox. Für die Firma also besser API-Key oder `--oauth` auf dem Host.
- sbx konfiguriert Codex mit `approval_policy = "never"` und `sandbox_mode = "danger-full-access"`. Das ist gewollt:
  die microVM ist die Grenze, Codex' eigene Sandbox wäre doppelt.
- Domains: `api.openai.com`, `chatgpt.com` (Modellliste unter `/backend-api/codex/models`, auch mit API-Key),
  `ab.chatgpt.com` (Telemetrie), `github.com`/`api.github.com`/`raw.githubusercontent.com` (Update- und Release-Check).
- Beim Start bietet Codex ein **Selbst-Update** per `curl https://chatgpt.com/codex/install.sh | sh` an. In der Sandbox harmlos
  (betrifft nur die VM), aber das Image-Update sollte über sbx (`--pull`) laufen, nicht über den Agent.

## OpenCode im Detail

- `opencode run -m openai/<modell> "…"` erreicht OpenAI mit dem injizierten Key.
- `opencode run -m anthropic/claude-haiku-4-5 "…"` → „invalid x-api-key“. Das globale `anthropic`-Secret ist bei Mark ein
  **OAuth-Login** (Claude-Abo). Den reicht sbx nur an Claude Code weiter; für OpenCode läuft `api.anthropic.com` ohne Injektion
  durch (`sbx policy log`: `forward-bypass`). Für OpenCode mit Claude-Modellen also einen API-Key aus der Anthropic-Console
  als Secret hinterlegen (sinnvoll pro Sandbox: `sbx secret set anthropic --sandbox NAME`).
- Domains: `models.opencode.ai` (Modellkatalog), `openrouter.ai` (fragt beim Start ab, auch ohne Key), plus der Anbieter.
- `opencode mcp list` zeigt „No MCP servers configured“, obwohl der Gateway in `~/.config/opencode/opencode.json` steht und
  laut Log verbunden ist (`mcp connected server=mcp-gateway tools=20`). Anzeigefehler des CLI, kein Funktionsproblem.

## IntelliJ-MCP `idea-safe`

Beide Kits tragen den sbx-Gateway automatisch ein (`mcp-gateway` → `http://mcp-gateway.docker.internal/mcp`, Bearer `proxy-managed`).
Von beiden Sandboxen aus über den Gateway geprüft:

- `tools/list` liefert nur die freigegebenen Tools (Suche, Lesen, Inspections, Refactoring, Git-Status), kein Terminal, keine Run-Konfigurationen.
- `tools/call execute_terminal_command` → `unknown tool`.
- `list_directory_tree` → Ablehnung durch das Plugin, weil der Testordner in IntelliJ nicht als Projekt offen war.
  Die Zuordnung Sandbox → Workspace über `X-SBX-Sandbox-Name` funktioniert also auch für Codex und OpenCode.

## Was das für Plugin und Web-UI heißt

Nur beschrieben, nicht umgesetzt (Plugin wird parallel entwickelt):

1. **Anlegen ohne passendes Secret warnen.** `sbx create codex|opencode` warnt nur in der Konsole. Plugin/UI sollte vor dem
   Anlegen prüfen (`sbx secret ls`), ob `openai` (Codex) bzw. mindestens ein Anbieter-Key (OpenCode) existiert, und sonst auf
   die Secrets-Seite verweisen.
2. **Hinweis „Claude-Abo gilt nur für Claude Code“** bei OpenCode, wenn `anthropic` nur als OAuth hinterlegt ist.
3. **ChatGPT-Login für Codex** anbieten: `sbx secret set openai --oauth` öffnet einen Browser-Login und gilt nur global.
4. **Secrets pro Sandbox** sind für Tests und für verschiedene Kunden-Keys praktisch, weil sie beim Löschen der Sandbox mit verschwinden.
5. Agent-spezifische Anleitung im Panel „So arbeitest du damit“: Codex nicht interaktiv nur mit `CODEX_API_KEY=$OPENAI_API_KEY`.
