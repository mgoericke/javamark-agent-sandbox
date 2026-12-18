package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import de.javamark.agentsandbox.msg

class SandboxToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val factory = ContentFactory.getInstance()
        val sandboxes = SandboxPanel(project)
        val main = factory.createContent(sandboxes, msg("tab.sandboxes"), false)
        Disposer.register(main, sandboxes)
        val secrets = SecretsPanel(project)
        val network = NetworkPanel(project)
        toolWindow.contentManager.apply {
            addContent(main)
            addContent(factory.createContent(secrets, msg("tab.secrets"), false))
            addContent(factory.createContent(network, msg("tab.network"), false))
            addContent(factory.createContent(KitsPanel(project), msg("tab.kits"), false))
            addContent(factory.createContent(GuidePanel.create(), msg("tab.guide"), false))
        }
    }
}
