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
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.Disposer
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
import de.javamark.agentsandbox.mcp.SafeMcpServer
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.sbx.SbxSandbox
import de.javamark.agentsandbox.sbx.Repos
import de.javamark.agentsandbox.sbx.SbxPolicy
import com.intellij.ide.impl.ProjectUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import de.javamark.agentsandbox.settings.SandboxConfigurable
import de.javamark.agentsandbox.settings.SandboxSettings
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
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
        col<SbxSandbox>("Sandbox") { it.name },
        col<SbxSandbox>("Agent") { it.agent },
        col<SbxSandbox>("Status") { it.status },
        col<SbxSandbox>("Projekt") { it.workspace ?: "" },
    )
    private val table = JBTable(model).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.clear()
        emptyText.appendLine("Noch keine Sandbox")
        emptyText.appendLine("Für dieses Projekt anlegen", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) { newSandbox() }
        setDefaultRenderer(Any::class.java, RowRenderer())
    }
    private val auditModel = ListTableModel<AuditEntry>(
        col<AuditEntry>("Zeit") { SimpleDateFormat("HH:mm:ss").format(Date(it.time)) },
        col<AuditEntry>("Sandbox") { it.sandbox },
        col<AuditEntry>("Tool") { it.tool },
        col<AuditEntry>("Ergebnis") { if (it.allowed) "erlaubt" else "gesperrt" },
        col<AuditEntry>("Details") { it.detail },
    )
    private val auditTable = JBTable(auditModel).apply { emptyText.text = "Noch keine MCP-Aufrufe aus Sandboxen" }
    private val banner = EditorNotificationPanel(EditorNotificationPanel.Status.Info).apply {
        text = "Für dieses Projekt gibt es noch keine Sandbox."
        createActionLabel("Sandbox anlegen") { newSandbox() }
        createActionLabel("Repo klonen …") { cloneRepo() }
        isVisible = false
    }
    private val status = JLabel().apply { border = JBUI.Borders.empty(4, 8) }
    private val serverListener: () -> Unit = { ApplicationManager.getApplication().invokeLater { refreshAudit(); refreshStatus() } }
    private val timer = Timer(10_000) { refresh() }

    init {
        val actions = DefaultActionGroup().apply {
            add(simple("Neue Sandbox für dieses Projekt", AllIcons.General.Add) { newSandbox() })
            add(simple("Repo klonen und als Projekt öffnen", AllIcons.Vcs.Clone) { cloneRepo() })
            add(simple("Aktualisieren", AllIcons.Actions.Refresh) { refresh() })
            addSeparator()
            add(action("Agent im Terminal starten", AllIcons.Actions.Execute, needsSelection = true) { openAgent(it) })
            add(action("Shell in der Sandbox", AllIcons.Nodes.Console, needsSelection = true) { openShell(it) })
            add(action("Sandbox starten", AllIcons.Actions.Resume, needsSelection = true) { start(it) })
            add(action("Sandbox stoppen", AllIcons.Actions.Suspend, needsSelection = true) { stop(it) })
            add(action("Sandbox löschen", AllIcons.General.Remove, needsSelection = true) { remove(it) })
            addSeparator()
            add(simple("IDE-Zugriff in sbx registrieren", AllIcons.Nodes.Plugin) { registerMcp() })
            add(simple("Einstellungen", AllIcons.General.Settings) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, SandboxConfigurable::class.java)
            })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandbox", actions, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)

        val auditPanel = JPanel(BorderLayout()).apply {
            add(JLabel("IDE-Zugriffe aus Sandboxen").apply { border = JBUI.Borders.empty(4, 8) }, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(auditTable), BorderLayout.CENTER)
        }
        val splitter = JBSplitter(true, 0.6f).apply {
            firstComponent = ScrollPaneFactory.createScrollPane(table)
            secondComponent = auditPanel
        }
        setContent(JPanel(BorderLayout()).apply {
            add(banner, BorderLayout.NORTH)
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
            ApplicationManager.getApplication().invokeLater {
                val keep = selected()?.name
                result.onSuccess { rows ->
                    model.items = rows.sortedWith(compareByDescending<SbxSandbox> { isThisProject(it) }.thenBy { it.name })
                    val idx = model.items.indexOfFirst { it.name == keep }.takeIf { it >= 0 }
                        ?: model.items.indexOfFirst { isThisProject(it) }.takeIf { it >= 0 }
                    idx?.let { table.selectionModel.setSelectionInterval(it, it) }
                    banner.isVisible = rows.none { isThisProject(it) }
                }
                result.onFailure { table.emptyText.text = it.message ?: "sbx nicht erreichbar" }
                refreshStatus()
            }
        }
    }

    private fun refreshAudit() { auditModel.items = SafeMcpServer.get().audit() }

    private fun refreshStatus() {
        val srv = SafeMcpServer.get()
        val s = SandboxSettings.get()
        status.text = when {
            srv.isRunning -> "IDE-Zugriff für Sandboxen aktiv: ${s.mcpUrl()} (in sbx: ${s.mcpName})"
            srv.lastError != null -> "IDE-Zugriff nicht aktiv: ${srv.lastError}"
            else -> "IDE-Zugriff für Sandboxen ausgeschaltet"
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
                "Die Sandbox '${sb.name}' gehört zu ${sb.workspace}, nicht zu diesem Projekt. Trotzdem hier starten?",
                "Agent Sandbox", null,
            )
            if (ok != Messages.YES) return
        }
        // sbx run also starts a stopped sandbox and attaches to its agent.
        terminal("Agent: ${sb.name}", "${SbxCli.executable()} run --name ${shellQuote(sb.name)}")
    }

    private fun openShell(sb: SbxSandbox) =
        terminal("Shell: ${sb.name}", "${SbxCli.executable()} exec -it ${shellQuote(sb.name)} bash")

    private fun terminal(tab: String, command: String) {
        try {
            val widget = TerminalToolWindowManager.getInstance(project)
                .createShellWidget(project.basePath ?: System.getProperty("user.home"), tab, true, false)
            widget.sendCommandToExecute(command)
        } catch (e: Exception) {
            notify("Terminal konnte nicht geöffnet werden: ${e.message}", NotificationType.ERROR)
        }
    }

    private fun cloneRepo() {
        val dlg = CloneRepoDialog(project)
        if (!dlg.showAndGet()) return
        val url = dlg.repoUrl
        val target = Repos.checkTarget(dlg.targetPath)
        object : Task.Backgroundable(project, "Klone ${Repos.folderName(url)} nach ${Repos.display(target)}", true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.isIndeterminate = true
                Repos.clone(url, target)
            }

            override fun onSuccess() {
                PendingSandbox.paths += target.toString()
                ProjectUtil.openOrImport(target, null, true)
            }

            override fun onThrowable(error: Throwable) =
                notify("Klonen fehlgeschlagen: ${error.message}", NotificationType.ERROR)
        }.queue()
    }

    fun newSandbox() {
        val base = project.basePath ?: return notify("Dieses Projekt hat keinen Ordner.", NotificationType.ERROR)
        val workspace = runCatching { Path.of(base).toRealPath().toString() }.getOrDefault(base)
        ApplicationManager.getApplication().executeOnPooledThread {
            val existing = runCatching { SbxCli.list() }
            ApplicationManager.getApplication().invokeLater {
                val rows = existing.getOrElse { return@invokeLater notify(it.message ?: "sbx nicht erreichbar", NotificationType.ERROR) }
                val taken = rows.map { it.name }.toSet()
                val mine = rows.filter { isThisProject(it) }
                if (mine.isNotEmpty()) {
                    val answer = Messages.showYesNoDialog(
                        project,
                        "Für dieses Projekt gibt es schon: ${mine.joinToString { it.name }}. Trotzdem eine weitere anlegen?",
                        "Agent Sandbox", "Weitere anlegen", "Abbrechen", null,
                    )
                    if (answer != Messages.YES) return@invokeLater
                }
                val spec = NewSandboxSpec(NewSandboxDialog.suggestName(Path.of(workspace).fileName.toString(), taken), Agent.CLAUDE, workspace, true)
                if (!NewSandboxDialog(project, spec, taken).showAndGet()) return@invokeLater
                Ui.background(project, { AgentAccess.warning(spec.agent, SbxPolicy.listSecrets()) }) { warning ->
                    if (warning == null || confirmWithoutSecret(spec.agent, warning)) create(spec, workspace)
                }
            }
        }
    }

    /** Returns true to create anyway; otherwise offers a login or the secrets tab. */
    private fun confirmWithoutSecret(agent: Agent, warning: String): Boolean {
        val buttons = buildList {
            if (agent != Agent.CLAUDE) add("ChatGPT-Login")
            add("Secret anlegen")
            add("Trotzdem anlegen")
            add("Abbrechen")
        }
        val choice = Messages.showDialog(project, warning, "Zugang für ${agent.label} fehlt", buttons.toTypedArray(), buttons.size - 1, Messages.getWarningIcon())
        when (buttons.getOrNull(choice)) {
            "ChatGPT-Login" -> terminal("Login: OpenAI", "${shellQuote(SbxCli.executable())} secret set openai --oauth")
            "Secret anlegen" -> openSecrets(if (agent == Agent.CODEX) "openai" else "")
            "Trotzdem anlegen" -> return true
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
        run {
            run {
                background("Bereite ${spec.name} vor …") {
                    val mcp = if (spec.ideAccess) ensureIdeAccessRegistered() else "none"
                    val sbx = SbxCli.executable()
                    // sbx run creates the sandbox and attaches to the agent, with visible progress.
                    val cmd = listOf(sbx, "run", "--name", spec.name, "--static-mcp", mcp, spec.agent.sbxName, workspace)
                        .joinToString(" ") { shellQuote(it) }
                    ApplicationManager.getApplication().invokeLater { terminal("Agent: ${spec.name}", cmd) }
                }
            }
        }
    }

    /** Registers idea-safe in sbx if needed; returns the MCP name to attach. */
    private fun ensureIdeAccessRegistered(): String {
        val s = SandboxSettings.get()
        val srv = SafeMcpServer.get()
        if (!srv.isRunning) srv.start()
        if (!srv.isRunning) throw IllegalStateException("IDE-Zugriff läuft nicht: ${srv.lastError ?: "in den Einstellungen ausgeschaltet"}")
        if (s.mcpName !in SbxCli.mcpNames()) SbxCli.registerMcp(s.mcpName, s.mcpUrl(), s.token())
        return s.mcpName
    }

    private fun remove(sb: SbxSandbox) {
        val answer = Messages.showYesNoDialog(
            project,
            "Sandbox '${sb.name}' löschen? Der Projektordner ${sb.workspace ?: ""} bleibt erhalten, " +
                "aber alles, was nur in der Sandbox liegt (installierte Pakete, Agent-Verlauf), ist weg.",
            "Agent Sandbox", "Löschen", "Abbrechen", Messages.getWarningIcon(),
        )
        if (answer == Messages.YES) background("Lösche ${sb.name} …") { SbxCli.remove(sb.name) }
    }

    private fun start(sb: SbxSandbox) = background("Starte ${sb.name} …") { SbxCli.start(sb.name) }

    private fun stop(sb: SbxSandbox) = background("Stoppe ${sb.name} …") { SbxCli.stop(sb.name) }

    private fun registerMcp() {
        val s = SandboxSettings.get()
        val srv = SafeMcpServer.get()
        if (!srv.isRunning) srv.start()
        if (!srv.isRunning) {
            notify("Der MCP-Server des Plugins läuft nicht: ${srv.lastError ?: "in den Einstellungen ausgeschaltet"}", NotificationType.ERROR)
            return
        }
        background("Registriere ${s.mcpName} in sbx …") {
            SbxCli.registerMcp(s.mcpName, s.mcpUrl(), s.token())
            val legacy = SbxCli.mcpNames().contains("idea")
            ApplicationManager.getApplication().invokeLater {
                notify(
                    "IDE-Zugriff ist in sbx als '${s.mcpName}' registriert. Neue Sandboxen bekommen ihn mit " +
                        "--static-mcp ${s.mcpName}, laufende mit: sbx mcp load ${s.mcpName} <sandbox>.",
                    NotificationType.INFORMATION,
                )
                if (legacy) {
                    val answer = Messages.showYesNoDialog(
                        project,
                        "In sbx ist zusätzlich der ungefilterte IntelliJ-MCP 'idea' registriert. Er erlaubt Sandboxen u. a. " +
                            "Terminal-Befehle auf deinem Mac. Jetzt entfernen?",
                        "Agent Sandbox", "Entfernen", "Behalten", Messages.getWarningIcon(),
                    )
                    if (answer == Messages.YES) background("Entferne 'idea' …") { SbxCli.removeMcp("idea") }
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
                if (needsSelection) selected()?.let(run) else run(SbxSandbox("", "", "", null))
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
                    if (mine) append("  dieses Projekt", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                }
                1 -> {
                    icon = SandboxIcons.agent(sb.agent)
                    append(SandboxIcons.agentLabel(sb.agent), plain)
                }
                2 -> {
                    icon = SandboxIcons.statusDot(sb.status)
                    append(SandboxIcons.statusLabel(sb.status), SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, SandboxIcons.statusColor(sb.status)))
                }
                else -> append(sb.workspace?.let { Repos.display(Path.of(it)) } ?: "", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
        }
    }

    companion object {
        private fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

        private fun <T> col(name: String, get: (T) -> String) = object : ColumnInfo<T, String>(name) {
            override fun valueOf(item: T): String = get(item)
        }
    }
}
