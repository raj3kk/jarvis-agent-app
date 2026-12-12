package com.jarvis.autonomous.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * 1.87.0-PRO (vc152) — Lite + people.
 *
 * A6 lite / data-saver: text-first mode, image compression,
 * Wi-Fi-only background option, per-task data estimate, APK
 * size budget (CI gate in build-apk.yml, budget yahan pin hai).
 * C13 people/groups pages: sirf user-confirmed facts, encrypted
 * on-device storage, contacts seed naam-only, inference KABHI
 * nahi, personal data hub par KABHI nahi (is file me koi
 * network/hub code hai hi nahi — CI grep gate bhi hai).
 *
 * SL-1..17 + speaking rules laagu: paisa/PIN/OTP/captcha auto
 * nahi; bolna sirf result/sawal/blocker/confirm.
 */
object LitePeople {

    // ---------- A6: lite / data-saver ----------

    /** APK budget: CI gate isse bada release APK fail karega. */
    const val APK_BUDGET_BYTES = 100L * 1024 * 1024 // 100 MiB

    fun apkWithinBudget(sizeBytes: Long): Boolean =
        sizeBytes in 1..APK_BUDGET_BYTES

    data class LiteSettings(
        val enabled: Boolean = false,
        val textFirst: Boolean = true,
        val wifiOnlyBackground: Boolean = false,
        val imageMaxDim: Int = 1024,
        val imageQuality: Int = 60
    ) {
        fun normalized(): LiteSettings = copy(
            imageMaxDim = imageMaxDim.coerceIn(320, 4096),
            imageQuality = imageQuality.coerceIn(30, 95)
        )
    }

    enum class Network { WIFI, MOBILE, NONE, UNKNOWN }

    enum class BackgroundDecision { RUN, DEFER_WIFI_ONLY, DEFER_NO_NETWORK }

    /**
     * Wi-Fi-only background: mobile data par background kaam
     * rukega (user ke saamne wala kaam kabhi nahi rukega).
     * Network na ho to background defer — retry baad me.
     */
    fun backgroundDecision(
        settings: LiteSettings,
        network: Network,
        userInitiated: Boolean
    ): BackgroundDecision {
        if (userInitiated) return BackgroundDecision.RUN
        if (network == Network.NONE) return BackgroundDecision.DEFER_NO_NETWORK
        if (settings.enabled && settings.wifiOnlyBackground &&
            network == Network.MOBILE
        ) return BackgroundDecision.DEFER_WIFI_ONLY
        return BackgroundDecision.RUN
    }

    enum class TaskKind { CHAT, SEARCH, IMAGE_ASK, PAGE_READ, VOICE }

    data class DataEstimate(val bytes: Long, val note: String) {
        val kb: Long get() = (bytes + 1023) / 1024
    }

    /**
     * Per-task data estimate (andaza, bill nahi): text ka size +
     * jawab ka aam size + image (lite me compressed andaza,
     * text-first me image bheja hi nahi jayega jab tak user na kahe).
     */
    fun estimateTaskData(
        kind: TaskKind,
        inputChars: Int,
        imageCount: Int,
        imageBytesEach: Long,
        settings: LiteSettings,
        userAskedImage: Boolean = false
    ): DataEstimate {
        val textBytes = max(0, inputChars) * 2L + 512
        val replyBytes = when (kind) {
            TaskKind.CHAT -> 4_000L
            TaskKind.SEARCH -> 60_000L
            TaskKind.IMAGE_ASK -> 4_000L
            TaskKind.PAGE_READ -> 120_000L
            TaskKind.VOICE -> 90_000L
        }
        var imageBytes = 0L
        var note = "Text pehle jayega."
        if (imageCount > 0) {
            val skip = settings.enabled && settings.textFirst && !userAskedImage
            if (skip) {
                note = "Text-first: image nahi jayega, sirf text — data bachega."
            } else {
                val each = if (settings.enabled) {
                    compressedEstimate(imageBytesEach, settings)
                } else imageBytesEach
                imageBytes = each * imageCount
                note = if (settings.enabled) {
                    "Image chhota karke jayega."
                } else "Image jaisa hai waisa jayega."
            }
        }
        val total = textBytes + replyBytes + imageBytes
        return DataEstimate(total, note)
    }

    /** Compressed size andaza: quality ratio par aadharit. */
    fun compressedEstimate(originalBytes: Long, settings: LiteSettings): Long {
        if (originalBytes <= 0) return 0
        val s = settings.normalized()
        val ratio = (s.imageQuality / 100.0) * 0.55
        return max(8_192L, (originalBytes * ratio).roundToLong())
            .coerceAtMost(originalBytes)
    }

    data class CompressPlan(
        val targetWidth: Int,
        val targetHeight: Int,
        val quality: Int,
        val estimatedBytes: Long
    )

    fun compressPlan(
        origWidth: Int,
        origHeight: Int,
        origBytes: Long,
        settings: LiteSettings
    ): CompressPlan {
        val s = settings.normalized()
        val maxDim = if (s.enabled) s.imageMaxDim else 2048
        val quality = if (s.enabled) s.imageQuality else 85
        val longest = max(origWidth, origHeight).coerceAtLeast(1)
        val scale = min(1.0, maxDim.toDouble() / longest)
        val w = max(1, (origWidth * scale).roundToLong().toInt())
        val h = max(1, (origHeight * scale).roundToLong().toInt())
        val est = if (s.enabled) compressedEstimate(origBytes, s)
        else origBytes
        return CompressPlan(w, h, quality, est)
    }

    /** Asli compression: decode -> scale -> JPEG. Fail par null. */
    fun compressImageBytes(
        input: ByteArray,
        settings: LiteSettings
    ): ByteArray? {
        return try {
            val bmp = BitmapFactory.decodeByteArray(input, 0, input.size)
                ?: return null
            val plan = compressPlan(bmp.width, bmp.height, input.size.toLong(), settings)
            val scaled = if (plan.targetWidth == bmp.width &&
                plan.targetHeight == bmp.height
            ) bmp else Bitmap.createScaledBitmap(
                bmp, plan.targetWidth, plan.targetHeight, true
            )
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, plan.quality, out)
            out.toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    // ---------- C13: people / groups (on-device only) ----------

    data class Fact(
        val text: String,
        val confirmedByUser: Boolean,
        val source: String,
        val addedAtMs: Long
    )

    data class PersonPage(
        val id: String,
        val name: String,
        val facts: List<Fact> = emptyList(),
        val groupIds: List<String> = emptyList()
    )

    data class GroupPage(
        val id: String,
        val name: String,
        val memberIds: List<String> = emptyList(),
        val facts: List<Fact> = emptyList()
    )

    /**
     * Fact sirf tab jab user ne khud confirm kiya ho.
     * Inference / andaza / suna-sunaya fact KABHI save nahi hoga.
     */
    fun addFact(page: PersonPage, fact: Fact): PersonPage? {
        if (!fact.confirmedByUser) return null
        val clean = fact.text.trim()
        if (clean.isEmpty() || clean.length > 500) return null
        if (page.facts.any { it.text.equals(clean, ignoreCase = true) }) return page
        return page.copy(facts = page.facts + fact.copy(text = clean))
    }

    fun addGroupFact(page: GroupPage, fact: Fact): GroupPage? {
        if (!fact.confirmedByUser) return null
        val clean = fact.text.trim()
        if (clean.isEmpty() || clean.length > 500) return null
        if (page.facts.any { it.text.equals(clean, ignoreCase = true) }) return page
        return page.copy(facts = page.facts + fact.copy(text = clean))
    }

    /**
     * Contacts seed NAAM-ONLY: sirf naam se page banta hai,
     * number/email/photo/fact kuch nahi aata. Duplicate naam
     * (case-insensitive) dobara nahi banta.
     */
    fun seedFromContactNames(
        existing: List<PersonPage>,
        names: List<String>
    ): List<PersonPage> {
        val seen = existing.map { it.name.lowercase() }.toMutableSet()
        val out = existing.toMutableList()
        for (raw in names) {
            val name = raw.trim()
            if (name.isEmpty() || name.length > 80) continue
            if (!seen.add(name.lowercase())) continue
            out.add(PersonPage(id = UUID.randomUUID().toString(), name = name))
        }
        return out
    }

    fun newPerson(name: String): PersonPage? {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 80) return null
        return PersonPage(id = UUID.randomUUID().toString(), name = clean)
    }

    fun newGroup(name: String): GroupPage? {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 80) return null
        return GroupPage(id = UUID.randomUUID().toString(), name = clean)
    }

    /**
     * Personal data hub par KABHI nahi: hub ke liye payload
     * hamesha khaali hai. Ye function test se pin hai — koi
     * future change yahan personal data nahi daal sakta bina
     * test tode.
     */
    fun hubPayload(
        people: List<PersonPage>,
        groups: List<GroupPage>
    ): Map<String, Any> = emptyMap()

    // ---------- storage (encrypted on-device) ----------

    private const val LITE_PREFS = "jarvis_lite"
    private const val PEOPLE_PREFS = "jarvis_people_encrypted"

    fun saveSettings(context: Context, settings: LiteSettings) {
        val s = settings.normalized()
        context.getSharedPreferences(LITE_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", s.enabled)
            .putBoolean("textFirst", s.textFirst)
            .putBoolean("wifiOnlyBackground", s.wifiOnlyBackground)
            .putInt("imageMaxDim", s.imageMaxDim)
            .putInt("imageQuality", s.imageQuality)
            .apply()
    }

    fun loadSettings(context: Context): LiteSettings {
        val p = context.getSharedPreferences(LITE_PREFS, Context.MODE_PRIVATE)
        return LiteSettings(
            enabled = p.getBoolean("enabled", false),
            textFirst = p.getBoolean("textFirst", true),
            wifiOnlyBackground = p.getBoolean("wifiOnlyBackground", false),
            imageMaxDim = p.getInt("imageMaxDim", 1024),
            imageQuality = p.getInt("imageQuality", 60)
        ).normalized()
    }

    private fun encryptedPrefs(context: Context) =
        EncryptedSharedPreferences.create(
            context,
            PEOPLE_PREFS,
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

    private fun factJson(f: Fact): JSONObject = JSONObject()
        .put("text", f.text)
        .put("confirmed", f.confirmedByUser)
        .put("source", f.source)
        .put("at", f.addedAtMs)

    private fun factFrom(o: JSONObject): Fact = Fact(
        text = o.optString("text"),
        confirmedByUser = o.optBoolean("confirmed", false),
        source = o.optString("source"),
        addedAtMs = o.optLong("at", 0L)
    )

    fun peopleToJson(people: List<PersonPage>): String {
        val arr = JSONArray()
        for (p in people) {
            val facts = JSONArray()
            p.facts.forEach { facts.put(factJson(it)) }
            arr.put(
                JSONObject().put("id", p.id).put("name", p.name)
                    .put("facts", facts)
                    .put("groups", JSONArray(p.groupIds))
            )
        }
        return arr.toString()
    }

    fun peopleFromJson(json: String): List<PersonPage> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = mutableListOf<PersonPage>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val factsArr = o.optJSONArray("facts") ?: JSONArray()
            // Sirf confirmed facts hi wapas aayenge — unconfirmed
            // kahin se aa bhi jaye to load par gir jayega.
            val facts = (0 until factsArr.length())
                .map { factFrom(factsArr.getJSONObject(it)) }
                .filter { it.confirmedByUser && it.text.isNotBlank() }
            val gArr = o.optJSONArray("groups") ?: JSONArray()
            out.add(
                PersonPage(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    facts = facts,
                    groupIds = (0 until gArr.length()).map { gArr.optString(it) }
                )
            )
        }
        return out.filter { it.name.isNotBlank() }
    }

    fun groupsToJson(groups: List<GroupPage>): String {
        val arr = JSONArray()
        for (g in groups) {
            val facts = JSONArray()
            g.facts.forEach { facts.put(factJson(it)) }
            arr.put(
                JSONObject().put("id", g.id).put("name", g.name)
                    .put("members", JSONArray(g.memberIds))
                    .put("facts", facts)
            )
        }
        return arr.toString()
    }

    fun groupsFromJson(json: String): List<GroupPage> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        val out = mutableListOf<GroupPage>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val factsArr = o.optJSONArray("facts") ?: JSONArray()
            val facts = (0 until factsArr.length())
                .map { factFrom(factsArr.getJSONObject(it)) }
                .filter { it.confirmedByUser && it.text.isNotBlank() }
            val mArr = o.optJSONArray("members") ?: JSONArray()
            out.add(
                GroupPage(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    memberIds = (0 until mArr.length()).map { mArr.optString(it) },
                    facts = facts
                )
            )
        }
        return out.filter { it.name.isNotBlank() }
    }

    fun savePeople(context: Context, people: List<PersonPage>) {
        encryptedPrefs(context).edit()
            .putString("people", peopleToJson(people)).apply()
    }

    fun loadPeople(context: Context): List<PersonPage> =
        peopleFromJson(encryptedPrefs(context).getString("people", "") ?: "")

    fun saveGroups(context: Context, groups: List<GroupPage>) {
        encryptedPrefs(context).edit()
            .putString("groups", groupsToJson(groups)).apply()
    }

    fun loadGroups(context: Context): List<GroupPage> =
        groupsFromJson(encryptedPrefs(context).getString("groups", "") ?: "")

    /** Erasure: people/groups ka saara data phone se saaf. */
    fun eraseAll(context: Context) {
        encryptedPrefs(context).edit().clear().apply()
    }

    /** Bolne wali line: sirf result, raw data kabhi nahi. */
    fun spokenSummary(peopleCount: Int, liteOn: Boolean): String =
        (if (liteOn) "Lite mode chalu hai. " else "Lite mode band hai. ") +
            "$peopleCount logon ke page phone par hi hain."
}
