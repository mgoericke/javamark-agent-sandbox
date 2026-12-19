package de.javamark.agentsandbox.sbx

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** Same plan texts and expectations as the Web-UI's envstart.test.ts. */
class EnvStartTest {
    private fun fixture(name: String) = Files.readString(Path.of("../web-ui/test/env-plan/$name"))
    private fun inspect(): JsonObject = JsonParser.parseString(fixture("inspect.json")).asJsonObject
    private val declared = fixture("declared.txt")

    @Test
    fun `a new sandbox - everything the file sets up`() {
        val s = EnvStarts.read(declared, declared, null)
        assertEquals("claude", s.agent)
        assertEquals(listOf("docker.io/sbx/claude-sessions:latest", "/w/kits/java"), s.kits)
        assertEquals(listOf("/w/app", "/w/extra at /workspace/x (read-only)"), s.folders)
        assertEquals(listOf("8080", "8081 (on your Mac: 18099)"), s.ports)
        assertEquals(listOf("memory: 4g"), s.options)
        // The command's own dash must survive, it is not a note from sbx.
        assertEquals(listOf("initialize: echo a — b", "postCreate: echo post", "preRemove: echo pre", "github: echo dummy"), s.hostCommands)
        assertNull(s.sandbox)
    }

    @Test
    fun `an existing sandbox - what is not active yet`() {
        val s = EnvStarts.read(declared, fixture("changed.txt"), inspect())
        assertEquals("web-app", s.name)
        assertEquals(
            listOf(
                "Kit /w/kits/java", "Without kit docker.io/sbx/playwright:latest", "Folder /w/extra at /workspace/x (read-only)",
                "memory: 4g", "Secret github", "Port 8080", "Port 8081 (on your Mac: 18099)", "postCreate: echo post",
            ),
            s.sandbox?.differences,
        )
    }

    @Test
    fun `differences stay visible when sbx no longer reports them`() {
        val quiet = "ENVIRONMENT\n  Name:  web-app\n\n  0 to add · 0 to change · 0 to destroy\n"
        assertEquals(
            listOf("Kit /w/kits/java", "Without kit docker.io/sbx/playwright:latest", "Folder /w/extra at /workspace/x (read-only)"),
            EnvStarts.read(declared, quiet, inspect()).sandbox?.differences,
        )
    }

    @Test
    fun `a changed agent is shown, the same agent as a kit is not`() {
        fun diff(agent: String) = EnvStarts.read(
            "SANDBOX\n  + x\n      agent: $agent\n\nWORKSPACES\n  ! /w/app — present, not recorded as applied, needs your approval\n", "",
            JsonParser.parseString(
                """{"agent":"claude","kits":["docker.io/sbx/claude@sha256:ab"],"workspace":"/w/app","additional_workspaces":null,
                "host_mounts":[{"container_target":"/w/app","host_path":"/w/app"}]}""",
            ).asJsonObject,
        ).sandbox?.differences
        assertEquals(listOf("Agent opencode (the sandbox has claude)"), diff("opencode"))
        assertEquals(emptyList<String>(), diff("docker.io/sbx/claude:latest"))
    }

    @Test
    fun `a sandbox of another folder is a conflict, never a match`() {
        val s = EnvStarts.read(declared, fixture("changed.txt"), inspect().apply { addProperty("workspace", "/w/other") })
        assertEquals("/w/other", s.conflict)
        assertNull(s.sandbox)
    }
}
