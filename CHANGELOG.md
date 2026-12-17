# Changelog

Alle nennenswerten Änderungen an diesem Projekt. Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/),
Versionen nach [Semantic Versioning](https://semver.org/lang/de/). Die Versionsnummer ist die des IntelliJ-Plugins.

## [Unveröffentlicht]

## [0.6.0] – 2026-12-17

Erste veröffentlichte Version.

### IntelliJ-Plugin

- Tool-Fenster „Agent Sandbox“ mit allen sbx-Sandboxen, die des offenen Projekts zuoberst. Mit Starten,
  Stoppen und Löschen, wobei der Projektordner erhalten bleibt.
- Neue Sandbox für das offene Projekt per Dialog (Name, Agent, gefilterter IDE-Zugriff), gestartet im IntelliJ-Terminal.
- Agent-Sitzung (`sbx run`) und Shell (`sbx exec`) im IntelliJ-Terminal.
- Gefilterter IDE-Zugriff `idea-safe`: token-geschützter MCP-Endpunkt auf `127.0.0.1:64480` mit Allowlist.
  Jeder Aufruf ist auf den Projektordner der aufrufenden Sandbox beschränkt. Registrierung in sbx per Klick.
- Secrets global oder pro Sandbox, freigegebene Domains und Blockier-Log mit Freigabe per Klick.
- Repo klonen (GitHub über `gh`, GitLab über `glab`) mit sichtbarem Zielordner.
- Eigene Icons, Status-Farben, Agent-Icons, Hinweisleiste und Statusleisten-Widget.
- Warnung, wenn für Codex oder OpenCode noch kein Zugang hinterlegt ist.

### Web-UI (eingefroren)

- Lokale Oberfläche auf `127.0.0.1` mit Token, Backend sbx oder Demo-Modus.
- Sandboxen aus Ordner oder Repo, Secrets global oder pro Sandbox, Domains, Netzwerk-Log,
  „So arbeitest du damit“ pro Sandbox.
- IntelliJ-MCP nur noch über `idea-safe`, Warnung vor dem ungefilterten Eintrag `idea`.

### Doku

- Recherche zu sbx: Installation ohne Admin-Rechte, Secrets, Netzwerk-Policy, IntelliJ-MCP.
- Codex und OpenCode in sbx getestet.

[Unveröffentlicht]: https://github.com/mgoericke/javamark-agent-sandbox/compare/plugin-v0.6.0...HEAD
[0.6.0]: https://github.com/mgoericke/javamark-agent-sandbox/releases/tag/plugin-v0.6.0
