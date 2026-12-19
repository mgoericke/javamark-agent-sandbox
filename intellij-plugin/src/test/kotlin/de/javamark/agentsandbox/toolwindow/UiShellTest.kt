package de.javamark.agentsandbox.toolwindow

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UiShellTest {
    private val exe = """C:\Users\Mark G\AppData\Local\DockerSandboxes\bin\sbx.exe"""

    @Test
    fun `quoting follows the shell`() {
        assertEquals("'it'\\''s'", Ui.shellQuote("it's", false))
        assertEquals("'it''s'", Ui.shellQuote("it's", true))
    }

    @Test
    fun `powershell gets the call operator`() {
        assertEquals("& '$exe' run --name 'demo'", Ui.forShell("'$exe' run --name 'demo'", true, exe))
        assertEquals("& '$exe' exec -it 'demo' bash", Ui.forShell("$exe exec -it 'demo' bash", true, exe))
        assertEquals("& '$exe' env run", Ui.forShell("& '$exe' env run", true, exe))
        assertEquals("git status", Ui.forShell("git status", true, exe))
    }

    @Test
    fun `macOS commands stay as they are`() {
        assertEquals("/opt/homebrew/bin/sbx run --name 'demo'", Ui.forShell("/opt/homebrew/bin/sbx run --name 'demo'", false, "/opt/homebrew/bin/sbx"))
    }
}
