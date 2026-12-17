# Agent Sandbox – Web-UI

> **Status: eingefroren, optional.** Die Hauptoberfläche ist das [IntelliJ-Plugin](../intellij-plugin/).
> Die Web-UI bleibt als Alternative für alle, die kein IntelliJ nutzen. Sie bekommt Fehlerbehebungen,
> aber keine neuen Funktionen.

Lokale Web-Oberfläche für sbx-Sandboxen (Claude Code, Codex, OpenCode). Sie läuft als normales Programm unter
deinem Benutzer, ohne Systemdienst und ohne sudo. Sie lauscht nur auf `127.0.0.1` und verlangt ein Token,
das bei jedem Start neu erzeugt wird.

## Starten

```bash
npm install                     # nur TypeScript als Dev-Abhängigkeit
npm start -- --backend sbx      # öffnet den Browser mit http://127.0.0.1:7420/#token=…
```

| Option | Bedeutung |
| --- | --- |
| `--backend mock\|sbx\|agentbox` | `mock` (Standard) zeigt Beispieldaten, `sbx` arbeitet echt, `agentbox` ist nur ein Platzhalter |
| `--port 7420` | Port auf 127.0.0.1 |
| `--no-open` | Browser nicht automatisch öffnen |

| Umgebungsvariable | Bedeutung |
| --- | --- |
| `AGENT_SANDBOX_UI_TOKEN` | Festes Token, z. B. für Tests |
| `AGENT_SANDBOX_WORKSPACE` | Standardordner für Repo-Klone (sonst `~/agent-sandbox/workspaces`) |
| `AGENT_SANDBOX_TERMINAL` | `ghostty` statt Terminal.app für „Im Terminal öffnen“ |
| `AGENT_SANDBOX_IDE_APP` | IDE-App für „In IntelliJ öffnen“ (Standard `IntelliJ IDEA`) |
| `SBX_BIN` | Pfad zur sbx-Binary |

Beim Start schreibt die UI Port und Token nach `~/.config/agent-sandbox/ui.json` (nur für dich lesbar) und
löscht die Datei beim Beenden.

## Funktionen

- **Sandboxen:** Übersicht, Starten, Stoppen, Entfernen. Pro Sandbox zeigt „So arbeitest du damit“ die Befehle
  für Agent-Sitzung, Shell und IntelliJ, zum Kopieren oder direkt zum Öffnen.
- **Neue Sandbox:** aus einem lokalen Ordner oder einem GitHub-/GitLab-Repo. Repos werden auf dem Host geklont,
  der Zielordner wird angezeigt und lässt sich ändern. Die Repo-Liste kommt aus der `gh`- bzw. `glab`-CLI.
- **Secrets:** global oder nur für eine Sandbox. Werte gehen per stdin an sbx und werden nie zurückgelesen.
- **Erlaubte Domains** und **Netzwerk-Log** (geblockte Zugriffe mit einem Klick freigeben).
- **IntelliJ-MCP:** zeigt, ob der gefilterte Zugang `idea-safe` aus dem Plugin registriert ist, und warnt vor
  dem ungefilterten Eintrag `idea`. Die Freigaben selbst verwaltet das Plugin.

<img src="../docs/images/web-ui-sandboxen.jpg" alt="Sandbox-Übersicht" width="70%">

## Aufbau

```
src/cli.ts                 Start, Token, Browser öffnen
src/server.ts              HTTP-Server (node:http), REST-API unter /api, statische Dateien
src/backend/types.ts       Schnittstelle SandboxBackend – die Oberfläche kennt nur diese
src/backend/sbx.ts         sbx über die CLI (execFile, --json, --no-input)
src/backend/mock.ts        Demo-Backend mit Beispieldaten im Speicher
src/backend/stub.ts        Platzhalter für agentbox
src/backend/mcp-groups.ts  Tool-Gruppen für die Demo
src/repos.ts               Repos als Projektquelle (gh/glab, git clone auf dem Host)
src/access.ts              „So arbeitest du damit“: Befehle und Öffnen im Terminal/IntelliJ
public/                    Oberfläche: HTML, CSS, ein ES-Modul, kein Build-Schritt
```

`npm run typecheck` prüft die Typen, `npm run build` baut nach `dist/` (für einen späteren `npx`-Start).

## Sicherheit

- Bindet nur an `127.0.0.1` und prüft den Host-Header gegen DNS-Rebinding.
- Das Token kommt per URL-Fragment (`#token=`) und landet so nie in Server-Logs. Danach liegt es in `sessionStorage`.
- Content-Security-Policy ohne Inline-Skripte und Inline-Styles.
- Ordnerauswahl und Klonziele nur im Home-Verzeichnis, keine versteckten Ordner als Klonziel.
- Repo-Adressen nur als `https://` oder `git@…`, nichts wie `file://` oder `ext::`.
- Befehle für Terminal und IDE entstehen nur aus dem Namen und Pfad, die sbx meldet, nie aus Eingaben im Browser.
