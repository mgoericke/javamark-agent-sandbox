package de.javamark.agentsandbox.toolwindow

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.ui.ColumnInfo
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.sbx.SbxCli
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

    /** Quotes one argument for the IDE terminal: POSIX shells on macOS/Linux, PowerShell on Windows. */
    fun shellQuote(s: String) = shellQuote(s, SystemInfo.isWindows)

    internal fun shellQuote(s: String, windows: Boolean) =
        if (windows) "'" + s.replace("'", "''") + "'" else "'" + s.replace("'", "'\\''") + "'"

    /**
     * PowerShell treats a quoted path at the start of a line as a string, not
     * as a program, and needs the call operator: `& 'C:\…\sbx.exe' run …`.
     * An unquoted executable path (it may contain spaces) gets quoted first.
     */
    internal fun forShell(command: String, windows: Boolean, exe: String?): String {
        if (!windows) return command
        val c = command.trimStart()
        if (c.startsWith("& ")) return command
        if (exe != null && c.startsWith("$exe ")) return "& " + shellQuote(exe, true) + c.substring(exe.length)
        return if (c.startsWith("'") || c.startsWith("\"")) "& $c" else command
    }

    /** Opens a terminal tab in the project folder and runs [command] there. */
    fun terminal(project: Project, tab: String, command: String) {
        try {
            val exe = runCatching { SbxCli.executable() }.getOrNull()
            TerminalToolWindowManager.getInstance(project)
                .createShellWidget(project.basePath ?: System.getProperty("user.home"), tab, true, false)
                .sendCommandToExecute(forShell(command, SystemInfo.isWindows, exe))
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
