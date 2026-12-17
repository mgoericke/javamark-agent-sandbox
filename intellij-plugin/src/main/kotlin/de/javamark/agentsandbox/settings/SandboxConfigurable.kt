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
import de.javamark.agentsandbox.msg

class SandboxConfigurable : BoundConfigurable("Agent Sandbox") {

    override fun createPanel(): DialogPanel {
        val s = SandboxSettings.get().state
        return panel {
            group(msg("settings.group.mcp")) {
                row { checkBox(msg("settings.enabled")).bindSelected(s::mcpEnabled) }
                row(msg("settings.port")) { intTextField(1024..65535).bindIntText(s::mcpPort) }
                row(msg("settings.name")) { textField().bindText(s::mcpName) }
                row(msg("settings.upstream")) {
                    textField().bindText(s::upstreamUrl).columns(COLUMNS_LARGE)
                        .comment(msg("settings.upstream.comment"))
                }
            }
            group("sbx") {
                row(msg("settings.sbxPath")) {
                    textField().bindText(s::sbxPath).columns(COLUMNS_LARGE).comment(msg("settings.sbxPath.comment"))
                }
            }
        }
    }

    override fun apply() {
        super.apply()
        SafeMcpServer.get().restart()
    }
}
