package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.Panel
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import de.javamark.agentsandbox.msg
import de.javamark.agentsandbox.sbx.EnvStart
import java.awt.Font
import java.awt.event.ActionEvent
import javax.swing.Action
import javax.swing.JComponent

/**
 * Starting the open project when it has a sbxenv.yaml: shows what the file sets up
 * and how an existing sandbox differs. [check] fails if sbx refuses the file.
 */
class EnvStartDialog(private val project: Project, private val check: Result<EnvStart>) : DialogWrapper(project) {

    enum class Choice { RUN, RECREATE, WITHOUT_FILE, EDIT }

    var choice: Choice = Choice.RUN
        private set
    var ideAccess = true
        private set

    private val env = check.getOrNull()
    private val existing = env?.sandbox
    private val canRun = env != null && env.conflict == null
    private val canRecreate = canRun && existing != null && (existing.differences.isNotEmpty() || existing.fileWritable)

    init {
        title = msg(if (existing == null) "new.title" else "envStart.title.exists")
        setOKButtonText(
            msg(
                when {
                    existing == null -> "envStart.create"
                    existing.differences.isEmpty() -> "envStart.connect"
                    else -> "envStart.connect.anyway"
                },
            ),
        )
        init()
    }

    override fun createCenterPanel(): JComponent = panel {
        if (env == null) {
            row { text(msg("envStart.invalid")) }
            row { text(html(check.exceptionOrNull()?.message ?: "")) }
            return@panel
        }
        row { text(msg("envStart.intro")) }
        facts(msg("new.name"), listOf(env.name))
        facts(msg("new.agent"), listOf(env.agent))
        facts(msg("envStart.kits"), env.kits)
        facts(msg("envStart.folders"), env.folders)
        facts(msg("envStart.ports"), env.ports)
        facts(msg("envStart.options"), env.options)
        if (env.hostCommands.isNotEmpty()) group(msg("envStart.host")) {
            row { text(lines(env.hostCommands)) }
            row { comment(msg("envStart.host.comment")) }
        }
        env.conflict?.let { row { text(msg("envStart.conflict", html(env.name), html(it))) } }
        existing?.let { sandbox ->
            group(msg("envStart.exists")) {
                if (sandbox.differences.isEmpty()) {
                    row { text(msg("envStart.same")) }
                } else {
                    row { text(msg("envStart.differs")) }
                    row { text(lines(sandbox.differences)) }
                    row { comment(msg("envStart.differs.comment")) }
                }
                if (sandbox.fileWritable) row { text(msg("envStart.writable")) }
            }
        }
        if (canRun) row {
            checkBox(msg("new.ide")).applyToComponent {
                isSelected = ideAccess
                addActionListener { ideAccess = isSelected }
            }.comment(msg("envStart.ide.comment"))
        }
        collapsibleGroup(msg("envStart.plan")) {
            row {
                scrollCell(JBTextArea(env.plan, 14, 80).apply { isEditable = false; font = JBUI.Fonts.create(Font.MONOSPACED, 12) }).align(Align.FILL)
            }
        }
    }

    private fun Panel.facts(label: String, values: List<String>) {
        if (values.isNotEmpty()) row(label) { text(lines(values)) }
    }

    /** The values come from a file that agents may have written, so they must not be read as HTML. */
    private fun html(s: String) = StringUtil.escapeXmlEntities(s)
    private fun lines(values: List<String>) = values.joinToString("<br>") { html(it) }

    override fun createActions(): Array<Action> = buildList {
        if (canRun) add(okAction)
        if (canRecreate) add(button("envStart.recreate", Choice.RECREATE) { confirmRecreate() })
        if (existing == null) add(button("envStart.without", Choice.WITHOUT_FILE))
        add(button("envStart.edit", Choice.EDIT))
        add(cancelAction)
    }.toTypedArray()

    private fun button(key: String, result: Choice, confirm: () -> Boolean = { true }): Action = object : DialogWrapperAction(msg(key)) {
        override fun doAction(e: ActionEvent) {
            if (!confirm()) return
            choice = result
            close(OK_EXIT_CODE)
        }
    }

    private fun confirmRecreate() = Messages.showYesNoDialog(
        project, msg("envStart.recreate.confirm", env?.name ?: ""), msg("envStart.recreate.title"),
        msg("envStart.recreate.yes"), msg("button.cancel"), Messages.getWarningIcon(),
    ) == Messages.YES
}
