package com.jarvis.autonomous.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-upi-helper` executor,
 * `sms-read` tool) — thin suspend wrapper that reads bank SMS
 * from the device inbox. All parsing lives in the pure
 * [UpiSmsPolicy]; this file only queries the provider and hands
 * raw (body, date, sender) rows over. CI-gated (needs a device
 * + READ_SMS grant) — NOT in the JVM harness.
 *
 * SMS never leaves the phone: the caller speaks only the
 * [UpiSmsPolicy.SpendingSummary] totals. Bodies are never
 * logged here either.
 */
object UpiSmsReader {

    fun hasSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Bank SMS rows in [startMs, endMs): newest first, capped at
     * [maxRows]. Only the inbox is read, only the columns the
     * parser needs. Empty when the permission is missing (the
     * caller checks [hasSmsPermission] first and asks the user).
     */
    fun readSmsRows(
        context: Context,
        startMs: Long,
        endMs: Long,
        maxRows: Int = 500
    ): List<Triple<String, Long, String>> {
        if (!hasSmsPermission(context)) return emptyList()
        val out = ArrayList<Triple<String, Long, String>>()
        val uri = Telephony.Sms.Inbox.CONTENT_URI
        val projection = arrayOf(
            Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.ADDRESS
        )
        val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} <= ?"
        val args = arrayOf(startMs.toString(), endMs.toString())
        runCatching {
            context.contentResolver.query(
                uri, projection, selection, args,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                while (cursor.moveToNext() && out.size < maxRows) {
                    val body = cursor.getString(bodyIdx) ?: continue
                    val date = cursor.getLong(dateIdx)
                    val addr = cursor.getString(addrIdx) ?: ""
                    out.add(Triple(body, date, addr))
                }
            }
        }
        return out
    }
}
