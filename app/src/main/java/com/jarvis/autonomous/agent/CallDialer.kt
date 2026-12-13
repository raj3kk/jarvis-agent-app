package com.jarvis.autonomous.agent

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.36.18 (Unrestricted C1/C5/C6) — context-level call dialler.
 *
 * The engine's CALL branch used to sit inside `if (acc != null)`
 * — no Accessibility service, no call, and the model learned to
 * refuse calls ("I don't have the option to call", 2026-12-09
 * user report). Dialling never needed Accessibility: the dial
 * path is [CallPower.dial] (TelecomManager.placeCall) and the
 * contact lookup is a plain ContentResolver query. This helper
 * owns both, plus the fallbacks, so every CALL site (loop, plan
 * replay, quick path, Gemini Live tool) dials the same way.
 *
 * Outcomes (the caller speaks them, never a raw code):
 * - [DialOutcome.Dialled]: the call was placed via TelecomManager.
 * - [DialOutcome.DialerOpened]: CALL_PHONE is not granted (or the
 *   direct dial failed) — the dialler opened with the number
 *   pre-filled (ACTION_DIAL needs no permission); the user taps
 *   Call. This is C5's ACTION_DIAL fallback.
 * - [DialOutcome.Failed]: nothing was dialled and no dialler was
 *   opened — the reason names the next step (ask for a name,
 *   disambiguate, grant contacts permission). Emergency numbers
 *   are refused in both paths, matching [CallPower.dial].
 *
 * Confirm-before-call (SL-5) lives with the CALLERS, not here:
 * the engine asks "X ko call lagau?" before calling this helper.
 * This helper never dials an unresolved name and never picks the
 * first of several matches (exact wins, unique substring only —
 * the same A-C3 rule as the Accessibility lookup it mirrors).
 */
object CallDialer {

    sealed class DialOutcome {
        data class Dialled(val displayName: String, val number: String) : DialOutcome()
        data class DialerOpened(val displayName: String, val number: String) : DialOutcome()
        data class Failed(val reason: String) : DialOutcome()
    }

    /** Generic words that are not a contact name — the engine must
     * ask "kisko?" or use the stored friend mapping (C2). */
    val GENERIC_CALL_WORDS = setOf(
        "my friend", "mere dost", "mera dost", "dost", "friend",
        "mere yaar", "mera yaar", "bhai", "mere bhai"
    )

    /** True when [raw] is a phone number, not a name. */
    fun isNumberLike(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        if (t.any { it.isLetter() }) return false
        return t.count { it.isDigit() } >= 7
    }

    /**
     * Resolves [raw] (a name, a number, or a generic word) to a
     * diallable number. Returns the number, or null + the reason
     * ("contact_not_found" / "contact_ambiguous" /
     * "permission_denied" / "needs_name").
     *
     * [friendContact] is the stored "my friend" mapping
     * (prefs.friendContact — a name or a number the user gave
     * once); it is consulted only for a generic word, never for
     * a named contact.
     */
    fun resolveNumber(
        context: Context,
        raw: String,
        friendContact: String?
    ): Pair<String?, String?> {
        val t = raw.trim()
        if (t.isEmpty()) return null to "needs_name"
        if (GENERIC_CALL_WORDS.contains(t.lowercase())) {
            val mapped = friendContact?.trim().orEmpty()
            if (mapped.isEmpty()) return null to "needs_name"
            // The mapping may itself be a name ("Rahul") or a
            // number — resolve it the same way, once.
            if (isNumberLike(mapped)) return CallPower.normalizeNumber(mapped) to null
            return lookupContactNumber(context, mapped)
        }
        if (isNumberLike(t)) return CallPower.normalizeNumber(t) to null
        return lookupContactNumber(context, t)
    }

    /** A-C3 contact matching (mirrors the Accessibility lookup):
     * exact name wins; otherwise a substring match counts only
     * when it is unique. */
    fun lookupContactNumber(
        context: Context,
        contactName: String
    ): Pair<String?, String?> {
        val query = contactName.trim()
        if (query.isBlank()) return null to "contact_not_found"
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val exact = mutableListOf<String>()
            val partial = mutableListOf<String>()
            val allContacts = mutableListOf<Pair<String, String>>()
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )
                val numIdx = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx) ?: continue
                    val number = cursor.getString(numIdx) ?: continue
                    allContacts.add(name to number)
                    if (name.equals(query, ignoreCase = true)) {
                        exact.add(number)
                    } else if (name.contains(query, ignoreCase = true)) {
                        partial.add(number)
                    }
                }
            }
            val distinctExact = exact.distinct()
            if (distinctExact.size == 1) return distinctExact[0] to null
            if (distinctExact.size > 1) return null to "contact_ambiguous"
            val distinctPartial = partial.distinct()
            if (distinctPartial.size == 1) return distinctPartial[0] to null
            // 2.0.4 fuzzy: emoji/case/partial/slash-garbage —
            // 'Mummy 💝' ab 'Mummy/Home a' se bhi milta hai.
            val fuzzyName = Samajh2040.matchContact(
                query, allContacts.map { it.first })
            if (fuzzyName != null) {
                val nums = allContacts.filter { it.first == fuzzyName }
                    .map { it.second }.distinct()
                if (nums.size == 1) return nums[0] to null
                if (nums.size > 1) return null to "contact_ambiguous"
            }
            if (distinctPartial.size > 1) return null to "contact_ambiguous"
            null to "contact_not_found"
        } catch (se: SecurityException) {
            null to "permission_denied"
        } catch (e: Exception) {
            null to "contact_not_found"
        }
    }

    /**
     * Dials [raw] (name, number, or generic word). The caller
     * MUST have confirmed the call first (SL-5) — this helper
     * dials, it does not ask.
     */
    fun dial(
        context: Context,
        raw: String,
        friendContact: String?
    ): DialOutcome {
        val (number, error) = resolveNumber(context, raw, friendContact)
        if (number.isNullOrBlank()) {
            return DialOutcome.Failed(error ?: "contact_not_found")
        }
        if (CallPower.isEmergencyNumber(number)) {
            return DialOutcome.Failed("emergency_refused")
        }
        val displayName = raw.trim()
        val hasCallPermission = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCallPermission) {
            // C6: the engine dial path is CallPower.dial.
            val result = CallPower.dial(context, number)
            if (result.isSuccess) {
                runCatching {
                    JarvisStateRepository.addLog("CallDialer: dialled $displayName ($number)")
                }
                return DialOutcome.Dialled(displayName, number)
            }
            // Direct dial failed (Telecom rejected it) — fall
            // through to the dialler instead of failing the call.
            runCatching {
                JarvisStateRepository.addLog(
                    "CallDialer: direct dial failed (${result.exceptionOrNull()?.javaClass?.simpleName}), opening dialler"
                )
            }
        }
        // C5: ACTION_DIAL fallback — no CALL_PHONE needed, the
        // number is pre-filled and the user taps Call.
        return openDialer(context, displayName, number)
    }

    /** Opens the system dialler with [number] pre-filled. */
    fun openDialer(
        context: Context,
        displayName: String,
        number: String
    ): DialOutcome {
        return try {
            val intent = Intent(Intent.ACTION_DIAL).apply {
                data = Uri.parse("tel:$number")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            runCatching {
                JarvisStateRepository.addLog("CallDialer: dialler opened for $displayName ($number)")
            }
            DialOutcome.DialerOpened(displayName, number)
        } catch (e: Exception) {
            DialOutcome.Failed("dial_failed")
        }
    }
}
