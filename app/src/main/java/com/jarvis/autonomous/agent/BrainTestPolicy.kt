package com.jarvis.autonomous.agent

import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

/**
 * 2.0.8-PRO (vc173) — Brain Test section ki pure policy.
 * User order 2026-12-16 06:46 + jod 06:48 IST: alag section,
 * result upar, input+upload+send, niche LIVE preview, per-second
 * status, fail par 1 minute tak try phir FAILED report save,
 * signin+teeno status wahi section me, auto provider login/guest
 * haalat-anusar. Password/OTP save kabhi nahi — report me sirf
 * redacted preview jata hai.
 *
 * Sach seema (AAR inspect 2026-12-16): SDK v0.4.7 public Brain
 * API me WebView/preview/screenshot exposure hai hi nahi, lanes
 * BrainEngine ke andar private hain. Isliye preview = har second
 * asal state() tabs/lanes + logged_in + chosen provider/mode +
 * progress + partial reply. Jhoothi tasveer kabhi nahi.
 */
object BrainTestPolicy {

    /** Fail par kul try window — 1 minute, phir FAILED + report. */
    const val TRY_WINDOW_MS: Long = 60_000L

    /** Report me aakhri itni entry rehti hain. */
    const val REPORT_CAP: Int = 30

    fun remainingMs(startMs: Long, nowMs: Long): Long =
        (TRY_WINDOW_MS - (nowMs - startMs)).coerceAtLeast(0L)

    fun windowKhatm(startMs: Long, nowMs: Long): Boolean =
        nowMs - startMs >= TRY_WINDOW_MS

    fun windowLine(startMs: Long, nowMs: Long): String {
        val beeta = ((nowMs - startMs).coerceAtLeast(0L) / 1000L)
        val bacha = remainingMs(startMs, nowMs) / 1000L
        return "Try window: ${beeta}s beeta, ${bacha}s bacha (kul 60s)"
    }

    // ---------- Kaam pehchan + auto plan ----------
    fun classify(prompt: String, hasFiles: Boolean): BrainWork {
        if (hasFiles) return BrainWork.FILE
        return BrainMediaPolicy.catchWork(prompt)
            ?: BrainTrainPolicy.classify(prompt)
    }

    fun effectivePrompt(prompt: String, hasFiles: Boolean): String {
        val clean = prompt.trim()
        if (clean.isNotBlank()) return clean
        return if (hasFiles) {
            "Is file ko padh/dekh/sun kar saar batao, mukhya baatein " +
                "saaf Hinglish me."
        } else ""
    }

    /**
     * Brain Test hamesha AUTO: login/guest haalat dekh ke jo
     * chal sakta hai wahi kram (BrainAuto.plan) — bina login
     * guest-only, login par login pehle, file AI Mode guest
     * pehle, video bina login khaali (HUD popup wala rasta).
     */
    fun autoPlan(
        work: BrainWork,
        loggedIn: Boolean,
        health: BrainHealth = BrainHealth(),
        nowMs: Long = System.currentTimeMillis()
    ): List<BrainAttempt> = BrainAuto.plan(
        work, BrainLaneProvider.AUTO, BrainMode.AUTO, loggedIn, health, nowMs)

    fun providerName(provider: String): String = when (provider.lowercase()) {
        "gemini" -> "Gemini"
        "chatgpt" -> "ChatGPT"
        "flow" -> "Flow"
        "aimode" -> "AI Mode"
        else -> provider
    }

    /** Chosen provider/mode live status line (jod 06:48). */
    fun chosenLine(attempt: BrainAttempt): String =
        "Auto ne chuna: ${providerName(attempt.provider)} " +
            "(${attempt.mode}) — haalat ke hisaab se jo chal sakta hai wahi"

    fun kindFor(work: BrainWork): String = work.name.lowercase()

    // ---------- Live preview (state map se sach) ----------
    fun previewSeemaLine(): String =
        "Ye asal browser hai — SDK ka background WebView hi yahan " +
            "live dikh raha hai, screenshot ya nakli tasveer nahi. " +
            "Tap SDK ne band rakha hai taaki automation na bigde; " +
            "page jo karega wahi live dikhega."

    /**
     * Kaunsi lane front dikhe: chosen provider+mode exact, warna
     * wahi provider, warna sabse upar wali (aakhri) lane.
     * Lane keys SDK ke andar mixed-case hain (gemini|guest,
     * Gemini|login) — isliye case-insensitive match.
     */
    fun activeLaneKey(
        provider: String, mode: String, keys: List<String>
    ): String? {
        if (keys.isEmpty()) return null
        if (provider.isBlank()) {
            // 2.1.1: login lane pehle — purani guest page front
            // dikhna hi "signin nahi hua" wala bhram tha.
            val loginKeys = keys.filter {
                it.substringAfter("|").equals("login", ignoreCase = true)
            }
            return loginKeys.lastOrNull {
                it.substringBefore("|").lowercase() in
                    setOf("gemini", "flow", "chatgpt")
            } ?: loginKeys.lastOrNull() ?: keys.last()
        }
        val exact = keys.lastOrNull {
            it.equals("$provider|$mode", ignoreCase = true)
        }
        if (exact != null) return exact
        val sameProvider = keys.lastOrNull {
            it.substringBefore("|").equals(provider, ignoreCase = true)
        }
        return sameProvider ?: keys.last()
    }

    fun previewLines(state: Map<String, Any?>, loggedIn: Boolean): List<String> {
        val lines = mutableListOf<String>()
        val version = state["version"]?.toString()?.takeIf { it.isNotBlank() }
        lines.add(
            "SDK" + (version?.let { " v$it" } ?: "") + " background browser: " +
                if (loggedIn) "login hai, teeno jud sakte hain"
                else "login nahi hai, guest lane chalegi")
        val keepAlive = state["keep_alive"]
        if (keepAlive != null) {
            lines.add("Keep-alive: " +
                if (keepAlive == true || keepAlive.toString() == "true")
                    "ON (lane garam rehti hai)" else "OFF")
        }
        val tabs = state["tabs"] as? Map<*, *>
        if (tabs.isNullOrEmpty()) {
            lines.add("Tabs: abhi koi lane nahi khuli — send karte hi " +
                "lane khulegi aur yahan live dikhegi")
        } else {
            lines.add("Tabs (live):")
            tabs.entries.sortedBy { it.key.toString() }.forEach { (k, v) ->
                lines.add("  • $k : ${v?.toString()?.ifBlank { "khali" } ?: "khali"}")
            }
        }
        val lanes = state["lanes"] as? Map<*, *>
        if (!lanes.isNullOrEmpty()) {
            lines.add("Lanes: " + lanes.entries
                .sortedBy { it.key.toString() }
                .joinToString(", ") { "${it.key}=${it.value}" })
        }
        return lines
    }

    // ---------- Teeno signin status ----------
    data class TeenoStatus(val name: String, val signedIn: Boolean,
        val line: String)

    /**
     * Teeno ka status sach se: HUD verify list pakka saboot hai,
     * uske baad state tabs me login lane taiyaar dikhna, warna
     * login hai par verify baki / login nahi guest. Pakka daava
     * bina saboot kabhi nahi.
     */
    fun teenoStatus(
        loggedIn: Boolean,
        state: Map<String, Any?>,
        verified: List<String>
    ): List<TeenoStatus> {
        val tabs = (state["tabs"] as? Map<*, *>) ?: emptyMap<Any, Any>()
        return listOf("Gemini" to "gemini", "Flow" to "flow",
            "ChatGPT" to "chatgpt").map { (name, key) ->
            val tabTaiyaar = tabs.entries.any { (k, v) ->
                val ks = k.toString().lowercase()
                val vs = v?.toString()?.trim()?.lowercase() ?: ""
                ks.startsWith("$key|login") &&
                    vs.isNotBlank() && vs != "khali" && vs != "empty"
            }
            when {
                verified.any { it.equals(name, ignoreCase = true) } ->
                    TeenoStatus(name, true,
                        "✅ $name — signin verify ho gaya")
                tabTaiyaar ->
                    TeenoStatus(name, true,
                        "✅ $name — login session dikha (lane taiyaar)")
                loggedIn ->
                    TeenoStatus(name, false,
                        "⏳ $name — login hai, verify baki hai")
                name == "Flow" ->
                    TeenoStatus(name, false,
                        "❌ $name — login nahi, Flow login bina nahi chalega")
                else ->
                    TeenoStatus(name, false,
                        "❌ $name — login nahi, guest chalega")
            }
        }
    }

    // ---------- Report (persist, redact, cap) ----------
    data class Entry(
        val nowMs: Long,
        val kind: String,
        val promptPreview: String,
        val provider: String,
        val mode: String,
        val attempts: Int,
        val elapsedMs: Long,
        val success: Boolean,
        val code: String,
        val line: String
    )

    /**
     * Report entry banao — prompt/line pehle redact (password/
     * OTP/key/email/phone kabhi save nahi), phir truncate.
     */
    fun entry(
        nowMs: Long, kind: String, prompt: String, provider: String,
        mode: String, attempts: Int, elapsedMs: Long, success: Boolean,
        code: String, line: String
    ): Entry = Entry(
        nowMs = nowMs,
        kind = kind,
        promptPreview = BrainTrainPolicy.redactForBrain(prompt).text
            .trim().take(120),
        provider = provider,
        mode = mode,
        attempts = attempts,
        elapsedMs = elapsedMs,
        success = success,
        code = code,
        line = BrainTrainPolicy.redactForBrain(line).text.trim().take(240)
    )

    fun addEntry(list: List<Entry>, entry: Entry): List<Entry> =
        (listOf(entry) + list).take(REPORT_CAP)

    private fun enc(s: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String =
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)

    fun serialize(list: List<Entry>): String = list.joinToString("\n") { e ->
        listOf(
            e.nowMs.toString(), enc(e.kind), enc(e.promptPreview),
            enc(e.provider), enc(e.mode), e.attempts.toString(),
            e.elapsedMs.toString(), if (e.success) "1" else "0",
            enc(e.code), enc(e.line)
        ).joinToString("|")
    }

    fun parse(raw: String): List<Entry> {
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { row ->
            runCatching {
                val f = row.split("|")
                if (f.size != 10) return@mapNotNull null
                Entry(
                    nowMs = f[0].toLong(),
                    kind = dec(f[1]),
                    promptPreview = dec(f[2]),
                    provider = dec(f[3]),
                    mode = dec(f[4]),
                    attempts = f[5].toInt(),
                    elapsedMs = f[6].toLong(),
                    success = f[7] == "1",
                    code = dec(f[8]),
                    line = dec(f[9])
                )
            }.getOrNull()
        }
    }

    fun reportLine(e: Entry): String {
        val samay = SimpleDateFormat("dd MMM HH:mm:ss", Locale.ENGLISH)
            .format(Date(e.nowMs))
        val sec = (e.elapsedMs / 1000L).coerceAtLeast(0L)
        val haalat = if (e.success) "✅ OK" else "❌ FAILED"
        val rasta = if (e.provider.isNotBlank())
            "${e.provider}|${e.mode}" else "koi rasta nahi chala"
        return "$haalat $samay — ${e.kind} ($rasta, ${e.attempts} try, " +
            "${sec}s)" +
            (if (e.code.isNotBlank()) " [${e.code}]" else "") +
            (if (e.promptPreview.isNotBlank())
                "\n  Sawal: ${e.promptPreview}" else "") +
            (if (e.line.isNotBlank()) "\n  ${e.line}" else "")
    }

    fun reportText(list: List<Entry>): String =
        if (list.isEmpty()) "Brain Test report khaali hai — abhi koi " +
            "send nahi hua."
        else list.joinToString("\n") { reportLine(it) }
}
