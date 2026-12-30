package de.javamark.agentsandbox.sbx

import com.google.gson.Gson

internal data class SbxAdvisory(
    val id: String,
    val title: String,
    val introduced: String,
    val fixed: String,
    val platforms: List<String>,
)

internal data class SbxAdvisoryCatalog(val reviewed: String, val advisories: List<SbxAdvisory>)

internal data class SbxSecurityStatus(
    val version: String?,
    val reviewed: String?,
    val advisories: List<SbxAdvisory>,
    val known: Boolean,
    /** First version without a catalog match. Set only when the installed one is affected. */
    val upgradeTo: String? = null,
)

internal object SbxSecurity {
    const val ANNOUNCEMENTS = "https://docs.docker.com/security/security-announcements/"

    private val catalog by lazy {
        runCatching {
            requireNotNull(javaClass.getResourceAsStream("/sbx-advisories.json")).reader().use {
                Gson().fromJson(it, SbxAdvisoryCatalog::class.java)
            }
        }.getOrNull()
    }

    private val stable = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""")
    private val versionToken = Regex("""(?:^|\s)v?(\d+\.\d+\.\d+[^\s]*)(?=\s|$)""")

    private fun parts(version: String): List<Int>? {
        if (!stable.matches(version)) return null
        return version.split(".").map { it.toIntOrNull() ?: return null }
    }

    internal fun parseVersion(output: String): String? =
        versionToken.find(output)?.groupValues?.get(1)?.takeIf { parts(it) != null }

    private fun compare(a: List<Int>, b: List<Int>): Int =
        a.zip(b).firstOrNull { (left, right) -> left != right }?.let { (left, right) -> left.compareTo(right) } ?: 0

    private fun hostPlatform(): String = System.getProperty("os.name", "").lowercase().let {
        when {
            it.startsWith("mac") || it.startsWith("darwin") -> "darwin"
            it.startsWith("linux") -> "linux"
            it.startsWith("windows") -> "win32"
            else -> "unknown"
        }
    }

    /** Evaluate only stable versions against the bundled, dated catalog. */
    fun assess(output: String, platform: String = hostPlatform()): SbxSecurityStatus {
        val version = parseVersion(output)
        val data = catalog
        val installed = version?.let(::parts)
        val unknown = SbxSecurityStatus(version, data?.reviewed, emptyList(), false)
        if (installed == null || data == null) return unknown
        val knownPlatform = platform in setOf("darwin", "linux", "win32")
        return runCatching {
            fun matching(v: List<Int>) = data.advisories.filter { a ->
                (a.platforms.isEmpty() || !knownPlatform || platform in a.platforms) &&
                    compare(v, requireNotNull(parts(a.introduced))) >= 0 &&
                    compare(v, requireNotNull(parts(a.fixed))) < 0
            }
            val matches = matching(installed)
            // The fix for one advisory can lie in the range of the next, so go on until nothing matches.
            var target = installed
            var left = matches
            while (left.isNotEmpty()) {
                target = left.map { requireNotNull(parts(it.fixed)) }.maxWith(::compare)
                left = matching(target)
            }
            SbxSecurityStatus(
                version, data.reviewed, matches, knownPlatform || matches.isNotEmpty(),
                target.joinToString(".").takeIf { matches.isNotEmpty() },
            )
        }.getOrDefault(unknown)
    }
}
