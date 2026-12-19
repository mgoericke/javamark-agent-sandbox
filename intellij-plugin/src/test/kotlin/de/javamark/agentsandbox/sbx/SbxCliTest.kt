package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SbxCliTest {
    @Test
    fun `registering again overwrites the token without a prompt`() {
        assertEquals(listOf("secret", "set", "mcp:idea-safe:token", "--force"), SbxCli.mcpSecretArgs("idea-safe"))
    }
}
