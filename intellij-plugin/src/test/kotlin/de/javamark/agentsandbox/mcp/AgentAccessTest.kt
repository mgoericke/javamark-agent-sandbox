package de.javamark.agentsandbox.mcp

import de.javamark.agentsandbox.sbx.SecretInfo
import de.javamark.agentsandbox.toolwindow.Agent
import de.javamark.agentsandbox.toolwindow.AgentAccess
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentAccessTest {
    private fun svc(name: String, hint: String = "sk-…1234", scope: String = "global") = SecretInfo(name, scope, hint, emptyList(), true)

    @Test
    fun `codex needs openai, opencode needs a real key`() {
        assertNull(AgentAccess.warning(Agent.CLAUDE, emptyList()))
        assertNotNull(AgentAccess.warning(Agent.CODEX, listOf(svc("anthropic"))))
        assertNull(AgentAccess.warning(Agent.CODEX, listOf(svc("openai"))))
        assertTrue(AgentAccess.warning(Agent.OPENCODE, listOf(svc("anthropic", "(oauth configured)")))!!.contains("Claude subscription"))
        assertNull(AgentAccess.warning(Agent.OPENCODE, listOf(svc("anthropic"))))
        assertNotNull(AgentAccess.warning(Agent.CODEX, listOf(svc("openai", scope = "other-sandbox"))))
    }
}
