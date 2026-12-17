# Sicherheit

Dieses Projekt soll KI-Agents von deinem Rechner fernhalten. Sicherheitslücken nehmen wir deshalb besonders ernst.

## Eine Lücke melden

Bitte **kein öffentliches Issue** anlegen. Melde Lücken vertraulich über GitHub:
*Security › Report a vulnerability* in diesem Repository.

Hilfreich sind:

- betroffene Komponente (IntelliJ-Plugin, Web-UI, Doku) und Version bzw. Commit
- was ein Agent in der Sandbox damit erreichen kann, etwa Befehle auf dem Host, Dateien außerhalb des Projekts, Secrets oder Netzwerkzugriffe an der Policy vorbei
- Schritte zum Nachstellen

Wir bestätigen den Eingang innerhalb von 7 Tagen und melden uns mit einer Einschätzung.
Bitte gib uns Zeit für eine Korrektur, bevor du Details veröffentlichst.

## Was in den Geltungsbereich fällt

- **MCP-Filter `idea-safe` im Plugin:** Jeder Weg, ein gesperrtes IDE-Tool aufzurufen, die Allowlist zu umgehen
  oder Dateien außerhalb des Projektordners der aufrufenden Sandbox zu lesen oder zu ändern. Das umfasst auch
  Pfad-Tricks, Symlinks, Archiv-Einträge und eine fehlende oder gefälschte Sandbox-Kennung.
- **Token-Schutz** des MCP-Endpunkts (`127.0.0.1:64480`) und der Web-UI.
- **Web-UI:** DNS-Rebinding, CSRF, Befehlsausführung über Eingaben (Repo-Adressen, Pfade, Sandbox-Namen),
  Zugriff ohne Token.
- **Befehle auf dem Host:** Alles, was Eingaben aus einer Sandbox oder dem Browser in einen Befehl auf dem Host
  bringt (Terminal, IntelliJ, `git clone`, `sbx`).

## Was nicht in den Geltungsbereich fällt

- Lücken in **sbx** selbst, also microVM, Proxy, Secret-Injektion oder Netzwerk-Policy. Diese bitte an Docker melden.
- Lücken in **IntelliJ IDEA** oder ihrem eingebauten MCP-Server. Diese bitte an JetBrains melden.
- Angriffe, die schon Zugriff auf deinen Benutzer auf dem Host voraussetzen.

## Sicherheitsmodell in Kürze

| Ebene | Schutz | Zuständig |
| --- | --- | --- |
| Isolation | eigene microVM pro Sandbox, nur der Projektordner ist eingebunden | sbx |
| Netz | Default-Deny über den Host-Proxy, Freigaben pro Domain | sbx |
| Secrets | Platzhalter in der Sandbox, der echte Wert wird erst auf dem Host und nur per HTTPS eingesetzt | sbx |
| IDE-Zugriff | Token, Allowlist, Beschränkung auf den Projektordner der aufrufenden Sandbox | Plugin (`idea-safe`) |
| Oberflächen | nur `127.0.0.1`, Token, `execFile` statt Shell | Plugin, Web-UI |

## Bekannte Grenzen

- **Die IDE läuft außerhalb der Sandbox** mit deinen Rechten. Startest du in IntelliJ einen Build, Test oder eine
  Run-Konfiguration, laufen vom Agenten geänderte Build-Skripte (Gradle, Maven, npm) auf dem Host. Prüfe solche
  Änderungen vorher.
- Der eingebaute MCP-Server von IntelliJ hat selbst **keine Authentifizierung**. Der Filter schützt nur den Weg
  aus der Sandbox. Andere Programme auf deinem Rechner erreichen `127.0.0.1:64342` weiterhin direkt.
- Der ungefilterte sbx-Eintrag `idea` würde den Filter umgehen. Plugin und Web-UI hängen ihn nie an eine Sandbox,
  und die Oberflächen bieten an, ihn zu entfernen.
- Freigegebene Domains sind Kanäle nach draußen. Ein Agent kann über jede erlaubte Domain Daten senden.
  Halte die Allowlist knapp.
- Secrets mit Platzhalter schützen den Wert, aber nicht seine Verwendung: Ein Agent kann den Platzhalter in
  Anfragen an die freigegebenen Hosts einsetzen.
