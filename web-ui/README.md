# Agent Sandbox UI

Lokale Web-Oberfläche für Agent-Sandboxen (Claude Code, Codex, OpenCode).
Läuft als normales Programm unter deinem Benutzer: kein Systemdienst, kein sudo,
lauscht nur auf `127.0.0.1` und verlangt ein Zugriffs-Token, das bei jedem Start neu erzeugt wird.

## Starten

```bash
cd web-ui
npm install      # nur TypeScript als Dev-Abhängigkeit, keine Laufzeit-Abhängigkeiten
npm start        # öffnet den Browser mit http://127.0.0.1:7420/#token=…
```

Später als Paket: `npx agent-sandbox-ui` (baut vorher per `npm run build` nach `dist/`).

Optionen: `--port 7420`, `--backend mock|sbx|agentbox`, `--no-open`.
Für feste Tokens (z. B. Tests): Umgebungsvariable `AGENT_SANDBOX_UI_TOKEN`.

## Aufbau

```
src/cli.ts              Start, Token, Browser öffnen
src/server.ts           HTTP-Server (node:http), REST-API unter /api, statische Dateien
src/backend/types.ts    Schnittstelle SandboxBackend – die UI kennt nur diese
src/backend/mock.ts     Demo-Backend mit Beispieldaten im Speicher
src/backend/stub.ts     Platzhalter für sbx (Hauptziel) und agentbox (Fallback)
src/backend/mcp-groups.ts  Standard-Richtlinie für den IntelliJ-MCP
src/repos.ts            GitHub/GitLab-Repos als Projektquelle (Liste über gh/glab, Klon über git)
public/                 Oberfläche: HTML, CSS, ein ES-Modul, kein Build-Schritt
```

## Repos als Projektquelle

Beim Anlegen einer Sandbox kann statt eines Ordners ein GitHub- oder GitLab-Repo gewählt werden.
Die Liste kommt aus der `gh`- bzw. `glab`-CLI mit deren eigener Anmeldung; ohne CLI geht die Adresse
auch per Hand. Geklont wird **auf dem Host** nach `~/agent-sandbox/workspaces/<name>`
(änderbar über `AGENT_SANDBOX_WORKSPACE`), danach wird der Klon wie ein Ordner eingebunden.
So bleiben SSH-Keys und Git-Tokens außerhalb der Sandbox. Mit dem Mock-Backend sind Liste und Klon simuliert.

## So arbeitest du mit einer Sandbox

Jede Zeile in der Übersicht hat den Button „So arbeitest du damit“ (nach dem Anlegen klappt er von selbst auf):
Agent-Sitzung (`sbx run --name <name>`), Shell (`sbx exec -it <name> bash`) und Projekt in IntelliJ (`idea <pfad>`),
jeweils zum Kopieren oder direkt zum Öffnen. Terminal: standardmäßig Terminal.app,
mit `AGENT_SANDBOX_TERMINAL=ghostty` Ghostty. IDE-App über `AGENT_SANDBOX_IDE_APP`. Befehle entstehen nur aus
Name und Pfad, die das Backend meldet, nie aus Eingaben im Browser.

## Sicherheit

- Bindet nur an `127.0.0.1`; Host-Header-Prüfung gegen DNS-Rebinding.
- Token per URL-Fragment (`#token=`), wird nie an den Server geloggt, danach in `sessionStorage`.
- Content-Security-Policy ohne Inline-Skripte.
- Ordnerauswahl ist auf das Home-Verzeichnis beschränkt und liest nur Ordnernamen.

## Stand

Alle Seiten sind klickbar und arbeiten gegen das Mock-Backend. sbx und agentbox
sind als Stubs angelegt und liefern `501`, bis die echte Anbindung kommt.
