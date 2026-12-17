package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

class SandboxToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val factory = ContentFactory.getInstance()
        val sandboxes = SandboxPanel(project)
        val main = factory.createContent(sandboxes, "Sandboxen", false)
        Disposer.register(main, sandboxes)
        val secrets = SecretsPanel(project)
        val network = NetworkPanel(project)
        toolWindow.contentManager.apply {
            addContent(main)
            addContent(factory.createContent(secrets, "Secrets", false))
            addContent(factory.createContent(network, "Netzwerk", false))
            addContent(factory.createContent(GuidePanel.create(), "Anleitung", false))
        }
    }
}
