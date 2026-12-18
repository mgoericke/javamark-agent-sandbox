package de.javamark.agentsandbox.sbx

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import de.javamark.agentsandbox.msg
import java.nio.file.Path

/** What a project's sbxenv.yaml sets up, and what of it an existing sandbox does not have yet. */
data class EnvStart(
    val name: String,
    val agent: String,
    val kits: List<String>,
    val folders: List<String>,
    val ports: List<String>,
    /** CPU, memory and the like, e.g. "memory: 8g". */
    val options: List<String>,
    /** Commands the file runs on this computer, outside the sandbox. */
    val hostCommands: List<String>,
    /** Output of `sbx env plan` for the real sandbox. */
    val plan: String,
    /** Set if the name is taken by a sandbox of this other folder. It must not be touched. */
    val conflict: String? = null,
    /** Set if the sandbox already exists. */
    val sandbox: Existing? = null,
) {
    data class Existing(
        /** What the file says but the sandbox does not have; takes effect only when it is created again. */
        val differences: List<String>,
        /** The sandbox can change the file, because it was created without it. */
        val fileWritable: Boolean,
    )
}

/**
 * sbx has no machine-readable plan, so this reads the text of `sbx env plan`.
 * Names and commands in it are escaped by sbx and cannot fake further lines.
 * The result is only for display: sbx shows its own plan in the terminal and asks.
 *
 * Mirrors the Web-UI's src/envstart.ts.
 */
object EnvStarts {
    /** A name no sandbox has: planning under it lists everything the file declares, not only changes. */
    private const val PROBE_NAME = "agent-sandbox-plan-probe"

    internal class Item(val section: String, val title: String, val note: String) {
        val details = mutableListOf<String>()
        fun detail(key: String) = details.firstOrNull { it.startsWith("$key: ") }?.substring(key.length + 2)
    }

    private val SECTION = Regex("^[A-Z][A-Z ]*$")
    private val ITEM = Regex("^ {2}[+~!>-] (.*)$")
    private val TOTALS = Regex("^ {2}\\d+ to add.*")
    private val NOTE = Regex(
        "^(.*) — ((?:waits for|applies on|waiting for|directory created|no longer declared|present,|recorded as|unchanged|already exists|environment file mounted).*)$",
    )

    internal fun parsePlan(text: String): List<Item> {
        val items = mutableListOf<Item>()
        var section = ""
        for (line in text.lines()) {
            // The summary at the end is indented like the items, but has no section of its own.
            if (TOTALS.matches(line)) break
            val item = ITEM.find(line)?.groupValues?.get(1)
            when {
                SECTION.matches(line) -> section = line
                item != null -> {
                    val (title, note) = NOTE.find(item)?.destructured?.let { (t, n) -> t to n } ?: (item to "")
                    items += Item(section, title, note)
                }
                line.startsWith("      ") && line.isNotBlank() -> items.lastOrNull()?.details?.add(line.trim())
            }
        }
        return items
    }

    /** Changes nothing. Throws with sbx's message if it refuses the file. */
    fun check(dir: Path): EnvStart {
        // Runs in the folder, because only then sbx also applies the defaults in ~/.sbxenv.yaml.
        fun plan(vararg args: String) = SbxCli.run(listOf("env", "plan", "--no-input", *args), timeoutSec = 120, cwd = dir)
        val declared = plan("--name", PROBE_NAME)
        val actual = plan()
        val fresh = read(declared, actual, null)
        if (SbxCli.list().none { it.name == fresh.name }) return fresh
        val sandbox = SbxCli.run(listOf("inspect", fresh.name, "--format", "json", "--no-input"))
        return read(declared, actual, JsonParser.parseString(sandbox).asJsonObject)
    }

    /** [declared] is the plan under [PROBE_NAME], [actual] the one for the real sandbox, [sandbox] null if there is none. */
    internal fun read(declared: String, actual: String, sandbox: JsonObject?): EnvStart {
        val all = parsePlan(declared)
        fun of(section: String) = all.filter { it.section == section }
        val agent = of("SANDBOX").firstNotNullOfOrNull { it.detail("agent") } ?: ""
        val kits = of("KITS").map { it.title }
        val folders = of("WORKSPACES").map { Folder(it.title, it.detail("target") ?: it.title, it.detail("readOnly") == "true") }
        val commands = of("LIFECYCLE").map { it.title } +
            (of("SECRETS") + of("MCP SERVERS")).mapNotNull { i -> i.detail("command")?.let { "${i.title}: $it" } }
        val result = EnvStart(
            name = Regex("^ {2}Name:\\s+(\\S+)$", RegexOption.MULTILINE).find(actual)?.groupValues?.get(1) ?: "",
            agent = agent,
            kits = kits,
            folders = folders.map { it.text() },
            ports = of("PORTS").map { port(it) },
            options = of("SANDBOX").flatMap { options(it) },
            // Never claim that nothing runs here when sbx says otherwise.
            hostCommands = commands.ifEmpty { if ("runs commands on this machine" in declared) listOf(msg("envStart.seePlan")) else emptyList() },
            plan = actual.trim(),
        )
        if (sandbox == null) return result

        val now = parsePlan(actual)
        val foreign = now.any { it.section == "SANDBOX" && it.note.startsWith("already exists") && it.detail("workspace") != null }
        val workspace = sandbox.str("workspace") ?: ""
        if (foreign || (workspace.isNotEmpty() && folders.none { it.path == workspace })) {
            return result.copy(conflict = workspace.ifEmpty { msg("envStart.otherProject") })
        }

        // Once approved, sbx no longer mentions added folders and removed kits, so compare those with the sandbox itself.
        val diff = mutableListOf<String>()
        val present = sandbox.list("kits").map { it.asString }
        val installed = present.drop(1) // the first one is the agent
        val current = sandbox.str("agent") ?: "?"
        if (agent.isNotEmpty() && agent != current && withoutVersion(agent) != withoutVersion(present.firstOrNull() ?: "")) {
            diff += msg("envStart.diff.agent", agent, current)
        }
        kits.filter { it !in installed }.forEach { diff += msg("envStart.diff.kit", it) }
        installed.filter { it !in kits }.forEach { diff += msg("envStart.diff.noKit", it) }
        val mounts = sandbox.list("host_mounts").map { it.asJsonObject }
            .map { Folder(it.str("host_path") ?: "", it.str("container_target") ?: "", it.get("read_only")?.asBoolean == true) }
        folders.filter { it !in mounts }.forEach { diff += msg("envStart.diff.folder", it.text()) }
        sandbox.list("additional_workspaces").mapNotNull { it.asJsonObject.str("dir") }
            .filter { dir -> !dir.endsWith(SbxKits.ENV_FILE) && folders.none { it.path == dir } }
            .forEach { diff += msg("envStart.diff.noFolder", it) }
        for (i in now) {
            val pending = "next create" in i.note
            if (i.section == "WORKSPACES" || (!pending && !(i.section == "PORTS" && i.note == "no longer declared"))) continue
            when (i.section) {
                "KITS" -> if (i.title in installed) diff += msg("envStart.diff.kitChanged", i.title)
                "SANDBOX" -> {
                    // An agent change is already listed above; a new version of the same agent kit only shows up here.
                    val change = i.detail("agent")
                    if (change != null && " -> " in change && (agent == current || withoutVersion(agent) == withoutVersion(present.firstOrNull() ?: ""))) {
                        diff += msg("envStart.diff.agentChanged", change)
                    }
                    diff += options(i)
                }
                "PORTS" -> diff += msg(if (pending) "envStart.diff.port" else "envStart.diff.noPort", port(i))
                "SECRETS" -> diff += msg("envStart.diff.secret", i.title)
                else -> diff += i.title
            }
        }
        return result.copy(sandbox = EnvStart.Existing(diff, now.any { it.note.startsWith("environment file mounted read-write") }))
    }

    private data class Folder(val path: String, val target: String, val readOnly: Boolean) {
        fun text() = path + (if (target == path) "" else " " + msg("envStart.folder.at", target)) +
            (if (readOnly) " " + msg("envStart.folder.readOnly") else "")
    }

    private fun options(i: Item) = i.details.filter { it.startsWith("sandboxOptions.") }.map { it.removePrefix("sandboxOptions.") }

    private fun port(i: Item): String {
        val port = i.title.replace(Regex("/tcp4?$"), "")
        val host = i.detail("host")
        return if (host == null || host == "ephemeral") port else "$port " + msg("envStart.port.host", host)
    }

    private fun withoutVersion(ref: String) = ref.replace(Regex("@sha256:.*$"), "").replace(Regex(":[^/:]*$"), "")

    private fun JsonObject.str(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
    private fun JsonObject.list(key: String): JsonArray = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
}
