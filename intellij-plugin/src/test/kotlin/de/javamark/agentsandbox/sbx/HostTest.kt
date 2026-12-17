package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HostTest {
    @Test
    fun `valid hosts pass, names and urls do not`() {
        for (ok in listOf("api.example.com", "*.example.com", "**.firma.de", "nexus:8443", "localhost", "Api.Example.com", "registry.npmjs.org:443")) {
            assertNull(SbxPolicy.hostProblem(ok), ok)
        }
        for (bad in listOf("javamark-agent-sandbox", "", "*", "https://api.example.com", "example.com/path", "-bad.com", "a..b", "host:99999", "foo bar")) {
            assertNotNull(SbxPolicy.hostProblem(bad), bad)
        }
    }
}
