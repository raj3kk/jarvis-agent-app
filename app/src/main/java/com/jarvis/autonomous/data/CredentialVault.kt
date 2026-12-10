package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jarvis.autonomous.browser.CredentialVaultPolicy

/**
 * 1.51.0 (P1-1) — the credential vault. Encrypted on-device
 * storage reusing the LicenceKeyStore pattern
 * (EncryptedSharedPreferences, MasterKey AES256_GCM,
 * androidx.security:security-crypto:1.1.0-alpha06 — already a
 * dependency). One JSON record per host, key `site:<host>`; the
 * host is the key, never a secret.
 *
 * SL-15: the user explicitly ordered credential storage
 * (overriding the old "never store a password" rule for THIS
 * vault). The storage must therefore be encrypted, on-device,
 * never exfiltrated — and this object is where that is enforced:
 *
 * - NO plaintext fallback. Unlike LicenceKeyStore's degraded
 *   read (a licence must never lock the user out), a credential
 *   must never land in plaintext. If the encrypted store cannot
 *   be created (Keystore failure), every op fails loud (false /
 *   null) and the UI says the vault could not be opened.
 * - No credential value is ever logged, put in diagnostics,
 *   spoken, sent to the hub, or written anywhere except this
 *   encrypted file. Log lines here carry the host ONLY.
 * - [get] returns the record ONLY to the driver/save flow
 *   (AutoLoginRunner / the vault dialog's save path). [listSites]
 *   returns host + dates + flag — never a username or password.
 * - Per-site delete is user-initiated only (SL-2); [deleteAll]
 *   exists for a full reset and is never called by automation.
 */
object CredentialVault {
    private const val TAG = "CredentialVault"

    private fun encryptedPrefs(context: Context): SharedPreferences? {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                CredentialVaultPolicy.VAULT_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrNull()
    }

    /** Writes one record and verifies commit + read-back (C-B15 rule). Never logs values. */
    private fun writeRecord(
        prefs: SharedPreferences,
        record: CredentialVaultPolicy.VaultRecord
    ): Boolean {
        return runCatching {
            val json = CredentialVaultPolicy.serializeRecord(record)
            val ok = prefs.edit()
                .putString(CredentialVaultPolicy.siteKey(record.host), json)
                .commit()
            if (!ok) return false
            val back = CredentialVaultPolicy.parseRecord(
                record.host,
                prefs.getString(CredentialVaultPolicy.siteKey(record.host), null)
            ) ?: return false
            back.username == record.username &&
                back.password == record.password &&
                back.autoLogin == record.autoLogin
        }.getOrDefault(false)
    }

    /**
     * Saves (or overwrites) a site's login. Returns false when the
     * host is unusable, either value is blank, the site cap is hit,
     * or the encrypted write did not stick — callers must surface
     * that, never show "Save ho gaya" on a failed save.
     */
    fun save(
        context: Context,
        rawHostOrUrl: String,
        username: String,
        password: String,
        autoLogin: Boolean
    ): Boolean {
        val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return false
        if (username.isBlank() || password.isBlank()) return false
        val prefs = encryptedPrefs(context) ?: run {
            Log.w(TAG, "vault save failed for $host: encrypted store unavailable")
            return false
        }
        val now = System.currentTimeMillis()
        val existing = get(context, host)
        if (existing == null && count(context) >= CredentialVaultPolicy.MAX_SITES) {
            Log.w(TAG, "vault save failed for $host: site cap reached")
            return false
        }
        val record = CredentialVaultPolicy.VaultRecord(
            host = host,
            username = username,
            password = password,
            savedAtMs = existing?.savedAtMs ?: now,
            lastUsedAtMs = existing?.lastUsedAtMs ?: 0L,
            autoLogin = autoLogin
        )
        val ok = writeRecord(prefs, record)
        if (!ok) Log.w(TAG, "vault save failed for $host: write did not stick")
        return ok
    }

    /** The saved record for a host, or null (absent / corrupt / store unavailable). */
    fun get(context: Context, rawHostOrUrl: String): CredentialVaultPolicy.VaultRecord? {
        val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return null
        val prefs = encryptedPrefs(context) ?: return null
        val json = runCatching {
            prefs.getString(CredentialVaultPolicy.siteKey(host), null)
        }.getOrNull() ?: return null
        return CredentialVaultPolicy.parseRecord(host, json)
    }

    fun has(context: Context, rawHostOrUrl: String): Boolean = get(context, rawHostOrUrl) != null

    /** All saved sites, host-sorted. Host + dates + flag ONLY — never values. */
    fun listSites(context: Context): List<CredentialVaultPolicy.SavedSiteInfo> {
        val prefs = encryptedPrefs(context) ?: return emptyList()
        val all = runCatching { prefs.all }.getOrNull() ?: return emptyList()
        val out = mutableListOf<CredentialVaultPolicy.SavedSiteInfo>()
        for ((key, value) in all) {
            if (!key.startsWith(CredentialVaultPolicy.KEY_PREFIX)) continue
            val host = key.removePrefix(CredentialVaultPolicy.KEY_PREFIX)
            if (host.isBlank()) continue
            val record = CredentialVaultPolicy.parseRecord(host, value as? String)
                ?: continue
            out.add(
                CredentialVaultPolicy.SavedSiteInfo(
                    host = record.host,
                    savedAtMs = record.savedAtMs,
                    lastUsedAtMs = record.lastUsedAtMs,
                    autoLogin = record.autoLogin
                )
            )
        }
        return out.sortedBy { it.host }
    }

    fun count(context: Context): Int = listSites(context).size

    /** Deletes one site's record (user-initiated only, SL-2). */
    fun delete(context: Context, rawHostOrUrl: String): Boolean {
        val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return false
        val prefs = encryptedPrefs(context) ?: return false
        return runCatching {
            prefs.edit().remove(CredentialVaultPolicy.siteKey(host)).commit()
        }.getOrDefault(false)
    }

    /** Deletes every record (full reset only — never called by automation). */
    fun deleteAll(context: Context): Boolean {
        val prefs = encryptedPrefs(context) ?: return false
        return runCatching {
            prefs.edit().clear().commit()
        }.getOrDefault(false)
    }

    /** Flips one site's auto-login consent, keeping its record. */
    fun setAutoLogin(context: Context, rawHostOrUrl: String, enabled: Boolean): Boolean {
        val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return false
        val prefs = encryptedPrefs(context) ?: return false
        val existing = get(context, host) ?: return false
        return writeRecord(prefs, existing.copy(autoLogin = enabled))
    }

    /** Refreshes last-used after a successful auto-login. Best-effort, never throws. */
    fun markUsed(context: Context, rawHostOrUrl: String) {
        runCatching {
            val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return
            val prefs = encryptedPrefs(context) ?: return
            val existing = get(context, host) ?: return
            writeRecord(prefs, existing.copy(lastUsedAtMs = System.currentTimeMillis()))
        }
    }
}
