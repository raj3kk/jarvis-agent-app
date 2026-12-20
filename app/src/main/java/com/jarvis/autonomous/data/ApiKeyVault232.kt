package com.jarvis.autonomous.data

/**
 * 2.3.2 B11: API key plaintext SharedPreferences me thi.
 * Ab key encrypted vault (EncryptedSharedPreferences,
 * CredentialVault wala pattern) me rehti hai; purani plaintext
 * key ek baar migrate hoke plaintext se SAFF ho jati hai.
 * Ye file sirf faisla hai (pure) — asal store JarvisPreferences.
 * Key ki value yahan kabhi log/print nahi hoti.
 */
object ApiKeyVault232 {

    enum class Plan {
        /** Vault me key hai, plaintext khaali — wahi use karo. */
        USE_VAULT,
        /** Vault jeeta, plaintext me bachi key saaf karo. */
        USE_VAULT_CLEAR_PLAIN,
        /** Sirf plaintext hai — vault me le jao, phir plaintext saaf. */
        MIGRATE_PLAIN,
        /** Kahin key nahi. */
        NONE
    }

    fun plan(plainKey: String, vaultKey: String): Plan = when {
        vaultKey.isNotBlank() && plainKey.isNotBlank() ->
            Plan.USE_VAULT_CLEAR_PLAIN
        vaultKey.isNotBlank() -> Plan.USE_VAULT
        plainKey.isNotBlank() -> Plan.MIGRATE_PLAIN
        else -> Plan.NONE
    }

    /** Encrypted store ka file naam (credential vault se alag). */
    const val VAULT_FILE = "jarvis_api_key_vault"
    const val VAULT_KEY_NAME = "api_key_vault"

    // 2.4.3 L3: consent record ke khane wahi encrypted vault
    // file me (AUDIT_C design). Key ki value/hash record me
    // kabhi nahi — sirf samay, source, chetaavni version.
    const val CONSENT_AT_MS = "consent_at_ms"
    const val CONSENT_SOURCE = "consent_source"
    const val CONSENT_VERSION = "consent_version"
}

/**
 * 2.4.3 L3 — API-key consent ka asal record (pure faisla).
 * Jad: consent sirf jeeta-jagta Boolean tha, kahin store
 * nahi — tick ya hamesha khaali ya bina saboot (jhooth).
 * Ab record vault me hai (JarvisPreferences API); default
 * tick record+key dono par hi, nayi key text par tick
 * reset (har key par nayi haan), purani key bina record
 * par backfill kabhi nahi — sach line wahi bolegi.
 */
object ApiKeyConsentRecord243 {

    /** Chetaavni shabdon ka version — shabd badle to badhao,
     *  purana record purane shabd ka saboot rahega. */
    const val VERSION = 1

    val SOURCES = setOf(
        "card", "settings", "onboarding",
        "aistudio_brain", "aistudio_signin")

    data class Record(
        val atMs: Long,
        val source: String,
        val version: Int
    )

    fun sourceSahi(source: String?): Boolean =
        source != null && source in SOURCES

    /**
     * Store ke kacche khano se record; galat/aadha = null
     * (bina saboot tick kabhi nahi). 2.4.4 P7: version
     * asal VERSION se mel khaye tabhi — chetaavni shabd
     * badle (VERSION bump) to purana record naye shabd ki
     * haan nahi banega; aage ki tarikh (clock galat) bhi
     * reject. Pure (nowMs test ke liye).
     */
    fun validRecord(
        atMs: Long,
        source: String?,
        version: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Record? =
        if (atMs in 1L..nowMs && sourceSahi(source) &&
            version == VERSION)
            Record(atMs, source!!, version)
        else null

    /** Checkbox default: record (version mel samet) hai
     *  AUR key lagi hai tabhi tick. Pure. */
    fun defaultTick(record: Record?, keyLagiHai: Boolean): Boolean =
        record != null && record.version == VERSION &&
            keyLagiHai

    /**
     * Key khane me nayi/badli key likhte hi tick reset —
     * purana record purani key ka tha, nayi key par nayi
     * haan lagegi. Field wahi purani saved key ho to tick
     * kayam (settings khana saved key se bhara shuru hota
     * hai). Pure.
     */
    fun tickAfterKeyEdit(
        puranaTick: Boolean,
        fieldKey: String,
        savedKey: String
    ): Boolean =
        if (fieldKey.isNotBlank() && fieldKey.trim() != savedKey)
            false
        else puranaTick

    /**
     * Record kab bane: consent diya + save safal + readback
     * sach + source sahi — chaaron ho tabhi. Save fail par
     * record kabhi nahi. Pure.
     */
    fun recordBanega(
        consentDiya: Boolean,
        saveSafal: Boolean,
        readbackOk: Boolean,
        source: String?
    ): Boolean =
        consentDiya && saveSafal && readbackOk &&
            sourceSahi(source)

    /** AiStudio save gate: consentSource sahi aistudio wala
     *  ho tabhi save chale, warna refuse. Pure. */
    fun aiStudioSaveChale(consentSource: String?): Boolean =
        consentSource == "aistudio_brain" ||
            consentSource == "aistudio_signin"

    /**
     * Consent haalat ki sach line — record hai to tarikh+
     * source record se (andaza nahi); key lagi par record
     * nahi to backfill jhooth nahi, raasta sach. Pure.
     */
    fun sachLine(record: Record?, keyLagiHai: Boolean): String =
        when {
            // 2.4.4 P7: version mel nahi = purane shabd ki
            // haan; naye shabd par nayi haan lagegi.
            record != null && record.version != VERSION ->
                "Consent record purane chetaavni version " +
                    "${record.version} ka hai bhai, ab " +
                    "version $VERSION hai — chetaavni padh " +
                    "kar tick karke Save karo, nayi haan " +
                    "lagegi."
            record != null && keyLagiHai -> {
                val tarikh = java.text.SimpleDateFormat(
                    "yyyy-MM-dd", java.util.Locale.US)
                    .format(java.util.Date(record.atMs))
                "Consent record hai bhai — $tarikh ko " +
                    "${record.source} se haan mili thi " +
                    "(chetaavni version ${record.version}). " +
                    "Nayi key daloge to nayi haan lagegi."
            }
            record != null ->
                "Consent record purana hai par key lagi " +
                    "nahi hai bhai — tick nahi lagega, " +
                    "nayi key par nayi haan lagegi."
            keyLagiHai ->
                "Key lagi hai par consent record nahi hai " +
                    "bhai — ek baar chetaavni padh kar tick " +
                    "karke settings me Save karo (ya key " +
                    "dobara dal ke Save karo), tab record " +
                    "banega. " +
                    "Purani haan ka jhootha record main " +
                    "nahi banaunga."
            else ->
                "Consent record nahi hai bhai — key dalne " +
                    "par chetaavni padh kar tick karke Save " +
                    "karo, tab record banega."
        }
}
