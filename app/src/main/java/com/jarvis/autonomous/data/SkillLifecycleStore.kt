package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.SkillLifecycle
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — Mika §11: the persisted trial lifecycle
 * for learned skills.
 *
 * One record per learned skill id: its state (TRIAL / FORMAL /
 * ARCHIVED), its last uses (newest last, capped at 3), and its
 * consecutive-good streak. The engine writes it (LEARN_SKILL
 * records a fresh TRIAL on ExtendedAndVerified; EXECUTE_SKILL
 * records each use outcome); the skill prompt index reads it
 * (archived skills are not offered). Pure JSON over a JarvisStore
 * section — the engine/SkillsClient own the Store IO, this object
 * only encodes, decodes, and transitions.
 */
object SkillLifecycleStore {

    data class Record(
        val state: SkillLifecycle.State,
        val lastUses: List<Boolean>,
        val goodStreak: Int
    )

    data class LifecycleMap(val records: Map<String, Record> = emptyMap()) {
        fun stateOf(skillId: String): SkillLifecycle.State =
            records[skillId]?.state ?: SkillLifecycle.State.FORMAL

        fun isArchived(skillId: String): Boolean =
            stateOf(skillId) == SkillLifecycle.State.ARCHIVED

        fun archivedIds(): Set<String> =
            records.filterValues { it.state == SkillLifecycle.State.ARCHIVED }.keys
    }

    /** A freshly learned skill starts as a TRIAL (never formal on day one). */
    fun recordLearned(map: LifecycleMap, skillId: String): LifecycleMap {
        val id = skillId.trim()
        if (id.isBlank()) return map
        if (map.records.containsKey(id)) return map
        val next = LinkedHashMap(map.records)
        next[id] = Record(SkillLifecycle.State.TRIAL, emptyList(), 0)
        return LifecycleMap(next)
    }

    /** One use outcome for a skill (unknown id = a formal catalog skill — no record kept). */
    fun recordUse(map: LifecycleMap, skillId: String, ok: Boolean): LifecycleMap {
        val id = skillId.trim()
        val record = map.records[id] ?: return map
        val (state, uses, streak) = SkillLifecycle.recordUse(
            record.state, record.lastUses, record.goodStreak, ok
        )
        val next = LinkedHashMap(map.records)
        next[id] = Record(state, uses, streak)
        return LifecycleMap(next)
    }

    /** Encode a map to its Store JSON ("" when empty). */
    fun toJson(map: LifecycleMap): String {
        if (map.records.isEmpty()) return ""
        return JSONObject().apply {
            put("skills", JSONObject().apply {
                for ((id, record) in map.records.toSortedMap()) {
                    put(id, JSONObject().apply {
                        put("state", record.state.name)
                        put("uses", JSONArray().apply {
                            record.lastUses.forEach { put(it) }
                        })
                        put("streak", record.goodStreak)
                    })
                }
            })
        }.toString()
    }

    /** Decode Store JSON back to a map (empty map on blank/malformed — never throws). */
    fun fromJson(json: String?): LifecycleMap {
        if (json.isNullOrBlank()) return LifecycleMap()
        return runCatching {
            val root = JSONObject(json)
            val skills = root.optJSONObject("skills") ?: return LifecycleMap()
            val records = LinkedHashMap<String, Record>()
            val keys = skills.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = skills.optJSONObject(id) ?: continue
                val state = runCatching {
                    SkillLifecycle.State.valueOf(obj.optString("state", "FORMAL"))
                }.getOrDefault(SkillLifecycle.State.FORMAL)
                val uses = ArrayList<Boolean>()
                val arr = obj.optJSONArray("uses")
                if (arr != null) {
                    for (i in 0 until arr.length()) uses.add(arr.optBoolean(i))
                }
                records[id] = Record(state, uses.takeLast(SkillLifecycle.LAST_USES_KEPT), obj.optInt("streak", 0))
            }
            LifecycleMap(records)
        }.getOrDefault(LifecycleMap())
    }
}
