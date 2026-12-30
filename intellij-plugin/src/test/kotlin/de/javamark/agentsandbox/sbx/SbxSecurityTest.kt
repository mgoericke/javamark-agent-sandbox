package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SbxSecurityTest {
    @Test
    fun `inclusive lower and exclusive fixed bounds`() {
        fun kitLeak(version: String) =
            SbxSecurity.assess("sbx version v$version", "linux").advisories.any { it.id == "CVE-2026-136998" }
        assertEquals(listOf(false, true, true, false), listOf("0.42.99", "0.43.0", "0.54.99", "0.55.0").map(::kitLeak))
        for (version in listOf("0.55.0", "0.100.0")) {
            val result = SbxSecurity.assess(version, "linux")
            assertTrue(result.known)
            assertTrue(result.advisories.isEmpty())
        }
    }

    @Test
    fun `platform specific and overlapping advisories`() {
        fun macOnly(version: String, platform: String) =
            SbxSecurity.assess(version, platform).advisories.any { it.id == "CVE-2026-77179" }
        assertEquals(12, SbxSecurity.assess("v0.37.0", "darwin").advisories.size)
        assertFalse(macOnly("0.27.99", "darwin"))
        assertTrue(macOnly("0.28.0", "darwin"))
        assertFalse(macOnly("0.28.0", "linux"))
    }

    @Test
    fun `recommends a version that no other advisory affects`() {
        for (version in listOf("0.1.0", "0.37.0", "0.42.0", "0.54.0")) {
            assertEquals("0.55.0", SbxSecurity.assess(version, "darwin").upgradeTo, version)
        }
        assertNull(SbxSecurity.assess("0.55.0", "darwin").upgradeTo)
    }

    @Test
    fun `reads the output of a CI-built sbx`() {
        val result = SbxSecurity.assess("sbx version v0.57.0 9d19048e5ee8fb0caeefbb564ec858260a6ce6dc (build 49776327632.1)\n", "darwin")
        assertEquals("0.57.0", result.version)
        assertTrue(result.known && result.advisories.isEmpty())
    }

    @Test
    fun `unknown versions are not assessed as clean`() {
        for (output in listOf("", "not installed", "v0.55.0-rc.1", "v0.55.0.1", "v00.55.0", "v999999999999.0.0")) {
            assertFalse(SbxSecurity.assess(output, "linux").known)
        }
        assertFalse(SbxSecurity.assess("v0.55.0", "unknown").known)
    }
}
