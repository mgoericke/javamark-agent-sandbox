package de.javamark.agentsandbox.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Path

/** The IDE's own MCP server, which does the real work. */
interface Upstream {
    fun listTools(): List<JsonObject>

    /** Returns the JSON-RPC `result` of tools/call, or throws [UpstreamError]. */
    fun callTool(name: String, arguments: JsonObject): JsonElement
}

class UpstreamError(val code: Int, message: String, val data: JsonElement? = null) : Exception(message)

/** Maps a sandbox name (sent by the sbx MCP gateway) to its workspace folder. */
fun interface WorkspaceResolver {
    fun workspaceFor(sandboxName: String): String?
}

/** Whether an IDE project with exactly this root is open. */
fun interface OpenProjects {
    fun isOpen(root: Path): Boolean
}

data class AuditEntry(val time: Long, val sandbox: String, val tool: String, val allowed: Boolean, val detail: String)

/**
 * The MCP protocol side: JSON-RPC in, JSON-RPC out. Transport, auth and the
 * HTTP server live in [SafeMcpServer]; this class only decides and forwards.
 */
class McpHandler(
    private val upstream: Upstream,
    private val workspaces: WorkspaceResolver,
    private val openProjects: OpenProjects,
    private val audit: (AuditEntry) -> Unit = {},
) {
    companion object {
        const val PROTOCOL_VERSION = "2025-06-18"
        private val SUPPORTED_VERSIONS = setOf("2024-11-05", "2025-03-26", "2025-06-18")
        const val SERVER_NAME = "agent-sandbox-idea"
    }

    /** Returns the response body, or null for notifications only (HTTP 202). */
    fun handle(body: String, sandboxName: String?): String? {
        val parsed = try {
            JsonParser.parseString(body)
        } catch (e: Exception) {
            return error(JsonNull.INSTANCE, -32700, "Parse error").toString()
        }
        if (parsed.isJsonArray) {
            val out = JsonArray()
            parsed.asJsonArray.forEach { item -> handleOne(item, sandboxName)?.let(out::add) }
            return if (out.isEmpty) null else out.toString()
        }
        return handleOne(parsed, sandboxName)?.toString()
    }

    private fun handleOne(msg: JsonElement, sandboxName: String?): JsonObject? {
        if (!msg.isJsonObject) return error(JsonNull.INSTANCE, -32600, "Invalid Request")
        val obj = msg.asJsonObject
        val id = obj.get("id")
        val method = obj.get("method")?.takeIf { it.isJsonPrimitive }?.asString
        // Responses from the client and notifications need no answer.
        if (id == null || id.isJsonNull) return null
        if (method == null) return error(id, -32600, "Invalid Request")
        val params = obj.get("params")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        return try {
            when (method) {
                "initialize" -> result(id, initialize(params))
                "ping" -> result(id, JsonObject())
                "tools/list" -> result(id, listTools())
                "tools/call" -> result(id, callTool(params, sandboxName))
                "resources/list" -> result(id, JsonObject().apply { add("resources", JsonArray()) })
                "prompts/list" -> result(id, JsonObject().apply { add("prompts", JsonArray()) })
                else -> error(id, -32601, "Method not found: $method")
            }
        } catch (e: UpstreamError) {
            error(id, e.code, e.message ?: "IDE-Fehler", e.data)
        } catch (e: Exception) {
            error(id, -32603, "Interner Fehler: ${e.message}")
        }
    }

    private fun initialize(params: JsonObject): JsonObject {
        val requested = params.get("protocolVersion")?.takeIf { it.isJsonPrimitive }?.asString
        return JsonObject().apply {
            addProperty("protocolVersion", if (requested in SUPPORTED_VERSIONS) requested else PROTOCOL_VERSION)
            add("capabilities", JsonObject().apply { add("tools", JsonObject()) })
            add("serverInfo", JsonObject().apply {
                addProperty("name", SERVER_NAME)
                addProperty("version", "0.1.0")
            })
            addProperty(
                "instructions",
                "IntelliJ-Funktionen für das Projekt dieser Sandbox (Suche, Probleme, Refactorings). " +
                    "Pfade sind relativ zum Projekt. Terminal, Run-Konfigurationen, Debugger, Build und Datenbank sind gesperrt.",
            )
        }
    }

    private fun listTools(): JsonObject {
        val tools = JsonArray()
        for (tool in upstream.listTools()) {
            val name = tool.get("name")?.asString ?: continue
            if (ToolPolicy.rule(name) == null) continue
            tools.add(withoutProjectPath(tool))
        }
        return JsonObject().apply { add("tools", tools) }
    }

    /** The plugin fills in projectPath itself, so the agent never sees or sets it. */
    private fun withoutProjectPath(tool: JsonObject): JsonObject {
        val copy = tool.deepCopy()
        val schema = copy.get("inputSchema")?.takeIf { it.isJsonObject }?.asJsonObject ?: return copy
        schema.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject?.remove("projectPath")
        schema.get("required")?.takeIf { it.isJsonArray }?.asJsonArray?.let { req ->
            val kept = JsonArray()
            req.forEach { if (!(it.isJsonPrimitive && it.asString == "projectPath")) kept.add(it) }
            schema.add("required", kept)
        }
        return copy
    }

    private fun callTool(params: JsonObject, sandboxName: String?): JsonElement {
        val name = params.get("name")?.takeIf { it.isJsonPrimitive }?.asString
            ?: throw UpstreamError(-32602, "tools/call ohne name")
        val args = params.get("arguments")?.takeIf { it.isJsonObject }?.asJsonObject?.deepCopy() ?: JsonObject()
        val who = sandboxName ?: "?"
        return try {
            val root = authorize(name, args, sandboxName)
            args.addProperty("projectPath", root.toString())
            val res = upstream.callTool(name, args)
            audit(AuditEntry(System.currentTimeMillis(), who, name, true, summarize(args)))
            res
        } catch (e: PolicyViolation) {
            audit(AuditEntry(System.currentTimeMillis(), who, name, false, e.message ?: ""))
            // Tool errors go back as a result with isError, so the agent reads the reason.
            toolError("Abgelehnt von Agent Sandbox: ${e.message}")
        }
    }

    /** Checks the call and returns the workspace root it is confined to. */
    internal fun authorize(name: String, args: JsonObject, sandboxName: String?): Path {
        val rule = ToolPolicy.rule(name)
            ?: throw PolicyViolation("Tool '$name' ist für Sandboxen gesperrt")
        if (sandboxName.isNullOrBlank()) throw PolicyViolation("Unbekannte Sandbox (Header X-SBX-Sandbox-Name fehlt)")
        val workspace = workspaces.workspaceFor(sandboxName)
            ?: throw PolicyViolation("Sandbox '$sandboxName' ist sbx nicht bekannt")
        val root = PathGuard.realRoot(workspace)
        if (!openProjects.isOpen(root)) {
            throw PolicyViolation("Das Projekt $root ist in IntelliJ nicht geöffnet. Öffne genau diesen Ordner als Projekt.")
        }
        for (arg in rule.pathArgs) {
            val v = args.get(arg) ?: continue
            if (!v.isJsonPrimitive) throw PolicyViolation("$arg muss ein Text sein")
            PathGuard.checkPath(root, v.asString, arg)
        }
        for (arg in rule.pathListArgs) {
            for (v in stringList(args, arg)) PathGuard.checkPath(root, v, arg)
        }
        for (arg in rule.globListArgs) {
            for (v in stringList(args, arg)) PathGuard.checkGlob(v, arg)
        }
        if (rule.readsWholeProject) {
            val escapes = PathGuard.escapingSymlinks(root)
            if (escapes.isNotEmpty()) {
                throw PolicyViolation(
                    "Im Projekt zeigen symbolische Links nach außen (${escapes.take(5).joinToString()}). " +
                        "Solange es die gibt, sind projektweite Suchen gesperrt.",
                )
            }
        }
        return root
    }

    private fun stringList(args: JsonObject, arg: String): List<String> {
        val v = args.get(arg) ?: return emptyList()
        if (v.isJsonNull) return emptyList()
        if (v.isJsonPrimitive) return listOf(v.asString)
        if (!v.isJsonArray) throw PolicyViolation("$arg muss eine Liste sein")
        return v.asJsonArray.map {
            if (!it.isJsonPrimitive) throw PolicyViolation("$arg darf nur Texte enthalten")
            it.asString
        }
    }

    private fun summarize(args: JsonObject): String {
        val copy = args.deepCopy()
        copy.remove("projectPath")
        val s = copy.toString()
        return if (s.length > 200) s.take(200) + "…" else s
    }

    private fun toolError(text: String) = JsonObject().apply {
        add("content", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "text")
                addProperty("text", text)
            })
        })
        addProperty("isError", true)
    }

    private fun result(id: JsonElement, result: JsonElement) = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        add("id", id)
        add("result", result)
    }

    private fun error(id: JsonElement, code: Int, message: String, data: JsonElement? = null) = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        add("id", id)
        add("error", JsonObject().apply {
            addProperty("code", code)
            addProperty("message", message)
            if (data != null) add("data", data)
        })
    }
}
