package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.nio.file.Path

/** Paths are Unix-style here so the test runs anywhere; the Windows logic is what is checked. */
class SbxLocatorTest {

    private fun locator(windows: Boolean, env: Map<String, String>, existing: Set<String>) =
        SbxLocator(windows = windows, env = { env[it] }, home = "/home/me", isExecutable = { it.toString() in existing })

    @Test
    fun `windows finds the winget install even when PATH is stale`() {
        val l = locator(true, mapOf("LOCALAPPDATA" to "/w/Local", "PATH" to "/w/Windows"), setOf("/w/Local/DockerSandboxes/bin/sbx.exe"))
        assertEquals(Path.of("/w/Local/DockerSandboxes/bin/sbx.exe"), l.find())
    }

    @Test
    fun `windows finds the machine wide install`() {
        val l = locator(true, mapOf("ProgramFiles" to "/w/Program Files"), setOf("/w/Program Files/DockerSandboxes/bin/sbx.exe"))
        assertEquals(Path.of("/w/Program Files/DockerSandboxes/bin/sbx.exe"), l.find())
    }

    @Test
    fun `windows looks for sbx exe on PATH, not sbx`() {
        val l = locator(true, mapOf("Path" to "/w/a;\"/w/tools\";", "PATHEXT" to ".COM;.EXE;.BAT"), setOf("/w/tools/sbx", "/w/tools/sbx.exe"))
        assertEquals(Path.of("/w/tools/sbx.exe"), l.find())
        assertEquals(listOf("sbx.exe", "sbx.com", "sbx.bat"), l.names())
    }

    @Test
    fun `macOS keeps Homebrew first, then PATH`() {
        assertEquals(Path.of("/opt/homebrew/bin/sbx"), locator(false, mapOf("PATH" to "/x"), setOf("/opt/homebrew/bin/sbx", "/x/sbx")).find())
        assertEquals(Path.of("/x/sbx"), locator(false, mapOf("PATH" to "/y:/x"), setOf("/x/sbx", "/x/sbx.exe")).find())
        assertNull(locator(false, mapOf("PATH" to "/x"), setOf("/x/sbx.exe")).find())
    }

    @Test
    fun `configured path may be the file, its folder or the name without exe`() {
        val l = locator(true, emptyMap(), setOf("/w/bin/sbx.exe"))
        assertEquals(Path.of("/w/bin/sbx.exe"), l.resolveConfigured("/w/bin/sbx.exe"))
        assertEquals(Path.of("/w/bin/sbx.exe"), l.resolveConfigured(" \"/w/bin\" "))
        assertEquals(Path.of("/w/bin/sbx.exe"), l.resolveConfigured("/w/bin/sbx"))
        assertNull(l.resolveConfigured("/w/other/sbx.exe"))
        assertNull(l.resolveConfigured(""))
        assertEquals(Path.of("/home/me/.local/bin/sbx"), locator(false, emptyMap(), setOf("/home/me/.local/bin/sbx")).resolveConfigured("~/.local/bin"))
    }
}
