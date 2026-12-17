package de.javamark.agentsandbox.mcp

import de.javamark.agentsandbox.sbx.SbxCli
import java.util.concurrent.Executors

/**
 * Runs the filtered endpoint outside the IDE against a running IntelliJ, for
 * end-to-end tests with sbx: ./gradlew devMcpServer -Ptoken=… [-Pport=64481].
 * The "project is open" check is skipped here; the plugin does it for real.
 */
fun main(args: Array<String>) {
    val port = args.getOrNull(0)?.toInt() ?: 64481
    val token = args.getOrNull(1) ?: error("token missing")
    val upstream = args.getOrNull(2) ?: "http://127.0.0.1:64342/stream"
    val handler = McpHandler(
        IdeMcpClient { upstream },
        workspaces = { SbxCli.workspaceOf(it) },
        openProjects = { true },
        audit = { println("${if (it.allowed) "ALLOW" else "BLOCK"} ${it.sandbox} ${it.tool} ${it.detail}") },
    )
    McpHttpEndpoint(handler, port, token, Executors.newFixedThreadPool(4)) { m, e -> System.err.println("$m: $e") }.start()
    println("dev MCP endpoint on http://127.0.0.1:$port/mcp -> $upstream")
    Thread.currentThread().join()
}
