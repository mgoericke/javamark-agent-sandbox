package de.javamark.agentsandbox.toolwindow

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.util.ui.ColumnInfo
import de.javamark.agentsandbox.msg
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
import javax.swing.Icon

/** Small helpers shared by the tool window tabs. */
internal object Ui {
    fun <T> col(name: String, get: (T) -> String) = object : ColumnInfo<T, String>(name) {
        override fun valueOf(item: T): String = get(item)
    }

    fun action(text: String, icon: Icon, enabled: () -> Boolean = { true }, run: () -> Unit) =
        object : DumbAwareAction(text, null, icon) {
            override fun actionPerformed(e: AnActionEvent) = run()
            override fun update(e: AnActionEvent) { e.presentation.isEnabled = enabled() }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        }

    fun notify(project: Project, text: String, type: NotificationType) =
        NotificationGroupManager.getInstance().getNotificationGroup("Agent Sandbox")
            .createNotification(text, type).notify(project)

    fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Opens a terminal tab in the project folder and runs [command] there. */
    fun terminal(project: Project, tab: String, command: String) {
        try {
            TerminalToolWindowManager.getInstance(project)
                .createShellWidget(project.basePath ?: System.getProperty("user.home"), tab, true, false)
                .sendCommandToExecute(command)
        } catch (e: Exception) {
            notify(project, msg("terminal.failed", e.message ?: e.toString()), NotificationType.ERROR)
        }
    }

    /** Runs [work] off the UI thread, then [done] on it; errors become a notification. */
    fun <T> background(project: Project, work: () -> T, done: (T) -> Unit) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val r = runCatching(work)
            ApplicationManager.getApplication().invokeLater {
                r.onSuccess(done)
                r.onFailure { notify(project, it.message ?: it.toString(), NotificationType.ERROR) }
            }
        }
    }
}
