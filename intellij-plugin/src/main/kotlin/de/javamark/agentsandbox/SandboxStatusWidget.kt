package de.javamark.agentsandbox

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.util.Consumer
import com.intellij.util.concurrency.AppExecutorUtil
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.toolwindow.SandboxIcons
import java.awt.event.MouseEvent
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.Icon

/** Status bar: the sandbox of the current project and whether it runs. Click opens the tool window. */
class SandboxStatusWidgetFactory : StatusBarWidgetFactory {
    override fun getId() = SandboxStatusWidget.ID
    override fun getDisplayName() = "Agent Sandbox"
    override fun createWidget(project: Project): StatusBarWidget = SandboxStatusWidget(project)
}

class SandboxStatusWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.IconPresentation {
    companion object { const val ID = "AgentSandboxStatus" }

    private var statusBar: StatusBar? = null
    @Volatile private var tooltip = "Agent Sandbox"
    @Volatile private var icon: Icon? = SandboxIcons.ToolWindow
    private val task = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(::poll, 1, 15, TimeUnit.SECONDS)

    override fun ID() = ID
    override fun getPresentation() = this
    override fun install(statusBar: StatusBar) { this.statusBar = statusBar }
    override fun dispose() { task.cancel(false) }

    override fun getIcon(): Icon? = icon
    override fun getTooltipText() = tooltip
    override fun getClickConsumer() = Consumer<MouseEvent> {
        ToolWindowManager.getInstance(project).getToolWindow("Agent Sandbox")?.activate(null)
    }

    private fun poll() {
        if (project.isDisposed) return
        val root = project.basePath?.let { runCatching { Path.of(it).toRealPath() }.getOrNull() } ?: return
        val mine = runCatching { SbxCli.list(maxAgeMs = 10_000) }.getOrNull()
            ?.filter { sb -> sb.workspace?.let { runCatching { Path.of(it).toRealPath() }.getOrNull() } == root }
        val (newIcon, newTip) = when {
            mine == null -> SandboxIcons.ToolWindow to "Agent Sandbox: sbx nicht erreichbar"
            mine.isEmpty() -> SandboxIcons.ToolWindow to "Agent Sandbox: keine Sandbox für dieses Projekt"
            else -> {
                val best = mine.firstOrNull { it.status == "running" } ?: mine.first()
                SandboxIcons.statusDot(best.status) to
                    "Sandbox ${best.name} (${SandboxIcons.agentLabel(best.agent)}): ${SandboxIcons.statusLabel(best.status)}"
            }
        }
        if (newTip != tooltip) {
            icon = newIcon
            tooltip = newTip
            ApplicationManager.getApplication().invokeLater({ statusBar?.updateWidget(ID) }, { project.isDisposed })
        }
    }
}
