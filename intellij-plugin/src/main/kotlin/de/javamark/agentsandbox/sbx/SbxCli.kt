package de.javamark.agentsandbox.sbx

import de.javamark.agentsandbox.msg
import com.google.gson.JsonParser
import java.nio.file.Path
import java.util.concurrent.TimeUnit

data class SbxSandbox(
    val id: String,
    val name: String,
    val agent: String,
    val status: String,
    val workspace: String?,
)

class SbxException(message: String) : Exception(message)

/**
 * Talks to sbx through its command line, the same way the Web-UI does
 * (`sbx … --json`). Runs on the host as the current user.
 */
object SbxCli {

    /** Path from the plugin settings; empty means search the usual places. */
    @Volatile var configuredPath: () -> String = { "" }

    @Volatile internal var locator = SbxLocator()

    fun executable(): String {
        val configured = configuredPath().trim()
        if (configured.isNotEmpty()) {
            return locator.resolveConfigured(configured)?.toString() ?: throw SbxException(msg("sbx.configuredMissing", configured))
        }
        return locator.find()?.toString() ?: throw SbxException(msg("sbx.notFound"))
    }

    fun run(args: List<String>, stdin: String? = null, timeoutSec: Long = 60, cwd: Path? = null): String {
        val cmd = listOf(executable()) + args
        val proc = ProcessBuilder(cmd).directory(cwd?.toFile()).redirectErrorStream(false).start()
        proc.outputStream.use { out -> if (stdin != null) out.write(stdin.toByteArray()) }
        var stderr = ""
        val errReader = Thread { stderr = proc.errorStream.bufferedReader().readText() }.apply { isDaemon = true; start() }
        var stdout = ""
        val outReader = Thread { stdout = proc.inputStream.bufferedReader().readText() }.apply { isDaemon = true; start() }
        if (!proc.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            throw SbxException(msg("sbx.timeout", args.firstOrNull() ?: ""))
        }
        outReader.join(2000)
        errReader.join(2000)
        if (proc.exitValue() != 0) {
            throw SbxException("sbx ${args.take(2).joinToString(" ")}: ${stderr.ifBlank { stdout }.trim().take(500)}")
        }
        return stdout
    }

    @Volatile private var cache: Pair<Long, List<SbxSandbox>>? = null

    fun list(maxAgeMs: Long = 0): List<SbxSandbox> {
        cache?.let { (at, rows) -> if (System.currentTimeMillis() - at <= maxAgeMs) return rows }
        val out = run(listOf("ls", "--json", "--no-input"))
        val rows = parseList(out)
        cache = System.currentTimeMillis() to rows
        return rows
    }

    internal fun parseList(json: String): List<SbxSandbox> {
        val root = JsonParser.parseString(json.ifBlank { "[]" })
        val arr = if (root.isJsonArray) root.asJsonArray else root.asJsonObject.getAsJsonArray("sandboxes") ?: return emptyList()
        return arr.map { el ->
            val o = el.asJsonObject
            val workspace = o.get("effective_working_dir")?.takeIf { it.isJsonPrimitive }?.asString
                ?: o.getAsJsonArray("workspaces")?.firstOrNull()?.asString
            SbxSandbox(
                id = o.get("id")?.asString ?: "",
                name = o.get("name").asString,
                agent = o.get("agent")?.asString ?: "?",
                status = o.get("status")?.asString ?: "?",
                workspace = workspace,
            )
        }
    }

    /** Workspace of a sandbox, for the MCP filter. A short cache keeps calls cheap. */
    fun workspaceOf(name: String): String? = list(maxAgeMs = 10_000).firstOrNull { it.name == name }?.workspace

    fun start(name: String) { run(listOf("run", "--detach", "--name", name), timeoutSec = 300); cache = null }
    fun remove(name: String) { run(listOf("rm", "--force", name), timeoutSec = 120); cache = null }
    fun stop(name: String) { run(listOf("stop", name), timeoutSec = 120); cache = null }

    fun mcpNames(): List<String> {
        val out = run(listOf("mcp", "ls", "--json", "--no-input"))
        val root = JsonParser.parseString(out.ifBlank { "[]" })
        if (!root.isJsonArray) return emptyList()
        return root.asJsonArray.mapNotNull { it.asJsonObject.get("name")?.asString }
    }

    /**
     * Registers the plugin's filtered endpoint as an MCP server in sbx. The
     * token goes into sbx's host-side secret store; sandboxes only ever talk
     * to the gateway, which adds the header and the sandbox identity.
     */
    fun registerMcp(name: String, url: String, token: String) {
        run(mcpSecretArgs(name), stdin = token + "\n")
        if (name in mcpNames()) run(listOf("mcp", "rm", name, "--force"))
        run(
            listOf(
                "mcp", "add", name,
                "--url", url,
                "--header", "Authorization: Bearer \${token}",
                "--sandbox-identity-headers",
                "--skip-ssrf-check",
            ),
        )
    }

    /**
     * `--force`: when the secret exists already (registering again, a new
     * token), sbx would otherwise ask whether to overwrite it, and that
     * prompt fails without a terminal.
     */
    internal fun mcpSecretArgs(name: String) = listOf("secret", "set", "mcp:$name:token", "--force")

    /** Works for running and stopped sandboxes; loading it twice does no harm. */
    fun loadMcp(name: String, sandbox: String) { run(listOf("mcp", "load", name, "--sandbox", sandbox, "--no-input")) }

    fun removeMcp(name: String) = run(listOf("mcp", "rm", name, "--force"))
}
