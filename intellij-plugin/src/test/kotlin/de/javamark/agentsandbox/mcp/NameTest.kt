package de.javamark.agentsandbox.mcp

import de.javamark.agentsandbox.toolwindow.NewSandboxDialog
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NameTest {
    @Test
    fun `suggested names are valid and unused`() {
        assertEquals("agent-sandbox-test", NewSandboxDialog.suggestName("agent-sandbox-test", emptySet()))
        assertEquals("my-app-2", NewSandboxDialog.suggestName("My App", setOf("my-app")))
        assertEquals("sandbox", NewSandboxDialog.suggestName("_", emptySet()))
        val long = NewSandboxDialog.suggestName("x".repeat(100), emptySet())
        assertTrue(NewSandboxDialog.NAME.matches(long))
    }
}
