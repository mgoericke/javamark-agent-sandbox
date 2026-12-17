package de.javamark.agentsandbox.sbx

import com.google.gson.JsonParser
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

data class Repo(val host: String, val fullName: String, val cloneUrl: String, val description: String?, val private: Boolean)

/**
 * Repositories as a project source. Cloning happens on the Mac with your own
 * git setup (SSH keys, credential helper, gh/glab login), so git credentials
 * never enter a sandbox. The clone then becomes the sandbox's project folder.
 */
object Repos {

    val home: String = System.getProperty("user.home")
    val defaultParent: Path = Path.of(home, "agent-sandbox", "workspaces")

    /** https://host/owner/repo(.git) or git@host:owner/repo(.git); nothing else (no file://, no ext::). */
    private val REPO_URL = Regex("^(https://[\\w.-]+(:\\d+)?/[\\w./-]+?|git@[\\w.-]+:[\\w./-]+?)(\\.git)?$")

    fun checkUrl(url: String): String {
        val u = url.trim()
        require(REPO_URL.matches(u) && !u.contains("..")) { "Bitte eine https- oder SSH-Adresse eines Repos angeben (z. B. https://github.com/org/repo)" }
        return u
    }

    /** Folder name from the repo URL, e.g. https://github.com/acme/Order-Service.git -> order-service. */
    fun folderName(url: String): String =
        url.trim().removeSuffix("/").removeSuffix(".git").substringAfterLast('/').substringAfterLast(':')
            .lowercase().replace(Regex("[^a-z0-9._-]+"), "-").trim('-', '.').ifEmpty { "repo" }

    /** The target must be a new or empty folder in the home directory, not hidden. */
    fun checkTarget(target: String): Path {
        val raw = target.trim()
        val p = Path.of(if (raw == "~") home else if (raw.startsWith("~/")) home + raw.substring(1) else raw).toAbsolutePath().normalize()
        require(p.startsWith(home) && p != Path.of(home)) { "Zielordner muss in deinem Home-Verzeichnis liegen" }
        require(Path.of(home).relativize(p).none { it.toString().startsWith(".") }) { "Versteckte Ordner sind als Ziel nicht erlaubt" }
        require(!Files.exists(p) || (Files.isDirectory(p) && Files.list(p).use { !it.findAny().isPresent })) {
            "$p gibt es schon. Öffne den Ordner direkt als Projekt oder wähle einen anderen Namen."
        }
        return p
    }

    fun display(p: Path): String = p.toString().let { if (it.startsWith(home)) "~" + it.removePrefix(home) else it }

    private fun cli(vararg cmd: String, timeoutSec: Long = 20): String {
        val exe = findTool(cmd[0]) ?: throw SbxException("${cmd[0]} nicht gefunden")
        val proc = ProcessBuilder(listOf(exe) + cmd.drop(1)).redirectErrorStream(false).apply {
            environment()["GIT_TERMINAL_PROMPT"] = "0"
            environment()["PATH"] = (listOf("/opt/homebrew/bin", "/usr/local/bin") + (environment()["PATH"] ?: "")).joinToString(File.pathSeparator)
        }.start()
        proc.outputStream.close()
        var err = ""
        val t = Thread { err = proc.errorStream.bufferedReader().readText() }.apply { isDaemon = true; start() }
        var out = ""
        val o = Thread { out = proc.inputStream.bufferedReader().readText() }.apply { isDaemon = true; start() }
        if (!proc.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            throw SbxException("${cmd[0]} hat nicht rechtzeitig geantwortet")
        }
        t.join(1000)
        o.join(1000)
        if (proc.exitValue() != 0) throw SbxException(err.trim().lines().lastOrNull { it.isNotBlank() } ?: "${cmd[0]} fehlgeschlagen")
        return out
    }

    fun findTool(name: String): String? =
        (listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin") + (System.getenv("PATH") ?: "").split(File.pathSeparator))
            .map { "$it/$name" }.firstOrNull { File(it).canExecute() }

    /** Your GitHub repos via the gh CLI login, newest activity first. */
    fun listGitHub(): List<Repo> {
        val out = cli("gh", "repo", "list", "--limit", "200", "--json", "nameWithOwner,url,description,isPrivate")
        return JsonParser.parseString(out).asJsonArray.map {
            val o = it.asJsonObject
            Repo("GitHub", o.get("nameWithOwner").asString, o.get("url").asString + ".git",
                o.get("description")?.takeIf { d -> d.isJsonPrimitive }?.asString?.ifBlank { null }, o.get("isPrivate").asBoolean)
        }
    }

    /** Your GitLab projects via the glab CLI login. */
    fun listGitLab(): List<Repo> {
        val out = cli("glab", "api", "projects?membership=true&simple=true&per_page=100&order_by=last_activity_at")
        return JsonParser.parseString(out).asJsonArray.map {
            val o = it.asJsonObject
            Repo("GitLab", o.get("path_with_namespace").asString, o.get("http_url_to_repo").asString,
                o.get("description")?.takeIf { d -> d.isJsonPrimitive }?.asString?.ifBlank { null }, o.get("visibility")?.asString != "public")
        }
    }

    fun clone(url: String, target: Path) {
        val src = checkUrl(url)
        Files.createDirectories(target.parent)
        cli("git", "clone", "--", src, target.toString(), timeoutSec = 600)
    }
}
