package de.javamark.agentsandbox.mcp

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap

class PolicyViolation(message: String) : Exception(message)

/**
 * Keeps every path an agent sends inside its sandbox workspace. Paths are
 * resolved through symlinks, because the agent can create symlinks in its own
 * workspace (for example `notes -> ~/.ssh`).
 */
object PathGuard {

    /** Real path of the workspace root. */
    fun realRoot(workspace: String): Path {
        val p = Path.of(workspace)
        if (!p.isAbsolute) throw PolicyViolation("Workspace '$workspace' is not an absolute path")
        return try {
            p.toRealPath()
        } catch (e: IOException) {
            throw PolicyViolation("Workspace '$workspace' does not exist")
        }
    }

    /** Throws unless [raw] (absolute or relative to [root]) stays inside [root]. */
    fun checkPath(root: Path, raw: String, arg: String) {
        if (raw.isEmpty()) return
        if (raw.contains("://") || raw.contains('!') || raw.contains('\u0000')) {
            throw PolicyViolation("$arg: only paths inside the project are allowed, no URLs or archive entries ('$raw')")
        }
        val candidate = try {
            val p = Path.of(raw)
            (if (p.isAbsolute) p else root.resolve(p)).normalize()
        } catch (e: InvalidPathException) {
            throw PolicyViolation("$arg: invalid path '$raw'")
        }
        val real = realPathOfNearestExisting(candidate)
        if (!real.startsWith(root)) {
            throw PolicyViolation("$arg: '$raw' is outside the sandbox project")
        }
    }

    /** Globs are project relative; refuse ones that try to climb out. */
    fun checkGlob(raw: String, arg: String) {
        val pattern = raw.removePrefix("!")
        if (pattern.startsWith("/") || pattern.startsWith("~") || pattern.contains("..") ||
            pattern.contains("://") || Regex("^[A-Za-z]:").containsMatchIn(pattern)
        ) {
            throw PolicyViolation("$arg: only project-relative patterns are allowed ('$raw')")
        }
    }

    private fun realPathOfNearestExisting(path: Path): Path {
        var existing: Path? = path
        val rest = ArrayDeque<Path>()
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing.fileName?.let { rest.addFirst(it) }
            existing = existing.parent
        }
        if (existing == null) return path
        var real = try {
            existing.toRealPath()
        } catch (e: IOException) {
            // A dangling symlink: refuse rather than guess where it would point.
            throw PolicyViolation("'$path' points to a target that does not exist")
        }
        for (part in rest) real = real.resolve(part)
        return real.normalize()
    }

    // ---- Symlinks that leave the workspace -------------------------------------------------

    private data class Scan(val at: Long, val escapes: List<String>)
    private val scans = ConcurrentHashMap<Path, Scan>()
    private const val SCAN_TTL_MS = 15_000L
    private const val MAX_ENTRIES = 300_000
    private val SKIP_DIRS = setOf(".git")

    /**
     * Symlinks inside [root] that point outside of it. Tools that walk the
     * whole project index would follow them, so callers refuse those tools
     * while any such link exists. Cached for a few seconds.
     */
    fun escapingSymlinks(root: Path): List<String> {
        val now = System.currentTimeMillis()
        scans[root]?.let { if (now - it.at < SCAN_TTL_MS) return it.escapes }
        val escapes = mutableListOf<String>()
        var count = 0
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir != root && dir.fileName?.toString() in SKIP_DIRS) return FileVisitResult.SKIP_SUBTREE
                return if (++count > MAX_ENTRIES) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isSymbolicLink) {
                    val target = try { file.toRealPath() } catch (e: IOException) { null }
                    if (target != null && !target.startsWith(root)) escapes += root.relativize(file).toString()
                }
                return if (++count > MAX_ENTRIES) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE
        })
        if (count > MAX_ENTRIES) escapes += "(more than $MAX_ENTRIES entries, check incomplete)"
        scans[root] = Scan(now, escapes)
        return escapes
    }
}
