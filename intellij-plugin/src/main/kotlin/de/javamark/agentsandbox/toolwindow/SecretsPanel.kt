package de.javamark.agentsandbox.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.toNullableProperty
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.ListTableModel
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.sbx.SbxPolicy
import de.javamark.agentsandbox.sbx.SecretInfo
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.ListSelectionModel

/** Secrets stay on the Mac; the sbx proxy inserts them, the sandbox only sees a placeholder. */
class SecretsPanel(private val project: Project) : SimpleToolWindowPanel(true, true) {

    private val model = ListTableModel<SecretInfo>(
        Ui.col<SecretInfo>(msg("secrets.col.name")) { it.name },
        Ui.col<SecretInfo>(msg("secrets.col.scope")) { if (it.scope == "global") msg("secrets.scope.all") else msg("secrets.scope.only", it.scope) },
        Ui.col<SecretInfo>(msg("secrets.col.hosts")) { it.hosts.joinToString() },
        Ui.col<SecretInfo>(msg("secrets.col.value")) { it.hint },
    )
    private val table = JBTable(model).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.text = msg("secrets.empty")
    }

    init {
        val group = DefaultActionGroup().apply {
            add(Ui.action(msg("secrets.action.add"), AllIcons.General.Add) { edit() })
            add(Ui.action(msg("secrets.action.remove"), AllIcons.General.Remove, { table.selectedRow >= 0 }) { remove() })
            add(Ui.action(msg("action.refresh"), AllIcons.Actions.Refresh) { refresh() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandboxSecrets", group, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
        setContent(JPanel(BorderLayout()).apply {
            add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER)
            add(JLabel(msg("secrets.note")).apply { border = JBUI.Borders.empty(6, 8) }, BorderLayout.SOUTH)
        })
        refresh()
    }

    fun refresh() = Ui.background(project, { SbxPolicy.listSecrets() }) { model.items = it }

    private fun selected(): SecretInfo? = table.selectedRow.takeIf { it >= 0 }?.let { model.getRowValue(table.convertRowIndexToModel(it)) }

    private fun remove() {
        val s = selected() ?: return
        val where = if (s.scope == "global") msg("secrets.where.all") else msg("secrets.where.one", s.scope)
        if (Messages.showYesNoDialog(project, msg("secrets.remove.confirm", s.name, where), "Agent Sandbox", msg("button.remove"), msg("button.cancel"), null) != Messages.YES) return
        Ui.background(project, { SbxPolicy.removeSecret(s) }) { refresh() }
    }

    fun edit(presetName: String = "") {
        Ui.background(project, { SbxCli.list().map { it.name } }) { sandboxes ->
            val dlg = SecretDialog(project, listOf(GLOBAL) + sandboxes).apply { name = presetName }
            if (!dlg.showAndGet()) return@background
            val scope = dlg.scope.takeUnless { it == GLOBAL } ?: "global"
            val hosts = dlg.hosts.split(',', ' ', '\n').filter { it.isNotBlank() }
            Ui.background(project, { SbxPolicy.setSecret(dlg.name, dlg.value(), hosts, scope) }) { refresh() }
        }
    }

    private class SecretDialog(project: Project, scopes: List<String>) : DialogWrapper(project) {
        var name = ""
        var hosts = ""
        var scope = scopes.first()
        private val scopeList = scopes
        private val valueField = JBPasswordField()

        fun value(): CharArray = valueField.password

        init {
            title = msg("secrets.dialog.title")
            init()
        }

        override fun createCenterPanel(): JComponent = panel {
            row(msg("secrets.dialog.name")) {
                textField().bindText(::name).columns(COLUMNS_LARGE).focused()
                    .comment(msg("secrets.dialog.name.comment", SbxPolicy.BUILTIN_SERVICES.keys.joinToString()))
            }
            row(msg("secrets.dialog.value")) { cell(valueField).columns(COLUMNS_LARGE) }
            row(msg("secrets.dialog.hosts")) {
                textField().bindText(::hosts).columns(COLUMNS_LARGE)
                    .comment(msg("secrets.dialog.hosts.comment"))
            }
            row(msg("secrets.dialog.scope")) { comboBox(scopeList).bindItem(::scope.toNullableProperty()) }
        }

        override fun doValidate() = when {
            valueField.password.size < 8 -> com.intellij.openapi.ui.ValidationInfo(msg("secrets.dialog.tooShort"), valueField)
            else -> null
        }
    }

    companion object {
        private val GLOBAL get() = msg("secrets.scope.all")
    }
}
