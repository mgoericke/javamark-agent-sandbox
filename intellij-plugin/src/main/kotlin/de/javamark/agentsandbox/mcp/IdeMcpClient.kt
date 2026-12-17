package de.javamark.agentsandbox.mcp

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

/**
 * Minimal Streamable-HTTP MCP client for the IDE's built-in server
 * (default http://127.0.0.1:64342/stream). It only runs on the host; the
 * sandbox never reaches this endpoint directly.
 */
class IdeMcpClient(private val endpoint: () -> String) : Upstream {

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val ids = AtomicLong(1)
    @Volatile private var sessionId: String? = null
    @Volatile private var sessionEndpoint: String? = null
    @Volatile private var toolCache: Pair<Long, List<JsonObject>>? = null

    override fun listTools(): List<JsonObject> {
        toolCache?.let { (at, tools) -> if (System.currentTimeMillis() - at < 60_000) return tools }
        val res = request("tools/list", JsonObject())
        val tools = res.asJsonObject.getAsJsonArray("tools").map { it.asJsonObject }
        toolCache = System.currentTimeMillis() to tools
        return tools
    }

    override fun callTool(name: String, arguments: JsonObject): JsonElement =
        request("tools/call", JsonObject().apply {
            addProperty("name", name)
            add("arguments", arguments)
        }, timeout = Duration.ofMinutes(5))

    @Synchronized
    private fun ensureSession() {
        val url = endpoint()
        if (sessionId != null && sessionEndpoint == url) return
        sessionId = null
        val init = JsonObject().apply {
            addProperty("protocolVersion", McpHandler.PROTOCOL_VERSION)
            add("capabilities", JsonObject())
            add("clientInfo", JsonObject().apply {
                addProperty("name", McpHandler.SERVER_NAME)
                addProperty("version", "0.1.0")
            })
        }
        val (resp, _) = post(url, rpc("initialize", init), null, Duration.ofSeconds(15))
        sessionId = resp.headers().firstValue("mcp-session-id").orElse("")
        sessionEndpoint = url
        post(url, JsonObject().apply {
            addProperty("jsonrpc", "2.0")
            addProperty("method", "notifications/initialized")
        }.toString(), sessionId, Duration.ofSeconds(15))
    }

    private fun request(method: String, params: JsonObject, timeout: Duration = Duration.ofSeconds(30)): JsonElement {
        for (attempt in 0..1) {
            ensureSession()
            val (resp, body) = post(endpoint(), rpc(method, params), sessionId, timeout)
            if (resp.statusCode() in listOf(400, 404) && attempt == 0) {
                // Session expired, e.g. after an IDE restart: start a new one.
                sessionId = null
                continue
            }
            if (resp.statusCode() !in 200..299) {
                throw UpstreamError(-32603, "IntelliJ MCP answered with HTTP ${resp.statusCode()}")
            }
            val msg = extractMessage(body)
            msg.get("error")?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                throw UpstreamError(it.get("code")?.asInt ?: -32603, it.get("message")?.asString ?: "IDE error", it.get("data"))
            }
            return msg.get("result") ?: throw UpstreamError(-32603, "Empty response from the IntelliJ MCP")
        }
        throw UpstreamError(-32603, "IntelliJ MCP: could not open a session")
    }

    private fun rpc(method: String, params: JsonObject) = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        addProperty("id", ids.getAndIncrement())
        addProperty("method", method)
        add("params", params)
    }.toString()

    private fun post(url: String, body: String, session: String?, timeout: Duration): Pair<HttpResponse<String>, String> {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .apply { if (!session.isNullOrEmpty()) header("Mcp-Session-Id", session) }
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = try {
            http.send(req, HttpResponse.BodyHandlers.ofString())
        } catch (e: java.net.ConnectException) {
            throw UpstreamError(-32603, "IntelliJ MCP at $url is not reachable. Is the MCP server enabled in the IDE settings?")
        }
        return resp to resp.body()
    }

    /** The answer comes either as plain JSON or as an SSE stream with data: lines. */
    internal fun extractMessage(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) return JsonParser.parseString(trimmed).asJsonObject
        var last: JsonObject? = null
        val data = StringBuilder()
        fun flush() {
            if (data.isNotEmpty()) {
                val el = runCatching { JsonParser.parseString(data.toString()) }.getOrNull()
                if (el != null && el.isJsonObject && (el.asJsonObject.has("result") || el.asJsonObject.has("error"))) last = el.asJsonObject
                data.clear()
            }
        }
        for (line in trimmed.lineSequence()) {
            when {
                line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
                line.isBlank() -> flush()
            }
        }
        flush()
        return last ?: throw UpstreamError(-32603, "Unreadable response from the IntelliJ MCP")
    }
}
