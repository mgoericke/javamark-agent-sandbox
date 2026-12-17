import type { McpToolGroup } from "./types.ts";

/**
 * Default policy for the IntelliJ MCP: everything open except the groups that
 * run code on the host (terminal, run configurations, database access).
 */
export function defaultMcpGroups(): McpToolGroup[] {
  return [
    {
      id: "navigation",
      label: "Search & navigation",
      description: "Find symbols, files and text in the project.",
      tools: ["search_symbol", "search_text", "search_regex", "search_file", "get_symbol_info", "list_directory_tree"],
      allowed: true,
      risky: false,
    },
    {
      id: "inspections",
      label: "Inspections & problems",
      description: "Read the IDE's errors and warnings, run lint.",
      tools: ["get_file_problems", "lint_files", "run_inspection_kts"],
      allowed: true,
      risky: false,
    },
    {
      id: "refactoring",
      label: "Refactorings",
      description: "Rename, optimize imports, reformat.",
      tools: ["rename_refactoring", "optimize_imports", "reformat_file", "convert_java_to_kotlin"],
      allowed: true,
      risky: false,
    },
    {
      id: "files",
      label: "Files in the editor",
      description: "Read, create and open files, apply patches.",
      tools: ["read_file", "create_new_file", "apply_patch", "open_file_in_editor"],
      allowed: true,
      risky: false,
    },
    {
      id: "build",
      label: "Build & dependencies",
      description: "Build the project, list modules and dependencies.",
      tools: ["build_project", "get_project_modules", "get_project_dependencies"],
      allowed: true,
      risky: false,
    },
    {
      id: "terminal",
      label: "Terminal",
      description: "Runs commands directly on your Mac, outside the sandbox.",
      tools: ["execute_terminal_command"],
      allowed: false,
      risky: true,
    },
    {
      id: "run-configs",
      label: "Run configurations & debugger",
      description: "Starts programs on your Mac with your permissions.",
      tools: ["execute_run_configuration", "xdebug_start_debugger_session", "coverage_run_configuration"],
      allowed: false,
      risky: true,
    },
    {
      id: "database",
      label: "Databases",
      description: "Uses the database credentials stored in the IDE.",
      tools: ["execute_sql_query", "execute_cross_db_query", "create_database_connection", "import_data"],
      allowed: false,
      risky: true,
    },
  ];
}
