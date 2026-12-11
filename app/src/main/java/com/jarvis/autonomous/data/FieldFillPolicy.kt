package com.jarvis.autonomous.data

/**
 * 1.45.0 (M2, FieldStore) — pure policy for remembered fields.
 *
 * A "field" is one remembered detail: (name, value) — e.g.
 * ("phone", "98765 43210") or ("email", "a@b.c"). The FieldStore
 * holds them on-device only (never hub-synced — F4); this file owns
 * the name rules every reader and writer shares, so a label the
 * extractor saves ("Mobile No") is the same field a form lookup
 * asks for ("mobile number") and the fill resolver substitutes.
 *
 * Rules:
 * - Names are normalised (lowercase, single spaces, no trailing
 *   ':' / '.') and folded through [ALIASES] to one canonical name.
 * - Extraction only saves allowlisted canonical names ([canonicalName]
 *   returns null for anything else) — a free-form "Label: value" line
 *   in a doc never becomes a garbage field. An explicit user save
 *   (HUD detail-fill) may use any reasonable name.
 * - [resolveCanonicalName] is the LOOKUP rule (exact/alias first,
 *   then longest-contained-alias, then longest-contained-canonical,
 *   all word-boundary — so "Enter your email address" still finds
 *   the "email" field and "address" never steals it).
 * - Secrets are never fields: [isSecretLabel] refuses OTP / password /
 *   PIN / CVV labels. "PIN code" is the postal pincode, not a secret
 *   (same guard as DocRedactor's PIN pattern).
 * - Resolution (fill time, Samajhdar P2): the remembered value
 *   wins — confirmed or extracted — UNLESS the model's value
 *   appears verbatim in the user's current turn (the user just
 *   gave a fresher value in chat; that one stands). A blank model
 *   value always resolves from memory. Before P2 an extracted
 *   field lost to any non-blank model value, so a hallucinated
 *   email beat the remembered one.
 *
 * Pure: no Android, no I/O — unit-tested on the JVM harness.
 */
object FieldFillPolicy {

    const val MAX_FIELD_NAME_CHARS = 80
    const val MAX_FIELD_VALUE_CHARS = 500
    const val MAX_FIELDS = 200

    /** Normalised label -> canonical field name. */
    val ALIASES: Map<String, String> = mapOf(
        "naam" to "name",
        "full name" to "name",
        "your name" to "name",
        "person name" to "name",
        "mobile" to "phone",
        "mobile number" to "phone",
        "mobile no" to "phone",
        "contact" to "phone",
        "contact number" to "phone",
        "phone number" to "phone",
        "phone no" to "phone",
        "telephone" to "phone",
        "tel" to "phone",
        "your phone" to "phone",
        "your mobile" to "phone",
        "whatsapp number" to "phone",
        "email id" to "email",
        "e-mail" to "email",
        "e mail" to "email",
        "mail id" to "email",
        "your email" to "email",
        "email address" to "email",
        "janm tithi" to "dob",
        "date of birth" to "dob",
        "birth date" to "dob",
        "d.o.b" to "dob",
        "pata" to "address",
        "home address" to "address",
        "postal address" to "address",
        "pin code" to "pincode",
        "postal code" to "pincode",
        "zip code" to "pincode",
        "zip" to "pincode",
        "account no" to "account number",
        "a/c no" to "account number",
        "a/c number" to "account number",
        "acc no" to "account number",
        "bank account" to "account number",
        "father's name" to "father name",
        "pitaji ka naam" to "father name",
        "mother's name" to "mother name",
        "company name" to "company",
        "organization" to "company",
        "organisation" to "company",
        "job title" to "designation",
        "post" to "designation",
        "sheher" to "city",
        "rajya" to "state",
        "desh" to "country",
        "aadhar" to "aadhaar",
        "aadhaar number" to "aadhaar",
        "aadhar number" to "aadhaar",
        "aadhaar no" to "aadhaar",
        "pan number" to "pan",
        "pan card" to "pan",
        "gst number" to "gstin",
        "gst no" to "gstin",
        "gstin number" to "gstin",
        "upi id" to "upi",
        "upi address" to "upi",
        "ifsc code" to "ifsc",
        "udyam number" to "udyam",
        "card number" to "card",
        "credit card" to "card",
        "debit card" to "card",
        "passport number" to "passport",
        "driving licence" to "driving licence",
        "license number" to "driving licence",
        "voter id" to "voter id",
        "employee id" to "employee id",
        // Cafe 1 aliases (Hindi/romanised portal labels).
        "gaon" to "village", "prakhand" to "block",
        "jila" to "district", "jaati" to "caste",
        "shreni" to "category", "salana aay" to "annual income",
        "pati ka naam" to "spouse name", "patni ka naam" to "spouse name"
    )

    /** Every name extraction may produce (and the LLM may return). */
    val CANONICAL_NAMES: Set<String> = setOf(
        "name", "phone", "email", "dob", "address", "city", "state",
        "pincode", "country", "company", "designation", "father name",
        "mother name", "account number", "pan", "aadhaar", "gstin",
        "upi", "ifsc", "card", "udyam", "blood group", "gender",
        "nationality", "passport", "driving licence", "voter id",
        "employee id",
        // Cafe 1: RTPS/scholarship jurisdiction + family fields.
        "village", "block", "tehsil", "district", "caste", "category",
        "annual income", "spouse name", "school/college", "course"
    )

    /** Lowercase, single spaces, underscores to spaces, no trailing
     *  ':' / '.' / quotes. */
    fun normalizeLabel(raw: String): String {
        var out = raw.trim().lowercase()
        out = out.replace('_', ' ')
        out = out.replace(Regex("\\s+"), " ")
        out = out.trim(':', '.', '"', '\'')
        return out.trim()
    }

    /** Canonical name for EXTRACTION (strict allowlist): null when
     *  the label is not a known field — the label is not extracted. */
    fun canonicalName(raw: String): String? {
        val norm = normalizeLabel(raw)
        if (norm.isEmpty()) return null
        ALIASES[norm]?.let { return it }
        return if (norm in CANONICAL_NAMES) norm else null
    }

    /** Canonical name for LOOKUP (lenient): exact/alias first, then
     *  the longest alias contained as whole words ("Enter your email
     *  address" contains the alias "email address" → "email"; the
     *  alias leg must run BEFORE the canonical leg, or "address"
     *  would steal "email address" — it is longer than "email"),
     *  then the longest canonical name contained as whole words.
     *  The alias "post" is excluded from the contained leg: it is a
     *  common English word ("post code", "post office") and must only
     *  match exactly. Null when nothing matches. */
    fun resolveCanonicalName(raw: String): String? {
        val norm = normalizeLabel(raw)
        if (norm.isEmpty()) return null
        ALIASES[norm]?.let { return it }
        if (norm in CANONICAL_NAMES) return norm
        fun containsWord(text: String, phrase: String): Boolean =
            Regex("\\b" + Regex.escape(phrase) + "\\b").containsMatchIn(text)
        for ((alias, canonical) in ALIASES.entries.sortedByDescending { it.key.length }) {
            if (alias == "post") continue
            if (containsWord(norm, alias)) return canonical
        }
        var best: String? = null
        for (candidate in CANONICAL_NAMES.sortedByDescending { it.length }) {
            if (containsWord(norm, candidate)) {
                best = candidate
                break
            }
        }
        return best
    }

    /** True when the label names a secret that must never become a
     *  field (and never be filled from memory). "PIN code" is the
     *  postal pincode — explicitly NOT a secret. */
    fun isSecretLabel(raw: String): Boolean {
        val norm = normalizeLabel(raw)
        if (norm.isEmpty()) return false
        if (norm.contains("pin code") || norm == "pincode") return false
        if (norm.contains("otp")) return true
        if (norm.contains("password") || norm.contains("passwd") ||
            norm.contains("pwd") || norm.contains("passcode")
        ) return true
        if (norm.contains("cvv")) return true
        if (norm.contains("secret")) return true
        if (Regex("\\bpin\\b").containsMatchIn(norm)) return true
        return false
    }

    fun isValidFieldName(raw: String): Boolean {
        val norm = normalizeLabel(raw)
        return norm.isNotEmpty() && norm.length <= MAX_FIELD_NAME_CHARS &&
            !isSecretLabel(raw)
    }

    fun isValidFieldValue(raw: String): Boolean {
        val value = raw.trim()
        return value.isNotEmpty() && value.length <= MAX_FIELD_VALUE_CHARS
    }

    // ---- Fill resolution -----------------------------------------

    data class FieldInput(val match: String, val value: String)

    data class ResolvedField(
        val match: String,
        val value: String,
        val fromMemory: Boolean
    )

    data class FillResolution(
        val fields: List<ResolvedField>,
        val fromMemoryCount: Int,
        val fromMemoryNames: List<String>
    )

    /**
     * Resolve one fill_form's fields against the store ([lookup] is
     * FieldStore.lookup, by match label). A hit fills deterministically
     * per the confirmed/blank/same rules in the class doc; a miss (or
     * a secret label) keeps the model's value. Never throws — a
     * lookup failure keeps the original value.
     */
    fun resolveFillFields(
        fields: List<FieldInput>,
        currentUserTurn: String = "",
        lookup: (String) -> FieldRecord?
    ): FillResolution {
        val resolved = ArrayList<ResolvedField>()
        val fromMemoryNames = ArrayList<String>()
        for (field in fields) {
            val record = if (isSecretLabel(field.match)) null
            else runCatching { lookup(field.match) }.getOrNull()
            if (record == null) {
                resolved.add(ResolvedField(field.match, field.value, false))
                continue
            }
            val freshFromUser = field.value.isNotBlank() &&
                currentUserTurn.contains(field.value)
            val useStored = !freshFromUser
            if (useStored) {
                resolved.add(ResolvedField(field.match, record.value, true))
                fromMemoryNames.add(record.name)
            } else {
                resolved.add(ResolvedField(field.match, field.value, false))
            }
        }
        return FillResolution(
            fields = resolved,
            fromMemoryCount = fromMemoryNames.size,
            fromMemoryNames = fromMemoryNames
        )
    }

    /**
     * The "Yaad se" block the browser-agent loop appends to the page
     * context: the remembered values for this page's form labels, so
     * the model fills with them (and the job engine then corrects
     * them deterministically). "" when nothing was remembered.
     * [pairs] are (display label, remembered value or null).
     */
    fun rememberedDetailsBlock(pairs: List<Pair<String, String?>>): String {
        val hits = pairs.mapNotNull { (label, value) ->
            val v = value?.trim().orEmpty()
            if (v.isEmpty()) null else label.trim() to v
        }.distinctBy { it.first.lowercase() }.take(10)
        if (hits.isEmpty()) return ""
        return buildString {
            appendLine("--- Yaad se (remembered details) ---")
            appendLine(
                "Ye details user ne pehle batayi / dikhayi thi — " +
                    "form bharte waqt inhi values ka istemal karo:"
            )
            for ((label, value) in hits) {
                appendLine("$label: ${value.take(100)}")
            }
        }.trimEnd()
    }
}
