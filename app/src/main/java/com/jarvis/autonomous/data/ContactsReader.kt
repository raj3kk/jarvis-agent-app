package com.jarvis.autonomous.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.skills.contacts.ContactsPolicy

/**
 * 1.48.0 (P2, N10 contacts-relationships) — thin reader for
 * contact birthdays from the device contacts provider. All
 * date maths lives in the pure [ContactsPolicy]; this file only
 * queries the provider and hands (name, month, day) rows over.
 * CI-gated (needs a device + READ_CONTACTS grant) — NOT in the
 * JVM harness. Name → number lookup already exists
 * ([CallDialer.lookupContactNumber]) and is reused, not
 * duplicated here.
 *
 * Birthdays are read-only: the reader never writes a contact.
 * A contact with no birthday event is simply absent — the
 * caller says so honestly instead of inventing a date.
 */
object ContactsReader {

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * (name, month 1-12, day 1-31) for every contact with a
     * birthday event. Empty when the permission is missing (the
     * caller checks [hasContactsPermission] first and asks the
     * user) or when no contact has a birthday saved.
     */
    fun readBirthdays(context: Context): List<ContactsPolicy.ContactBirthday> {
        if (!hasContactsPermission(context)) return emptyList()
        val out = ArrayList<ContactsPolicy.ContactBirthday>()
        val uri = ContactsContract.Data.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.Data.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Event.START_DATE
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ? AND " +
            "${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
        val args = arrayOf(
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()
        )
        runCatching {
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.Data.DISPLAY_NAME)
                val dateIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Event.START_DATE)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val date = if (dateIdx >= 0) cursor.getString(dateIdx) else null
                    if (name.isNullOrBlank() || date.isNullOrBlank()) continue
                    parseBirthdayDate(date)?.let { (month, day) ->
                        out += ContactsPolicy.ContactBirthday(name, month, day)
                    }
                }
            }
        }
        return out.distinctBy { it.name.lowercase() to (it.month * 100 + it.day) }
    }

    /** "1990-05-14" or "--05-14" → (month, day), or null when the
     *  shape is unusable. Pure seam (JVM-testable via the policy
     *  tests' copy — kept here because it reads the provider's
     *  date format, not app state). */
    fun parseBirthdayDate(raw: String): Pair<Int, Int>? {
        val clean = raw.trim()
        val parts = clean.removePrefix("--").split("-")
        return runCatching {
            when (parts.size) {
                3 -> {
                    val month = parts[1].toInt()
                    val day = parts[2].toInt()
                    if (month in 1..12 && day in 1..31) month to day else null
                }
                2 -> {
                    val month = parts[0].toInt()
                    val day = parts[1].toInt()
                    if (month in 1..12 && day in 1..31) month to day else null
                }
                else -> null
            }
        }.getOrNull()
    }
}
