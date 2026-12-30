package de.javamark.agentsandbox.sbx

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SbxSecurityTest {
    @Test
    fun `inclusive lower and exclusive fixed bounds`() {
        for (version in listOf("0.43.0", "0.54.99")) {
            assertEquals(listOf("CVE-2026-136998"), SbxSecurity.assess("sbx version v$version", "linux").advisories.map { it.id })
        }
        for (version in listOf("0.42.0", "0.55.0", "0.100.0")) {
            val result = SbxSecurity.assess(version, "linux")
            assertTrue(result.known)
            assertTrue(result.advisories.isEmpty())
        }
    }

    @Test
    fun `platform specific and overlapping advisories`() {
        assertEquals(listOf("CVE-2026-77179", "CVE-2026-79994"), SbxSecurity.assess("v0.37.0", "darwin").advisories.map { it.id })
        assertEquals(listOf("CVE-2026-79994"), SbxSecurity.assess("v0.37.0", "linux").advisories.map { it.id })
        assertTrue(SbxSecurity.assess("0.28.0", "darwin").advisories.isNotEmpty())
        assertTrue(SbxSecurity.assess("0.27.99", "darwin").advisories.isEmpty())
    }

    @Test
    fun `unknown versions are not assessed as clean`() {
        for (output in listOf("", "not installed", "v0.55.0-rc.1", "v0.55.0.1", "v00.55.0", "v999999999999.0.0")) {
            assertFalse(SbxSecurity.assess(output, "linux").known)
        }
        assertFalse(SbxSecurity.assess("v0.55.0", "unknown").known)
    }
}
