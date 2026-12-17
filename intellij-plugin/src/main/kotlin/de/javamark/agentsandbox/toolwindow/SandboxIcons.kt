package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.util.IconLoader
import com.intellij.ui.JBColor
import com.intellij.util.ui.ColorIcon
import com.intellij.util.ui.JBUI
import de.javamark.agentsandbox.msg
import javax.swing.Icon

object SandboxIcons {
    @JvmField val ToolWindow: Icon = IconLoader.getIcon("/icons/sandbox.svg", SandboxIcons::class.java)
    private val claude = IconLoader.getIcon("/icons/agent_claude.svg", SandboxIcons::class.java)
    private val codex = IconLoader.getIcon("/icons/agent_codex.svg", SandboxIcons::class.java)
    private val opencode = IconLoader.getIcon("/icons/agent_opencode.svg", SandboxIcons::class.java)

    fun agent(sbxName: String): Icon? = when (sbxName) {
        "claude" -> claude
        "codex" -> codex
        "opencode" -> opencode
        else -> null
    }

    fun agentLabel(sbxName: String) = Agent.entries.firstOrNull { it.sbxName == sbxName }?.label ?: sbxName

    val RUNNING = JBColor(0x369650, 0x5FB865)
    val STOPPED = JBColor(0x8C8C8C, 0x6F737A)
    val BUSY = JBColor(0xC27D04, 0xE6A23C)
    val ERROR = JBColor(0xDB3B4B, 0xE55765)

    fun statusColor(status: String) = when (status) {
        "running" -> RUNNING
        "stopped" -> STOPPED
        "starting", "stopping" -> BUSY
        else -> ERROR
    }

    fun statusLabel(status: String) = when (status) {
        "running" -> msg("status.running")
        "stopped" -> msg("status.stopped")
        "starting" -> msg("status.starting")
        "stopping" -> msg("status.stopping")
        else -> status
    }

    fun statusDot(status: String): Icon = ColorIcon(JBUI.scale(8), statusColor(status), false).let { RoundIcon(it) }

    /** ColorIcon draws a square; a status reads better as a dot. */
    private class RoundIcon(private val base: ColorIcon) : Icon {
        override fun getIconWidth() = base.iconWidth + JBUI.scale(4)
        override fun getIconHeight() = base.iconHeight
        override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics, x: Int, y: Int) {
            val g2 = g.create() as java.awt.Graphics2D
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            g2.color = base.iconColor
            g2.fillOval(x + JBUI.scale(2), y, base.iconWidth, base.iconHeight)
            g2.dispose()
        }
    }
}
