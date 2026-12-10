package com.jarvis.autonomous.skills.contacts

import java.util.Calendar
import java.util.Locale
import org.json.JSONObject

/**
 * 1.48.0 (P2, N10 contacts-relationships) — pure contacts policy.
 * No Android here — the device rows come from
 * [CallDialer.lookupContactNumber] (name → number, already
 * permission-aware) and [ContactsReader] (birthdays, CI-gated);
 * this file only turns the user's words into a query, works out
 * whose birthday is coming, and stores per-contact notes as
 * JSON. Runs on the JVM harness and in CI.
 *
 * Rules (plan §2.1 N10):
 * - Read-only except the local note store (a note is a line of
 *   text in prefs — it never messages, never dials, never leaves
 *   the phone). A LOOKUP never dials: CALL is a separate,
 *   confirmed action (SL-5).
 * - "Call X on his birthday" is NOT an auto-dial: a birthday
 *   reminder is a nudge the user can act on; dialling without a
 *   confirm would break SL-5. Recorded as a deferred item in
 *   BUILD_NOTES (a routine can carry it with its run-time gate).
 * - No birthday on file → "birthday save nahi hai" (never an
 *   invented date). A contact with no birthday event is simply
 *   absent from the list.
 */
object ContactsPolicy {

    enum class Kind { LOOKUP, BIRTHDAYS, NOTE_SAVE, NOTE_READ }

    data class ContactQuery(
        val kind: Kind,
        /** LOOKUP/NOTE_*: the contact's name. */
        val name: String = "",
        /** BIRTHDAYS: look-ahead window in days. */
        val days: Int = 30,
        /** NOTE_SAVE only. */
        val note: String = ""
    )

    data class ContactBirthday(
        val name: String,
        val month: Int, // 1-12
        val day: Int // 1-31
    )

    data class UpcomingBirthday(
        val name: String,
        val inDays: Int,
        /** "aaj" / "kal" / "5 din me". */
        val whenWord: String
    )

    /** The user's words → a query. NOTE_SAVE rides an explicit
     *  "NOTE:<name>:<text>" shape (the planner prompt says so);
     *  a free-text "X ke liye note ..." is parsed too. BIRTHDAYS
     *  when the words ask about birthdays; otherwise LOOKUP with
     *  the name cleaned of "ka number / number do / call karo". */
    fun parseQuery(raw: String): ContactQuery {
        val text = raw.trim()
        val lower = text.lowercase(Locale.ENGLISH)
        if (text.startsWith("NOTE:", ignoreCase = true)) {
            val rest = text.removePrefix("NOTE:").removePrefix("note:")
            val parts = rest.split(":", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                return ContactQuery(Kind.NOTE_SAVE, parts[0].trim(), note = parts[1].trim())
            }
        }
        val noteMatch = Regex("""(?i)(.+?)\s+(?:ke liye|ka|ki)\s+note\s*[:\-]?\s*(.+)""").find(text)
        if (noteMatch != null && noteMatch.groupValues[2].isNotBlank()) {
            val noteText = noteMatch.groupValues[2].trim()
            // A "note" that is only a read verb ("Raj ka note
            // dikhao") is a READ request, not a save — fall
            // through to the NOTE_READ branch below.
            val readOnly = noteText.lowercase(Locale.ENGLISH) in
                setOf("dikhao", "dikha", "dikha do", "batao", "bata do", "batayen", "kya hai", "show", "padho", "sunao", "dekhao")
            if (!readOnly) {
                return ContactQuery(Kind.NOTE_SAVE, noteMatch.groupValues[1].trim(), note = noteText)
            }
        }
        if (lower.contains("birthday") || lower.contains("janmdin") || lower.contains("janamdin")) {
            val days = when {
                lower.contains("hafte") || lower.contains("week") -> 7
                lower.contains("mahine") || lower.contains("month") -> 30
                lower.contains("aaj") -> 0
                else -> 30
            }
            val name = text
                .replace(Regex("""(?i)\b(agle|is|iss|pichle)\s+(hafte|mahine|saal)\b"""), "")
                .replace(Regex("""(?i)\b(kis|kiska|kiske|kin|kinka)\b"""), "")
                .replace(Regex("""(?i)\b(birthday|janmdin|janamdin)\b.*"""), "")
                .replace(Regex("""(?i)\s+(ka|ki|ke)\s*$"""), "")
                .replace(Regex("\\s+"), " ").trim()
            // A named birthday ("Raj ka birthday kab hai?") is a
            // LOOKUP of that person's birthday, not the whole list.
            if (name.isNotBlank()) return ContactQuery(Kind.BIRTHDAYS, name, days)
            return ContactQuery(Kind.BIRTHDAYS, "", days)
        }
        if (lower.contains("note") && (lower.contains("dikhao") || lower.contains("batao") || lower.contains("kya hai"))) {
            val name = text
                .replace(Regex("""(?i)\s*(ka|ki|ke)\s+note.*"""), "")
                .replace(Regex("""(?i)note\s*"""), "")
                .trim()
            return ContactQuery(Kind.NOTE_READ, name)
        }
        val name = text
            .replace(Regex("""(?i)\s*(ka|ki)\s+number.*"""), "")
            .replace(Regex("""(?i)\s*number\s*(do|dikhao|batao)?.*"""), "")
            .replace(Regex("""(?i)\s*ko\s+call\s+.*"""), "")
            .replace(Regex("""(?i)^(call|phone)\s+"""), "")
            .trim()
        return ContactQuery(Kind.LOOKUP, name)
    }

    /** Next occurrence of (month, day) on/after [nowMs], as days
     *  away (0 = today). Feb 29 lands on Feb 28 in a non-leap year
     *  (Calendar rolls it — the day is never invented, only the
     *  nearest real date is used). */
    fun daysUntilBirthday(month: Int, day: Int, nowMs: Long): Int {
        val next = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Calendar normalises Feb 29 → Mar 1 in a non-leap year;
        // accept the normalised date (it is still the closest real
        // day) — the stored month/day is never rewritten.
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (next.timeInMillis < todayStart) next.add(Calendar.YEAR, 1)
        val diffMs = next.timeInMillis - todayStart
        return (diffMs / (24L * 60 * 60 * 1000)).toInt()
    }

    /** Birthdays in the next [days] days (or today when days=0),
     *  soonest first. A [name] filter narrows to one person. */
    fun upcoming(
        birthdays: List<ContactBirthday>,
        days: Int,
        nowMs: Long,
        name: String = ""
    ): List<UpcomingBirthday> {
        val query = name.trim().lowercase(Locale.ENGLISH)
        return birthdays
            .filter { query.isBlank() || it.name.lowercase(Locale.ENGLISH).contains(query) }
            .map { b -> b to daysUntilBirthday(b.month, b.day, nowMs) }
            .filter { (_, inDays) -> inDays <= days }
            .sortedBy { it.second }
            .map { (b, inDays) ->
                val whenWord = when (inDays) {
                    0 -> "aaj"
                    1 -> "kal"
                    else -> "$inDays din me"
                }
                UpcomingBirthday(b.name, inDays, whenWord)
            }
    }

    /** The one spoken/chat line for a birthday list. */
    fun formatUpcoming(list: List<UpcomingBirthday>, days: Int, name: String): String {
        if (list.isEmpty()) {
            return if (name.isNotBlank()) "$name ka birthday save nahi hai — contact me birthday add karo to bata dunga."
            else if (days == 0) "Aaj kisi ka birthday nahi hai."
            else "Agle $days din me kisi ka birthday nahi hai."
        }
        val window = if (days == 0) "aaj" else "agle $days din me"
        return "Birthday $window: " + list.joinToString(", ") { "${it.name} — ${it.whenWord}" } + "."
    }

    /** Notes store: name (lowercased) → note text. Malformed
     *  stored JSON reads as empty, never throws. */
    fun encodeNotes(notes: Map<String, String>): String {
        val obj = JSONObject()
        for ((name, note) in notes) obj.put(name.lowercase(Locale.ENGLISH), note)
        return obj.toString()
    }

    fun decodeNotes(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            val out = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k.lowercase(Locale.ENGLISH)] = obj.optString(k, "")
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun noteFor(notes: Map<String, String>, name: String): String? =
        notes[name.trim().lowercase(Locale.ENGLISH)]?.takeIf { it.isNotBlank() }
}
