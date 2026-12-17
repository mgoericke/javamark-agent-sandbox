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
        Ui.col<SecretInfo>("Name") { it.name },
        Ui.col<SecretInfo>("Gilt für") { if (it.scope == "global") "alle Sandboxen" else "nur ${it.scope}" },
        Ui.col<SecretInfo>("Geht nur an") { it.hosts.joinToString() },
        Ui.col<SecretInfo>("Wert") { it.hint },
    )
    private val table = JBTable(model).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.text = "Noch keine Secrets"
    }

    init {
        val group = DefaultActionGroup().apply {
            add(Ui.action("Secret hinzufügen oder ersetzen", AllIcons.General.Add) { edit() })
            add(Ui.action("Secret entfernen", AllIcons.General.Remove, { table.selectedRow >= 0 }) { remove() })
            add(Ui.action("Aktualisieren", AllIcons.Actions.Refresh) { refresh() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandboxSecrets", group, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
        setContent(JPanel(BorderLayout()).apply {
            add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER)
            add(JLabel(
                "<html>Secrets bleiben auf deinem Mac. Der sbx-Proxy setzt sie nur bei Anfragen an die genannten Hosts ein; " +
                    "in der Sandbox steht nur ein Platzhalter. Neue Secrets gelten sofort auch für laufende Sandboxen.</html>",
            ).apply { border = JBUI.Borders.empty(6, 8) }, BorderLayout.SOUTH)
        })
        refresh()
    }

    fun refresh() = Ui.background(project, { SbxPolicy.listSecrets() }) { model.items = it }

    private fun selected(): SecretInfo? = table.selectedRow.takeIf { it >= 0 }?.let { model.getRowValue(table.convertRowIndexToModel(it)) }

    private fun remove() {
        val s = selected() ?: return
        val where = if (s.scope == "global") "für alle Sandboxen" else "für ${s.scope}"
        if (Messages.showYesNoDialog(project, "Secret ${s.name} ($where) entfernen?", "Agent Sandbox", "Entfernen", "Abbrechen", null) != Messages.YES) return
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
            title = "Secret hinzufügen"
            init()
        }

        override fun createCenterPanel(): JComponent = panel {
            row("Name:") {
                textField().bindText(::name).columns(COLUMNS_LARGE).focused()
                    .comment("Ein sbx-Dienst (${SbxPolicy.BUILTIN_SERVICES.keys.joinToString()}) oder eine Umgebungsvariable wie NEXUS_TOKEN")
            }
            row("Wert:") { cell(valueField).columns(COLUMNS_LARGE) }
            row("Hosts:") {
                textField().bindText(::hosts).columns(COLUMNS_LARGE)
                    .comment("Nur für eigene Secrets: wohin der Wert gesendet werden darf, z. B. nexus.firma.de, *.firma.de")
            }
            row("Gilt für:") { comboBox(scopeList).bindItem(::scope.toNullableProperty()) }
        }

        override fun doValidate() = when {
            valueField.password.size < 8 -> com.intellij.openapi.ui.ValidationInfo("Mindestens 8 Zeichen", valueField)
            else -> null
        }
    }

    companion object {
        private const val GLOBAL = "alle Sandboxen"
    }
}
