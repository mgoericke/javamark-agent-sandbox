package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ReposTest {
    @Test
    fun `urls and folder names`() {
        assertEquals("order-service", Repos.folderName("https://github.com/acme/Order-Service.git"))
        assertEquals("gateway", Repos.folderName("git@gitlab.example.com:plattform/gateway.git"))
        Repos.checkUrl("https://github.com/acme/repo")
        Repos.checkUrl("git@github.com:acme/repo.git")
        for (bad in listOf("file:///etc", "ext::sh -c id", "https://github.com/../x", "http://github.com/a/b")) {
            assertThrows(IllegalArgumentException::class.java) { Repos.checkUrl(bad) }
        }
    }

    @Test
    fun `targets stay in home and visible`() {
        Repos.checkTarget("~/agent-sandbox/workspaces/does-not-exist-xyz")
        for (bad in listOf("/etc/x", "~", "~/.ssh/x", "~/agent-sandbox/../.aws")) {
            assertThrows(IllegalArgumentException::class.java) { Repos.checkTarget(bad) }
        }
    }
}
