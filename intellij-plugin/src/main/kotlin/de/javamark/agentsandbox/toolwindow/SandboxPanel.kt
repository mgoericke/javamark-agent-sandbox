package de.javamark.agentsandbox.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.TimeUnit
import com.intellij.ui.ColoredTableCellRenderer
import com.intellij.ui.JBSplitter
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.ColumnInfo
import com.intellij.util.ui.ListTableModel
import de.javamark.agentsandbox.mcp.AuditEntry
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.mcp.SafeMcpServer
import de.javamark.agentsandbox.sbx.EnvStart
import de.javamark.agentsandbox.sbx.EnvStarts
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.sbx.SbxSecurity
import de.javamark.agentsandbox.sbx.SbxSecurityStatus
import de.javamark.agentsandbox.sbx.SbxSandbox
import de.javamark.agentsandbox.sbx.SbxKits
import de.javamark.agentsandbox.sbx.SbxPolicy
import de.javamark.agentsandbox.settings.SandboxConfigurable
import de.javamark.agentsandbox.settings.SandboxSettings
import java.awt.BorderLayout
import java.nio.file.Path
import java.text.SimpleDateFormat
import java.util.Date
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTable
import javax.swing.ListSelectionModel
import javax.swing.Timer

class SandboxPanel(private val project: Project) : SimpleToolWindowPanel(true, true), Disposable {

    private val model = ListTableModel<SbxSandbox>(
        col<SbxSandbox>(msg("col.sandbox")) { it.name },
        col<SbxSandbox>(msg("col.agent")) { it.agent },
        col<SbxSandbox>(msg("col.status")) { it.status },
        col<SbxSandbox>(msg("col.project")) { it.workspace ?: "" },
    )
    private val table = JBTable(model).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.clear()
        emptyText.appendLine(msg("sandboxes.empty"))
        emptyText.appendLine(msg("sandboxes.empty.create"), SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { newSandbox() }
        setDefaultRenderer(Any::class.java, RowRenderer())
    }
    private val auditModel = ListTableModel<AuditEntry>(
        col<AuditEntry>(msg("audit.col.time")) { SimpleDateFormat("HH:mm:ss").format(Date(it.time)) },
        col<AuditEntry>(msg("col.sandbox")) { it.sandbox },
        col<AuditEntry>(msg("audit.col.tool")) { it.tool },
        col<AuditEntry>(msg("audit.col.result")) { if (it.allowed) msg("result.allowed") else msg("result.blocked") },
        col<AuditEntry>(msg("audit.col.details")) { it.detail },
    )
    private val auditTable = JBTable(auditModel).apply { emptyText.text = msg("audit.empty") }
    private val banner = EditorNotificationPanel(EditorNotificationPanel.Status.Info).apply {
        text = msg("banner.text")
        createActionLabel(msg("banner.create")) { newSandbox() }
        isVisible = false
    }
    private val securityBanner = EditorNotificationPanel(EditorNotificationPanel.Status.Warning).apply {
        createActionLabel(msg("security.source")) { BrowserUtil.browse(SbxSecurity.ANNOUNCEMENTS) }
        isVisible = false
    }
    private val status = JLabel().apply { border = JBUI.Borders.empty(4, 8) }
    private val serverListener: () -> Unit = { ApplicationManager.getApplication().invokeLater { refreshAudit(); refreshStatus() } }
    private val timer = Timer(10_000) { refresh() }

    init {
        val actions = DefaultActionGroup().apply {
            add(simple(msg("action.new"), AllIcons.General.Add) { newSandbox() })
            add(simple(msg("action.refresh"), AllIcons.Actions.Refresh) { refresh() })
            addSeparator()
            add(action(msg("action.agent"), AllIcons.Actions.Execute, needsSelection = true) { openAgent(it) })
            add(action(msg("action.shell"), AllIcons.Nodes.Console, needsSelection = true) { openShell(it) })
            add(action(msg("action.start"), AllIcons.Actions.Resume, needsSelection = true) { start(it) })
            add(action(msg("action.stop"), AllIcons.Actions.Suspend, needsSelection = true) { stop(it) })
            add(action(msg("action.delete"), AllIcons.General.Remove, needsSelection = true) { remove(it) })
            addSeparator()
            add(simple(msg("action.register"), AllIcons.Nodes.Plugin) { registerMcp() })
            add(simple(msg("action.settings"), AllIcons.General.Settings) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, SandboxConfigurable::class.java)
            })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandbox", actions, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)

        val auditPanel = JPanel(BorderLayout()).apply {
            add(JLabel(msg("audit.title")).apply { border = JBUI.Borders.empty(4, 8) }, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(auditTable), BorderLayout.CENTER)
        }
        val splitter = JBSplitter(true, 0.6f).apply {
            firstComponent = ScrollPaneFactory.createScrollPane(table)
            secondComponent = auditPanel
        }
        setContent(JPanel(BorderLayout()).apply {
            add(JPanel(BorderLayout()).apply {
                add(banner, BorderLayout.NORTH)
                add(securityBanner, BorderLayout.SOUTH)
            }, BorderLayout.NORTH)
            add(splitter, BorderLayout.CENTER)
            add(status, BorderLayout.SOUTH)
        })

        SafeMcpServer.get().addListener(serverListener)
        Disposer.register(this) { SafeMcpServer.get().removeListener(serverListener); timer.stop() }
        timer.start()
        refresh()
        refreshAudit()
    }

    override fun dispose() {}

    private fun selected(): SbxSandbox? = table.selectedRow.takeIf { it >= 0 }?.let { model.getRowValue(table.convertRowIndexToModel(it)) }

    private fun refresh() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val result = runCatching { SbxCli.list() }
            val security = SbxSecurity.assess(runCatching {
                SbxCli.run(listOf("version"), timeoutSec = 5)
            }.getOrDefault(""))
            ApplicationManager.getApplication().invokeLater {
                refreshSecurity(security, sbxReachable = result.isSuccess)
                val keep = selected()?.name
                result.onSuccess { rows ->
                    model.items = rows.sortedWith(compareByDescending<SbxSandbox> { isThisProject(it) }.thenBy { it.name })
                    val idx = model.items.indexOfFirst { it.name == keep }.takeIf { it >= 0 }
                        ?: model.items.indexOfFirst { isThisProject(it) }.takeIf { it >= 0 }
                    idx?.let { table.selectionModel.setSelectionInterval(it, it) }
                    banner.isVisible = rows.none { isThisProject(it) }
                }
                result.onFailure { table.emptyText.text = it.message ?: msg("sbx.unreachable") }
                refreshStatus()
            }
        }
    }

    /** Quiet when nothing matches or sbx is not reachable; the table says why then. */
    private fun refreshSecurity(security: SbxSecurityStatus, sbxReachable: Boolean) {
        val affected = security.advisories.isNotEmpty()
        securityBanner.isVisible = affected || (!security.known && sbxReachable)
        if (affected) {
            securityBanner.text = msg("security.affected", security.version ?: "?", security.upgradeTo ?: "?", security.advisories.size.toString())
            securityBanner.toolTipText = security.advisories.joinToString("<br>", "<html>", "</html>") { "${it.id}: ${it.title}" }
        } else {
            securityBanner.text = msg("security.unknown")
            securityBanner.toolTipText = null
        }
    }

    private fun refreshAudit() { auditModel.items = SafeMcpServer.get().audit() }

    private fun refreshStatus() {
        val srv = SafeMcpServer.get()
        val s = SandboxSettings.get()
        status.text = when {
            srv.isRunning -> msg("status.mcp.on", s.mcpUrl(), s.mcpName)
            srv.lastError != null -> msg("status.mcp.error", srv.lastError ?: "")
            else -> msg("status.mcp.off")
        }
    }

    private val projectRoot: Path? by lazy { project.basePath?.let { runCatching { Path.of(it).toRealPath() }.getOrNull() } }
    private val realPaths = java.util.concurrent.ConcurrentHashMap<String, Path>()

    private fun isThisProject(sb: SbxSandbox): Boolean {
        val root = projectRoot ?: return false
        val ws = sb.workspace ?: return false
        val real = realPaths.getOrPut(ws) { runCatching { Path.of(ws).toRealPath() }.getOrDefault(Path.of(ws)) }
        return real == root
    }

    private fun openAgent(sb: SbxSandbox) {
        if (!isThisProject(sb)) {
            val ok = Messages.showYesNoDialog(
                project,
                msg("agent.otherProject", sb.name, sb.workspace ?: ""),
                "Agent Sandbox", null,
            )
            if (ok != Messages.YES) return
        }
        // sbx run also starts a stopped sandbox and attaches to its agent.
        terminal(msg("terminal.agent", sb.name), "${SbxCli.executable()} run --name ${shellQuote(sb.name)}")
    }

    private fun openShell(sb: SbxSandbox) =
        terminal(msg("terminal.shell", sb.name), "${SbxCli.executable()} exec -it ${shellQuote(sb.name)} bash")

    private fun terminal(tab: String, command: String) = Ui.terminal(project, tab, command)

    /** The one way to start this project: from its sbxenv.yaml if there is one, otherwise from the dialog. */
    fun newSandbox() {
        val base = project.basePath ?: return notify(msg("project.noFolder"), NotificationType.ERROR)
        // sbx reads the file from disk, so save what the user sees in the editor.
        FileDocumentManager.getInstance().saveAllDocuments()
        val dir = Path.of(base)
        Ui.background(project, { if (SbxKits.envFileExists(dir)) runCatching { EnvStarts.check(dir) } else null }) { check ->
            if (check == null) return@background newWithoutFile(base, canSave = true)
            val dlg = EnvStartDialog(project, check)
            if (!dlg.showAndGet()) return@background
            when (dlg.choice) {
                EnvStartDialog.Choice.WITHOUT_FILE -> newWithoutFile(base, canSave = false)
                EnvStartDialog.Choice.EDIT -> LocalFileSystem.getInstance().refreshAndFindFileByNioFile(SbxKits.envFile(dir))
                    ?.let { FileEditorManager.getInstance(project).openFile(it, true) }
                else -> startFromFile(check.getOrThrow(), dlg.choice == EnvStartDialog.Choice.RECREATE, dlg.ideAccess)
            }
        }
    }

    /** In the terminal on purpose: sbx shows its plan there and asks before it applies it or deletes the old sandbox. */
    private fun startFromFile(env: EnvStart, recreate: Boolean, ideAccess: Boolean) {
        background(msg("new.preparing", env.name)) {
            val mcp = if (ideAccess) ensureIdeAccessRegistered() else null
            val sbx = shellQuote(SbxCli.executable())
            val existing = SbxCli.list().firstOrNull { it.name == env.name }
            val wait = ++ideWait
            if (mcp != null && existing != null && !recreate) loadIdeAccess(env.name, mcp)
            val remove = if (recreate) "$sbx stop ${shellQuote(env.name)} && $sbx env rm && " else ""
            ApplicationManager.getApplication().invokeLater { terminal(msg("terminal.agent", env.name), "${remove}$sbx env run") }
            if (mcp != null && (existing == null || recreate)) loadIdeAccessOnceCreated(env.name, existing?.id, mcp, wait)
        }
    }

    /** Counts starts, so that a newer one ends the waiting of an older one. */
    @Volatile private var ideWait = 0

    /** `sbx env run` has no option for the IDE access, so it is loaded when the sandbox is there. [before] is the one being replaced. */
    private fun loadIdeAccessOnceCreated(name: String, before: String?, mcp: String, wait: Int) {
        // The user first reads and confirms the plan, then sbx may have to download the image.
        val end = System.currentTimeMillis() + 20 * 60_000
        fun look() {
            if (project.isDisposed || wait != ideWait || System.currentTimeMillis() > end) return
            val ready = runCatching { SbxCli.list() }.getOrDefault(emptyList())
                .any { it.name == name && it.id != before && it.status == "running" }
            if (!ready) {
                AppExecutorUtil.getAppScheduledExecutorService().schedule(::look, 2, TimeUnit.SECONDS)
                return
            }
            loadIdeAccess(name, mcp)
        }
        look()
    }

    /** Without it the sandbox still works, so a failure is only reported. */
    private fun loadIdeAccess(name: String, mcp: String) {
        runCatching { SbxCli.loadMcp(mcp, name) }
            .onFailure { notify(msg("envStart.ide.failed", name, it.message ?: it.toString()), NotificationType.WARNING) }
    }

    private fun newWithoutFile(base: String, canSave: Boolean) {
        val workspace = runCatching { Path.of(base).toRealPath().toString() }.getOrDefault(base)
        ApplicationManager.getApplication().executeOnPooledThread {
            val existing = runCatching { SbxCli.list() }
            ApplicationManager.getApplication().invokeLater {
                val rows = existing.getOrElse { return@invokeLater notify(it.message ?: msg("sbx.unreachable"), NotificationType.ERROR) }
                val taken = rows.map { it.name }.toSet()
                val mine = rows.filter { isThisProject(it) }
                if (mine.isNotEmpty()) {
                    val answer = Messages.showYesNoDialog(
                        project,
                        msg("new.exists", mine.joinToString { it.name }),
                        "Agent Sandbox", msg("new.exists.another"), msg("button.cancel"), null,
                    )
                    if (answer != Messages.YES) return@invokeLater
                }
                val spec = NewSandboxSpec(NewSandboxDialog.suggestName(Path.of(workspace).fileName.toString(), taken), Agent.CLAUDE, workspace, true)
                if (!NewSandboxDialog(project, spec, taken, canSave).showAndGet()) return@invokeLater
                Ui.background(project, { if (spec.agentKit.isBlank()) AgentAccess.warning(spec.agent, SbxPolicy.listSecrets()) else null }) { warning ->
                    if (warning != null && !confirmWithoutSecret(spec.agent, warning)) return@background
                    if (spec.saveFile) saveAndStart(spec, Path.of(base)) else create(spec, workspace)
                }
            }
        }
    }

    private fun saveAndStart(spec: NewSandboxSpec, dir: Path) = Ui.background(project, {
        SbxKits.createEnvFile(dir, SbxKits.envTemplate(spec.name, spec.agentKitRef()?.source ?: spec.agent.sbxName, spec.mixins()))
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(SbxKits.envFile(dir))
        EnvStarts.check(dir)
    }) { env ->
        if (env.conflict == null && env.sandbox == null) startFromFile(env, recreate = false, spec.ideAccess) else newSandbox()
    }

    /** Returns true to create anyway; otherwise offers a login or the secrets tab. */
    private fun confirmWithoutSecret(agent: Agent, warning: String): Boolean {
        val login = msg("access.chatgpt")
        val secret = msg("access.secret")
        val anyway = msg("access.anyway")
        val buttons = buildList {
            if (agent != Agent.CLAUDE) add(login)
            add(secret)
            add(anyway)
            add(msg("button.cancel"))
        }
        val choice = Messages.showDialog(project, warning, msg("access.missing", agent.label), buttons.toTypedArray(), buttons.size - 1, Messages.getWarningIcon())
        when (buttons.getOrNull(choice)) {
            login -> terminal(msg("terminal.login"), "${shellQuote(SbxCli.executable())} secret set openai --oauth")
            secret -> openSecrets(if (agent == Agent.CODEX) "openai" else "")
            anyway -> return true
        }
        return false
    }

    private fun openSecrets(preset: String) {
        val tw = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow("Agent Sandbox") ?: return
        val content = tw.contentManager.contents.firstOrNull { it.component is SecretsPanel } ?: return
        tw.contentManager.setSelectedContent(content)
        (content.component as SecretsPanel).edit(preset)
    }

    private fun create(spec: NewSandboxSpec, workspace: String) {
        background(msg("new.preparing", spec.name)) {
            val mcp = if (spec.ideAccess) ensureIdeAccessRegistered() else "none"
            val sbx = SbxCli.executable()
            // sbx run creates the sandbox and attaches to the agent, with visible progress.
            val kits = SbxKits.flags(spec.mixins(), spec.agentKitRef())
            val agent = spec.agentKitRef()?.source ?: spec.agent.sbxName
            val cmd = (listOf(sbx, "run", "--name", spec.name, "--static-mcp", mcp) + kits + listOf(agent, workspace))
                .joinToString(" ") { shellQuote(it) }
            ApplicationManager.getApplication().invokeLater { terminal(msg("terminal.agent", spec.name), cmd) }
        }
    }

    /** Registers idea-safe in sbx if needed; returns the MCP name to attach. */
    private fun ensureIdeAccessRegistered(): String {
        val s = SandboxSettings.get()
        val srv = SafeMcpServer.get()
        if (!srv.isRunning) srv.start()
        if (!srv.isRunning) throw IllegalStateException(msg("mcp.notRunning", srv.lastError ?: msg("mcp.turnedOff")))
        if (s.mcpName !in SbxCli.mcpNames()) SbxCli.registerMcp(s.mcpName, s.mcpUrl(), s.token())
        return s.mcpName
    }

    private fun remove(sb: SbxSandbox) {
        val answer = Messages.showYesNoDialog(
            project,
            msg("delete.confirm", sb.name, sb.workspace ?: ""),
            "Agent Sandbox", msg("button.delete"), msg("button.cancel"), Messages.getWarningIcon(),
        )
        if (answer == Messages.YES) background(msg("task.delete", sb.name)) { SbxCli.remove(sb.name) }
    }

    private fun start(sb: SbxSandbox) = background(msg("task.start", sb.name)) { SbxCli.start(sb.name) }

    private fun stop(sb: SbxSandbox) = background(msg("task.stop", sb.name)) { SbxCli.stop(sb.name) }

    private fun registerMcp() {
        val s = SandboxSettings.get()
        val srv = SafeMcpServer.get()
        if (!srv.isRunning) srv.start()
        if (!srv.isRunning) {
            notify(msg("mcp.pluginNotRunning", srv.lastError ?: msg("mcp.turnedOff")), NotificationType.ERROR)
            return
        }
        background(msg("task.register", s.mcpName)) {
            SbxCli.registerMcp(s.mcpName, s.mcpUrl(), s.token())
            val legacy = SbxCli.mcpNames().contains("idea")
            ApplicationManager.getApplication().invokeLater {
                notify(
                    msg("register.done", s.mcpName),
                    NotificationType.INFORMATION,
                )
                if (legacy) {
                    val answer = Messages.showYesNoDialog(
                        project,
                        msg("register.legacy"),
                        "Agent Sandbox", msg("button.remove"), msg("button.keep"), Messages.getWarningIcon(),
                    )
                    if (answer == Messages.YES) background(msg("task.removeLegacy")) { SbxCli.removeMcp("idea") }
                }
            }
        }
    }

    private fun background(title: String, work: () -> Unit) {
        status.text = title
        ApplicationManager.getApplication().executeOnPooledThread {
            val r = runCatching(work)
            ApplicationManager.getApplication().invokeLater {
                r.onFailure { notify(it.message ?: it.toString(), NotificationType.ERROR) }
                refresh()
            }
        }
    }

    private fun notify(text: String, type: NotificationType) =
        NotificationGroupManager.getInstance().getNotificationGroup("Agent Sandbox")
            .createNotification(text, type).notify(project)

    private fun action(text: String, icon: javax.swing.Icon, needsSelection: Boolean = false, run: (SbxSandbox) -> Unit) =
        object : DumbAwareAction(text, null, icon) {
            override fun actionPerformed(e: AnActionEvent) {
                if (needsSelection) selected()?.let(run) else run(SbxSandbox("", "", "", "", null))
            }

            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = !needsSelection || selected() != null
            }

            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        }

    private fun simple(text: String, icon: javax.swing.Icon, run: () -> Unit) = action(text, icon, false) { run() }

    private inner class RowRenderer : ColoredTableCellRenderer() {
        override fun customizeCellRenderer(table: JTable, value: Any?, selected: Boolean, hasFocus: Boolean, row: Int, column: Int) {
            val sb = model.getRowValue(table.convertRowIndexToModel(row))
            val mine = isThisProject(sb)
            val plain = if (mine) SimpleTextAttributes.REGULAR_ATTRIBUTES else SimpleTextAttributes.GRAYED_ATTRIBUTES
            when (column) {
                0 -> {
                    append(sb.name, if (mine) SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES else plain)
                    if (mine) append("  " + msg("row.thisProject"), SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                }
                1 -> {
                    icon = SandboxIcons.agent(sb.agent)
                    append(SandboxIcons.agentLabel(sb.agent), plain)
                }
                2 -> {
                    icon = SandboxIcons.statusDot(sb.status)
                    append(SandboxIcons.statusLabel(sb.status), SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, SandboxIcons.statusColor(sb.status)))
                }
                else -> append(sb.workspace?.let { FileUtil.getLocationRelativeToUserHome(it) } ?: "", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
        }
    }

    companion object {
        /** Opens the tool window and starts the new-sandbox dialog. */
        fun openNewSandbox(project: Project) {
            val tw = ToolWindowManager.getInstance(project).getToolWindow("Agent Sandbox") ?: return
            tw.activate { tw.contentManager.contents.firstNotNullOfOrNull { it.component as? SandboxPanel }?.newSandbox() }
        }

        private fun shellQuote(s: String) = Ui.shellQuote(s)

        private fun <T> col(name: String, get: (T) -> String) = object : ColumnInfo<T, String>(name) {
            override fun valueOf(item: T): String = get(item)
        }
    }
}
