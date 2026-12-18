package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.Project
import de.javamark.agentsandbox.msg
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.util.ThrowableComputable
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.COLUMNS_MEDIUM
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.rows
import com.intellij.ui.dsl.builder.toNullableProperty
import de.javamark.agentsandbox.sbx.KitRef
import de.javamark.agentsandbox.sbx.SbxKits
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JTextArea
import javax.swing.JTextField

enum class Agent(val sbxName: String, val label: String) {
    CLAUDE("claude", "Claude Code"),
    CODEX("codex", "Codex"),
    OPENCODE("opencode", "OpenCode");

    override fun toString() = label
}

data class NewSandboxSpec(
    var name: String,
    var agent: Agent,
    val workspace: String,
    var ideAccess: Boolean,
    /** Add-on kits, one per line: source name=value … */
    var kits: String = "",
    /** Kit used instead of [agent], empty for the built-in one. */
    var agentKit: String = "",
    /** Write the choices to sbxenv.yaml and create the sandbox from it. */
    var saveFile: Boolean = false,
) {
    fun mixins(): List<KitRef> = SbxKits.parseLines(kits)
    fun agentKitRef(): KitRef? = agentKit.takeIf { it.isNotBlank() }?.let(SbxKits::parseLine)
}

/** Creates a sandbox for the open project; the workspace is fixed to its folder. */
class NewSandboxDialog(private val project: Project, private val spec: NewSandboxSpec, private val taken: Set<String>,
    /** Offer to save the choices; only while the project has no sbxenv.yaml. */
    private val canSave: Boolean) :
    DialogWrapper(project) {

    init {
        title = msg("new.title")
        setOKButtonText(msg("new.ok"))
        init()
    }

    override fun createCenterPanel(): JComponent = panel {
        row(msg("new.folder")) { label(spec.workspace).comment(msg("new.folder.comment")) }
        row(msg("new.name")) {
            textField().bindText(spec::name).columns(COLUMNS_MEDIUM).focused()
                .validationOnApply { validateName(it.text) }
                .comment(msg("new.name.comment"))
        }
        row(msg("new.agent")) { comboBox(Agent.entries).bindItem(spec::agent.toNullableProperty()) }
        row {
            checkBox(msg("new.ide")).bindSelected(spec::ideAccess)
                .comment(msg("new.ide.comment"))
        }
        collapsibleGroup(msg("new.kits")) {
            row(msg("new.kits.addons")) {
                textArea().bindText(spec::kits).rows(3).align(AlignX.FILL)
                    .applyToComponent { kitsArea = this }
                    .validationOnApply { area -> kitProblem { SbxKits.parseLines(area.text) }?.let { error(it) } }
                    .comment(msg("new.kits.addons.comment"))
            }
            row(msg("new.kits.agent")) {
                textField().bindText(spec::agentKit).align(AlignX.FILL)
                    .applyToComponent { agentKitField = this }
                    .validationOnApply { field ->
                        kitProblem {
                            val kit = if (field.text.isNotBlank()) SbxKits.parseLine(field.text) else null
                            require(kit == null || kit.args.isEmpty() || saveBox?.isSelected != true) { msg("new.save.agentArgs") }
                        }?.let { error(it) }
                    }
                    .comment(msg("new.kits.agent.comment"))
            }
            row { button(msg("new.kits.check")) { checkKits() } }
        }
        if (canSave) row {
            checkBox(msg("new.save")).bindSelected(spec::saveFile).applyToComponent { saveBox = this }
                .comment(msg("new.save.comment"))
        }
        row {
            comment(msg("new.note"))
        }
    }

    private lateinit var kitsArea: JTextArea
    private lateinit var agentKitField: JTextField
    private var saveBox: JCheckBox? = null

    private fun kitProblem(parse: () -> Unit): String? = runCatching(parse).exceptionOrNull()?.message

    /** Asks sbx about the entered kits: what they are, open and run, and whether the kit settings allow them. */
    private fun checkKits() {
        val (agentKit, mixins) = runCatching {
            agentKitField.text.takeIf { it.isNotBlank() }?.let(SbxKits::parseLine) to SbxKits.parseLines(kitsArea.text)
        }.getOrElse { return Messages.showErrorDialog(contentPane, it.message ?: "", msg("kits.check.title")) }
        if (agentKit == null && mixins.isEmpty()) return
        val text = ProgressManager.getInstance().runProcessWithProgressSynchronously(
            ThrowableComputable<String, RuntimeException> { KitsPanel.check(agentKit, mixins) },
            msg("kits.checking"), false, project,
        )
        Messages.showInfoMessage(contentPane, text, msg("kits.check.title"))
    }

    private fun com.intellij.ui.layout.ValidationInfoBuilder.validateName(name: String): ValidationInfo? = when {
        !NAME.matches(name) -> error(msg("new.name.invalid"))
        name == "default" -> error(msg("new.name.reserved"))
        name in taken -> error(msg("new.name.taken"))
        else -> null
    }

    companion object {
        val NAME = Regex("^[a-z0-9][a-z0-9-]{0,61}[a-z0-9]$")

        /** Project folder name turned into a valid, unused sandbox name. */
        fun suggestName(folder: String, taken: Set<String>): String {
            var base = folder.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(55)
            if (base.length < 2) base = "sandbox"
            if (base !in taken) return base
            return (2..99).map { "$base-$it" }.first { it !in taken }
        }
    }
}
