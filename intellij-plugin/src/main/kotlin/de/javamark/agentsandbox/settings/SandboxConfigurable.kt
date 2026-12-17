package de.javamark.agentsandbox.settings

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.bindIntText
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.panel
import de.javamark.agentsandbox.mcp.SafeMcpServer

class SandboxConfigurable : BoundConfigurable("Agent Sandbox") {

    override fun createPanel(): DialogPanel {
        val s = SandboxSettings.get().state
        return panel {
            group("Gefilterter MCP-Server für Sandboxen") {
                row { checkBox("Aktiv").bindSelected(s::mcpEnabled) }
                row("Port auf 127.0.0.1:") { intTextField(1024..65535).bindIntText(s::mcpPort) }
                row("Name in sbx:") { textField().bindText(s::mcpName) }
                row("IntelliJ-MCP (intern):") {
                    textField().bindText(s::upstreamUrl).columns(COLUMNS_LARGE)
                        .comment("Der eingebaute MCP-Server der IDE. Er wird nur vom Plugin angesprochen, nie direkt aus der Sandbox.")
                }
            }
            group("sbx und Web-UI") {
                row("sbx-Programm:") {
                    textField().bindText(s::sbxPath).columns(COLUMNS_LARGE).comment("Leer lassen für automatische Suche")
                }
                row("Web-UI-Ordner:") {
                    textField().bindText(s::webUiDir).columns(COLUMNS_LARGE)
                        .comment("Ordner web-ui im Repo. Wird beim ersten Öffnen abgefragt, falls leer.")
                }
                row("Web-UI-Port:") { intTextField(1024..65535).bindIntText(s::webUiPort) }
                row("Node.js:") {
                    textField().bindText(s::nodePath).columns(COLUMNS_LARGE).comment("Leer lassen für automatische Suche (mise, Homebrew)")
                }
            }
        }
    }

    override fun apply() {
        super.apply()
        SafeMcpServer.get().restart()
    }
}
