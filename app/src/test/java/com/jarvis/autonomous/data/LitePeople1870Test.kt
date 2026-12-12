package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.87.0-PRO (vc152) — Lite + people: A6 lite/data-saver
 * (text-first, image compression, Wi-Fi-only background,
 * per-task data estimate, APK budget), C13 people/groups
 * (user-confirmed facts hi, naam-only seed, inference kabhi
 * nahi, personal hub par kabhi nahi). Pure JVM.
 */
class LitePeople1870Test {

    private val lite = LitePeople.LiteSettings(
        enabled = true, textFirst = true, wifiOnlyBackground = true
    )
    private val now = 1_765_238_400_000L

    @Test
    fun wifiOnlyBackgroundDefersMobileButNeverUserWork() {
        assertEquals(
            LitePeople.BackgroundDecision.DEFER_WIFI_ONLY,
            LitePeople.backgroundDecision(lite, LitePeople.Network.MOBILE, false)
        )
        assertEquals(
            LitePeople.BackgroundDecision.RUN,
            LitePeople.backgroundDecision(lite, LitePeople.Network.MOBILE, true)
        )
        assertEquals(
            LitePeople.BackgroundDecision.RUN,
            LitePeople.backgroundDecision(lite, LitePeople.Network.WIFI, false)
        )
        assertEquals(
            LitePeople.BackgroundDecision.DEFER_NO_NETWORK,
            LitePeople.backgroundDecision(lite, LitePeople.Network.NONE, false)
        )
        // Lite band ho to Wi-Fi-only laagu nahi.
        assertEquals(
            LitePeople.BackgroundDecision.RUN,
            LitePeople.backgroundDecision(
                lite.copy(enabled = false), LitePeople.Network.MOBILE, false
            )
        )
    }

    @Test
    fun textFirstSkipsImageUnlessUserAsked() {
        val skipped = LitePeople.estimateTaskData(
            LitePeople.TaskKind.IMAGE_ASK, 50, 1, 3_000_000, lite
        )
        val asked = LitePeople.estimateTaskData(
            LitePeople.TaskKind.IMAGE_ASK, 50, 1, 3_000_000, lite,
            userAskedImage = true
        )
        assertTrue(skipped.bytes < asked.bytes)
        assertTrue(asked.bytes < 3_000_000)
        assertTrue(skipped.note.contains("Text-first"))
    }

    @Test
    fun dataEstimateGrowsWithTaskAndImages() {
        val chat = LitePeople.estimateTaskData(
            LitePeople.TaskKind.CHAT, 100, 0, 0, lite
        )
        val page = LitePeople.estimateTaskData(
            LitePeople.TaskKind.PAGE_READ, 100, 0, 0, lite
        )
        assertTrue(page.bytes > chat.bytes)
        assertTrue(chat.kb > 0)
        val two = LitePeople.estimateTaskData(
            LitePeople.TaskKind.IMAGE_ASK, 50, 2, 1_000_000, lite,
            userAskedImage = true
        )
        val one = LitePeople.estimateTaskData(
            LitePeople.TaskKind.IMAGE_ASK, 50, 1, 1_000_000, lite,
            userAskedImage = true
        )
        assertTrue(two.bytes > one.bytes)
    }

    @Test
    fun compressPlanCapsDimensionsAndQualityInLite() {
        val plan = LitePeople.compressPlan(4000, 3000, 3_000_000, lite)
        assertEquals(1024, plan.targetWidth)
        assertEquals(768, plan.targetHeight)
        assertEquals(60, plan.quality)
        assertTrue(plan.estimatedBytes < 3_000_000)
        val normal = LitePeople.compressPlan(
            4000, 3000, 3_000_000, lite.copy(enabled = false)
        )
        assertEquals(2048, normal.targetWidth)
        assertEquals(85, normal.quality)
        // Chhoti image badi nahi hogi.
        val small = LitePeople.compressPlan(800, 600, 100_000, lite)
        assertEquals(800, small.targetWidth)
    }

    @Test
    fun apkBudgetGate() {
        assertTrue(LitePeople.apkWithinBudget(98_105_204))
        assertTrue(LitePeople.apkWithinBudget(LitePeople.APK_BUDGET_BYTES))
        assertFalse(LitePeople.apkWithinBudget(LitePeople.APK_BUDGET_BYTES + 1))
        assertFalse(LitePeople.apkWithinBudget(0))
    }

    @Test
    fun settingsNormalizedToSafeRange() {
        val s = LitePeople.LiteSettings(imageMaxDim = 99_999, imageQuality = 1)
            .normalized()
        assertEquals(4096, s.imageMaxDim)
        assertEquals(30, s.imageQuality)
    }

    @Test
    fun unconfirmedFactNeverSaved() {
        val person = LitePeople.newPerson("Ramesh")!!
        val inferred = LitePeople.Fact("Delhi me rehta hai", false, "inference", now)
        assertNull(LitePeople.addFact(person, inferred))
        val confirmed = LitePeople.Fact("Delhi me rehta hai", true, "user", now)
        val updated = LitePeople.addFact(person, confirmed)
        assertNotNull(updated)
        assertEquals(1, updated!!.facts.size)
        // Duplicate dobara nahi.
        assertEquals(1, LitePeople.addFact(updated, confirmed)!!.facts.size)
        assertNull(
            LitePeople.addFact(person, LitePeople.Fact("  ", true, "user", now))
        )
    }

    @Test
    fun groupFactAlsoNeedsConfirmation() {
        val group = LitePeople.newGroup("Parivar")!!
        assertNull(
            LitePeople.addGroupFact(
                group, LitePeople.Fact("Har ravivaar milte hain", false, "guess", now)
            )
        )
        assertNotNull(
            LitePeople.addGroupFact(
                group, LitePeople.Fact("Har ravivaar milte hain", true, "user", now)
            )
        )
    }

    @Test
    fun contactSeedIsNameOnlyAndDeduped() {
        val existing = listOf(LitePeople.newPerson("Ramesh")!!)
        val seeded = LitePeople.seedFromContactNames(
            existing, listOf("ramesh", "Sita", "  ", "Sita", "A".repeat(100))
        )
        assertEquals(2, seeded.size)
        assertEquals("Sita", seeded[1].name)
        assertTrue(seeded.all { it.facts.isEmpty() && it.groupIds.isEmpty() })
    }

    @Test
    fun personalDataNeverGoesToHub() {
        val person = LitePeople.addFact(
            LitePeople.newPerson("Ramesh")!!,
            LitePeople.Fact("Bhai hai", true, "user", now)
        )!!
        val group = LitePeople.newGroup("Parivar")!!
        assertTrue(LitePeople.hubPayload(listOf(person), listOf(group)).isEmpty())
    }

    @Test
    fun jsonRoundTripKeepsOnlyConfirmedFacts() {
        val person = LitePeople.PersonPage(
            id = "p1", name = "Ramesh",
            facts = listOf(
                LitePeople.Fact("Bhai hai", true, "user", now),
                LitePeople.Fact("Andaza wali baat", false, "inference", now)
            ),
            groupIds = listOf("g1")
        )
        val back = LitePeople.peopleFromJson(LitePeople.peopleToJson(listOf(person)))
        assertEquals(1, back.size)
        assertEquals("Ramesh", back[0].name)
        assertEquals(1, back[0].facts.size)
        assertEquals("Bhai hai", back[0].facts[0].text)
        assertEquals(listOf("g1"), back[0].groupIds)
        val group = LitePeople.GroupPage(
            id = "g1", name = "Parivar", memberIds = listOf("p1"),
            facts = listOf(LitePeople.Fact("Ravivaar milte hain", true, "user", now))
        )
        val gBack = LitePeople.groupsFromJson(LitePeople.groupsToJson(listOf(group)))
        assertEquals(1, gBack.size)
        assertEquals(1, gBack[0].facts.size)
        assertTrue(LitePeople.peopleFromJson("").isEmpty())
    }

    @Test
    fun spokenSummaryIsResultOnly() {
        val line = LitePeople.spokenSummary(3, true)
        assertTrue(line.contains("Lite mode chalu"))
        assertFalse(line.contains("http"))
        assertFalse(line.contains("{"))
    }
}
