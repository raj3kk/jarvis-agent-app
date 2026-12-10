package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 1.45.0 (M2, FieldStore) — the structured field store.
 *
 * "See once → remember → fill later", deterministically: when Jarvis
 * sees a document / image / screen once, FieldExtractor pulls the
 * (name, value) details out of the text and they land here; when a
 * form is filled later, the value comes from this store, not from a
 * model guess.
 *
 * PRIVACY — F4 (CEO decision 2026-12-05), hard boundary, reviewable
 * in one grep: this file imports NO networking — no OkHttp, no
 * java.net.URL, no HttpURLConnection. The store is ON-DEVICE ONLY:
 * it is never hub-synced, never backed up to the hub, never enters
 * a training payload. Fields are exactly the structured identifiers
 * F4 redacts from hub push (DocRedactor) — a field store that synced
 * would defeat F4. A field value is never spoken aloud unless the
 * user asked for that exact field. Secrets (OTP / password / PIN /
 * CVV) are refused at save time ([FieldFillPolicy.isSecretLabel]).
 *
 * Storage: app-private `filesDir/fields.json` (one JSON object,
 * schemaVersion 1) + a Jarvis Store mirror ([JarvisStore.SEC_FIELDS],
 * same shape as the docs-index mirror — the Store copy is the
 * restore source). Same atomic tmp+rename writes and fail-closed
 * parsing as AgentPlanStore / DocumentMemoryStore. Every public
 * call reads from disk (no in-memory cache), so the engine instance
 * and the UI instance always see the same data. All I/O must be
 * called off the main thread (Dispatchers.IO).
 *
 * Precedence: a CONFIRMED field (user-typed via HUD detail-fill, or
 * corrected once by the user) wins over re-extraction — an extracted
 * save never overwrites a confirmed record. A confirmed save always
 * overwrites. Fields survive their source doc being deleted or
 * FIFO-evicted (the value was seen once; the doc's id stays in the
 * record as provenance).
 */
data class FieldRecord(
    val name: String,
    val value: String,
    val source: String, // hud-detail | hud-upload | hud-screen | pasted | pdf | image | link | voice | doc-confirm
    val sourceDocId: String, // "" when no doc (HUD detail-fill)
    val sourceOffset: Int, // char offset in the source doc, -1 when none
    val updatedAtMs: Long,
    val confirmed: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", 1)
        put("name", name)
        put("value", value)
        put("source", source)
        put("sourceDocId", sourceDocId)
        put("sourceOffset", sourceOffset)
        put("updatedAtMs", updatedAtMs)
        put("confirmed", confirmed)
    }

    companion object {
        /** Fail-closed: unknown schema version or any parse problem
         *  returns null (the field is skipped, never a crash). */
        fun fromJson(obj: JSONObject): FieldRecord? {
            return try {
                if (obj.optInt("schemaVersion", -1) != 1) return null
                // Canonical key when the label has one ("PIN code" →
                // "pincode"), so a record saved under an alias loads
                // under the same key it is looked up by.
                val rawName = obj.optString("name", "")
                val name = FieldFillPolicy.canonicalName(rawName)
                    ?: FieldFillPolicy.normalizeLabel(rawName)
                val value = obj.optString("value", "").trim()
                if (name.isBlank() || value.isBlank()) return null
                FieldRecord(
                    name = name,
                    value = value,
                    source = obj.optString("source", "pasted").ifBlank { "pasted" }.take(20),
                    sourceDocId = obj.optString("sourceDocId", ""),
                    sourceOffset = obj.optInt("sourceOffset", -1),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    confirmed = obj.optBoolean("confirmed", false)
                )
            } catch (e: Exception) {
                null
            }
        }

        fun fromJsonString(raw: String): FieldRecord? {
            return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
        }
    }
}

/** Minimal storage seam so unit tests run without Android: the file
 *  implementation lives in [FileFieldStorage]; tests supply an
 *  in-memory one. Values are raw JSON strings; the store owns parsing. */
interface FieldStorage {
    fun readRaw(): String?
    fun writeRaw(json: String): Boolean
}

/** File-backed storage: `filesDir/fields.json`. Writes are atomic
 *  (tmp file + rename); a failed write leaves the previous file
 *  untouched. */
class FileFieldStorage(context: Context) : FieldStorage {

    private val file: File = File(context.applicationContext.filesDir, "fields.json")

    override fun readRaw(): String? {
        if (!file.isFile) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    override fun writeRaw(json: String): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                // renameTo can fail across filesystems; fall back to a
                // direct overwrite only after the tmp write succeeded.
                file.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
    }
}

class FieldStore(private val storage: FieldStorage) {

    private val lock = Any()

    /**
     * Save one field. Returns false when the name/value is invalid
     * (blank, over-long, secret label) or when an EXTRACTED save
     * would overwrite a CONFIRMED record (the user's correction
     * wins — the caller learns the save did not land). A confirmed
     * save always overwrites. Same value + same confirmed flag is a
     * no-op that returns true. The record is keyed by its CANONICAL
     * name when the label has one ("PIN code" and "pincode" are the
     * same field); a label with no canonical name keeps its
     * normalised form as the key.
     */
    fun saveField(
        rawName: String,
        rawValue: String,
        source: String,
        sourceDocId: String = "",
        sourceOffset: Int = -1,
        confirmed: Boolean = false
    ): Boolean {
        val name = FieldFillPolicy.canonicalName(rawName)
            ?: FieldFillPolicy.normalizeLabel(rawName)
        val value = rawValue.trim()
        if (!FieldFillPolicy.isValidFieldName(rawName)) return false
        if (!FieldFillPolicy.isValidFieldValue(rawValue)) return false
        val cleanSource = source.trim().ifBlank { "pasted" }.take(20)
        synchronized(lock) {
            val fields = loadLocked()
            if (fields.size >= FieldFillPolicy.MAX_FIELDS &&
                !fields.containsKey(name)
            ) return false
            val existing = fields[name]
            if (existing != null && existing.confirmed && !confirmed) return false
            if (existing != null && existing.value == value &&
                existing.confirmed == confirmed
            ) return true
            fields[name] = FieldRecord(
                name = name,
                value = value,
                source = cleanSource,
                sourceDocId = sourceDocId.take(64),
                sourceOffset = sourceOffset,
                updatedAtMs = System.currentTimeMillis(),
                confirmed = confirmed
            )
            return saveLocked(fields)
        }
    }

    /**
     * HUD detail-fill contract (M2 §4): a typed detail is a FIELD,
     * not a document — it writes straight here, no doc round-trip.
     * Always confirmed (the user typed it), source "hud-detail".
     * The 1.38.0 HUD calls this; the Memory tab's detail card does too.
     */
    fun saveDetailField(rawName: String, rawValue: String): Boolean =
        saveField(rawName, rawValue, source = "hud-detail", confirmed = true)

    /** Save a batch of extracted fields (confirmed=false). Returns
     *  how many landed (confirmed records and invalid entries are
     *  skipped, never overwritten). */
    fun saveExtracted(
        fields: List<FieldExtractor.ExtractedField>,
        source: String
    ): Int {
        var saved = 0
        for (field in fields) {
            if (saveField(
                    rawName = field.name,
                    rawValue = field.value,
                    source = source,
                    sourceDocId = field.sourceDocId,
                    sourceOffset = field.offset,
                    confirmed = false
                )
            ) saved++
        }
        return saved
    }

    /** Deterministic lookup by form label / field name: exact /
     *  alias first, then longest-contained-canonical fallback
     *  ([FieldFillPolicy.resolveCanonicalName]). Null on no hit. */
    fun lookup(match: String): FieldRecord? {
        val canonical = FieldFillPolicy.resolveCanonicalName(match) ?: return null
        return getField(canonical)
    }

    fun getField(rawName: String): FieldRecord? {
        val name = FieldFillPolicy.canonicalName(rawName)
            ?: FieldFillPolicy.normalizeLabel(rawName)
        if (name.isEmpty()) return null
        synchronized(lock) {
            return loadLocked()[name]
        }
    }

    /** All fields, most recently updated first. */
    fun listFields(): List<FieldRecord> {
        synchronized(lock) {
            return loadLocked().values.sortedByDescending { it.updatedAtMs }
        }
    }

    fun deleteField(rawName: String): Boolean {
        val name = FieldFillPolicy.canonicalName(rawName)
            ?: FieldFillPolicy.normalizeLabel(rawName)
        if (name.isEmpty()) return false
        synchronized(lock) {
            val fields = loadLocked()
            if (fields.remove(name) == null) return false
            return saveLocked(fields)
        }
    }

    fun count(): Int {
        synchronized(lock) {
            return loadLocked().size
        }
    }

    // ---- Persistence (private — all callers hold [lock]) ----

    private fun loadLocked(): MutableMap<String, FieldRecord> {
        val raw = storage.readRaw() ?: return HashMap()
        return runCatching {
            val obj = JSONObject(raw)
            if (obj.optInt("schemaVersion", -1) != 1) return HashMap()
            val fieldsObj = obj.optJSONObject("fields") ?: return HashMap()
            val out = HashMap<String, FieldRecord>()
            for (key in fieldsObj.keys().asSequence().toList()) {
                val record = fieldsObj.optJSONObject(key)?.let {
                    FieldRecord.fromJson(it)
                } ?: continue
                out[record.name] = record
            }
            out
        }.getOrDefault(HashMap())
    }

    private fun saveLocked(fields: Map<String, FieldRecord>): Boolean {
        val obj = JSONObject()
        obj.put("schemaVersion", 1)
        val fieldsObj = JSONObject()
        for ((name, record) in fields) {
            fieldsObj.put(name, record.toJson())
        }
        obj.put("fields", fieldsObj)
        val ok = storage.writeRaw(obj.toString())
        // Mirror into the Jarvis Store (same shape as the docs-index
        // mirror — the Store copy is the restore source). Best-effort.
        if (ok && JarvisStore.isMigrated()) {
            runCatching {
                JarvisStore.setSection(JarvisStore.SEC_FIELDS, obj)
            }
        }
        return ok
    }
}
