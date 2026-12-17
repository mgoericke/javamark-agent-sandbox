package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.Project
import de.javamark.agentsandbox.msg
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.dsl.builder.COLUMNS_MEDIUM
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.toNullableProperty
import javax.swing.JComponent

enum class Agent(val sbxName: String, val label: String) {
    CLAUDE("claude", "Claude Code"),
    CODEX("codex", "Codex"),
    OPENCODE("opencode", "OpenCode");

    override fun toString() = label
}

data class NewSandboxSpec(var name: String, var agent: Agent, val workspace: String, var ideAccess: Boolean)

/** Creates a sandbox for the open project; the workspace is fixed to its folder. */
class NewSandboxDialog(project: Project, private val spec: NewSandboxSpec, private val taken: Set<String>) :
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
        row {
            comment(msg("new.note"))
        }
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
