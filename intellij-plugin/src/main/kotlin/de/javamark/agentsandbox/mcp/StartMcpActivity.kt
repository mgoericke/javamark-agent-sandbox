package de.javamark.agentsandbox.mcp

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** Starts the filtered MCP endpoint once the first project is open. */
class StartMcpActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        SafeMcpServer.get().start()
    }
}
