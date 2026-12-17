package de.javamark.agentsandbox.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.InputValidatorEx
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.ui.JBSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.ListTableModel
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.sbx.AllowedDomain
import de.javamark.agentsandbox.sbx.NetworkEvent
import de.javamark.agentsandbox.sbx.SbxPolicy
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.ListSelectionModel

/** Allowed domains (global sbx policy) and what sandboxes tried to reach. */
class NetworkPanel(private val project: Project) : SimpleToolWindowPanel(true, true) {

    private val domains = ListTableModel<AllowedDomain>(
        Ui.col<AllowedDomain>(msg("network.col.allowed")) { it.domain },
        Ui.col<AllowedDomain>(msg("network.col.origin")) { if (it.builtin) it.note ?: msg("network.origin.default") else msg("network.origin.you") },
    )
    private val domainTable = JBTable(domains).apply { setSelectionMode(ListSelectionModel.SINGLE_SELECTION) }
    private val log = ListTableModel<NetworkEvent>(
        Ui.col<NetworkEvent>(msg("network.col.last")) { it.time.replace('T', ' ').take(19) },
        Ui.col<NetworkEvent>(msg("col.sandbox")) { it.sandbox },
        Ui.col<NetworkEvent>(msg("network.col.host")) { it.host },
        Ui.col<NetworkEvent>(msg("network.col.result")) { if (it.blocked) msg("result.blocked") else msg("result.allowed") },
        Ui.col<NetworkEvent>(msg("network.col.count")) { it.count.toString() },
        Ui.col<NetworkEvent>(msg("network.col.reason")) { it.reason ?: "" },
    )
    private val logTable = JBTable(log).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.text = msg("network.empty")
    }
    private val onlyBlocked = JBCheckBox(msg("network.onlyBlocked"), true).apply { addActionListener { refreshLog() } }
    private var allEvents: List<NetworkEvent> = emptyList()

    init {
        val group = DefaultActionGroup().apply {
            add(Ui.action(msg("network.action.allow"), AllIcons.General.Add) { add() })
            add(Ui.action(msg("network.action.remove"), AllIcons.General.Remove, { selectedDomain()?.builtin == false }) { remove() })
            add(Ui.action(msg("network.action.allowBlocked"), AllIcons.Actions.Commit, { selectedEvent()?.blocked == true }) {
                selectedEvent()?.let { add(it.host.substringBefore(':')) }
            })
            add(Ui.action(msg("action.refresh"), AllIcons.Actions.Refresh) { refresh() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandboxNetwork", group, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)

        val logPanel = JPanel(BorderLayout()).apply {
            add(JPanel(FlowLayout(FlowLayout.LEFT)).apply {
                add(JLabel(msg("network.log.title")))
                add(onlyBlocked)
            }, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(logTable), BorderLayout.CENTER)
        }
        val domainPanel = JPanel(BorderLayout()).apply {
            add(ScrollPaneFactory.createScrollPane(domainTable), BorderLayout.CENTER)
            add(JLabel(msg("network.note"))
                .apply { border = JBUI.Borders.empty(4, 8) }, BorderLayout.SOUTH)
        }
        setContent(JBSplitter(true, 0.45f).apply {
            firstComponent = domainPanel
            secondComponent = logPanel
        })
        refresh()
    }

    fun refresh() {
        Ui.background(project, { SbxPolicy.listDomains() }) { domains.items = it }
        Ui.background(project, { SbxPolicy.networkLog() }) {
            allEvents = it
            refreshLog()
        }
    }

    private fun refreshLog() { log.items = if (onlyBlocked.isSelected) allEvents.filter { it.blocked } else allEvents }

    private fun selectedDomain() = domainTable.selectedRow.takeIf { it >= 0 }?.let { domains.getRowValue(domainTable.convertRowIndexToModel(it)) }
    private fun selectedEvent() = logTable.selectedRow.takeIf { it >= 0 }?.let { log.getRowValue(logTable.convertRowIndexToModel(it)) }

    private fun add(preset: String = "") {
        val d = Messages.showInputDialog(
            project,
            msg("network.allow.prompt"),
            msg("network.allow.title"), null, preset,
            object : InputValidatorEx {
                override fun getErrorText(inputString: String) = SbxPolicy.hostProblem(inputString)
            },
        )?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        Ui.background(project, { SbxPolicy.addDomain(d) }) { refresh() }
    }

    private fun remove() {
        val d = selectedDomain() ?: return
        if (Messages.showYesNoDialog(project, msg("network.remove.confirm", d.domain), "Agent Sandbox", null) != Messages.YES) return
        Ui.background(project, { SbxPolicy.removeDomain(d.domain) }) { refresh() }
    }
}
