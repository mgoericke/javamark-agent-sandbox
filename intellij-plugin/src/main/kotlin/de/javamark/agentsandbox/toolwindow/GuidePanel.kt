package de.javamark.agentsandbox.toolwindow

import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.HTMLEditorKitBuilder
import com.intellij.util.ui.JBUI
import javax.swing.JEditorPane

/** "So arbeitest du damit": the everyday workflow in a few steps. */
object GuidePanel {
    private val HTML = """
        <html><body>
        <h3>So arbeitest du mit einer Sandbox</h3>
        <ol>
          <li><b>Einmal anlegen:</b> Im Tab <i>Sandboxen</i> auf <b>+</b> klicken. Die Sandbox bekommt genau den Ordner
              dieses Projekts und den gefilterten IntelliJ-Zugriff.</li>
          <li><b>Arbeiten:</b> <i>Agent im Terminal starten</i> öffnet den Agent im IntelliJ-Terminal
              (<code>sbx run --name &lt;name&gt;</code>, geht auch in jedem anderen Terminal). Eine gestoppte Sandbox startet dabei mit.</li>
          <li><b>Parallel in der IDE:</b> Was der Agent ändert, siehst du sofort im Editor. Review und Commit machst du wie immer in IntelliJ.</li>
          <li><b>Nebenbei prüfen:</b> <i>Shell in der Sandbox</i> öffnet eine zweite Shell mit derselben Sicht wie der Agent, praktisch für Tests und Builds.</li>
          <li><b>Feierabend:</b> Sandbox stoppen. Dein Projektstand bleibt erhalten, er liegt auf deinem Mac.</li>
        </ol>
        <h3>Was der Agent darf</h3>
        <ul>
          <li>Nur dieser Projektordner, unter demselben Pfad wie auf dem Mac. <code>~/.ssh</code>, <code>~/.aws</code> und andere Projekte gibt es dort nicht.</li>
          <li>Netzwerk nur zu freigegebenen Domains (Tab <i>Netzwerk</i>). Blockierte Zugriffe siehst du dort und kannst sie mit einem Klick freigeben.</li>
          <li>Secrets (Tab <i>Secrets</i>) sieht er nur als Platzhalter. Der sbx-Proxy setzt den echten Wert nur bei Anfragen an die erlaubten Hosts ein.</li>
          <li>IntelliJ-Funktionen: Suche, Probleme, Refactorings. Terminal, Run-Konfigurationen, Debugger, Build und Datenbank sind gesperrt.
              Jeder Zugriff steht im Protokoll unter der Sandbox-Liste. Der Projektordner muss dafür in IntelliJ als Projekt geöffnet sein.</li>
        </ul>
        <h3>Gut zu wissen</h3>
        <ul>
          <li>Die IDE selbst läuft außerhalb der Sandbox mit deinen normalen Rechten. Builds und Tests aus der IDE laufen also nicht isoliert.</li>
          <li>Löschen entfernt nur die Sandbox (installierte Pakete, Agent-Verlauf), nie deinen Projektordner.</li>
        </ul>
        </body></html>
    """.trimIndent()

    fun create() = JBScrollPane(JEditorPane().apply {
        editorKit = HTMLEditorKitBuilder.simple()
        text = HTML
        isEditable = false
        border = JBUI.Borders.empty(8)
    })
}
