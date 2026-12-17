import type { McpToolGroup } from "./types.ts";

/**
 * Default policy for the IntelliJ MCP: everything open except the groups that
 * run code on the host (terminal, run configurations, database access).
 */
export function defaultMcpGroups(): McpToolGroup[] {
  return [
    {
      id: "navigation",
      label: "Suche & Navigation",
      description: "Symbole, Dateien und Text im Projekt finden.",
      tools: ["search_symbol", "search_text", "search_regex", "search_file", "get_symbol_info", "list_directory_tree"],
      allowed: true,
      risky: false,
    },
    {
      id: "inspections",
      label: "Inspections & Probleme",
      description: "Fehler und Warnungen der IDE lesen, Lint ausführen.",
      tools: ["get_file_problems", "lint_files", "run_inspection_kts"],
      allowed: true,
      risky: false,
    },
    {
      id: "refactoring",
      label: "Refactorings",
      description: "Umbenennen, Imports optimieren, Formatieren.",
      tools: ["rename_refactoring", "optimize_imports", "reformat_file", "convert_java_to_kotlin"],
      allowed: true,
      risky: false,
    },
    {
      id: "files",
      label: "Dateien im Editor",
      description: "Dateien lesen, anlegen, öffnen und Patches anwenden.",
      tools: ["read_file", "create_new_file", "apply_patch", "open_file_in_editor"],
      allowed: true,
      risky: false,
    },
    {
      id: "build",
      label: "Build & Abhängigkeiten",
      description: "Projekt bauen, Module und Abhängigkeiten auflisten.",
      tools: ["build_project", "get_project_modules", "get_project_dependencies"],
      allowed: true,
      risky: false,
    },
    {
      id: "terminal",
      label: "Terminal",
      description: "Führt Befehle direkt auf deinem Mac aus, außerhalb der Sandbox.",
      tools: ["execute_terminal_command"],
      allowed: false,
      risky: true,
    },
    {
      id: "run-configs",
      label: "Run-Konfigurationen & Debugger",
      description: "Startet Programme auf deinem Mac mit deinen Rechten.",
      tools: ["execute_run_configuration", "xdebug_start_debugger_session", "coverage_run_configuration"],
      allowed: false,
      risky: true,
    },
    {
      id: "database",
      label: "Datenbanken",
      description: "Nutzt die in der IDE gespeicherten DB-Zugänge.",
      tools: ["execute_sql_query", "execute_cross_db_query", "create_database_connection", "import_data"],
      allowed: false,
      risky: true,
    },
  ];
}
