package de.javamark.agentsandbox.mcp

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.ProjectManager
import com.intellij.util.concurrency.AppExecutorUtil
import de.javamark.agentsandbox.sbx.SbxCli
import de.javamark.agentsandbox.settings.SandboxSettings
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Token-protected MCP endpoint on 127.0.0.1 that sbx registers for sandboxes.
 * It forwards an allowlist of IDE tools to the built-in IntelliJ MCP server
 * and confines every call to the calling sandbox's workspace.
 */
@Service(Service.Level.APP)
class SafeMcpServer : Disposable {

    private val log = logger<SafeMcpServer>()
    @Volatile private var server: McpHttpEndpoint? = null
    private val auditLog = ConcurrentLinkedDeque<AuditEntry>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    private val handler = McpHandler(
        upstream = IdeMcpClient { SandboxSettings.get().upstreamUrl },
        workspaces = { name -> SbxCli.workspaceOf(name) },
        openProjects = { root -> isProjectOpen(root) },
        audit = ::record,
    )

    init {
        SbxCli.configuredPath = { SandboxSettings.get().sbxPath }
    }

    val isRunning get() = server != null
    @Volatile var lastError: String? = null
        private set

    fun audit(): List<AuditEntry> = auditLog.toList()
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    @Synchronized
    fun start() {
        val settings = SandboxSettings.get()
        if (server != null || !settings.mcpEnabled) return
        try {
            val srv = McpHttpEndpoint(
                handler, settings.mcpPort, settings.token(),
                AppExecutorUtil.createBoundedApplicationPoolExecutor("AgentSandboxMcp", 4),
            ) { msg, e -> log.warn(msg, e) }
            srv.start()
            server = srv
            lastError = null
            log.info("Agent Sandbox MCP listening on ${settings.mcpUrl()}")
        } catch (e: Exception) {
            lastError = "Port ${settings.mcpPort} is not available: ${e.message}"
            log.warn(lastError, e)
        }
        notifyListeners()
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
        notifyListeners()
    }

    fun restart() { stop(); start() }

    override fun dispose() = stop()

    private fun record(entry: AuditEntry) {
        auditLog.addFirst(entry)
        while (auditLog.size > 300) auditLog.pollLast()
        if (!entry.allowed) log.info("Blocked ${entry.tool} from ${entry.sandbox}: ${entry.detail}")
        notifyListeners()
    }

    private fun notifyListeners() = listeners.forEach { runCatching { it() } }

    private fun isProjectOpen(root: Path): Boolean =
        ProjectManager.getInstance().openProjects.any { p ->
            val base = p.basePath ?: return@any false
            runCatching { Path.of(base).toRealPath() == root }.getOrDefault(false)
        }

    companion object {
        fun get(): SafeMcpServer = ApplicationManager.getApplication().getService(SafeMcpServer::class.java)
    }
}
