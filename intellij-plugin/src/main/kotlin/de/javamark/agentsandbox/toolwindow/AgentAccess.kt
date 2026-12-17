package de.javamark.agentsandbox.toolwindow

import de.javamark.agentsandbox.sbx.SecretInfo

/** Which agent needs which secret; based on the Codex/OpenCode test in sbx (docs/codex-opencode-in-sbx.md). */
object AgentAccess {
    /** A warning for a new sandbox, or null if the agent has what it needs. Only global secrets count. */
    fun warning(agent: Agent, secrets: List<SecretInfo>): String? {
        val global = secrets.filter { it.scope == "global" && it.builtinService }
        val openai = global.any { it.name == "openai" }
        val anthropic = global.firstOrNull { it.name == "anthropic" }
        return when (agent) {
            Agent.CLAUDE -> null
            Agent.CODEX -> if (openai) null else
                "Codex braucht einen OpenAI-Zugang: einen API-Key oder deinen ChatGPT-Login. " +
                    "Ohne ihn startet die Sandbox, der Agent kann aber nicht arbeiten."
            Agent.OPENCODE -> when {
                openai || (anthropic != null && !anthropic.isOAuth) -> null
                anthropic != null -> "Dein Claude-Abo gilt in sbx nur für Claude Code. OpenCode braucht einen API-Key " +
                    "(Anthropic-Console oder OpenAI) oder deinen ChatGPT-Login."
                else -> "OpenCode braucht einen Anbieter-Zugang: einen API-Key von Anthropic oder OpenAI oder deinen ChatGPT-Login."
            }
        }
    }
}
