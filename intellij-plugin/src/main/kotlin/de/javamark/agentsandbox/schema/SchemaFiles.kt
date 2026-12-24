package de.javamark.agentsandbox.schema

/**
 * Which files get which schema. Kept free of IntelliJ classes so it can be tested on its own.
 */
object SchemaFiles {

    /** Bundled schema for sbx environment files (written by this project; Docker publishes none). */
    const val ENV_SCHEMA = "/schemas/sbxenv.schema.json"

    /** Docker's official kit descriptor schema, copied from github.com/docker/sandbox-kit-spec. */
    const val KIT_SCHEMA = "/schemas/sandbox-kit/kit.schema.json"

    /** The marker sbx expects on the first line of a kit descriptor (`# syntax=docker/sandbox-kit:3`). */
    private val KIT_SYNTAX = Regex("""^\uFEFF?#\s*syntax\s*=\s*docker/sandbox-kit(:|\s|$)""")

    /**
     * `sbxenv.yaml` is the project file and the only name `sbx env` reads from a directory,
     * `.sbxenv.yaml` the personal base layer in the home directory. `*.sbxenv.yaml` covers
     * variants that are passed to `sbx env` as an explicit path.
     */
    fun isEnvFile(fileName: String): Boolean =
        fileName == "sbxenv.yaml" || fileName == ".sbxenv.yaml" || fileName.endsWith(".sbxenv.yaml")

    fun isYaml(fileName: String): Boolean = fileName.endsWith(".yaml") || fileName.endsWith(".yml")

    /** A kit descriptor is any YAML file whose first line is the sandbox-kit syntax marker. */
    fun isKitDescriptor(fileName: String, firstLine: String?): Boolean =
        isYaml(fileName) && !isEnvFile(fileName) && firstLine != null && KIT_SYNTAX.containsMatchIn(firstLine)
}
