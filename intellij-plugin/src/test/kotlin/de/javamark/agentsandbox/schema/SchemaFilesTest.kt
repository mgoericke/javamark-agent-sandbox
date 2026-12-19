package de.javamark.agentsandbox.schema

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SchemaFilesTest {

    @Test
    fun `environment files by name`() {
        assertTrue(SchemaFiles.isEnvFile("sbxenv.yaml"))
        assertTrue(SchemaFiles.isEnvFile(".sbxenv.yaml"))
        assertTrue(SchemaFiles.isEnvFile("ci.sbxenv.yaml"))
        assertFalse(SchemaFiles.isEnvFile("sbxenv.yml"))
        assertFalse(SchemaFiles.isEnvFile("mysbxenv.yaml"))
        assertFalse(SchemaFiles.isEnvFile("docker-compose.yaml"))
    }

    @Test
    fun `kit descriptors by their syntax line`() {
        assertTrue(SchemaFiles.isKitDescriptor("java.yaml", "# syntax=docker/sandbox-kit:3"))
        assertTrue(SchemaFiles.isKitDescriptor("tool.yml", "#syntax = docker/sandbox-kit"))
        assertTrue(SchemaFiles.isKitDescriptor("java.yaml", "\uFEFF# syntax=docker/sandbox-kit:3"))
        assertFalse(SchemaFiles.isKitDescriptor("java.yaml", "schemaVersion: \"3\""))
        assertFalse(SchemaFiles.isKitDescriptor("java.yaml", "# syntax=docker/dockerfile:1"))
        assertFalse(SchemaFiles.isKitDescriptor("java.yaml", null))
        assertFalse(SchemaFiles.isKitDescriptor("java.dockerfile", "# syntax=docker/sandbox-kit:3"))
        assertFalse(SchemaFiles.isKitDescriptor("sbxenv.yaml", "# syntax=docker/sandbox-kit:3"))
    }

    @Test
    fun `environment schema is bundled and requires the core keys`() {
        val schema = json(SchemaFiles.ENV_SCHEMA).asJsonObject
        assertEquals(listOf("schemaVersion", "agent"), schema.getAsJsonArray("required").map { it.asString })
    }

    /** Guards updates of Docker's kit schema: every relative `$ref` must point to a bundled file. */
    @Test
    fun `kit schema references resolve to bundled files`() {
        val seen = mutableSetOf<String>()
        val queue = ArrayDeque(listOf(SchemaFiles.KIT_SCHEMA))
        while (queue.isNotEmpty()) {
            val path = queue.removeFirst()
            if (!seen.add(path)) continue
            val dir = path.substringBeforeLast('/')
            refs(json(path)).filterNot { it.startsWith("#") || it.contains("://") }
                .map { normalize("$dir/${it.substringBefore('#')}") }
                .forEach(queue::addLast)
        }
        assertTrue(seen.size > 10, "expected the capability schemas, found $seen")
    }

    private fun json(resource: String): JsonElement {
        val stream = javaClass.getResourceAsStream(resource)
        assertNotNull(stream, "missing resource $resource")
        return stream!!.reader().use { JsonParser.parseReader(it) }
    }

    private fun refs(e: JsonElement): List<String> = when {
        e.isJsonObject -> e.asJsonObject.entrySet().flatMap { (k, v) ->
            if (k == "\$ref" && v.isJsonPrimitive) listOf(v.asString) else refs(v)
        }
        e.isJsonArray -> e.asJsonArray.flatMap(::refs)
        else -> emptyList()
    }

    private fun normalize(path: String): String {
        val out = ArrayDeque<String>()
        path.split('/').forEach { part ->
            when (part) {
                "", "." -> {}
                ".." -> out.removeLast()
                else -> out.addLast(part)
            }
        }
        return out.joinToString("/", prefix = "/")
    }
}
