package de.javamark.agentsandbox.sbx

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import de.javamark.agentsandbox.msg
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** A kit and the arguments for it, written as `source name=value …`. */
data class KitRef(val source: String, val args: Map<String, String> = emptyMap())

data class KitInfo(
    val source: String,
    val name: String,
    /** "sandbox" is an agent (workload), "mixin" an add-on. */
    val kind: String,
    val description: String,
    /** Domains the kit opens for the sandbox. */
    val domains: List<String>,
    /** Commands the kit runs inside the sandbox when it is created. */
    val installs: List<String>,
    val args: List<String>,
) {
    val isMixin get() = kind == "mixin"
}

/** A kit-related sbx setting. [source] is where the value comes from, "default" if nothing is set. */
data class KitSetting(val key: String, val value: JsonElement, val source: String)

/**
 * sbx kits through its CLI: references, the settings that restrict them and the
 * project's environment file. sbx alone decides whether a kit is allowed.
 * Mirrors the Web-UI's src/kits.ts.
 */
object SbxKits {

    // ------------------------------------------------------------- references

    private val LAST_WORD = Regex("^(.*\\S)\\s+(\\S+)$", RegexOption.DOT_MATCHES_ALL)
    private val ARG = Regex("^[A-Za-z_][\\w-]*=.*")
    private val REMOTE_SCHEMES = listOf("git+https://", "git+ssh://", "oci://")

    /** Takes name=value words from the end; what is left is the source, which may contain spaces. */
    fun parseLine(line: String): KitRef {
        var rest = line.trim()
        val args = LinkedHashMap<String, String>()
        while (true) {
            val (before, word) = LAST_WORD.find(rest)?.destructured ?: break
            if (!ARG.matches(word)) break
            args.putIfAbsent(word.substringBefore('='), word.substringAfter('='))
            rest = before
        }
        return KitRef(checkSource(rest), args)
    }

    fun parseLines(text: String): List<KitRef> = text.lines().filter { it.isNotBlank() }.map(::parseLine)

    /** A source sbx understands, safe to pass as an argument. `~/` becomes an absolute path. */
    fun checkSource(source: String): String {
        val home = System.getProperty("user.home")
        // --kit is a comma-separated list flag in sbx, so commas and quotes would split the reference.
        val bad = source.startsWith("-") || source.any { it == ',' || it == '"' || it < ' ' }
        return when {
            source.isEmpty() -> throw IllegalArgumentException(msg("kits.source.empty"))
            bad -> throw IllegalArgumentException(msg("kits.source.invalid", source))
            source.startsWith("~/") -> home + source.drop(1)
            runCatching { Path.of(source).isAbsolute }.getOrDefault(false) -> source
            source == "." || source == ".." || source.startsWith("./") || source.startsWith("../") ->
                throw IllegalArgumentException(msg("kits.source.relative", source))
            source.any { it.isWhitespace() } || ("://" in source && REMOTE_SCHEMES.none { source.startsWith(it) }) ->
                throw IllegalArgumentException(msg("kits.source.invalid", source))
            else -> source
        }
    }

    fun inspect(kit: KitRef): KitInfo {
        val args = kit.args.flatMap { (k, v) -> listOf("--kit-arg", "$k=$v") }
        val out = SbxCli.run(listOf("kit", "inspect", kit.source) + args + listOf("--json", "--no-input"), timeoutSec = 120)
        return parseKit(kit.source, JsonParser.parseString(out).asJsonObject)
    }

    internal fun parseKit(source: String, o: JsonObject): KitInfo = KitInfo(
        source = source,
        name = o.str("name") ?: source,
        kind = o.str("kind") ?: "?",
        description = o.str("description") ?: o.str("displayName") ?: "",
        domains = o.getAsJsonObject("permissions")?.getAsJsonObject("network")?.getAsJsonArray("allow")?.map { it.asString } ?: emptyList(),
        installs = o.getAsJsonObject("setup")?.getAsJsonArray("install")
            ?.map { it.asJsonObject }?.mapNotNull { it.str("description") ?: it.str("command")?.take(200) } ?: emptyList(),
        args = o.getAsJsonObject("args")?.entrySet()?.map { (name, spec) ->
            val default = (spec as? JsonObject)?.str("default")
            if (default.isNullOrEmpty()) name else "$name=$default"
        } ?: emptyList(),
    )

    /**
     * The kit part of `sbx run`/`sbx create`. Arguments are bound to their kit
     * by the kit's own name, as sbx reports it.
     */
    fun flags(mixins: List<KitRef>, agentKit: KitRef?, inspect: (KitRef) -> KitInfo = ::inspect): List<String> =
        mixins.flatMap { listOf("--kit", it.source) } +
            (listOfNotNull(agentKit) + mixins).filter { it.args.isNotEmpty() }.flatMap { kit ->
                val name = inspect(kit).name
                kit.args.flatMap { (k, v) -> listOf("--kit-arg", "$name.$k=$v") }
            }

    // --------------------------------------------------------------- settings

    const val ALLOWED_SOURCES = "kit.allowedSources"
    const val ALLOW_LOCAL = "kit.allowLocalKits"
    const val REQUIRE_SIGNATURE = "kit.requireSignature"
    const val TRUSTED_SIGNERS = "kit.trustedSigners"
    const val REGISTRY_MIRROR = "platform.images.registryMirror"
    private val KEYS = listOf(ALLOWED_SOURCES, ALLOW_LOCAL, REQUIRE_SIGNATURE, TRUSTED_SIGNERS, REGISTRY_MIRROR)
    private val MIRROR = Regex("^[a-z0-9][a-z0-9.-]*(:\\d{1,5})?(/[\\w./-]+)?$", RegexOption.IGNORE_CASE)
    private val pretty = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val compact: Gson = GsonBuilder().disableHtmlEscaping().create()

    fun settings(): List<KitSetting> = parseSettings(SbxCli.run(listOf("settings", "ls", "--json", "--no-input")))

    /** A setting this sbx version does not know is left out. */
    internal fun parseSettings(json: String): List<KitSetting> {
        val rows = JsonParser.parseString(json).asJsonArray.map { it.asJsonObject }
        return KEYS.mapNotNull { key ->
            rows.firstOrNull { it.str("key") == key }?.let { KitSetting(key, it.get("value"), it.str("source") ?: "?") }
        }
    }

    /** The value as the user edits it: one source per line, formatted JSON, or plain text. */
    fun toText(s: KitSetting): String = when (s.key) {
        ALLOWED_SOURCES -> s.value.asJsonArray.joinToString("\n") { it.asString }
        TRUSTED_SIGNERS -> pretty.toJson(s.value)
        else -> s.value.asString
    }

    /** The edited text as `sbx settings set` expects it. */
    fun encode(key: String, text: String): String = when (key) {
        ALLOW_LOCAL, REQUIRE_SIGNATURE -> text.toBooleanStrict().toString()
        ALLOWED_SOURCES -> {
            val list = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            list.firstOrNull { s -> "://" in s || s.any { it.isWhitespace() || it == '"' } }
                ?.let { throw IllegalArgumentException(msg("kits.sources.invalid", it)) }
            compact.toJson(list)
        }
        TRUSTED_SIGNERS -> {
            val json = runCatching { JsonParser.parseString(text) }.getOrNull()
            val ok = json != null && json.isJsonArray && json.asJsonArray.all { el ->
                el.isJsonObject && el.asJsonObject.run {
                    has("key") || ((has("identity") || has("identityRegexp")) && (has("issuer") || has("issuerRegexp")))
                }
            }
            require(ok) { msg("kits.signers.invalid") }
            compact.toJson(json)
        }
        REGISTRY_MIRROR -> text.trim().also { require(MIRROR.matches(it)) { msg("kits.mirror.invalid") } }
        else -> throw IllegalArgumentException(key)
    }

    /** An empty mirror means no mirror, which is the default. */
    fun set(key: String, text: String) {
        if (key == REGISTRY_MIRROR && text.isBlank()) reset(key)
        else SbxCli.run(listOf("settings", "set", key, encode(key, text), "--no-input"))
    }

    fun reset(key: String) { SbxCli.run(listOf("settings", "unset", key, "--no-input")) }

    // ------------------------------------------------------- environment file

    const val ENV_FILE = "sbxenv.yaml"

    /** JSON strings are valid YAML, so quoting this way is safe for any input. */
    fun envTemplate(name: String, agent: String, kits: List<KitRef>): String {
        fun q(s: String): String = compact.toJson(s)
        return buildString {
            appendLine("# sbx environment file: https://docs.docker.com/ai/sandboxes/configuration/environment-files/")
            appendLine("schemaVersion: \"1\"")
            appendLine("name: ${q(name)}")
            appendLine("# A built-in agent (claude, codex, opencode) or the reference of an agent kit.")
            appendLine("agent: ${q(agent)}")
            appendLine("workspace: .")
            if (kits.isEmpty()) {
                appendLine("# kits:")
                appendLine("#   - docker.io/my-org/my-mixin:1.0")
            } else {
                appendLine("kits:")
                for (kit in kits) {
                    if (kit.args.isEmpty()) {
                        appendLine("  - ${q(kit.source)}")
                    } else {
                        appendLine("  - source: ${q(kit.source)}")
                        appendLine("    args:")
                        kit.args.forEach { (k, v) -> appendLine("      ${q(k)}: ${q(v)}") }
                    }
                }
            }
            appendLine("# additionalWorkspaces:")
            appendLine("#   - path: ../shared-docs")
            appendLine("#     readOnly: true")
        }
    }

    fun envFile(dir: Path): Path = dir.resolve(ENV_FILE)

    /** The project folder is writable for agents, so a link in place of the file is not trusted. */
    fun envFileExists(dir: Path): Boolean {
        val file = envFile(dir)
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return false
        require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { msg("env.notRegular", file.toString()) }
        return true
    }

    /** Never overwrites: CREATE_NEW fails on an existing file or link. */
    fun createEnvFile(dir: Path, content: String): Path =
        Files.writeString(envFile(dir), content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)

    /**
     * Checks the file and lists what it would set up; changes nothing. Runs in
     * the folder, because only then sbx also applies the defaults in ~/.sbxenv.yaml.
     */
    fun plan(dir: Path): String = SbxCli.run(listOf("env", "plan", "--no-input"), cwd = dir).trim()

    private fun JsonObject.str(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
}
