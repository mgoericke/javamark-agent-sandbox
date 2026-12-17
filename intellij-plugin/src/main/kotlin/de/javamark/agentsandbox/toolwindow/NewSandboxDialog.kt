package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.project.Project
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
        title = "Neue Sandbox für dieses Projekt"
        setOKButtonText("Anlegen und Agent starten")
        init()
    }

    override fun createCenterPanel(): JComponent = panel {
        row("Projektordner:") { label(spec.workspace).comment("Nur diesen Ordner sieht der Agent, unter demselben Pfad wie auf deinem Mac.") }
        row("Name:") {
            textField().bindText(spec::name).columns(COLUMNS_MEDIUM).focused()
                .validationOnApply { validateName(it.text) }
                .comment("Damit sprichst du sie an: sbx run --name …")
        }
        row("Agent:") { comboBox(Agent.entries).bindItem(spec::agent.toNullableProperty()) }
        row {
            checkBox("IntelliJ-Zugriff für den Agent (gefiltert: Suche, Probleme, Refactorings)").bindSelected(spec::ideAccess)
                .comment("Terminal, Run-Konfigurationen, Debugger, Build und Datenbank bleiben gesperrt. Lässt sich später nicht mehr ändern.")
        }
        row {
            comment(
                "Der Agent startet gleich im IntelliJ-Terminal. Beim ersten Mal lädt sbx das Image, das kann ein paar Minuten dauern. " +
                    "Secrets wie API-Keys sieht der Agent nur als Platzhalter.",
            )
        }
    }

    private fun com.intellij.ui.layout.ValidationInfoBuilder.validateName(name: String): ValidationInfo? = when {
        !NAME.matches(name) -> error("2 bis 63 Zeichen: Kleinbuchstaben, Ziffern, Bindestriche")
        name == "default" -> error("'default' ist reserviert")
        name in taken -> error("Eine Sandbox mit diesem Namen gibt es schon")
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
