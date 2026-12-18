package de.javamark.agentsandbox.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.ListTableModel
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.sbx.KitInfo
import de.javamark.agentsandbox.sbx.KitRef
import de.javamark.agentsandbox.sbx.KitSetting
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.sbx.SbxKits
import java.awt.BorderLayout
import java.awt.event.MouseEvent
import java.nio.file.Path
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.ListSelectionModel

/** Which kits sbx accepts (global settings), and the project's sbxenv.yaml. */
class KitsPanel(private val project: Project) : SimpleToolWindowPanel(true, true) {

    private val model = ListTableModel<KitSetting>(
        Ui.col<KitSetting>(msg("kits.col.setting")) { label(it.key) },
        Ui.col<KitSetting>(msg("kits.col.value")) { display(it) },
        Ui.col<KitSetting>(msg("kits.col.source")) { if (it.source == "default") msg("kits.source.default") else it.source },
    )
    private val table = JBTable(model).apply { setSelectionMode(ListSelectionModel.SINGLE_SELECTION) }

    init {
        val group = DefaultActionGroup().apply {
            add(Ui.action(msg("kits.action.edit"), AllIcons.Actions.Edit, { selected() != null }) { edit() })
            add(Ui.action(msg("kits.action.reset"), AllIcons.Actions.Rollback, { selected().let { it != null && it.source != "default" } }) { reset() })
            add(Ui.action(msg("kits.action.check"), AllIcons.Actions.Find) { checkKit() })
            add(Ui.action(msg("action.refresh"), AllIcons.Actions.Refresh) { refresh() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandboxKits", group, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean { edit(); return true }
        }.installOn(table)

        val envPanel = panel {
            group(msg("env.title")) {
                row { text(msg("env.note")) }
                row {
                    cell(JButton(msg("env.open")).apply { addActionListener { openEnvFile() } })
                    cell(JButton(msg("env.plan")).apply { addActionListener { planEnvFile() } })
                    cell(JButton(msg("env.run")).apply { addActionListener { runEnvFile() } })
                }
            }
        }.apply { border = JBUI.Borders.empty(0, 8) }
        setContent(JPanel(BorderLayout()).apply {
            add(JLabel(msg("kits.note")).apply { border = JBUI.Borders.empty(6, 8) }, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER)
            add(envPanel, BorderLayout.SOUTH)
        })
        refresh()
    }

    fun refresh() = Ui.background(project, { SbxKits.settings() }) { model.items = it }

    private fun selected(): KitSetting? = table.selectedRow.takeIf { it >= 0 }?.let { model.getRowValue(table.convertRowIndexToModel(it)) }

    private fun edit() {
        val s = selected() ?: return
        val text = if (s.value.isJsonPrimitive && s.value.asJsonPrimitive.isBoolean) {
            val on = !s.value.asBoolean
            val question = msg(if (on) "kits.turnOn" else "kits.turnOff", label(s.key))
            if (Messages.showYesNoDialog(project, question, "Agent Sandbox", null) != Messages.YES) return
            on.toString()
        } else {
            val dlg = SettingDialog(project, s)
            if (!dlg.showAndGet()) return
            if (s.key == SbxKits.ALLOWED_SOURCES && dlg.text.lines().any { it.trim() == "*" } &&
                Messages.showYesNoDialog(project, msg("kits.allowAll"), "Agent Sandbox", Messages.getWarningIcon()) != Messages.YES
            ) return
            dlg.text
        }
        Ui.background(project, { SbxKits.set(s.key, text) }) { refresh() }
    }

    private fun reset() {
        val s = selected() ?: return
        if (Messages.showYesNoDialog(project, msg("kits.reset.confirm", label(s.key)), "Agent Sandbox", null) != Messages.YES) return
        Ui.background(project, { SbxKits.reset(s.key) }) { refresh() }
    }

    private fun checkKit() {
        val line = Messages.showInputDialog(project, msg("kits.check.prompt"), msg("kits.check.title"), null)?.takeIf { it.isNotBlank() } ?: return
        Ui.background(project, { SbxKits.inspect(SbxKits.parseLine(line)) }) {
            Messages.showInfoMessage(project, describe(it), msg("kits.check.title"))
        }
    }

    // ------------------------------------------------------- environment file

    private fun dir(): Path? = project.basePath?.let { Path.of(it) }.also {
        if (it == null) Ui.notify(project, msg("project.noFolder"), com.intellij.notification.NotificationType.ERROR)
    }

    private fun openEnvFile() {
        val dir = dir() ?: return
        Ui.background(project, {
            if (!SbxKits.envFileExists(dir)) {
                val taken = runCatching { SbxCli.list().map { it.name }.toSet() }.getOrDefault(emptySet())
                val name = NewSandboxDialog.suggestName(dir.fileName.toString(), taken)
                SbxKits.createEnvFile(dir, SbxKits.envTemplate(name, Agent.CLAUDE.sbxName, emptyList()))
            }
            LocalFileSystem.getInstance().refreshAndFindFileByNioFile(SbxKits.envFile(dir))
        }) { file -> file?.let { FileEditorManager.getInstance(project).openFile(it, true) } }
    }

    /** Saves open editors first, so that sbx sees what the user sees. */
    private fun withEnvFile(then: (Path) -> Unit) {
        val dir = dir() ?: return
        FileDocumentManager.getInstance().saveAllDocuments()
        Ui.background(project, { require(SbxKits.envFileExists(dir)) { msg("env.missing") } }) { then(dir) }
    }

    private fun planEnvFile() = withEnvFile { dir ->
        Ui.background(project, { SbxKits.plan(dir) }) { PlanDialog(project, it).show() }
    }

    /** In the terminal on purpose: sbx shows its plan there and asks before it applies it. */
    private fun runEnvFile() = withEnvFile {
        Ui.terminal(project, msg("env.terminal"), "${Ui.shellQuote(SbxCli.executable())} env run")
    }

    private class SettingDialog(project: Project, private val setting: KitSetting) : DialogWrapper(project) {
        private val area = JBTextArea(SbxKits.toText(setting), if (setting.key == SbxKits.REGISTRY_MIRROR) 1 else 8, 50)
        val text: String get() = area.text

        init {
            title = label(setting.key)
            init()
        }

        override fun createCenterPanel(): JComponent = panel {
            row { scrollCell(area).align(Align.FILL).comment(msg("kits.help.${setting.key}")) }.resizableRow()
        }

        override fun getPreferredFocusedComponent() = area

        override fun doValidate(): ValidationInfo? {
            if (setting.key == SbxKits.REGISTRY_MIRROR && area.text.isBlank()) return null
            return runCatching { SbxKits.encode(setting.key, area.text) }.exceptionOrNull()?.let { ValidationInfo(it.message ?: "", area) }
        }
    }

    private class PlanDialog(project: Project, private val plan: String) : DialogWrapper(project) {
        init {
            title = msg("env.plan.title")
            init()
        }

        override fun createCenterPanel(): JComponent = panel {
            row {
                scrollCell(JBTextArea(plan, 20, 80).apply { isEditable = false; font = JBUI.Fonts.create(java.awt.Font.MONOSPACED, 12) })
                    .align(Align.FILL).comment(msg("env.plan.comment"))
            }.resizableRow()
        }

        override fun createActions() = arrayOf(okAction)
    }

    companion object {
        fun label(key: String) = msg("kits.setting.$key")

        private fun display(s: KitSetting): String = when {
            s.value.isJsonPrimitive && s.value.asJsonPrimitive.isBoolean -> msg(if (s.value.asBoolean) "kits.yes" else "kits.no")
            s.value.isJsonArray -> if (s.key == SbxKits.ALLOWED_SOURCES) s.value.asJsonArray.joinToString { it.asString } else s.value.toString()
            else -> s.value.asString.ifEmpty { "–" }
        }

        /** Plain-text summary of a kit: what it is, opens and runs. */
        fun describe(kit: KitInfo): String = listOfNotNull(
            "${kit.name} (${msg(if (kit.isMixin) "kits.kind.mixin" else "kits.kind.agent")})",
            kit.description.ifEmpty { null },
            kit.domains.takeIf { it.isNotEmpty() }?.let { msg("kits.info.domains", it.joinToString()) },
            kit.installs.takeIf { it.isNotEmpty() }?.let { msg("kits.info.installs", it.joinToString("; ")) },
            kit.args.takeIf { it.isNotEmpty() }?.let { msg("kits.info.args", it.joinToString()) },
        ).joinToString("\n")

        /** Looks up kits and returns one summary each; a kit in the wrong field or refused by sbx says so. */
        fun check(agentKit: KitRef?, mixins: List<KitRef>): String {
            val all = listOfNotNull(agentKit).map { it to false } + mixins.map { it to true }
            return all.joinToString("\n\n") { (kit, mixin) ->
                runCatching { SbxKits.inspect(kit) }.fold(
                    { if (it.isMixin == mixin) describe(it) else msg(if (mixin) "kits.wrong.agent" else "kits.wrong.mixin", it.name) },
                    { "${kit.source}: ${it.message}" },
                )
            }
        }
    }
}
