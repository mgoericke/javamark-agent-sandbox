package de.javamark.agentsandbox.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executor

/**
 * Streamable-HTTP transport (JSON responses only) on 127.0.0.1 with a bearer
 * token. sbx's MCP gateway adds the token from its host-side secret store and
 * the calling sandbox's name as X-SBX-Sandbox-Name.
 */
class McpHttpEndpoint(
    private val handler: McpHandler,
    port: Int,
    token: String,
    executor: Executor,
    private val onError: (String, Throwable) -> Unit = { _, _ -> },
) {
    private val tokenBytes = token.toByteArray()
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 16).apply {
        createContext("/mcp") { handle(it) }
        this.executor = executor
    }

    val port: Int get() = server.address.port

    fun start() = server.start()
    fun stop() = server.stop(0)

    private fun handle(ex: HttpExchange) {
        try {
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer ") || !MessageDigest.isEqual(auth.removePrefix("Bearer ").toByteArray(), tokenBytes)) {
                return send(ex, 401, """{"error":"unauthorized"}""")
            }
            // A web page must never drive this endpoint (DNS rebinding, CSRF).
            val origin = ex.requestHeaders.getFirst("Origin")
            if (origin != null && origin != "null") return send(ex, 403, """{"error":"origin not allowed"}""")

            when (ex.requestMethod) {
                "POST" -> {
                    val body = ex.requestBody.readNBytes(4 * 1024 * 1024).toString(Charsets.UTF_8)
                    val sandbox = ex.requestHeaders.getFirst("X-SBX-Sandbox-Name")
                    val out = handler.handle(body, sandbox)
                    if (body.contains("\"initialize\"")) ex.responseHeaders.add("Mcp-Session-Id", UUID.randomUUID().toString())
                    if (out == null) send(ex, 202, null) else send(ex, 200, out)
                }
                "DELETE" -> send(ex, 200, null)
                else -> {
                    ex.responseHeaders.add("Allow", "POST, DELETE")
                    send(ex, 405, null)
                }
            }
        } catch (e: Exception) {
            onError("MCP request failed", e)
            runCatching { send(ex, 500, """{"error":"internal"}""") }
        } finally {
            ex.close()
        }
    }

    private fun send(ex: HttpExchange, status: Int, body: String?) {
        if (body == null) {
            ex.sendResponseHeaders(status, -1)
            return
        }
        val bytes = body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
}
