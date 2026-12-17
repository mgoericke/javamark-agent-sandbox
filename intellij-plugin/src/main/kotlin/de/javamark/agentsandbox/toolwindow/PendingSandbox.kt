package de.javamark.agentsandbox.toolwindow

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.wm.ToolWindowManager
import de.javamark.agentsandbox.msg
import java.util.concurrent.ConcurrentHashMap

/** Projects just cloned through the plugin: offer a sandbox when they open. */
object PendingSandbox {
    val paths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Opens the tool window and starts the new-sandbox dialog. */
    fun createFor(project: Project) {
        val tw = ToolWindowManager.getInstance(project).getToolWindow("Agent Sandbox") ?: return
        tw.activate {
            val panel = tw.contentManager.contents.firstNotNullOfOrNull { it.component as? SandboxPanel }
            panel?.newSandbox()
        }
    }
}

class OfferSandboxActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val base = project.basePath ?: return
        if (!PendingSandbox.paths.remove(base)) return
        NotificationGroupManager.getInstance().getNotificationGroup("Agent Sandbox")
            .createNotification(msg("pending.cloned", base), NotificationType.INFORMATION)
            .addAction(NotificationAction.createSimpleExpiring(msg("banner.create")) { PendingSandbox.createFor(project) })
            .notify(project)
    }
}
