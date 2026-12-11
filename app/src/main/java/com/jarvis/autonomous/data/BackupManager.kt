package com.jarvis.autonomous.data

import android.content.Context
import com.jarvis.autonomous.cafe.CafeCase
import com.jarvis.autonomous.cafe.CafeCaseStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.82.0-PRO (vc147) — encrypted backup/restore + unified erasure
 * (phone half). Backup = Jarvis Store sections + non-secret settings
 * + Cafe cases + vault METADATA (host/dates/auto-login only).
 * Credentials, API keys, pairing secrets and tokens NEVER enter a
 * backup (SL-15) — restore reports which sites need re-entry.
 * Encryption: passphrase -> PBKDF2-HMAC-SHA256 (120k) -> AES-256-GCM.
 * The file is user-held (SAF save/open) so it works for new-phone
 * migration with no server copy.
 */
object BackupCrypto {
    const val FORMAT = "jarvis-backup"
    const val VERSION = 1
    private const val ITERATIONS = 120_000

    private fun key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(plain: String, passphrase: String): String {
        require(passphrase.length >= 8) { "passphrase_too_short" }
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        return JSONObject().apply {
            put("format", FORMAT); put("version", VERSION)
            put("kdf", "PBKDF2WithHmacSHA256"); put("iterations", ITERATIONS)
            put("salt", enc.encodeToString(salt))
            put("iv", enc.encodeToString(iv))
            put("ciphertext", enc.encodeToString(ct))
        }.toString()
    }

    /** Null on wrong passphrase / corrupt / foreign file — never partial. */
    fun decrypt(envelope: String, passphrase: String): String? = runCatching {
        val o = JSONObject(envelope)
        if (o.optString("format") != FORMAT) return null
        if (o.optInt("version", -1) != VERSION) return null
        val dec = Base64.getDecoder()
        val salt = dec.decode(o.getString("salt"))
        val iv = dec.decode(o.getString("iv"))
        val ct = dec.decode(o.getString("ciphertext"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}

object BackupManager {
    /** Pref keys that must never leave the phone in a backup. */
    val SECRET_PREF_KEYS = setOf(
        "api_key", "hf_token", "fcm_token", "fcm_registered_at_ms",
        "pairing_device_id", "pairing_tenant_id", "pairing_paired",
        "pairing_paired_at_ms"
    )

    fun isSecretPrefKey(key: String): Boolean =
        key in SECRET_PREF_KEYS || key.contains("token", true) ||
            key.contains("secret", true) || key.contains("password", true)

    data class BackupCounts(
        val storeSections: Int, val settings: Int,
        val cafeCases: Int, val vaultSites: Int
    )

    data class RestoreReport(
        val ok: Boolean, val counts: BackupCounts,
        val vaultSitesNeedingReentry: List<String>, val error: String = ""
    )

    /** Pure payload builder (unit-tested): secrets filtered here. */
    fun buildPayload(
        storeSections: JSONObject,
        settings: Map<String, Any?>,
        cafeCases: JSONArray,
        vaultSites: JSONArray,
        createdAtMs: Long
    ): JSONObject {
        val safeSettings = JSONObject()
        for ((k, v) in settings) {
            if (isSecretPrefKey(k) || v == null) continue
            when (v) {
                is String, is Boolean, is Int, is Long, is Float -> safeSettings.put(k, v)
                is Set<*> -> safeSettings.put(k, JSONArray(v.map { it.toString() }))
            }
        }
        // Vault metadata only: strip anything beyond host/dates/flag.
        val safeVault = JSONArray()
        for (i in 0 until vaultSites.length()) {
            val s = vaultSites.optJSONObject(i) ?: continue
            safeVault.put(JSONObject().apply {
                put("host", s.optString("host"))
                put("saved_at_ms", s.optLong("saved_at_ms"))
                put("last_used_at_ms", s.optLong("last_used_at_ms"))
                put("auto_login", s.optBoolean("auto_login"))
            })
        }
        return JSONObject().apply {
            put("format", BackupCrypto.FORMAT)
            put("version", BackupCrypto.VERSION)
            put("created_at_ms", createdAtMs)
            put("store_sections", storeSections)
            put("settings", safeSettings)
            put("cafe_cases", cafeCases)
            put("vault_sites", safeVault)
        }
    }

    fun createBackup(context: Context, passphrase: String): Pair<String, BackupCounts> {
        JarvisStore.load(context)
        val sections = JarvisStore.snapshotSections()
        val prefs = context.getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
        val settings = prefs.all
        val cases = JSONArray(CafeCaseStore.list(context).map { it.toJson() })
        val sites = JSONArray(CredentialVault.listSites(context).map { s ->
            JSONObject().apply {
                put("host", s.host); put("saved_at_ms", s.savedAtMs)
                put("last_used_at_ms", s.lastUsedAtMs); put("auto_login", s.autoLogin)
            }
        })
        val payload = buildPayload(sections, settings, cases, sites, System.currentTimeMillis())
        val counts = BackupCounts(
            sections.length(),
            payload.getJSONObject("settings").length(),
            cases.length(), sites.length()
        )
        return BackupCrypto.encrypt(payload.toString(), passphrase) to counts
    }

    fun restoreBackup(context: Context, envelope: String, passphrase: String): RestoreReport {
        val plain = BackupCrypto.decrypt(envelope, passphrase)
            ?: return RestoreReport(false, BackupCounts(0, 0, 0, 0), emptyList(), "wrong_passphrase_or_corrupt")
        val payload = runCatching { JSONObject(plain) }.getOrNull()
            ?: return RestoreReport(false, BackupCounts(0, 0, 0, 0), emptyList(), "corrupt_payload")
        if (payload.optString("format") != BackupCrypto.FORMAT) {
            return RestoreReport(false, BackupCounts(0, 0, 0, 0), emptyList(), "foreign_file")
        }
        JarvisStore.load(context)
        val sections = payload.optJSONObject("store_sections") ?: JSONObject()
        if (!JarvisStore.restoreSections(sections)) {
            return RestoreReport(false, BackupCounts(0, 0, 0, 0), emptyList(), "store_write_failed")
        }
        val settings = payload.optJSONObject("settings") ?: JSONObject()
        val prefs = context.getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        var settingsApplied = 0
        for (k in settings.keys()) {
            if (isSecretPrefKey(k)) continue // defence in depth on restore too
            when (val v = settings.opt(k)) {
                is String -> { edit.putString(k, v); settingsApplied++ }
                is Boolean -> { edit.putBoolean(k, v); settingsApplied++ }
                is Int -> { edit.putInt(k, v); settingsApplied++ }
                is Long -> { edit.putLong(k, v); settingsApplied++ }
                is Double -> { edit.putFloat(k, v.toFloat()); settingsApplied++ }
                is JSONArray -> {
                    val set = (0 until v.length()).map { v.optString(it) }.toSet()
                    edit.putStringSet(k, set); settingsApplied++
                }
            }
        }
        edit.commit()
        val cases = payload.optJSONArray("cafe_cases") ?: JSONArray()
        var casesApplied = 0
        for (i in 0 until cases.length()) {
            val c = cases.optJSONObject(i)?.let { runCatching { CafeCase.fromJson(it) }.getOrNull() }
            if (c != null && CafeCaseStore.upsert(context, c)) casesApplied++
        }
        val sites = payload.optJSONArray("vault_sites") ?: JSONArray()
        val reentry = (0 until sites.length())
            .mapNotNull { sites.optJSONObject(it)?.optString("host")?.takeIf { h -> h.isNotBlank() } }
        return RestoreReport(
            true,
            BackupCounts(sections.length(), settingsApplied, casesApplied, sites.length()),
            reentry
        )
    }
}

/**
 * Unified erasure, phone half: memory summaries + chat/archive +
 * friend memories + fields/docs index + browser history + Cafe
 * (every person, via the per-person delete) + vault credentials.
 * Licence, settings and installed skills stay so the app keeps
 * working; the hub half is ErasureClient (D1 + Qdrant).
 */
object UnifiedErasure {
    val STORE_SECTIONS_TO_ERASE = listOf(
        JarvisStore.SEC_CHAT, JarvisStore.SEC_CHAT_ARCHIVE,
        JarvisStore.SEC_FRIEND_MEMORIES, JarvisStore.SEC_FIELDS,
        JarvisStore.SEC_DOCS_INDEX, JarvisStore.SEC_BROWSER_HISTORY,
        JarvisStore.SEC_OUTBOX
    )

    data class PhoneCounts(
        val storeSectionsPresent: Int, val cafeCases: Int,
        val cafePersons: Int, val vaultSites: Int
    )

    fun previewPhone(context: Context): PhoneCounts {
        JarvisStore.load(context)
        val present = STORE_SECTIONS_TO_ERASE.count { JarvisStore.getSection(it) != null }
        val cases = CafeCaseStore.list(context)
        return PhoneCounts(
            present, cases.size,
            cases.map { it.personId }.distinct().size,
            CredentialVault.count(context)
        )
    }

    data class PhoneEraseReport(
        val summariesDeleted: Int, val storeSectionsErased: Int,
        val cafeCasesDeleted: Int, val cafeFilesDeleted: Int,
        val vaultCleared: Boolean
    )

    fun erasePhone(context: Context): PhoneEraseReport {
        JarvisStore.load(context)
        val summaries = runCatching { MemoryIndex(context).deleteAllSummaries() }.getOrDefault(0)
        var sections = 0
        for (name in STORE_SECTIONS_TO_ERASE) {
            if (JarvisStore.getSection(name) != null && JarvisStore.setSection(name, null)) sections++
        }
        var cafeCases = 0
        var cafeFiles = 0
        val persons = CafeCaseStore.list(context).map { it.personId }.distinct()
        for (personId in persons) {
            val report = CafeCaseStore.deletePerson(context, personId)
            cafeCases += report.casesDeleted
            cafeFiles += report.attachmentFilesDeleted
        }
        val vaultCleared = CredentialVault.deleteAll(context)
        return PhoneEraseReport(summaries, sections, cafeCases, cafeFiles, vaultCleared)
    }
}
