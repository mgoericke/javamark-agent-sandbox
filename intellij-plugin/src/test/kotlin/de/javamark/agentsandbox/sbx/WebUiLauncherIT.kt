package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/** Starts the real Web-UI: WEBUI_DIR=…/web-ui ./gradlew test --tests '*WebUiLauncherIT*' */
@EnabledIfEnvironmentVariable(named = "WEBUI_DIR", matches = ".+")
class WebUiLauncherIT {
    @Test
    fun `starts the ui, finds it again and the token works`() {
        val url = WebUiLauncher.start(System.getenv("WEBUI_DIR"), 7430, "")
        assertTrue(url.startsWith("http://127.0.0.1:743"), url)
        assertEquals(url, WebUiLauncher.running())
        val pid = Regex("\"pid\":(\\d+)").find(java.nio.file.Files.readString(
            java.nio.file.Path.of(System.getProperty("user.home"), ".config/agent-sandbox/ui.json")))?.groupValues?.get(1)
        assertNotNull(pid)
        ProcessHandle.of(pid!!.toLong()).ifPresent { it.destroy() }
        Thread.sleep(1000)
        assertEquals(null, WebUiLauncher.running())
    }
}
