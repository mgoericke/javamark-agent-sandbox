# Agent Sandbox – IntelliJ-Plugin

Verbindet IntelliJ mit den sbx-Sandboxen der Web-UI.

## Was es kann

- **Tool-Fenster „Agent Sandbox“** (rechte Seitenleiste): zeigt alle Sandboxen, die Sandbox des offenen Projekts steht oben.
  Starten, Stoppen, **Agent im Terminal starten** (`sbx run --name …` im IntelliJ-Terminal) und
  **Shell in der Sandbox** (`sbx exec -it … bash`). Darunter das Protokoll aller IDE-Zugriffe aus Sandboxen.
- **Web-UI öffnen:** Läuft die Web-UI schon, öffnet das Plugin sie direkt mit gültigem Token. Sonst startet es sie
  als normalen Benutzerprozess (`node src/cli.ts --backend sbx`, Port 7420 oder der nächste freie). Die Web-UI
  meldet sich dafür in `~/.config/agent-sandbox/ui.json` (Port, Token, nur für dich lesbar), das Log liegt in
  `~/.config/agent-sandbox/ui.log`. Beim ersten Mal fragt das Plugin nach dem Ordner `web-ui`.
- **Gefilterter IDE-Zugriff für Agents (MCP):** Das Plugin öffnet `http://127.0.0.1:64480/mcp` mit einem zufälligen Token
  (liegt im Passwortspeicher der IDE). Es leitet nur eine Allowlist an den eingebauten MCP-Server der IDE weiter:
  Suche, Symbolinfo, Aufrufanalyse, Probleme/Lint, Umbenennen, Imports, Formatieren, Dateien lesen, Module,
  Abhängigkeiten, Git-Status. Gesperrt bleiben Terminal, Run-Konfigurationen, Debugger, Coverage, Build,
  Datenbank, inspection.kts und alles, was künftige IDE-Versionen neu mitbringen.
- Jeder Aufruf ist auf den Projektordner der aufrufenden Sandbox beschränkt. sbx schickt dafür den Sandbox-Namen
  mit (`--sandbox-identity-headers`), das Plugin ermittelt den Ordner über `sbx ls`. Pfade außerhalb, URLs,
  Archiv-Einträge und Symlinks nach draußen werden abgelehnt; `projectPath` setzt immer das Plugin.
  Der Ordner muss in IntelliJ genau als Projekt geöffnet sein.

## Einrichten

1. Plugin bauen: `./gradlew buildPlugin` → `build/distributions/agent-sandbox-intellij-<version>.zip`
2. In IntelliJ: *Settings › Plugins › ⚙ › Install Plugin from Disk…*, ZIP wählen, IDE neu starten.
3. Im eingebauten MCP-Server der IDE muss *Settings › Tools › MCP Server* aktiv sein (Standard-Port 64342).
4. Im Tool-Fenster **„IDE-Zugriff in sbx registrieren“** klicken. Das legt das Token als sbx-Secret
   `mcp:idea-safe:token` ab, registriert `idea-safe` und bietet an, den ungefilterten Eintrag `idea` zu entfernen.
5. Sandboxen bekommen den Zugriff mit `sbx create … --static-mcp idea-safe …`,
   laufende mit `sbx mcp load idea-safe --sandbox <name>`.

Einstellungen: *Settings › Tools › Agent Sandbox* (Port, Name in sbx, Adresse des IDE-MCP, Pfad zu sbx, Web-UI).

## Entwicklung

- Gebaut wird gegen die lokal installierte IDE (`localIdePath` in `gradle.properties`), sonst gegen 2025.3.
  Unterstützt: IntelliJ 2025.3 bis 2026.3 (Build 253–263).
- `./gradlew test` prüft die Filterlogik (Allowlist, Pfade, Symlinks, fehlende Sandbox-Kennung).
- `./gradlew devMcpServer -Ptoken=…` startet den Filter ohne IDE gegen eine laufende IntelliJ, für
  Ende-zu-Ende-Tests über das sbx-Gateway (prüft nicht, ob das Projekt geöffnet ist).
