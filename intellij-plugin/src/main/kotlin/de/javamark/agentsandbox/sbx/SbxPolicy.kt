package de.javamark.agentsandbox.sbx

import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class SecretInfo(
    val name: String,
    /** "global" or the sandbox name. */
    val scope: String,
    val hint: String,
    val hosts: List<String>,
    val builtinService: Boolean,
    internal val placeholder: String? = null,
) {
    /** A login (e.g. the Claude subscription), not an API key: sbx passes it only to its own agent. */
    val isOAuth get() = hint.contains("oauth", ignoreCase = true)
}

data class AllowedDomain(val domain: String, val note: String?, val builtin: Boolean)

data class NetworkEvent(val time: String, val sandbox: String, val host: String, val count: Int, val blocked: Boolean, val reason: String?)

/**
 * Secrets, network rules and the network log of sbx, through its CLI. Mirrors
 * the Web-UI's sbx backend. Secret values go in over stdin only, never as an
 * argument, so they do not show up in the process list.
 */
object SbxPolicy {

    /** Services sbx knows natively (`sbx secret set <service>`); everything else is a custom secret. */
    val BUILTIN_SERVICES: Map<String, List<String>> = mapOf(
        "anthropic" to listOf("api.anthropic.com", "console.anthropic.com", "claude.ai"),
        "openai" to listOf("api.openai.com", "chatgpt.com"),
        "github" to listOf("api.github.com", "github.com", "raw.githubusercontent.com"),
        "google" to listOf("generativelanguage.googleapis.com", "aiplatform.googleapis.com"),
        "groq" to listOf("api.groq.com"),
        "mistral" to listOf("api.mistral.ai"),
        "xai" to listOf("api.x.ai"),
        "cursor" to listOf("cursor.com"),
        "droid" to listOf("api.factory.ai"),
        "nebius" to listOf("api.studio.nebius.com"),
    )

    private val RULE_LABELS = mapOf(
        "default-ai-services" to "sbx-Standard: KI-Dienste",
        "default-package-managers" to "sbx-Standard: Paketmanager",
        "default-code-and-containers" to "sbx-Standard: Code & Container",
        "default-cloud-infrastructure" to "sbx-Standard: Cloud",
        "default-os-packages" to "sbx-Standard: OS-Pakete",
        "default-cert-validation" to "sbx-Standard: Zertifikatsprüfung",
    )

    val ENV_NAME = Regex("^[A-Z_][A-Z0-9_]{0,63}$")
    /**
     * A host as sbx expects it: api.example.com, *.example.com, **.example.com, optionally :port.
     * A single word without dot (e.g. a repo name) is refused unless it has a port, like nexus:8443.
     */
    val HOST_PATTERN = Regex(
        "^(\\*\\*?\\.)?(?!-)[a-z0-9-]{1,63}(?<!-)(\\.(?!-)[a-z0-9-]{1,63}(?<!-))*(:\\d{1,5})?$",
        RegexOption.IGNORE_CASE,
    )

    /** Null if [host] is fine, otherwise why not. */
    fun hostProblem(host: String): String? {
        val h = host.trim().lowercase()
        return when {
            h.isEmpty() -> "Bitte einen Host angeben"
            h == "*" || h == "**" -> "Alles freizugeben geht bewusst nicht"
            h.contains("://") || h.contains('/') -> "Nur den Host, ohne https:// und Pfad (z. B. api.example.com)"
            !HOST_PATTERN.matches(h) -> "Ungültiger Host '$h' (z. B. api.example.com, *.example.com, host:8443)"
            !h.contains('.') && !h.contains(':') && h != "localhost" -> "'$h' ist keine Domain. Gemeint ist z. B. $h.example.com"
            h.substringAfter(':', "1").toInt() !in 1..65535 -> "Port muss zwischen 1 und 65535 liegen"
            else -> null
        }
    }

    private fun json(vararg args: String): JsonObject =
        JsonParser.parseString(SbxCli.run(args.toList() + listOf("--json", "--no-input")).ifBlank { "{}" }).asJsonObject

    private fun JsonObject.str(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString

    // ---------------------------------------------------------------- secrets

    fun listSecrets(): List<SecretInfo> = parseSecrets(json("secret", "ls"))

    internal fun parseSecrets(data: JsonObject): List<SecretInfo> {
        val services = data.getAsJsonArray("secrets")?.mapNotNull { el ->
            val o = el.asJsonObject
            val name = o.str("name") ?: return@mapNotNull null
            // The plugin's own MCP token is managed by the plugin, not by hand.
            if (name.startsWith("mcp:")) return@mapNotNull null
            SecretInfo(name, o.str("scope") ?: "global", o.str("secret") ?: "gespeichert", BUILTIN_SERVICES[name] ?: emptyList(), true)
        } ?: emptyList()
        val custom = data.getAsJsonArray("custom_secrets")?.map { el ->
            val o = el.asJsonObject
            SecretInfo(
                name = o.str("env") ?: o.str("placeholder") ?: "?",
                scope = o.str("scope") ?: "global",
                hint = o.str("secret") ?: "••••",
                hosts = o.getAsJsonArray("targets")?.map { it.asString } ?: emptyList(),
                builtinService = false,
                placeholder = o.str("placeholder"),
            )
        } ?: emptyList()
        return (services + custom).sortedWith(compareBy({ it.scope != "global" }, { it.scope }, { it.name }))
    }

    private fun scopeArgs(scope: String) = if (scope == "global") emptyList() else listOf("--sandbox", scope)

    /**
     * A known service (github, anthropic, …) without hosts becomes an sbx
     * service secret; anything else a custom secret that the proxy only sends
     * to [hosts], visible in the sandbox as a placeholder in env var [name].
     */
    fun setSecret(name: String, value: CharArray, hosts: List<String>, scope: String) {
        val service = name.trim().lowercase()
        val cleanHosts = hosts.map { it.trim() }.filter { it.isNotEmpty() }
        require(value.size >= 8) { "Der Wert muss mindestens 8 Zeichen lang sein" }
        try {
            if (service in BUILTIN_SERVICES && cleanHosts.isEmpty()) {
                SbxCli.run(listOf("secret", "set", service) + scopeArgs(scope) + "--force", stdin = String(value))
                return
            }
            require(ENV_NAME.matches(name.trim())) { "Name: Umgebungsvariable in Großbuchstaben, z. B. NEXUS_TOKEN (oder ein sbx-Dienst wie github ohne Hosts)" }
            require(cleanHosts.isNotEmpty()) { "Bitte mindestens einen Host angeben, an den das Secret gehen darf" }
            cleanHosts.forEach { h -> hostProblem(h)?.let { throw IllegalArgumentException(it) } }
            // set-custom cannot update by name: drop an older one with the same env in this scope first.
            listSecrets().firstOrNull { !it.builtinService && it.scope == scope && it.name == name.trim() }?.placeholder?.let {
                SbxCli.run(listOf("secret", "rm", "--placeholder", it) + scopeArgs(scope) + "--force")
            }
            SbxCli.run(
                listOf("secret", "set-custom") + scopeArgs(scope) + cleanHosts.flatMap { listOf("--host", it) } +
                    listOf("--env", name.trim(), "--value-stdin"),
                stdin = String(value),
            )
        } finally {
            value.fill('\u0000')
        }
    }

    fun removeSecret(secret: SecretInfo) {
        if (secret.builtinService) {
            SbxCli.run(listOf("secret", "rm", secret.name) + scopeArgs(secret.scope) + "--force")
        } else {
            val ph = secret.placeholder ?: throw SbxException("Secret ${secret.name} hat keinen Platzhalter")
            SbxCli.run(listOf("secret", "rm", "--placeholder", ph) + scopeArgs(secret.scope) + "--force")
        }
    }

    // ---------------------------------------------------------------- network

    fun listDomains(): List<AllowedDomain> = parseDomains(json("policy", "ls"))

    internal fun parseDomains(data: JsonObject): List<AllowedDomain> {
        val out = LinkedHashMap<String, AllowedDomain>()
        for (el in data.getAsJsonArray("rules") ?: return emptyList()) {
            val r = el.asJsonObject
            if (r.str("resource_type") != "network" || r.str("decision") != "allow" || r.str("scope") != "global") continue
            val createdVia = r.getAsJsonObject("provenance")?.str("created_via")
            val builtin = createdVia == "default" || r.get("editable")?.asBoolean == false
            for (d in r.getAsJsonArray("resources")?.map { it.asString } ?: emptyList()) {
                if (d == "**") continue
                if (out.containsKey(d) && !builtin) continue
                out[d] = AllowedDomain(d, if (builtin) RULE_LABELS[r.str("id")] ?: r.str("name") else null, builtin)
            }
        }
        return out.values.sortedWith(compareBy({ it.builtin }, { it.domain }))
    }

    fun addDomain(domain: String) {
        val d = domain.trim().lowercase()
        hostProblem(d)?.let { throw IllegalArgumentException(it) }
        SbxCli.run(listOf("policy", "allow", "network", d))
    }

    fun removeDomain(domain: String) {
        val rules = json("policy", "ls").getAsJsonArray("rules")?.map { it.asJsonObject } ?: emptyList()
        val own = rules.firstOrNull { r ->
            r.str("resource_type") == "network" && r.str("decision") == "allow" && r.str("scope") == "global" &&
                r.get("editable")?.asBoolean == true && r.getAsJsonObject("provenance")?.str("created_via") != "default" &&
                r.getAsJsonArray("resources")?.any { it.asString == domain } == true
        } ?: throw SbxException("$domain gehört zu einer sbx-Standardregel oder ist nicht freigegeben")
        SbxCli.run(listOf("policy", "rm", "network", "--id", own.str("id")!!, "--force"))
    }

    fun networkLog(limit: Int = 200): List<NetworkEvent> {
        val data = json("policy", "log", "--type", "network", "--limit", limit.toString())
        fun rows(key: String, blocked: Boolean) = data.getAsJsonArray(key)?.map { el ->
            val o = el.asJsonObject
            NetworkEvent(
                time = o.str("last_seen") ?: "",
                sandbox = o.str("sandbox_id") ?: "",
                host = o.str("host") ?: "",
                count = o.get("count")?.asInt ?: 1,
                blocked = blocked,
                reason = if (blocked) o.str("reason")?.takeIf { it.isNotBlank() } ?: o.str("rule") else null,
            )
        } ?: emptyList()
        return (rows("blocked", true) + rows("allowed", false)).sortedByDescending { it.time }
    }
}
