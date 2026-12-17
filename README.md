# javamark-agent-sandbox

[![CI](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml/badge.svg)](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/mgoericke/javamark-agent-sandbox?label=Plugin)](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
![IntelliJ](https://img.shields.io/badge/IntelliJ-2025.3%E2%80%932026.3-000?logo=intellijidea)
![macOS](https://img.shields.io/badge/macOS-sbx-blue?logo=apple)

**KI-Coding-Agents im Unternehmen einsetzen, ohne ihnen den ganzen Rechner zu geben.**

Claude Code, Codex und OpenCode laufen hier jeweils in einer eigenen microVM. Sie sehen nur den
freigegebenen Projektordner, kommen nur an erlaubte Domains und bekommen API-Keys nie zu Gesicht.
Trotzdem bleiben sie an die IDE angebunden: Über einen gefilterten MCP-Zugang können sie in IntelliJ
suchen, Inspections lesen und refactoren, aber kein Terminal und keine Run-Konfiguration auf dem Host starten.

Die Bedienung läuft über ein **IntelliJ-Plugin**. Wer kein IntelliJ nutzt, nimmt die **Web-UI**.

<p align="center">
  <img src="docs/images/plugin-sandboxen.png" alt="IntelliJ-Plugin: Tool-Fenster Agent Sandbox mit laufender und gestoppter Sandbox" width="80%">
</p>

**Im IntelliJ-Plugin:**

- Sandbox für das offene Projekt anlegen, starten, stoppen und löschen
- Agent-Sitzung und Shell direkt im IntelliJ-Terminal
- Secrets global oder pro Sandbox, freigegebene Domains, Blockier-Log mit Freigabe per Klick
- Repo von GitHub oder GitLab klonen und als Sandbox öffnen
- Gefilterter IDE-Zugriff für Agents (`idea-safe`), auf den Projektordner der Sandbox beschränkt

<p>
  <img src="docs/images/plugin-neue-sandbox.png" alt="Plugin: Neue Sandbox für das offene Projekt anlegen" width="49%">
  <img src="docs/images/plugin-secret-hinzufuegen.png" alt="Plugin: Secret global oder für eine Sandbox hinzufügen" width="49%">
</p>
<p>
  <img src="docs/images/plugin-netzwerk.png" alt="Plugin: freigegebene Domains" width="49%">
  <img src="docs/images/plugin-secrets.png" alt="Plugin: Secrets-Übersicht" width="49%">
</p>

## Warum

| Ansatz | Problem |
| --- | --- |
| Devcontainer | Teilt sich den Docker-Daemon und meist auch Credentials mit dem Host, für Agents zu durchlässig |
| Eigenes Tool mit Firewall-Regeln | Braucht Admin-Rechte, die es auf Firmenrechnern nicht gibt |
| sbx pur | Isoliert gut, aber nur per CLI, und die IDE-Anbindung reicht alle 90 IntelliJ-Tools ungefiltert durch |

Dieses Repo nimmt **Docker Sandboxes (`sbx`)** als Unterbau, weil es im Unternehmen freigegeben ist und
ohne Admin-Rechte läuft. Dazu kommen eine Oberfläche, die die Konfiguration abnimmt, und ein MCP-Filter,
der die IDE-Anbindung sicher macht.

## Architektur

```mermaid
flowchart LR
  subgraph Mac["Dein Mac (normaler Benutzer, kein sudo)"]
    IJ["IntelliJ IDEA<br/>MCP-Server :64342<br/>(ohne Auth, alle Tools)"]
    PL["Plugin „Agent Sandbox“<br/>Tool-Fenster + MCP-Filter<br/>idea-safe :64480 (Token)"]
    UI["Web-UI (optional)<br/>127.0.0.1 + Token"]
    SBX["sbx-Daemon<br/>Proxy · Secrets · Policy · MCP-Gateway"]
    PL -- "Allowlist" --> IJ
    PL -- "sbx CLI" --> SBX
    UI -- "sbx CLI" --> SBX
    SBX -- "nur idea-safe" --> PL
  end
  subgraph VM["microVM pro Sandbox"]
    AG["Agent<br/>Claude Code / Codex / OpenCode"]
    WS["Projektordner<br/>(eingebunden)"]
  end
  AG -- "HTTPS über Proxy" --> SBX
  SBX -- "erlaubte Domains,<br/>Secret eingesetzt" --> NET(("Internet"))
```

- **sbx** startet pro Sandbox eine microVM über das Hypervisor-Framework von macOS. Der Daemon läuft als
  Benutzerprozess, es gibt keine Firewall-Regeln und keinen Systemdienst.
- Der **Proxy im sbx-Daemon** ist der einzige Weg nach draußen: Standardmäßig ist alles gesperrt, mit einer
  Basis-Allowlist (`sbx policy init balanced`). Er setzt auch die Secrets ein.
- Das **IntelliJ-Plugin** ist Bedienoberfläche und Sicherheitsfilter in einem. Es registriert sich in sbx als
  MCP-Server `idea-safe` und reicht nur eine Allowlist an den eingebauten MCP-Server der IDE weiter.
- Die **Web-UI** spricht dieselbe sbx-CLI an. Sie ist für alle gedacht, die kein IntelliJ nutzen.

## Sicherheitsmodell

| Was | Wie es geschützt ist |
| --- | --- |
| Dateien | Der Agent sieht nur den eingebundenen Projektordner, nicht den Rest deines Macs. |
| Netz | Default-Deny über den sbx-Proxy, Freigaben pro Domain. Blockierte Zugriffe landen im Log. Der Loopback des Hosts ist gesperrt. |
| Secrets | Liegen in der macOS-Keychain. In der Sandbox steht nur ein Platzhalter, den der Proxy erst beim Aufruf der eingetragenen Hosts ersetzt, und zwar nur bei HTTPS. Secrets gelten global oder nur für eine Sandbox. |
| Git-Zugang | Repos werden auf dem Host geklont. SSH-Keys und Git-Tokens kommen nicht in die Sandbox. |
| IDE (MCP) | Nur über `idea-safe`: Token, Allowlist, jeder Aufruf auf den Projektordner der aufrufenden Sandbox begrenzt. Terminal, Run-Konfigurationen, Debugger, Build, Datenbank und `inspection.kts` sind gesperrt, ebenso Tools, die künftige IDE-Versionen neu mitbringen. Der ungefilterte Eintrag `idea` wird nie an eine Sandbox gehängt. |
| Oberflächen | Die Web-UI lauscht nur auf `127.0.0.1`, braucht ein Token pro Start und prüft den Host-Header gegen DNS-Rebinding. Befehle laufen über `execFile`, nie über eine Shell. |

**Grenzen:** Die IDE selbst läuft außerhalb der Sandbox mit deinen Rechten. Was du in IntelliJ ausführst,
etwa einen Gradle-Build mit vom Agent geänderten Skripten, läuft also auf dem Host. Prüfe Änderungen an
Build-Dateien, bevor du sie in der IDE startest.

## Schnellstart

Voraussetzungen: macOS, Homebrew unter deinem Benutzer, IntelliJ IDEA 2025.3 oder neuer.

```bash
# 1. sbx installieren und einrichten (einmalig, ohne sudo)
brew trust docker/tap && brew install --cask docker/tap/sbx
sbx login
sbx policy init balanced
sbx settings set telemetry.disabled true && sbx daemon restart   # optional

# 2. Secrets hinterlegen, z. B. den Anthropic-Key
sbx secret set anthropic

# 3. Plugin bauen (oder ZIP aus den Releases laden)
cd intellij-plugin && ./gradlew buildPlugin
```

4. In IntelliJ unter *Settings › Plugins › ⚙ › Install Plugin from Disk…* die ZIP installieren:
   entweder fertig aus den [Releases](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
   oder selbst gebaut aus `intellij-plugin/build/distributions/`.
5. Unter *Settings › Tools › MCP Server* den MCP-Server der IDE einschalten.
6. Im Tool-Fenster **Agent Sandbox** auf **„IDE-Zugriff in sbx registrieren“** klicken.
7. Sandbox für das offene Projekt anlegen und den Agenten im Terminal starten.

Details zum Plugin: [intellij-plugin/README.md](intellij-plugin/README.md).

### Ohne IntelliJ: Web-UI

```bash
cd web-ui && npm install && npm start -- --backend sbx
```

Ohne `--backend sbx` startet sie im Demo-Modus mit Beispieldaten. Details: [web-ui/README.md](web-ui/README.md).

<p>
  <img src="docs/images/web-ui-sandboxen.jpg" alt="Web-UI: Sandbox-Übersicht" width="49%">
  <img src="docs/images/web-ui-so-arbeitest-du.jpg" alt="Web-UI: So arbeitest du mit einer Sandbox" width="49%">
</p>
<p>
  <img src="docs/images/web-ui-secrets.jpg" alt="Web-UI: Secrets global oder pro Sandbox" width="49%">
  <img src="docs/images/web-ui-repo-auswahl.jpg" alt="Web-UI: Sandbox aus GitHub-Repo anlegen" width="49%">
</p>

## Arbeiten mit einer Sandbox

| Ziel | Befehl |
| --- | --- |
| Agent-Sitzung öffnen (startet die Sandbox bei Bedarf) | `sbx run --name <name>` |
| Shell in der Sandbox | `sbx exec -it <name> bash` |
| Gefilterten IDE-Zugriff in laufende Sandbox laden | `sbx mcp load idea-safe --sandbox <name>` |
| Was wurde geblockt? | `sbx policy log` |

Der Projektordner ist in der Sandbox unter demselben Pfad eingebunden. Änderungen des Agenten siehst du
sofort in der IDE, und umgekehrt.

## Aufbau des Repos

| Ordner | Inhalt | Status |
| --- | --- | --- |
| [`intellij-plugin/`](intellij-plugin/) | Tool-Fenster, Sandbox-Verwaltung, MCP-Filter `idea-safe` (Kotlin, Gradle) | aktiv, Hauptoberfläche |
| [`web-ui/`](web-ui/) | Lokale Web-Oberfläche (Node/TypeScript, keine Laufzeit-Abhängigkeiten) | eingefroren, optional |
| [`docs/`](docs/) | Hintergrund und Recherche, siehe [docs/README.md](docs/README.md) | |

## Mehr

- [SECURITY.md](SECURITY.md): Lücken melden, Sicherheitsmodell, bekannte Grenzen
- [CONTRIBUTING.md](CONTRIBUTING.md): Entwicklung, Regeln für Änderungen
- [CHANGELOG.md](CHANGELOG.md): Änderungen pro Version
- Releases mit der Plugin-ZIP: [GitHub Releases](https://github.com/mgoericke/javamark-agent-sandbox/releases)
