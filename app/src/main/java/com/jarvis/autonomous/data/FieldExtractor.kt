package com.jarvis.autonomous.data

import org.json.JSONArray

/**
 * 1.45.0 (M2, FieldStore) — FieldExtractor: turn document text into
 * remembered (name, value) fields, on ingest.
 *
 * Three legs, in priority order:
 * 1. Structured — [DocRedactor.extractStructuredIdentifiers] reuses
 *    DocRedactor's F4 patterns (phone, email, Aadhaar, PAN, GSTIN,
 *    UPI, IFSC, card, account number, Udyam). The patterns live in
 *    exactly one place (DocRedactor); this file only maps the kind
 *    to a canonical field name. Secrets (OTP / password / PIN / CVV)
 *    are deliberately NOT extracted — DocRedactor has no extractor
 *    for them, and the store refuses them too.
 * 2. Labeled — generic `Label: value` lines, but ONLY for allowlisted
 *    labels ([FieldFillPolicy.canonicalName]): "Name: Priyadarshi",
 *    "DOB: 12 Jan 1990", "Address: ...". A line whose label is not a
 *    known field is ignored, so prose ("Note: blah") never becomes
 *    a garbage field.
 * 3. LLM — [parseLlmFieldsJson] parses the cloud model's reply
 *    (LlmClient.extractFieldsFromText); called only when legs 1+2
 *    found nothing. The parser is strict about names (allowlist)
 *    and values (1..200 chars, no secrets); a malformed reply
 *    returns an empty list, never throws.
 *
 * Every extracted field records its source doc + character offset
 * (provable: the value can be found again in the doc at that offset).
 * First hit wins per name (structured before labeled before LLM).
 *
 * Pure: no Android, no I/O — unit-tested on the JVM harness.
 */
object FieldExtractor {

    const val KIND_STRUCTURED = "structured"
    const val KIND_LABELED = "labeled"
    const val KIND_LLM = "llm"

    const val MAX_EXTRACTED_FIELDS = 50
    const val MAX_LABEL_VALUE_CHARS = 200
    const val MAX_LABEL_VALUE_WORDS = 15

    data class ExtractedField(
        val name: String,
        val value: String,
        val sourceDocId: String,
        val offset: Int,
        val kind: String
    )

    /** The only field names the LLM leg may return (prompt + parser). */
    val LLM_ALLOWED_NAMES: List<String> =
        FieldFillPolicy.CANONICAL_NAMES.sorted()

    /** `Label: value` / `Label - value` / `Label = value` on one line. */
    private val LABELED_LINE = Regex(
        "^([^:\\n]{2,40}?)\\s*[:=\\-]\\s*(.+?)\\s*$"
    )

    private val PLACEHOLDER_VALUES = setOf(
        "n/a", "na", "-", "--", "null", "none", "nil", "n.a."
    )

    /** Structured kind (DocRedactor) -> canonical field name. */
    private fun structuredKindToName(kind: String): String = when (kind) {
        "account" -> "account number"
        else -> kind // phone, email, aadhaar, pan, gstin, upi, ifsc, card, udyam
    }

    /** All three legs (1+2 here; leg 3 is [parseLlmFieldsJson]).
     *  Returns at most [MAX_EXTRACTED_FIELDS] fields, first hit per
     *  name wins. Never throws. */
    fun extract(text: String, sourceDocId: String): List<ExtractedField> {
        if (text.isBlank()) return emptyList()
        return runCatching {
            val out = ArrayList<ExtractedField>()
            val seen = HashSet<String>()
            // Leg 1 — structured identifiers (DocRedactor patterns).
            for (hit in DocRedactor.extractStructuredIdentifiers(text)) {
                val name = structuredKindToName(hit.kind)
                if (name !in FieldFillPolicy.CANONICAL_NAMES) continue
                if (!seen.add(name)) continue
                val value = hit.value.trim()
                if (value.isEmpty() || value.length > MAX_LABEL_VALUE_CHARS) continue
                out.add(
                    ExtractedField(name, value, sourceDocId, hit.offset, KIND_STRUCTURED)
                )
            }
            // Leg 2 — generic Label: value lines (allowlisted labels only).
            for (line in text.lines()) {
                if (out.size >= MAX_EXTRACTED_FIELDS) break
                val match = LABELED_LINE.find(line.trim()) ?: continue
                val rawLabel = match.groupValues[1]
                val rawValue = match.groupValues[2]
                if (FieldFillPolicy.isSecretLabel(rawLabel)) continue
                val name = FieldFillPolicy.canonicalName(rawLabel) ?: continue
                if (!seen.add(name)) continue
                val value = rawValue.trim()
                if (!isPlausibleLabelValue(value)) continue
                val offset = text.indexOf(line.trim())
                out.add(
                    ExtractedField(name, value, sourceDocId, offset, KIND_LABELED)
                )
            }
            out.take(MAX_EXTRACTED_FIELDS)
        }.getOrDefault(emptyList())
    }

    /** Leg 3 — parse the LLM's JSON reply into fields. The reply must
     *  be a JSON array of {"name","value"} objects; anything else
     *  (prose, fences, malformed JSON) yields an empty list. Names
     *  must be allowlisted, values 1..200 chars, no secrets. */
    fun parseLlmFieldsJson(raw: String, sourceDocId: String): List<ExtractedField> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            var text = raw.trim()
            // Strip markdown fences if the model added them.
            text = text.removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            val start = text.indexOf('[')
            val end = text.lastIndexOf(']')
            if (start < 0 || end <= start) return emptyList()
            val arr = JSONArray(text.substring(start, end + 1))
            val out = ArrayList<ExtractedField>()
            val seen = HashSet<String>()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_EXTRACTED_FIELDS) break
                val obj = arr.optJSONObject(i) ?: continue
                val rawName = obj.optString("name", "")
                val rawValue = obj.optString("value", "")
                if (FieldFillPolicy.isSecretLabel(rawName)) continue
                val name = FieldFillPolicy.canonicalName(rawName) ?: continue
                if (!seen.add(name)) continue
                val value = rawValue.trim()
                if (value.isEmpty() || value.length > MAX_LABEL_VALUE_CHARS) continue
                out.add(ExtractedField(name, value, sourceDocId, -1, KIND_LLM))
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun isPlausibleLabelValue(value: String): Boolean {
        if (value.isEmpty() || value.length > MAX_LABEL_VALUE_CHARS) return false
        if (value.lowercase() in PLACEHOLDER_VALUES) return false
        val words = value.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size > MAX_LABEL_VALUE_WORDS) return false
        return true
    }
}
