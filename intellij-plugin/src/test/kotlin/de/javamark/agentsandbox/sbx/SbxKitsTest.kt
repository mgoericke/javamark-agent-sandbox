package de.javamark.agentsandbox.sbx

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

class SbxKitsTest {
    private val home = System.getProperty("user.home")

    @Test
    fun `a line is a source plus arguments`() {
        assertEquals(
            KitRef("docker.io/org/kit:1.0", mapOf("region" to "eu", "url" to "https://x/?a=b")),
            SbxKits.parseLine(" docker.io/org/kit:1.0 region=eu url=https://x/?a=b "),
        )
        val git = "git+https://github.com/org/repo.git#ref=v1.0&dir=mixins/foo"
        assertEquals(KitRef(git), SbxKits.parseLine(git))
        assertEquals(KitRef("$home/my kits/tool", mapOf("v" to "1")), SbxKits.parseLine("~/my kits/tool v=1"))
    }

    @Test
    fun `sources sbx would misread are refused`() {
        for (bad in listOf("", "--cloud", "a,b", "./kit", "../kit", "https://example.com/kit", "two words")) {
            assertThrows(IllegalArgumentException::class.java, { SbxKits.parseLine(bad) }, bad)
        }
    }

    @Test
    fun `arguments are bound to the name sbx reports`() {
        val flags = SbxKits.flags(listOf(KitRef("a"), KitRef("b", mapOf("v" to "1"))), KitRef("agent", mapOf("m" to "x"))) {
            KitInfo(it.source, "name-of-${it.source}", "mixin", "", emptyList(), emptyList(), emptyList())
        }
        assertEquals(listOf("--kit", "a", "--kit", "b", "--kit-arg", "name-of-agent.m=x", "--kit-arg", "name-of-b.v=1"), flags)
    }

    @Test
    fun `reads what a kit opens and runs`() {
        val json = """{"name":"tool","kind":"mixin","description":"d","args":{"v":{"default":"1"},"w":{"required":true}},
            "permissions":{"network":{"allow":["cdn.example.com"]}},"setup":{"install":[{"command":"x","description":"Install x"}]}}"""
        val kit = SbxKits.parseKit("src", JsonParser.parseString(json).asJsonObject)
        assertTrue(kit.isMixin)
        assertEquals(listOf("cdn.example.com"), kit.domains)
        assertEquals(listOf("Install x"), kit.installs)
        assertEquals(listOf("v=1", "w"), kit.args)
    }

    @Test
    fun `settings round trip through their text form`() {
        val json = """[{"key":"other","value":1},{"key":"kit.allowedSources","value":["docker.io/","ghcr.io/org/"],"source":"default"},
            {"key":"kit.trustedSigners","value":[{"key":"/a.pub"}],"source":"x"}]"""
        val settings = SbxKits.parseSettings(json)
        assertEquals(listOf(SbxKits.ALLOWED_SOURCES, SbxKits.TRUSTED_SIGNERS), settings.map { it.key })
        assertEquals("docker.io/\nghcr.io/org/", SbxKits.toText(settings[0]))
        for (s in settings) assertEquals(s.value, JsonParser.parseString(SbxKits.encode(s.key, SbxKits.toText(s))))
    }

    @Test
    fun `invalid setting values are refused`() {
        for ((key, bad) in listOf(
            SbxKits.ALLOWED_SOURCES to "https://ghcr.io/org/",
            SbxKits.REQUIRE_SIGNATURE to "yes",
            SbxKits.TRUSTED_SIGNERS to """[{"identity":"a@example.com"}]""",
            SbxKits.TRUSTED_SIGNERS to "not json",
            SbxKits.REGISTRY_MIRROR to "https://registry.example.com",
            SbxKits.REGISTRY_MIRROR to "--help",
        )) assertThrows(IllegalArgumentException::class.java, { SbxKits.encode(key, bad) }, "$key $bad")
        assertEquals("registry.example.com:5000/hub", SbxKits.encode(SbxKits.REGISTRY_MIRROR, "registry.example.com:5000/hub"))
    }

    @Test
    fun `the environment file is never overwritten and links are refused`(@TempDir dir: Path) {
        assertFalse(SbxKits.envFileExists(dir))
        val content = SbxKits.envTemplate("demo", "claude", listOf(KitRef("docker.io/org/kit:1", mapOf("v" to "a\"b"))))
        assertTrue(content.contains("  - source: \"docker.io/org/kit:1\"\n    args:\n      \"v\": \"a\\\"b\"\n"), content)
        val file = SbxKits.createEnvFile(dir, content)
        assertTrue(SbxKits.envFileExists(dir))
        assertThrows(FileAlreadyExistsException::class.java) { SbxKits.createEnvFile(dir, "x") }

        Files.delete(file)
        Files.createSymbolicLink(file, dir.resolve("missing"))
        assertThrows(IllegalArgumentException::class.java) { SbxKits.envFileExists(dir) }
        assertThrows(FileAlreadyExistsException::class.java) { SbxKits.createEnvFile(dir, "x") }
    }
}

/** Read-only checks against the real sbx: SBX_LIVE=1 */
@EnabledIfEnvironmentVariable(named = "SBX_LIVE", matches = "1")
class SbxKitsIT {
    @Test
    fun `reads settings and a kit, plans a generated environment file`(@TempDir dir: Path) {
        assertEquals(5, SbxKits.settings().size)
        val kit = KitRef("docker.io/sbx/claude:latest", mapOf("reasoningEffort" to "low"))
        assertEquals("claude", SbxKits.inspect(kit).name)
        SbxKits.createEnvFile(dir, SbxKits.envTemplate("kit-it", "claude", listOf(KitRef("docker.io/sbx/playwright:1.61.1"))))
        assertTrue(SbxKits.plan(dir).contains("playwright"))
        val start = EnvStarts.check(dir)
        assertEquals("kit-it" to listOf("docker.io/sbx/playwright:1.61.1"), start.name to start.kits)
    }
}
