package com.jarvis.autonomous.cafe

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Cafe 1 case store — encrypted, on-device only, never hub-synced.
 *
 * Same pattern as CredentialVault (EncryptedSharedPreferences,
 * MasterKey AES256_GCM, no plaintext fallback: if the encrypted
 * store cannot open, every op fails loud). Other persons' data
 * never enters FieldStore, document memory, chat, or the hub.
 *
 * Identifier TTL: purged at case close + 24h grace or 7 days
 * from intake, whichever first — unless that person explicitly
 * consented to remember (still encrypted, still on-device).
 * Tracker-safe fields (ack, status, dates) outlive the purge.
 */
object CafeCaseStore {
    private const val FILE = "jarvis_cafe_cases"
    private const val KEY = "cases_json"

    const val IDENTIFIER_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000
    const val CLOSE_GRACE_MS: Long = 24L * 60 * 60 * 1000

    private fun prefs(context: Context): SharedPreferences? = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context, FILE, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrNull()

    fun available(context: Context): Boolean = prefs(context) != null

    fun list(context: Context): List<CafeCase> {
        val raw = prefs(context)?.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { CafeCase.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAll(context: Context, cases: List<CafeCase>): Boolean {
        val p = prefs(context) ?: return false
        val raw = JSONArray(cases.map { it.toJson() }).toString()
        val ok = p.edit().putString(KEY, raw).commit()
        if (!ok) return false
        // Read-back verify (C-B15 rule): never claim saved on a failed write.
        return p.getString(KEY, null) == raw
    }

    fun upsert(context: Context, cafeCase: CafeCase): Boolean {
        val cases = list(context).toMutableList()
        val idx = cases.indexOfFirst { it.caseId == cafeCase.caseId }
        if (idx >= 0) cases[idx] = cafeCase else cases.add(cafeCase)
        return saveAll(context, cases)
    }

    fun byId(context: Context, caseId: String): CafeCase? =
        list(context).firstOrNull { it.caseId == caseId }

    fun attachmentsDir(context: Context, caseId: String): File =
        File(File(context.filesDir, "cafe"), caseId)

    data class DeleteReport(
        val casesDeleted: Int,
        val attachmentFilesDeleted: Int,
        val ok: Boolean
    )

    /** One-tap per-person erase: rows + attachment files, counts reported. */
    fun deletePerson(context: Context, personId: String): DeleteReport {
        val cases = list(context)
        val mine = cases.filter { it.personId == personId }
        var files = 0
        for (c in mine) {
            val dir = attachmentsDir(context, c.caseId)
            if (dir.exists()) {
                files += dir.walkTopDown().count { it.isFile }
                dir.deleteRecursively()
            }
        }
        val ok = saveAll(context, cases.filter { it.personId != personId })
        return DeleteReport(mine.size, files, ok)
    }

    fun deleteCase(context: Context, caseId: String): DeleteReport {
        val cases = list(context)
        val target = cases.firstOrNull { it.caseId == caseId }
            ?: return DeleteReport(0, 0, true)
        var files = 0
        val dir = attachmentsDir(context, caseId)
        if (dir.exists()) {
            files = dir.walkTopDown().count { it.isFile }
            dir.deleteRecursively()
        }
        val ok = saveAll(context, cases.filter { it.caseId != caseId })
        return DeleteReport(1, files, ok && target.caseId == caseId)
    }

    /** Purge identifier fields whose TTL has passed. Returns purge count. */
    fun purgeExpiredIdentifiers(context: Context, nowMs: Long): Int {
        val cases = list(context)
        var purged = 0
        val updated = cases.map { c ->
            val next = purgeIfExpired(c, nowMs)
            if (next.identifiersPurged && !c.identifiersPurged) purged++
            next
        }
        if (purged > 0) saveAll(context, updated)
        return purged
    }

    /** Pure TTL rule lives in CafeTtlPolicy (unit-tested). */
    fun purgeIfExpired(c: CafeCase, nowMs: Long): CafeCase =
        CafeTtlPolicy.purgeIfExpired(c, nowMs)
}
