package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (S6) — unit tests for the skill-update version compare:
 * numeric per segment, tolerant of non-numeric parts, and the
 * installed-vs-catalog update map. Pure JVM, no Android, no
 * network — runs in the local harness and in CI.
 */
class SkillVersionCompareTest {

    @Test
    fun equalVersionsCompareZero() {
        assertEquals(0, SkillsClient.compareVersions("1.0.0", "1.0.0"))
        assertEquals(0, SkillsClient.compareVersions("1.0", "1.0.0"))
        assertEquals(0, SkillsClient.compareVersions("1.0.0", "1.0"))
        assertEquals(0, SkillsClient.compareVersions("v1.2.3", "1.2.3"))
        assertEquals(0, SkillsClient.compareVersions("", "0"))
        assertEquals(0, SkillsClient.compareVersions("  2.0  ", "2.0.0"))
    }

    @Test
    fun numericSegmentsCompareNumericallyNotLexicographically() {
        assertTrue(SkillsClient.compareVersions("1.10.0", "1.9.0") > 0)
        assertTrue(SkillsClient.compareVersions("1.9.0", "1.10.0") < 0)
        assertTrue(SkillsClient.compareVersions("10.0.0", "2.0.0") > 0)
        assertTrue(SkillsClient.compareVersions("1.0.1", "1.0.0") > 0)
        assertTrue(SkillsClient.compareVersions("2.0.0", "1.99.99") > 0)
    }

    @Test
    fun releaseBeatsPreReleaseLabel() {
        assertTrue(SkillsClient.compareVersions("1.0.0", "1.0.0-beta") > 0)
        assertTrue(SkillsClient.compareVersions("1.0.0-beta", "1.0.0") < 0)
        assertTrue(SkillsClient.compareVersions("1.0.0-alpha", "1.0.0-beta") < 0)
        assertTrue(SkillsClient.compareVersions("1.0.0-rc2", "1.0.0-rc1") > 0)
        assertTrue(SkillsClient.compareVersions("1.0.0-beta.2", "1.0.0-beta.1") > 0)
    }

    @Test
    fun nonNumericPartsAreToleratedNeverThrow() {
        assertEquals(0, SkillsClient.compareVersions("abc", "abc"))
        assertTrue(SkillsClient.compareVersions("abc", "abd") < 0)
        assertTrue(SkillsClient.compareVersions("1.0.x", "1.0.0") < 0)
        assertTrue(SkillsClient.compareVersions("1.0.0", "1.0.x") > 0)
    }

    @Test
    fun isNewerVersionIsStrict() {
        assertTrue(SkillsClient.isNewerVersion("1.1.0", "1.0.0"))
        assertFalse(SkillsClient.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(SkillsClient.isNewerVersion("1.0.0", "1.1.0"))
        assertFalse(SkillsClient.isNewerVersion("1.0", "1.0.0"))
        assertTrue(SkillsClient.isNewerVersion("1.0.1", "1.0"))
    }

    private fun installed(id: String, version: String) = InstalledSkill(
        id = id,
        name = id,
        trigger = "",
        description = "",
        instructions = "",
        allowedTools = emptyList(),
        gate = "none",
        version = version
    )

    private fun catalog(id: String, version: String) = SkillsClient.CatalogSkill(
        id = id,
        name = id,
        description = "",
        category = "",
        tier = "free",
        installed = true,
        version = version
    )

    @Test
    fun computeUpdateAvailableFlagsOnlyNewerCatalogVersions() {
        val installed = listOf(
            installed("a", "1.0.0"),
            installed("b", "2.0.0"),
            installed("c", "1.0.0"),
            installed("d", "1.0.0")
        )
        val catalog = listOf(
            catalog("a", "1.1.0"), // newer -> update
            catalog("b", "2.0.0"), // same -> no update
            catalog("c", "0.9.0"), // older -> no update
            catalog("e", "9.9.9") // never installed -> NOT an update
        )
        val updates = SkillsClient.computeUpdateAvailable(installed, catalog)
        assertEquals(setOf("a"), updates.keys)
        assertTrue(updates["a"] == true)
        // "d" is installed but absent from the catalog: no flag.
        assertFalse(updates.containsKey("d"))
    }

    @Test
    fun computeUpdateAvailableEmptyInputs() {
        assertTrue(SkillsClient.computeUpdateAvailable(emptyList(), emptyList()).isEmpty())
        assertTrue(
            SkillsClient.computeUpdateAvailable(
                listOf(installed("a", "1.0.0")), emptyList()
            ).isEmpty()
        )
    }
}
