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
        Ui.col<AllowedDomain>("Freigegeben") { it.domain },
        Ui.col<AllowedDomain>("Herkunft") { if (it.builtin) it.note ?: "sbx-Standard" else "von dir" },
    )
    private val domainTable = JBTable(domains).apply { setSelectionMode(ListSelectionModel.SINGLE_SELECTION) }
    private val log = ListTableModel<NetworkEvent>(
        Ui.col<NetworkEvent>("Zuletzt") { it.time.replace('T', ' ').take(19) },
        Ui.col<NetworkEvent>("Sandbox") { it.sandbox },
        Ui.col<NetworkEvent>("Host") { it.host },
        Ui.col<NetworkEvent>("Ergebnis") { if (it.blocked) "blockiert" else "erlaubt" },
        Ui.col<NetworkEvent>("Anzahl") { it.count.toString() },
        Ui.col<NetworkEvent>("Grund") { it.reason ?: "" },
    )
    private val logTable = JBTable(log).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        emptyText.text = "Noch keine Zugriffe protokolliert"
    }
    private val onlyBlocked = JBCheckBox("nur blockierte", true).apply { addActionListener { refreshLog() } }
    private var allEvents: List<NetworkEvent> = emptyList()

    init {
        val group = DefaultActionGroup().apply {
            add(Ui.action("Domain freigeben", AllIcons.General.Add) { add() })
            add(Ui.action("Freigabe entfernen", AllIcons.General.Remove, { selectedDomain()?.builtin == false }) { remove() })
            add(Ui.action("Blockierten Host freigeben", AllIcons.Actions.Commit, { selectedEvent()?.blocked == true }) {
                selectedEvent()?.let { add(it.host.substringBefore(':')) }
            })
            add(Ui.action("Aktualisieren", AllIcons.Actions.Refresh) { refresh() })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("AgentSandboxNetwork", group, true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)

        val logPanel = JPanel(BorderLayout()).apply {
            add(JPanel(FlowLayout(FlowLayout.LEFT)).apply {
                add(JLabel("Zugriffe der Sandboxen"))
                add(onlyBlocked)
            }, BorderLayout.NORTH)
            add(ScrollPaneFactory.createScrollPane(logTable), BorderLayout.CENTER)
        }
        val domainPanel = JPanel(BorderLayout()).apply {
            add(ScrollPaneFactory.createScrollPane(domainTable), BorderLayout.CENTER)
            add(JLabel("<html>Freigaben gelten für alle Sandboxen. Alles andere blockiert der sbx-Proxy.</html>")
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
            "Domain, die alle Sandboxen erreichen dürfen (z. B. nexus.firma.de, *.firma.de, host:8443):",
            "Domain freigeben", null, preset,
            object : InputValidatorEx {
                override fun getErrorText(inputString: String) = SbxPolicy.hostProblem(inputString)
            },
        )?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        Ui.background(project, { SbxPolicy.addDomain(d) }) { refresh() }
    }

    private fun remove() {
        val d = selectedDomain() ?: return
        if (Messages.showYesNoDialog(project, "Freigabe für ${d.domain} entfernen?", "Agent Sandbox", null) != Messages.YES) return
        Ui.background(project, { SbxPolicy.removeDomain(d.domain) }) { refresh() }
    }
}
