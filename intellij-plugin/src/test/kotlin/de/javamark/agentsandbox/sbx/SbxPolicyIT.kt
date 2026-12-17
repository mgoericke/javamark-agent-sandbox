package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/** Read-only checks against the real sbx: SBX_LIVE=1 ./gradlew test --tests '*SbxPolicyIT*' */
@EnabledIfEnvironmentVariable(named = "SBX_LIVE", matches = "1")
class SbxPolicyIT {
    @Test
    fun `reads secrets, domains and log from sbx`() {
        val secrets = SbxPolicy.listSecrets()
        assertTrue(secrets.none { it.name.startsWith("mcp:") })
        val domains = SbxPolicy.listDomains()
        assertTrue(domains.isNotEmpty(), "balanced policy has default domains")
        val log = SbxPolicy.networkLog(50)
        println("secrets=${secrets.size} (${secrets.map { it.scope + ":" + it.builtinService }}) domains=${domains.size} own=${domains.count { !it.builtin }} log=${log.size} blocked=${log.count { it.blocked }}")
    }
}

/** Adds and removes a dummy domain and secret: SBX_LIVE_WRITE=1 */
@EnabledIfEnvironmentVariable(named = "SBX_LIVE_WRITE", matches = "1")
class SbxPolicyWriteIT {
    @Test
    fun `domain and custom secret round trip`() {
        SbxPolicy.addDomain("plugin-check.example.org")
        assertTrue(SbxPolicy.listDomains().any { it.domain == "plugin-check.example.org" && !it.builtin })
        SbxPolicy.removeDomain("plugin-check.example.org")
        assertTrue(SbxPolicy.listDomains().none { it.domain == "plugin-check.example.org" })

        SbxPolicy.setSecret("PLUGIN_CHECK_TOKEN", "dummy-value-123".toCharArray(), listOf("plugin-check.example.org"), "global")
        val s = SbxPolicy.listSecrets().single { it.name == "PLUGIN_CHECK_TOKEN" }
        assertTrue(s.hosts == listOf("plugin-check.example.org"), s.toString())
        SbxPolicy.removeSecret(s)
        assertTrue(SbxPolicy.listSecrets().none { it.name == "PLUGIN_CHECK_TOKEN" })
    }
}
