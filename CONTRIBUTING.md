# Mitmachen

Danke für dein Interesse! Fehlerberichte, Ideen und Pull Requests sind willkommen.

## Bevor du loslegst

- **Sicherheitslücken** bitte nicht als Issue melden, sondern wie in [SECURITY.md](SECURITY.md) beschrieben.
- Größere Änderungen bitte erst in einem Issue besprechen, damit niemand umsonst arbeitet.
- Die **Web-UI ist eingefroren**: Fehlerbehebungen ja, neue Funktionen bitte im [IntelliJ-Plugin](intellij-plugin/).

## Entwicklungsumgebung

Voraussetzungen: macOS, [sbx](https://docs.docker.com/ai/sandboxes/) (eingerichtet mit `sbx login` und
`sbx policy init balanced`), JDK 21, IntelliJ IDEA 2025.3 oder neuer, Node.js 22.18 oder neuer für die Web-UI.

### IntelliJ-Plugin

```bash
cd intellij-plugin
./gradlew test          # Filterlogik: Allowlist, Pfade, Symlinks, Sandbox-Kennung
./gradlew runIde        # IDE-Sandbox mit dem Plugin starten
./gradlew buildPlugin   # ZIP unter build/distributions/
```

Mehr dazu in [intellij-plugin/README.md](intellij-plugin/README.md).

### Web-UI

```bash
cd web-ui
npm install
npm run typecheck
npm start               # Demo-Modus mit Beispieldaten, mit -- --backend sbx gegen echtes sbx
```

## Regeln für Änderungen

- **Sicherheit vor Komfort:** Der MCP-Filter arbeitet mit einer **Allowlist**. Neue IDE-Tools sind gesperrt, bis
  sie bewusst freigegeben werden. Jede Freigabe braucht eine Begründung im PR, warum das Tool keinen Code auf dem Host
  ausführen und den Projektordner nicht verlassen kann.
- **Befehle nie über eine Shell:** sbx, git und andere Programme werden mit Argument-Listen aufgerufen
  (`execFile` bzw. `GeneralCommandLine`), nie als zusammengesetzter Shell-String.
- **Secrets nie lesen oder loggen:** Werte gehen nur per stdin an sbx und werden nicht zurückgelesen.
- **Tests:** Änderungen am Filter brauchen Tests in `intellij-plugin/src/test`.
- **Sprache:** Oberfläche, Doku und Commit-Nachrichten sind auf Deutsch, Code und Bezeichner auf Englisch.
- **Commits:** kurze Betreffzeile im Imperativ oder als Zusammenfassung, z. B. „Plugin: Secrets pro Sandbox“.
  Was sich für Nutzer ändert, kommt in den [CHANGELOG](CHANGELOG.md) unter „Unveröffentlicht“.

## Pull Requests

1. Fork bzw. Branch von `main` anlegen.
2. Tests und Typprüfung laufen lassen.
3. PR mit der Vorlage öffnen und beschreiben, was sich ändert und wie du es getestet hast.
