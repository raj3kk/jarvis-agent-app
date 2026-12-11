package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.autonomous.skills.commonservices.ServicePatternRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Common-services TOP SLICE — on-device saved entities + watches.
 *
 * A saved entity is something the user asked Jarvis to keep an
 * eye on: a PNR, a train, a parcel AWB, his own vehicle (with
 * insurance/PUC expiry), a bill (biller + due date), a crop/mandi.
 * Local only (dedicated SharedPreferences file, JSON array,
 * PackageStore shape) — PNRs, plates and consumer ids NEVER go
 * to the hub and are never logged. Display code masks them
 * (ServicePatternRegistry.maskTail).
 *
 * Watches ride the existing LocalScheduler: the firing replays a
 * plain-language command through the normal planner chain, so
 * every gate and the speaking rule apply unchanged. No second
 * scheduler is built here.
 *
 * CI-gated (needs a Context) — NOT in the JVM harness. The JSON
 * round-trip seams below are pure and unit-tested.
 */
class CommonServiceStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Insert or refresh one entity (pattern+key is the identity). */
    fun upsert(entity: ServicePatternRegistry.SavedEntity) {
        val all = load().filterNot {
            it.patternId == entity.patternId && it.entityKey == entity.entityKey
        }.toMutableList()
        all.add(0, entity)
        save(all.take(MAX_ENTITIES))
    }

    fun load(): List<ServicePatternRegistry.SavedEntity> =
        parseEntities(prefs.getString(KEY_JSON, "[]") ?: "[]")

    fun find(patternId: String, entityKey: String): ServicePatternRegistry.SavedEntity? =
        load().firstOrNull { it.patternId == patternId && it.entityKey == entityKey }

    fun remove(patternId: String, entityKey: String) {
        save(load().filterNot { it.patternId == patternId && it.entityKey == entityKey })
    }

    private fun save(entities: List<ServicePatternRegistry.SavedEntity>) {
        prefs.edit().putString(KEY_JSON, entitiesToJson(entities)).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_common_services"
        private const val KEY_JSON = "saved_entities_json_v1"
        const val MAX_ENTITIES = 100

        // ---- Pure JSON seams (JVM unit tests) ---------------------------

        fun entitiesToJson(entities: List<ServicePatternRegistry.SavedEntity>): String {
            val arr = JSONArray()
            for (e in entities) {
                arr.put(JSONObject().apply {
                    put("patternId", e.patternId)
                    put("entityKey", e.entityKey)
                    put("label", e.label)
                    put("lastSummary", e.lastSummary.take(300))
                    put("lastCheckedMs", e.lastCheckedMs)
                    put("watchJobId", e.watchJobId)
                    put("expiryMs", e.expiryMs)
                })
            }
            return arr.toString()
        }

        fun parseEntities(raw: String): List<ServicePatternRegistry.SavedEntity> =
            runCatching {
                val arr = JSONArray(raw)
                val out = ArrayList<ServicePatternRegistry.SavedEntity>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val patternId = obj.optString("patternId", "")
                    val entityKey = obj.optString("entityKey", "")
                    if (patternId.isBlank() || entityKey.isBlank()) continue
                    out += ServicePatternRegistry.SavedEntity(
                        patternId = patternId,
                        entityKey = entityKey,
                        label = obj.optString("label", entityKey),
                        lastSummary = obj.optString("lastSummary", ""),
                        lastCheckedMs = obj.optLong("lastCheckedMs", 0L),
                        watchJobId = obj.optString("watchJobId", ""),
                        expiryMs = obj.optLong("expiryMs", 0L)
                    )
                }
                out.sortedByDescending { it.lastCheckedMs }
            }.getOrDefault(emptyList())
    }
}
