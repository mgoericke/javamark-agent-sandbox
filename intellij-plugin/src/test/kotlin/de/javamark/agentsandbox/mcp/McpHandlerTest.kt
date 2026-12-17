package de.javamark.agentsandbox.mcp

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class McpHandlerTest {

    @TempDir lateinit var tmp: Path
    private lateinit var ws: Path
    private lateinit var outside: Path
    private val calls = mutableListOf<Pair<String, JsonObject>>()
    private val audit = mutableListOf<AuditEntry>()

    private val upstream = object : Upstream {
        override fun listTools() = listOf("search_text", "read_file", "execute_terminal_command", "build_project", "brand_new_tool").map { name ->
            JsonParser.parseString(
                """{"name":"$name","inputSchema":{"type":"object","properties":{"q":{"type":"string"},"projectPath":{"type":"string"}},"required":["q","projectPath"]}}""",
            ).asJsonObject
        }

        override fun callTool(name: String, arguments: JsonObject): JsonElement {
            calls += name to arguments
            return JsonParser.parseString("""{"content":[{"type":"text","text":"ok"}]}""")
        }
    }

    private lateinit var handler: McpHandler

    @BeforeEach
    fun setUp() {
        ws = Files.createDirectories(tmp.resolve("project")).toRealPath()
        outside = Files.createDirectories(tmp.resolve("secret")).toRealPath()
        Files.writeString(ws.resolve("A.kt"), "class A")
        Files.writeString(outside.resolve("id_rsa"), "KEY")
        handler = McpHandler(
            upstream,
            workspaces = { name -> if (name == "sb1") ws.toString() else null },
            openProjects = { root -> root == ws },
            audit = { audit += it },
        )
    }

    private fun call(tool: String, args: String, sandbox: String? = "sb1"): JsonObject {
        val body = """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"$tool","arguments":$args}}"""
        return JsonParser.parseString(handler.handle(body, sandbox)!!).asJsonObject
    }

    private fun isRejected(resp: JsonObject) = resp.getAsJsonObject("result")?.get("isError")?.asBoolean == true

    @Test
    fun `tools list contains only allowlisted tools without projectPath`() {
        val resp = JsonParser.parseString(handler.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""", "sb1")).asJsonObject
        val tools = resp.getAsJsonObject("result").getAsJsonArray("tools").map { it.asJsonObject }
        assertEquals(listOf("search_text", "read_file"), tools.map { it.get("name").asString })
        val schema = tools[0].getAsJsonObject("inputSchema")
        assertFalse(schema.getAsJsonObject("properties").has("projectPath"))
        assertEquals(listOf("q"), schema.getAsJsonArray("required").map { it.asString })
    }

    @Test
    fun `allowed call is forwarded with the sandbox workspace as projectPath`() {
        val resp = call("read_file", """{"file_path":"A.kt","projectPath":"/etc"}""")
        assertFalse(isRejected(resp))
        assertEquals(ws.toString(), calls.single().second.get("projectPath").asString)
        assertTrue(audit.single().allowed)
    }

    @Test
    fun `dangerous and unknown tools are refused`() {
        for (tool in listOf("execute_terminal_command", "build_project", "execute_run_configuration", "brand_new_tool")) {
            assertTrue(isRejected(call(tool, """{"q":"x"}""")), tool)
        }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `paths outside the workspace are refused`() {
        for (p in listOf("../secret/id_rsa", outside.resolve("id_rsa").toString(), "/etc/passwd", "file:///etc/passwd", "/x/lib.jar!/A.class")) {
            assertTrue(isRejected(call("read_file", """{"file_path":"${p}"}""")), p)
        }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `symlink out of the workspace is refused for reads and blocks project-wide search`() {
        Files.createSymbolicLink(ws.resolve("notes"), outside)
        assertTrue(isRejected(call("read_file", """{"file_path":"notes/id_rsa"}""")))
        assertTrue(isRejected(call("search_text", """{"q":"KEY"}""")))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `globs that climb out are refused`() {
        assertTrue(isRejected(call("search_text", """{"q":"x","paths":["../**"]}""")))
        assertTrue(isRejected(call("search_text", """{"q":"x","paths":["/Users/**"]}""")))
        assertFalse(isRejected(call("search_text", """{"q":"x","paths":["src/**","!**/test/**"]}""")))
    }

    @Test
    fun `unknown sandbox, missing header and closed project are refused`() {
        assertTrue(isRejected(call("read_file", """{"file_path":"A.kt"}""", sandbox = null)))
        assertTrue(isRejected(call("read_file", """{"file_path":"A.kt"}""", sandbox = "other")))
        val closed = McpHandler(upstream, { ws.toString() }, { false })
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"read_file","arguments":{"file_path":"A.kt"}}}"""
        assertTrue(isRejected(JsonParser.parseString(closed.handle(body, "sb1")).asJsonObject))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `notifications get no response and initialize answers`() {
        assertNull(handler.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", "sb1"))
        val init = JsonParser.parseString(
            handler.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}""", "sb1"),
        ).asJsonObject.getAsJsonObject("result")
        assertEquals("2025-03-26", init.get("protocolVersion").asString)
    }
}
