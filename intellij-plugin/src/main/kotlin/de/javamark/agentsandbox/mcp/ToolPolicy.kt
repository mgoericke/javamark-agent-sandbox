package de.javamark.agentsandbox.mcp

/**
 * Which IDE tools a sandboxed agent may call, and which of their arguments
 * name files. Everything not listed here is refused, including tools that a
 * future IDE version adds.
 *
 * Deliberately left out: terminal, run configurations, debugger, coverage,
 * database/SQL, build_project (runs Gradle/Maven scripts the agent can edit),
 * the inspection.kts tools (compile Kotlin on the host), execute_tool,
 * changelist edits, Chrome debugging and create/patch tools (the agent edits
 * files in its own workspace directly).
 */
object ToolPolicy {

    data class Rule(
        /** Arguments holding one file or directory path. */
        val pathArgs: List<String> = emptyList(),
        /** Arguments holding a list of file paths. */
        val pathListArgs: List<String> = emptyList(),
        /** Arguments holding a list of project-relative glob patterns. */
        val globListArgs: List<String> = emptyList(),
        /** Walks the project index, so a symlink out of the workspace would leak. */
        val readsWholeProject: Boolean = false,
    )

    val allowed: Map<String, Rule> = mapOf(
        // Search & navigation
        "search_symbol" to Rule(globListArgs = listOf("paths"), readsWholeProject = true),
        "search_text" to Rule(globListArgs = listOf("paths"), readsWholeProject = true),
        "search_regex" to Rule(globListArgs = listOf("paths"), readsWholeProject = true),
        "search_file" to Rule(globListArgs = listOf("paths"), readsWholeProject = true),
        "get_symbol_info" to Rule(pathArgs = listOf("filePath")),
        "analyze_calls" to Rule(readsWholeProject = true),
        "list_directory_tree" to Rule(pathArgs = listOf("directoryPath"), readsWholeProject = true),
        "read_file" to Rule(pathArgs = listOf("file_path")),
        "generate_psi_tree" to Rule(),
        // Problems
        "get_file_problems" to Rule(pathArgs = listOf("filePath")),
        "lint_files" to Rule(pathListArgs = listOf("files")),
        // Refactoring inside the workspace
        "rename_refactoring" to Rule(pathArgs = listOf("pathInProject"), readsWholeProject = true),
        "optimize_imports" to Rule(pathListArgs = listOf("files")),
        "reformat_file" to Rule(pathListArgs = listOf("files")),
        // Project structure, read only
        "get_project_modules" to Rule(),
        "get_project_dependencies" to Rule(),
        "get_repositories" to Rule(),
        "git_status" to Rule(pathArgs = listOf("repositoryPathRelativeToProject")),
    )

    fun rule(tool: String): Rule? = allowed[tool]
}
