package de.javamark.agentsandbox.sbx

import com.google.gson.JsonParser
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration

class WebUiException(message: String) : Exception(message)

/**
 * Finds a running Web-UI through the state file it writes
 * (~/.config/agent-sandbox/ui.json, user-only) or starts one as a normal
 * user process with the sbx backend. Returns the URL including the token.
 */
object WebUiLauncher {

    private val home = System.getProperty("user.home")
    private val stateDir: Path = Path.of(home, ".config", "agent-sandbox")
    private val stateFile: Path = stateDir.resolve("ui.json")
    val logFile: Path = stateDir.resolve("ui.log")
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()

    /** URL of a running UI whose token still works, or null. */
    fun running(): String? {
        if (!Files.isRegularFile(stateFile)) return null
        val state = runCatching { JsonParser.parseString(Files.readString(stateFile)).asJsonObject }.getOrNull() ?: return null
        val port = state.get("port")?.asInt ?: return null
        val token = state.get("token")?.asString ?: return null
        val ok = runCatching {
            val req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/info"))
                .timeout(Duration.ofSeconds(3))
                .header("Authorization", "Bearer $token")
                .GET().build()
            http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
        }.getOrDefault(false)
        return if (ok) "http://127.0.0.1:$port/#token=$token" else null
    }

    /** Folder of the web-ui (contains package.json of agent-sandbox-ui). */
    fun isWebUiDir(dir: String): Boolean {
        val pkg = File(dir, "package.json")
        return pkg.isFile && pkg.readText().contains("\"agent-sandbox-ui\"") && File(dir, "src/cli.ts").isFile
    }

    /** Starts the UI and waits until it answers. */
    fun start(webUiDir: String, preferredPort: Int, nodePath: String): String {
        if (!isWebUiDir(webUiDir)) throw WebUiException("$webUiDir ist kein Web-UI-Ordner (package.json von agent-sandbox-ui fehlt)")
        val node = findNode(nodePath)
        val port = (preferredPort until preferredPort + 20).firstOrNull(::isFree)
            ?: throw WebUiException("Kein freier Port ab $preferredPort")
        Files.createDirectories(stateDir)
        // The log shows the UI's token: keep it readable for this user only.
        Files.deleteIfExists(logFile)
        Files.createFile(logFile, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        val pb = ProcessBuilder(node, "src/cli.ts", "--backend", "sbx", "--no-open", "--port", port.toString())
            .directory(File(webUiDir))
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()))
        // An IDE started from the Dock has a minimal PATH; the UI calls sbx, git and gh.
        val extra = listOfNotNull(
            runCatching { File(SbxCli.executable()).parent }.getOrNull(),
            File(node).parent, "/opt/homebrew/bin", "/usr/local/bin",
        )
        val env = pb.environment()
        env["PATH"] = (extra + (env["PATH"] ?: "/usr/bin:/bin")).distinct().joinToString(File.pathSeparator)
        env.remove("AGENT_SANDBOX_UI_TOKEN")
        val proc = pb.start()

        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            running()?.let { return it }
            if (!proc.isAlive) break
            Thread.sleep(300)
        }
        val log = runCatching { Files.readString(logFile).trim().takeLast(600) }.getOrDefault("")
        if (proc.isAlive) proc.destroy()
        throw WebUiException("Web-UI ist nicht gestartet. ${log.ifBlank { "Kein Log." }}")
    }

    private fun isFree(port: Int) = runCatching {
        ServerSocket(port, 1, InetAddress.getLoopbackAddress()).close()
        true
    }.getOrDefault(false)

    fun findNode(configured: String): String {
        if (configured.isNotBlank()) return configured
        val mise = File(home, ".local/share/mise/installs/node").listFiles()
            ?.filter { File(it, "bin/node").canExecute() }
            ?.maxByOrNull { dir -> dir.name.split('.').map { it.toIntOrNull() ?: 0 }.fold(0L) { acc, n -> acc * 1000 + n } }
            ?.let { File(it, "bin/node").path }
        val candidates = listOfNotNull(mise, "/opt/homebrew/bin/node", "/usr/local/bin/node") +
            (System.getenv("PATH") ?: "").split(File.pathSeparator).map { "$it/node" }
        return candidates.firstOrNull { File(it).canExecute() }
            ?: throw WebUiException("Node.js nicht gefunden. Pfad in Einstellungen › Tools › Agent Sandbox eintragen.")
    }
}
