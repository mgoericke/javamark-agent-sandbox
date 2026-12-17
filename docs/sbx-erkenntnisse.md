# sbx (Docker Sandboxes) als Backend – Erkenntnisse und Architekturvorschlag

Stand: 17.12.2026, geprüft auf Marks Mac mit sbx v0.57.0.

> **Hinweis:** Das ist das Recherche-Protokoll. Abschnitt 6 (Filter-Proxy in der Web-UI) ist überholt: Den
> MCP-Filter stellt jetzt das IntelliJ-Plugin als `idea-safe` bereit, die Web-UI ist eingefroren.
> Die aktuelle Architektur steht in der [Haupt-README](../README.md).

## 1. Installation und Betrieb ohne Admin-Rechte

- Installation: `brew trust docker/tap && brew install --cask docker/tap/sbx`.
  Der Cask entpackt nur ein DMG nach `/opt/homebrew/Caskroom` und verlinkt die Binary. Kein `.pkg`, kein sudo, kein privilegierter Helper.
- Der Daemon (`sandboxd`) läuft als normaler Benutzerprozess (`sbx daemon start`), Socket und Logs unter
  `~/Library/Application Support/com.docker.sandboxes/sandboxes/sandboxd/`. Es wurde kein LaunchAgent angelegt.
- Virtualisierung: eigene microVM pro Sandbox über das Hypervisor-Framework (`kern.hv_support`), unabhängig von Docker Desktop und Colima.
- Keine pf-/Firewall-Regeln: ausgehender Verkehr der VM läuft über einen Proxy im Daemon auf dem Host.
- Voraussetzung: `sbx login` (Docker-OAuth im Browser). Ohne Login gehen `mcp`, `run` usw. nicht.
- Danach einmalig: `sbx policy init balanced` (Default-Deny mit Basis-Allowlist).
- Telemetrie geht standardmäßig an Docker; abschalten mit `sbx settings set telemetry.disabled true && sbx daemon restart`.
- Achtung für den Firmenrechner: Homebrew muss dem Benutzer gehören (hier ja: `/opt/homebrew` gehört `mark`).

## 2. Secrets

- Eingebaute Dienste: `sbx secret set anthropic|openai|github|google|mistral|...` (Speicher: macOS-Keychain).
- Eigene Dienste: `sbx secret set-custom --host api.example.com --env API_KEY --value-stdin [--header X-Custom-Key] [--sandbox NAME]`.
  Die Sandbox sieht nur einen Platzhalter in `API_KEY`; der Host-Proxy ersetzt ihn erst nach Verlassen der VM im Header.
- Quellen auch aus 1Password (`--ref op://...`) oder AWS Secrets Manager.
- Secrets werden nur an HTTPS-Ziele gegeben (Plain-HTTP nur per Setting `secret.allowPlaintextHTTP`).
- Damit ist Marks Anforderung „Secrets nie im Agent-Container“ von sbx selbst erfüllt.

## 3. Netzwerk-Policy

- `sbx policy allow|deny|rm network <host[:port]>`, `sbx policy ls`, `sbx policy log` (geblockte Zugriffe),
  `sbx policy approval` (offene Freigabe-Anfragen), `sbx policy check`.
- Deny schlägt Allow. Regeln global oder pro Sandbox.
- Loopback des Hosts ist aus der Sandbox standardmäßig gesperrt; Freigabe nur gezielt per `localhost:<port>`.

## 4. IntelliJ-MCP

- IntelliJ 2026.3.1 lauscht auf `127.0.0.1:64342` mit `/sse` und Streamable HTTP unter `/stream`, **ohne Authentifizierung**.
- sbx bindet MCP-Server über ein Gateway auf dem Host an: `sbx mcp add idea --url http://127.0.0.1:64342/stream --skip-ssrf-check`
  (Loopback-Ziel braucht `--skip-ssrf-check`), pro Sandbox auswählbar mit `--static-mcp idea`.
  Noch nicht live getestet, weil `sbx login` fehlt.
- sbx selbst filtert **nicht pro Tool** (nur über kostenpflichtige Org-Governance-Policies). IntelliJ bietet u. a.
  `execute_terminal_command`, `execute_run_configuration`, `execute_sql_query` an – damit käme der Agent auf den Host.
- **Live getestet (17.12., Sandbox `idea-test`, Claude-Agent):** `sbx mcp add idea --url http://127.0.0.1:64342/stream --skip-ssrf-check`,
  `sbx create --name idea-test --static-mcp idea claude <projekt>`. In der Sandbox zeigt `~/.claude.json` nur
  `http://mcp-gateway.docker.internal/mcp`; `tools/list` darüber liefert **alle 90 IntelliJ-Tools**, inkl. `execute_terminal_command`.
  Direkter Zugriff auf `127.0.0.1:64342` scheitert, `host.docker.internal:64342` gibt 403 → nur der Gateway-Weg ist offen.
  `GH_TOKEN` in der Sandbox ist ein Platzhalter (`gho_sbxproxy…`), kein echtes Token.
- Zu sperren sind neben Terminal, Run-Configs und SQL auch alles, was auf dem Host Code ausführt:
  `build_project` (Gradle/Maven-Skripte sind vom Agent editierbar), `execute_tool`, `coverage_run_configuration`,
  `*_inspection_kts*` (kompiliert Kotlin-Skripte), `xdebug_*`/`jvm_debug_*` (Expression-Evaluation), Datenbank-Tools,
  `get_chrome_connect_cli`/`prepare_chrome_auto_connect`. Daher besser **Allowlist** statt Blocklist.
- Lösung: ein kleiner filternder MCP-Proxy im Web-UI-Backend (Streamable HTTP), der an IntelliJ weiterreicht und
  gesperrte Tools aus `tools/list` entfernt bzw. `tools/call` ablehnt. sbx registriert dann diesen Proxy statt IntelliJ direkt.

## 5. Maschinenlesbare Schnittstellen für die Web-UI

- JSON-Ausgabe: `sbx ls --json`, `sbx diagnose --json`, `sbx inspect`, Approvals als JSON/YAML.
- Interaktiv/Approvals: `--no-input` sorgt dafür, dass Befehle nicht hängen.
- Deklarativ (experimentell): `sbx env` mit `sbxenv.yaml` (create/plan/run/rm).
- Der Daemon spricht HTTP über den Unix-Socket (z. B. `/daemon/health`, `/daemon/settings`), ist aber nicht dokumentiert → nur CLI nutzen.

## 6. Architekturvorschlag Web-UI

```
Browser ──http://127.0.0.1:<port>?token=…──▶ Node-Server (npx, Benutzerprozess)
                                              ├─ SandboxBackend (Interface)
                                              │    ├─ SbxBackend      → ruft `sbx … --json --no-input` auf
                                              │    └─ AgentboxBackend → Fallback (agentbox/Colima)
                                              ├─ MCP-Filterproxy  → IntelliJ 127.0.0.1:64342/stream
                                              └─ Terminal (WebSocket + node-pty → `sbx run` / `sbx exec`)
```

- **Start:** `npx <paket>` startet einen Node-Server nur auf `127.0.0.1`, erzeugt ein zufälliges Token und öffnet den Browser. Kein Dienst, kein sudo.
- **Backend-Interface** mit Operationen: `listSandboxes`, `create(agent, projectDir)`, `start/stop/remove`, `attachTerminal`,
  `listSecrets/setSecret/removeSecret` (Werte nur schreibend, nie zurücklesen), `listRules/allow/deny/remove`, `blockedLog`, `approvals`.
  `SbxBackend` setzt das per `execFile('sbx', [...])` um (kein Shell-String, keine Injection).
- **Seiten:** Sandboxes (Liste, Start/Stop, Terminal im Browser), Projekte (Ordnerwahl, Home-Verzeichnis gesperrt),
  Secrets, Netzwerk (Regeln + Log der Blockierungen + Approvals), IntelliJ (Tool-Allowlist für den Filterproxy).
- **Sicherheit der UI:** Token-Pflicht, Host-Header- und Origin-Prüfung (gegen DNS-Rebinding), keine Secret-Werte im Frontend.

## Offene Punkte

1. ~~`sbx login`, `sbx policy init balanced`~~ erledigt (17.12.).
2. Filterproxy bauen und mit Sandbox `idea-test` gegenprüfen.
3. Lizenz: Ob die lokale Nutzung für Firmenaccounts ein bestimmtes Docker-Abo braucht, sagen die Docs nicht; sbx ist laut Mark im Unternehmen freigegeben.

## 7. Umsetzung in der Web-UI (17.12.)

`web-ui/src/backend/sbx.ts` implementiert `SandboxBackend` über die sbx-CLI (`execFile`, `--json`, `--no-input`,
Secret-Werte nur über stdin). Start: `npm start -- --backend sbx`.

- Sandboxen: `id` = sbx-Name. Anlegen mit `sbx create --static-mcp idea|none`, Start `sbx run --detach --name`, Stop, `rm --force`.
  Projektordner nur unterhalb von `~`, nie `~` selbst.
- Secrets: bekannte Dienste (`github`, `anthropic`, …) ohne Hosts → `sbx secret set`; sonst Name als Env-Variable
  (z. B. `NEXUS_TOKEN`) mit Hosts → `sbx secret set-custom`. Werte min. 8 Zeichen.
- Domains: alle globalen Allow-Regeln; die ~190 sbx-Standardeinträge sind `builtin` und nicht löschbar. Notizen nur im Speicher.
- Netzwerk-Log: `sbx policy log` (aggregiert pro Host, daher Methode nur CONNECT/DNS, Anzahl im Pfad-Feld).
- IntelliJ-MCP: An/Aus registriert bzw. entfernt `idea`; gilt für neu angelegte Sandboxen. Tool-Gruppen → 501, bis das Plugin filtert.
- Getestet gegen echtes sbx: info, Liste, Anlegen/Start/Stop/Löschen, Secrets (Dienst + eigen), Domains, Log, MCP an/aus.
