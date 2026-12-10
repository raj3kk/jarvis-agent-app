package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.SkillLifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.65.0 — SkillLifecycleStore: trial lifecycle persistence (round-trip + transitions). */
class SkillLifecycleStoreTest {

    @Test
    fun `empty json reads as an empty map`() {
        val map = SkillLifecycleStore.fromJson(null)
        assertTrue(map.records.isEmpty())
        assertFalse(map.isArchived("anything"))
        assertEquals(SkillLifecycle.State.FORMAL, map.stateOf("unknown-skill"))
    }

    @Test
    fun `garbage json reads as an empty map`() {
        assertTrue(SkillLifecycleStore.fromJson("{not json").records.isEmpty())
    }

    @Test
    fun `a learned skill starts as TRIAL and round-trips`() {
        val map = SkillLifecycleStore.recordLearned(SkillLifecycleStore.LifecycleMap(), "skill-1")
        assertEquals(SkillLifecycle.State.TRIAL, map.stateOf("skill-1"))
        val json = SkillLifecycleStore.toJson(map)
        val back = SkillLifecycleStore.fromJson(json)
        assertEquals(SkillLifecycle.State.TRIAL, back.stateOf("skill-1"))
        assertTrue(back.records.containsKey("skill-1"))
    }

    @Test
    fun `recording a use on an unknown skill keeps no record`() {
        val map = SkillLifecycleStore.recordUse(SkillLifecycleStore.LifecycleMap(), "catalog-skill", true)
        assertTrue(map.records.isEmpty())
    }

    @Test
    fun `two bad of last three archive the trial skill`() {
        var map = SkillLifecycleStore.recordLearned(SkillLifecycleStore.LifecycleMap(), "skill-1")
        map = SkillLifecycleStore.recordUse(map, "skill-1", true)
        map = SkillLifecycleStore.recordUse(map, "skill-1", false)
        map = SkillLifecycleStore.recordUse(map, "skill-1", false)
        assertTrue(map.isArchived("skill-1"))
        assertEquals(setOf("skill-1"), map.archivedIds())
    }

    @Test
    fun `three good uses promote the trial to formal`() {
        var map = SkillLifecycleStore.recordLearned(SkillLifecycleStore.LifecycleMap(), "skill-1")
        repeat(3) { map = SkillLifecycleStore.recordUse(map, "skill-1", true) }
        assertEquals(SkillLifecycle.State.FORMAL, map.stateOf("skill-1"))
        assertFalse(map.isArchived("skill-1"))
    }

    @Test
    fun `recording the same learned skill twice keeps the first record`() {
        var map = SkillLifecycleStore.recordLearned(SkillLifecycleStore.LifecycleMap(), "skill-1")
        map = SkillLifecycleStore.recordUse(map, "skill-1", true)
        val again = SkillLifecycleStore.recordLearned(map, "skill-1")
        assertEquals(1, again.records["skill-1"]?.lastUses?.size)
    }
}
