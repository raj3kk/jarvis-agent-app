package com.jarvis.autonomous.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.66.0-PRO (vc 131) — the skill-embedding cache: one cached
 * 384-dim vector per installed skill, in the durable Jarvis
 * Store section [JarvisStore.SEC_SKILL_EMBEDDINGS].
 *
 * WHY A CACHE: the pre-filter's embedding leg needs one vector
 * per skill, but encoding 61 skills per turn (~50 ms each) would
 * add seconds to the already-slow ~21.8 s chain. The vectors are
 * computed ONCE (in the background, after a skills sync) and the
 * turn path encodes only the goal (~30-80 ms, bounded 250 ms)
 * and cosines it against the cache.
 *
 * WHAT IS EMBEDDED: trigger + name + description — the same
 * text the keyword leg matches (minus instructions: a playbook
 * is long, and embedding it would dilute the trigger signal).
 * Version-stamped per skill: a hub edit that bumps a skill's
 * version re-embeds it on the next refresh; a skill the user
 * uninstalled drops out of the cache on the next refresh.
 *
 * FAILURE POSTURE (fail-closed, same as M1 semantic recall):
 * every public read returns a safe default — [load] is an empty
 * map when nothing is cached yet or the section is corrupt, and
 * [refreshAsync] is a no-op when the embedder is not ready (the
 * encode lambda returns null). Until the cache is warm, the
 * pre-filter is keyword-only — keyword recall never waits on the
 * model and never breaks because of it.
 *
 * Threading: [load]/[save] go through the Store lock
 * (setSection) like TaskJournalStore; [refreshAsync] runs on a
 * private Default scope and never blocks the caller. The encode
 * lambda is injected (never a coordinator import here) so this
 * file stays harness-compilable and the caller owns the embedder.
 */
object SkillEmbeddingCache {

    /** The text embedded for one skill (trigger + name + description). */
    fun textForSkill(skill: InstalledSkill): String =
        "${skill.trigger} ${skill.name} ${skill.description}".trim().take(500)

    /** One cached vector: the skill id, the manifest version it was embedded from, the vector. */
    data class CachedSkillEmbedding(
        val skillId: String,
        val version: String,
        val vector: FloatArray
    )

    private val refreshRunning = AtomicBoolean(false)
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** All cached entries (skill id -> version + vector). Empty when nothing is cached or the section is corrupt. Never throws. */
    fun loadEntries(): Map<String, CachedSkillEmbedding> =
        runCatching {
            val root = JarvisStore.getSection(JarvisStore.SEC_SKILL_EMBEDDINGS) as? JSONObject
                ?: return emptyMap()
            val arr = root.optJSONArray("embeddings") ?: return emptyMap()
            val out = LinkedHashMap<String, CachedSkillEmbedding>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                val vecArr = obj.optJSONArray("vector") ?: continue
                if (vecArr.length() != SemanticMemoryPolicy.MODEL_DIM) continue
                val vec = FloatArray(vecArr.length())
                var bad = false
                for (j in 0 until vecArr.length()) {
                    vec[j] = vecArr.optDouble(j, Double.NaN).toFloat()
                    if (vec[j].isNaN()) {
                        bad = true
                        break
                    }
                }
                if (!bad) out[id] = CachedSkillEmbedding(id, obj.optString("version", ""), vec)
            }
            out
        }.getOrDefault(emptyMap())

    /** All cached vectors (skill id -> vector). Empty when nothing is cached or the section is corrupt. Never throws. */
    fun load(): Map<String, FloatArray> =
        loadEntries().mapValues { (_, entry) -> entry.vector }

    /** Persist [vectors] (skill id -> version + vector). False when the Store is not loaded or the flush failed. */
    fun save(vectors: Map<String, CachedSkillEmbedding>): Boolean =
        runCatching {
            val root = JSONObject().apply {
                put("embeddings", JSONArray().apply {
                    for ((_, entry) in vectors) {
                        put(JSONObject().apply {
                            put("id", entry.skillId)
                            put("version", entry.version)
                            put("vector", JSONArray().apply {
                                for (f in entry.vector) put(f.toDouble())
                            })
                        })
                    }
                })
                put("updatedAtMs", System.currentTimeMillis())
            }
            JarvisStore.setSection(JarvisStore.SEC_SKILL_EMBEDDINGS, root)
        }.getOrDefault(false)

    /**
     * Background refresh: embed every installed skill that is
     * missing from the cache or whose manifest version changed,
     * and drop cached entries for skills no longer installed.
     * [encode] is the embedder call (null = not ready — that
     * skill is skipped and retried on the next refresh). One
     * Store flush at the end, only when something changed.
     * Never throws; a run already in progress is not started twice.
     */
    fun refreshAsync(
        skills: List<InstalledSkill>,
        encode: (String) -> FloatArray?
    ) {
        // An empty skill list means the snapshot was not ready —
        // never wipe the cache on it (an empty refresh would
        // delete every cached vector).
        if (skills.isEmpty()) return
        if (!refreshRunning.compareAndSet(false, true)) return
        refreshScope.launch {
            try {
                runCatching {
                    val entries = loadEntries()
                    val wanted = skills.associate { it.id to it }
                    val next = LinkedHashMap<String, CachedSkillEmbedding>()
                    var changed = false
                    for ((id, skill) in wanted) {
                        val cachedEntry = entries[id]
                        if (cachedEntry != null && cachedEntry.version == skill.version) {
                            next[id] = cachedEntry
                            continue
                        }
                        val vec = encode(textForSkill(skill))
                        if (vec == null || vec.size != SemanticMemoryPolicy.MODEL_DIM) {
                            // Embed failed (model not ready) — keep
                            // the old vector when one exists. A failed
                            // re-embed must never drop a usable vector.
                            cachedEntry?.let { next[id] = it }
                            continue
                        }
                        next[id] = CachedSkillEmbedding(id, skill.version, vec)
                        changed = true
                    }
                    if (next.size != entries.size) changed = true
                    if (changed) save(next)
                }
            } finally {
                refreshRunning.set(false)
            }
        }
    }
}
