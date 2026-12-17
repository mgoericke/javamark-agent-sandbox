# Agent Sandbox – IntelliJ-Plugin

Verbindet IntelliJ mit den sbx-Sandboxen der Web-UI.

## Was es kann

Das Tool-Fenster **Agent Sandbox** (rechte Seitenleiste) ersetzt die Web-UI. Alles läuft direkt über die sbx-Kommandozeile,
ohne zweites Programm, Token oder Browser.

| Tab | Inhalt |
|---|---|
| **Sandboxen** | Alle Sandboxen mit Agent-Icon und farbigem Status, die des offenen Projekts oben. **+** legt eine Sandbox für dieses Projekt an (Name, Agent, gefilterter IDE-Zugriff) und startet den Agent im IntelliJ-Terminal. Außerdem: Agent im Terminal, Shell in der Sandbox, Starten, Stoppen, Löschen (der Projektordner bleibt), Repo klonen. Darunter das Protokoll aller IDE-Zugriffe aus Sandboxen. |
| **Secrets** | Secrets global oder pro Sandbox. sbx-Dienste (`github`, `anthropic`, `openai`, …) oder eigene Variablen wie `NEXUS_TOKEN`, die der Proxy nur an die genannten Hosts schickt. Die Sandbox sieht nur Platzhalter. |
| **Netzwerk** | Freigegebene Domains und das Log der Zugriffe. Ein blockierter Host lässt sich mit einem Klick freigeben. |
| **Anleitung** | So arbeitest du mit einer Sandbox, und was der Agent darf. |

Dazu:
- **Hinweisleiste**, wenn das offene Projekt noch keine Sandbox hat, und ein **Statusleisten-Symbol** mit dem Zustand der Projekt-Sandbox.
- **Repo klonen:** GitHub-Repos über deine `gh`-Anmeldung, GitLab über `glab`, oder eine Adresse von Hand. Der Zielordner
  (Standard `~/agent-sandbox/workspaces/<repo>`) steht sichtbar im Dialog. Geklont wird auf dem Mac mit deinen Git-Zugangsdaten,
  danach öffnet sich das Projekt und das Plugin bietet die Sandbox an.
- **Warnung beim Anlegen**, wenn Codex oder OpenCode der Zugang fehlt (OpenAI-Key, ChatGPT-Login oder Anthropic-API-Key;
  das Claude-Abo gilt in sbx nur für Claude Code).

### Gefilterter IDE-Zugriff für Agents (MCP)

Das Plugin öffnet `http://127.0.0.1:64480/mcp` mit einem zufälligen Token (liegt im Passwortspeicher der IDE) und leitet nur eine
Allowlist an den eingebauten MCP-Server der IDE weiter: Suche, Symbolinfo, Aufrufanalyse, Probleme/Lint, Umbenennen, Imports,
Formatieren, Dateien lesen, Module, Abhängigkeiten, Git-Status. Gesperrt bleiben Terminal, Run-Konfigurationen, Debugger,
Coverage, Build, Datenbank, inspection.kts und alles, was künftige IDE-Versionen neu mitbringen.

Jeder Aufruf ist auf den Projektordner der aufrufenden Sandbox beschränkt. sbx schickt dafür den Sandbox-Namen mit
(`--sandbox-identity-headers`), das Plugin ermittelt den Ordner über `sbx ls`. Pfade außerhalb, URLs, Archiv-Einträge und
Symlinks nach draußen werden abgelehnt; `projectPath` setzt immer das Plugin. Der Ordner muss in IntelliJ genau als Projekt
geöffnet sein.

## Einrichten

1. Plugin holen: Die fertige ZIP liegt unter
   [Releases](https://github.com/mgoericke/javamark-agent-sandbox/releases) (`agent-sandbox-intellij-<version>.zip`).
   Oder selbst bauen: `./gradlew buildPlugin` → `build/distributions/`.
2. In IntelliJ: *Settings › Plugins › ⚙ › Install Plugin from Disk…*, ZIP wählen, IDE neu starten. Eine ältere Version wird dabei ersetzt.
3. Im eingebauten MCP-Server der IDE muss *Settings › Tools › MCP Server* aktiv sein (Standard-Port 64342).
4. Im Tool-Fenster **„IDE-Zugriff in sbx registrieren“** klicken. Das legt das Token als sbx-Secret
   `mcp:idea-safe:token` ab, registriert `idea-safe` und bietet an, den ungefilterten Eintrag `idea` zu entfernen.
5. Sandboxen bekommen den Zugriff mit `sbx create … --static-mcp idea-safe …`,
   laufende mit `sbx mcp load idea-safe --sandbox <name>`.

Einstellungen: *Settings › Tools › Agent Sandbox* (Port, Name in sbx, Adresse des IDE-MCP, Pfad zu sbx).

## Entwicklung

- Gebaut wird gegen die lokal installierte IDE (`localIdePath` in `gradle.properties`), sonst gegen 2025.3.
  Unterstützt: IntelliJ 2025.3 bis 2026.3 (Build 253–263).
- `./gradlew test` prüft die Filterlogik (Allowlist, Pfade, Symlinks, fehlende Sandbox-Kennung), Repo-Adressen und Zielordner
  sowie die Zugangs-Warnungen.
- `SBX_LIVE=1 ./gradlew test` liest zusätzlich Secrets, Domains und Log aus dem echten sbx; `SBX_LIVE_WRITE=1` legt eine
  Test-Domain und ein Test-Secret an und entfernt sie wieder.
- `./gradlew runIde -PopenProject=/pfad` startet eine Test-IDE mit dem Plugin.
- `./gradlew buildPlugin -PlocalIdePath=` baut wie die CI gegen IntelliJ 2025.3 (wird einmal heruntergeladen).

## Release

Version in `build.gradle.kts` hochzählen, committen, dann Tag pushen:

```bash
git tag plugin-v0.7.0 && git push origin plugin-v0.7.0
```

Der Workflow *Plugin-Release* baut und testet gegen IntelliJ 2025.3 und hängt die ZIP an ein GitHub-Release.
Passt der Tag nicht zur Version, bricht er ab. Die CI baut Plugin und Web-UI nur, wenn sich dort etwas geändert hat.
- `./gradlew devMcpServer -Ptoken=…` startet den Filter ohne IDE gegen eine laufende IntelliJ, für
  Ende-zu-Ende-Tests über das sbx-Gateway (prüft nicht, ob das Projekt geöffnet ist).
