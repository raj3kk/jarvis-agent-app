package com.jarvis.autonomous.cafe

import org.json.JSONArray
import org.json.JSONObject

/**
 * Cafe 1 (CSC-on-phone) — case model.
 *
 * One case = one person + one service. Person separation is
 * structural: every field, attachment, park step and audit event
 * lives inside exactly one case, and every case names its person.
 * Identifier values live only inside the encrypted case store
 * (CafeCaseStore) — never in chat, memory, hub sync, logs, or
 * spoken output. Audit events carry no identifier values
 * (enforced by [CafeRedaction] on every write).
 */
enum class CafeRelation { SELF, FAMILY, OTHER }

enum class CafeStatus {
    INTAKE, DOCS_NEEDED, READY, FILLING,
    PARKED_OTP, PARKED_CAPTCHA, PARKED_PAYMENT,
    PARKED_DECLARATION, PARKED_FACE_AUTH, PARKED_LOGIN,
    SUBMITTED, STATUS_CHECKING, QUERY_RAISED,
    READY_DOWNLOAD, DONE, CLOSED, REJECTED
}

enum class CafeParkKind { OTP, CAPTCHA, PAYMENT, DECLARATION, FACE_AUTH, LOGIN, DOCS }

data class CafeConsent(
    val personId: String,
    val serviceId: String,
    /** Scope text version the person agreed to. */
    val scopeVersion: Int = 1,
    /** How consent was taken: person present, tap + spoken yes. */
    val method: String = "person-present",
    val grantedAtMs: Long,
    val expiresAtMs: Long,
    val revokedAtMs: Long = 0L,
    /** Person explicitly asked Jarvis to remember their details. */
    val rememberDetails: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("personId", personId); put("serviceId", serviceId)
        put("scopeVersion", scopeVersion); put("method", method)
        put("grantedAtMs", grantedAtMs); put("expiresAtMs", expiresAtMs)
        put("revokedAtMs", revokedAtMs); put("rememberDetails", rememberDetails)
    }

    companion object {
        fun fromJson(o: JSONObject): CafeConsent = CafeConsent(
            personId = o.optString("personId"),
            serviceId = o.optString("serviceId"),
            scopeVersion = o.optInt("scopeVersion", 1),
            method = o.optString("method", "person-present"),
            grantedAtMs = o.optLong("grantedAtMs"),
            expiresAtMs = o.optLong("expiresAtMs"),
            revokedAtMs = o.optLong("revokedAtMs"),
            rememberDetails = o.optBoolean("rememberDetails", false)
        )
    }
}

data class CafePendingStep(
    val kind: CafeParkKind,
    val personId: String,
    val portalHost: String,
    /** Exact step in plain Hinglish, e.g. "Aadhaar OTP daalna hai". */
    val detail: String,
    val sinceMs: Long,
    val resumeUrl: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.name); put("personId", personId)
        put("portalHost", portalHost); put("detail", detail)
        put("sinceMs", sinceMs); put("resumeUrl", resumeUrl)
    }

    companion object {
        fun fromJson(o: JSONObject): CafePendingStep = CafePendingStep(
            kind = runCatching { CafeParkKind.valueOf(o.optString("kind")) }
                .getOrDefault(CafeParkKind.DOCS),
            personId = o.optString("personId"),
            portalHost = o.optString("portalHost"),
            detail = o.optString("detail"),
            sinceMs = o.optLong("sinceMs"),
            resumeUrl = o.optString("resumeUrl")
        )
    }
}

data class CafeAuditEvent(val atMs: Long, val event: String) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("atMs", atMs); put("event", event)
    }

    companion object {
        fun fromJson(o: JSONObject): CafeAuditEvent =
            CafeAuditEvent(o.optLong("atMs"), o.optString("event"))
    }
}

data class CafeCase(
    val caseId: String,
    val personId: String,
    val personDisplayName: String,
    val relation: CafeRelation,
    val serviceId: String,
    /** Certificate/scholarship variant, e.g. "residence", "caste". */
    val variant: String = "",
    val portalHost: String = "",
    val status: CafeStatus = CafeStatus.INTAKE,
    val consent: CafeConsent? = null,
    /** Canonical field name -> value. Encrypted at rest; TTL-purged. */
    val fields: Map<String, String> = emptyMap(),
    /** Document checklist: doc key -> state (missing|ready|uploaded). */
    val documents: Map<String, String> = emptyMap(),
    /** Attachment file names under filesDir/cafe/<caseId>/. */
    val attachments: List<String> = emptyList(),
    val pendingStep: CafePendingStep? = null,
    val ackNumber: String = "",
    val appliedAtMs: Long = 0L,
    val nextCheckAtMs: Long = 0L,
    /** Expected government fee in rupees; -1 = read on portal only. */
    val feeExpectedInr: Int = 0,
    val feePaidConfirmedBy: String = "",
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val closedAtMs: Long = 0L,
    /** True once identifier fields were TTL-purged. */
    val identifiersPurged: Boolean = false,
    val audit: List<CafeAuditEvent> = emptyList()
) {
    val isSelf: Boolean get() = relation == CafeRelation.SELF

    /** Append an audit event; identifier-looking values are stripped. */
    fun withAudit(event: String, nowMs: Long): CafeCase = copy(
        audit = (audit + CafeAuditEvent(nowMs, CafeRedaction.scrub(event))).takeLast(100),
        updatedAtMs = nowMs
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("caseId", caseId); put("personId", personId)
        put("personDisplayName", personDisplayName)
        put("relation", relation.name); put("serviceId", serviceId)
        put("variant", variant); put("portalHost", portalHost)
        put("status", status.name)
        consent?.let { put("consent", it.toJson()) }
        put("fields", JSONObject(fields))
        put("documents", JSONObject(documents))
        put("attachments", JSONArray(attachments))
        pendingStep?.let { put("pendingStep", it.toJson()) }
        put("ackNumber", ackNumber); put("appliedAtMs", appliedAtMs)
        put("nextCheckAtMs", nextCheckAtMs)
        put("feeExpectedInr", feeExpectedInr)
        put("feePaidConfirmedBy", feePaidConfirmedBy)
        put("createdAtMs", createdAtMs); put("updatedAtMs", updatedAtMs)
        put("closedAtMs", closedAtMs)
        put("identifiersPurged", identifiersPurged)
        put("audit", JSONArray(audit.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject): CafeCase {
            fun strMap(key: String): Map<String, String> {
                val m = o.optJSONObject(key) ?: return emptyMap()
                val out = LinkedHashMap<String, String>()
                val keys = m.keys()
                while (keys.hasNext()) {
                    val k = keys.next(); out[k] = m.optString(k)
                }
                return out
            }
            val atts = ArrayList<String>()
            o.optJSONArray("attachments")?.let { a ->
                for (i in 0 until a.length()) atts.add(a.optString(i))
            }
            val audit = ArrayList<CafeAuditEvent>()
            o.optJSONArray("audit")?.let { a ->
                for (i in 0 until a.length()) {
                    a.optJSONObject(i)?.let { audit.add(CafeAuditEvent.fromJson(it)) }
                }
            }
            return CafeCase(
                caseId = o.optString("caseId"),
                personId = o.optString("personId"),
                personDisplayName = o.optString("personDisplayName"),
                relation = runCatching { CafeRelation.valueOf(o.optString("relation")) }
                    .getOrDefault(CafeRelation.OTHER),
                serviceId = o.optString("serviceId"),
                variant = o.optString("variant"),
                portalHost = o.optString("portalHost"),
                status = runCatching { CafeStatus.valueOf(o.optString("status")) }
                    .getOrDefault(CafeStatus.INTAKE),
                consent = o.optJSONObject("consent")?.let { CafeConsent.fromJson(it) },
                fields = strMap("fields"),
                documents = strMap("documents"),
                attachments = atts,
                pendingStep = o.optJSONObject("pendingStep")
                    ?.let { CafePendingStep.fromJson(it) },
                ackNumber = o.optString("ackNumber"),
                appliedAtMs = o.optLong("appliedAtMs"),
                nextCheckAtMs = o.optLong("nextCheckAtMs"),
                feeExpectedInr = o.optInt("feeExpectedInr", 0),
                feePaidConfirmedBy = o.optString("feePaidConfirmedBy"),
                createdAtMs = o.optLong("createdAtMs"),
                updatedAtMs = o.optLong("updatedAtMs"),
                closedAtMs = o.optLong("closedAtMs"),
                identifiersPurged = o.optBoolean("identifiersPurged", false),
                audit = audit
            )
        }
    }
}

/** Strips identifier-looking values from any cafe text that leaves the case. */
object CafeRedaction {
    private val AADHAAR = Regex("""\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b""")
    private val PAN = Regex("""\b[A-Za-z]{5}\d{4}[A-Za-z]\b""")
    private val LONG_DIGITS = Regex("""\b\d{6,}\b""")

    fun scrub(text: String): String = text
        .replace(AADHAAR, "[aadhaar]")
        .replace(PAN, "[pan]")
        .replace(LONG_DIGITS, "[number]")

    fun containsIdentifier(text: String): Boolean =
        AADHAAR.containsMatchIn(text) || PAN.containsMatchIn(text)
}
