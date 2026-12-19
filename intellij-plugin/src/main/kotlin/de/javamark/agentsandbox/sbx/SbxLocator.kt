package de.javamark.agentsandbox.sbx

import java.nio.file.Files
import java.nio.file.Path

/**
 * Finds the sbx executable on macOS, Linux and Windows.
 *
 * The IDE does not always see the same PATH as your shell: on Windows, an
 * IntelliJ (or Toolbox) that was started before `winget install Docker.sbx`
 * keeps the old PATH until it restarts, and the file is `sbx.exe`, not `sbx`.
 * So the known install folders are checked first, then PATH with the Windows
 * executable extensions.
 */
class SbxLocator(
    private val windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true),
    private val env: (String) -> String? = System::getenv,
    private val home: String = System.getProperty("user.home"),
    private val isExecutable: (Path) -> Boolean = { Files.isRegularFile(it) && Files.isExecutable(it) },
) {

    /** Known install locations, in the order they are tried. */
    fun candidates(): List<Path> = if (windows) {
        listOfNotNull(
            // winget install Docker.sbx (per user, no admin)
            env("LOCALAPPDATA")?.let { Path.of(it, "DockerSandboxes", "bin", "sbx.exe") },
            // DockerSandboxesMachine.msi (all users)
            env("ProgramFiles")?.let { Path.of(it, "DockerSandboxes", "bin", "sbx.exe") },
            Path.of(home, "AppData", "Local", "DockerSandboxes", "bin", "sbx.exe"),
        ).distinct()
    } else {
        listOf(Path.of("/opt/homebrew/bin/sbx"), Path.of("/usr/local/bin/sbx"), Path.of(home, ".local", "bin", "sbx"))
    }

    /** File names to look for in a folder: `sbx` or, on Windows, `sbx.exe`, `sbx.cmd`, … per PATHEXT. */
    fun names(base: String = "sbx"): List<String> = if (windows) {
        val exts = (env("PATHEXT")?.takeIf { it.isNotBlank() } ?: ".EXE;.CMD;.BAT;.COM")
            .split(';').map { it.trim().lowercase() }.filter { it.startsWith(".") }
        // .exe first: a .cmd/.bat wrapper would need a shell to run.
        (listOf(".exe") + exts).distinct().map { base + it }
    } else {
        listOf(base)
    }

    /** Folders on PATH. Windows names the variable "Path"; System.getenv ignores case there, a test map may not. */
    private fun pathDirs(): List<String> =
        (env("PATH") ?: env("Path")).orEmpty().split(if (windows) ';' else ':')
            .map { it.trim().trim('"') }.filter { it.isNotEmpty() }

    /**
     * Resolves a path from the settings. Accepts the executable itself or the
     * folder that holds it. Returns null if nothing executable is there.
     */
    fun resolveConfigured(raw: String): Path? {
        val text = raw.trim().trim('"')
        if (text.isEmpty()) return null
        val expanded = when {
            text == "~" -> home
            text.startsWith("~/") || text.startsWith("~\\") -> home + text.substring(1)
            else -> text
        }
        val p = Path.of(expanded)
        if (isExecutable(p)) return p
        names().map { p.resolve(it) }.firstOrNull(isExecutable)?.let { return it }
        // "C:\…\bin\sbx" without .exe
        if (windows && p.fileName?.toString()?.contains('.') == false) {
            names(p.fileName.toString()).map { p.resolveSibling(it) }.firstOrNull(isExecutable)?.let { return it }
        }
        return null
    }

    /** First match: install folders, then PATH. Null if sbx is nowhere to be found. */
    fun find(): Path? {
        candidates().firstOrNull(isExecutable)?.let { return it }
        for (dir in pathDirs()) {
            names().map { runCatching { Path.of(dir, it) }.getOrNull() }.firstOrNull { it != null && isExecutable(it) }?.let { return it }
        }
        return null
    }
}
