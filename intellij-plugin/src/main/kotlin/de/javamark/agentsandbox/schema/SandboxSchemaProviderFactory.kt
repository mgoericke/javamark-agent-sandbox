package de.javamark.agentsandbox.schema

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.jetbrains.jsonSchema.extension.JsonSchemaFileProvider
import com.jetbrains.jsonSchema.extension.JsonSchemaProviderFactory
import com.jetbrains.jsonSchema.extension.SchemaType
import de.javamark.agentsandbox.msg

/**
 * Registers the sbx schemas, so IntelliJ's YAML editor completes, documents and validates
 * `sbxenv.yaml` and kit descriptors. Only loaded when the JSON plugin is there (see json-schema.xml).
 */
class SandboxSchemaProviderFactory : JsonSchemaProviderFactory, DumbAware {
    override fun getProviders(project: Project): List<JsonSchemaFileProvider> =
        listOf(EnvFileSchemaProvider(), KitSchemaProvider())
}

private abstract class BundledSchemaProvider(private val resource: String) : JsonSchemaFileProvider {
    override fun getSchemaFile(): VirtualFile? = JsonSchemaProviderFactory.getResourceFile(javaClass, resource)
    override fun getSchemaType(): SchemaType = SchemaType.embeddedSchema
    override fun isUserVisible(): Boolean = true
}

private class EnvFileSchemaProvider : BundledSchemaProvider(SchemaFiles.ENV_SCHEMA) {
    override fun getName(): String = msg("schema.env.name")
    override fun isAvailable(file: VirtualFile): Boolean = SchemaFiles.isEnvFile(file.name)
}

private class KitSchemaProvider : BundledSchemaProvider(SchemaFiles.KIT_SCHEMA) {
    override fun getName(): String = msg("schema.kit.name")

    override fun isAvailable(file: VirtualFile): Boolean =
        SchemaFiles.isYaml(file.name) && SchemaFiles.isKitDescriptor(file.name, firstLine(file))

    /** Reads at most the first 128 bytes: this runs for every YAML file IntelliJ opens. */
    private fun firstLine(file: VirtualFile): String? = try {
        if (!file.isValid || file.isDirectory || file.length == 0L) null
        else file.inputStream.use { input ->
            val bytes = input.readNBytes(128)
            String(bytes, Charsets.UTF_8).lineSequence().firstOrNull()
        }
    } catch (_: Exception) {
        null
    }
}
