package com.jarvis.autonomous.live

/** 2.3.6 L1 pure policy: scopes kam-se-kam, expiry, error sach,
 * broadcast plan. Koi secret yahan nahi, Android import nahi. */
object YouTubeOAuthPolicy {
    const val SCOPE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
    const val SCOPE_FORCE_SSL = "https://www.googleapis.com/auth/youtube.force-ssl"
    val KADAM_A = listOf(SCOPE_READONLY)
    val KADAM_B = listOf(SCOPE_READONLY, SCOPE_FORCE_SSL)
    const val AI_DISCLOSURE = "Ye live Jarvis AI assistant ke saath hai."
    const val TOKEN_LIFE_MS = 55L * 60L * 1000L

    enum class SetupState { NOT_SETUP, NEEDS_GCP, READY_READ, READY_WRITE, EXPIRED }

    fun setupState(hasToken: Boolean, expiryMs: Long, scopes: Set<String>, nowMs: Long): SetupState = when {
        !hasToken -> SetupState.NOT_SETUP
        // expiry=0 = samay likha hi nahi, getValid null
        // deta hai — READY jhooth tha, EXPIRED sach.
        // 2.4.3 L2 seema mel: isValid/Token241 wali
        // now+30s seema hi, aakhri 30s READY jhooth band.
        expiryMs <= nowMs + 30_000L -> SetupState.EXPIRED
        SCOPE_FORCE_SSL in scopes -> SetupState.READY_WRITE
        SCOPE_READONLY in scopes -> SetupState.READY_READ
        else -> SetupState.NEEDS_GCP
    }

    fun isValid(expiryMs: Long, nowMs: Long): Boolean = expiryMs > nowMs + 30_000L

    fun sachLine(state: SetupState, email: String = ""): String = when (state) {
        SetupState.NOT_SETUP -> "YouTube setup baaki hai — GCP me YouTube Data API v3 enable + Android OAuth client banao, phir Connect dabao. Tab tak chat/broadcast nahi chalega; stream key se live phir bhi ho sakta hai."
        SetupState.NEEDS_GCP -> "YouTube access adhoora hai — GCP setup kadam pure karke dobara Connect karo."
        SetupState.READY_READ -> "YouTube juda hai${if (email.isNotBlank()) " ($email)" else ""} — chat padhna + chatId auto chalega. Chat likhna/broadcast ke liye Kadam B access do."
        SetupState.READY_WRITE -> "YouTube juda hai${if (email.isNotBlank()) " ($email)" else ""} — chat + broadcast dono ka access hai."
        SetupState.EXPIRED -> "YouTube token expire ho gaya/hone wala hai — dobara Connect karo. Stream band nahi hoga."
    }

    /** HTTP code + Google reason -> Hinglish sach. Body kabhi UI me nahi. */
    fun errorSach(code: Int, reason: String): String = when {
        code == 401 -> "YouTube token expire/invalid — dobara connect karo."
        reason.contains("quota", true) -> "YouTube API ka aaj ka quota khatam — kal dobara, stream key wala live phir bhi chalega."
        reason.contains("insufficient", true) || reason.contains("scope", true) ->
            "Access kam hai — Kadam B (chat likhna + broadcast) wala access do."
        reason.contains("liveChatDisabled", true) || reason.contains("liveChatEnded", true) ->
            "Is live par chat band/khatam hai — chat nahi chalega."
        code == 403 -> "YouTube ne mana kiya (403) — GCP me API enable + test user + channel live eligibility check karo."
        else -> "YouTube API error ($code) — dobara koshish karo."
    }

    fun parseReason(json: String): String =
        Regex(""""reason"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1).orEmpty()

    data class BroadcastPlan(
        val title: String,
        val description: String = "",
        val privacy: String = "unlisted",
    ) {
        fun validated(): BroadcastPlan? {
            val t = title.trim()
            if (t.isEmpty() || t.length > 100) return null
            val p = privacy.lowercase()
            if (p !in setOf("unlisted", "private", "public")) return null
            val d = description.trim()
            val full = if (d.contains(AI_DISCLOSURE)) d
                else listOf(d, AI_DISCLOSURE).filter { it.isNotBlank() }.joinToString("\n")
            return copy(title = t, description = full, privacy = p)
        }
    }

    val GCP_KADAM = listOf(
        "1. Google Cloud Console kholo → project chuno/banao → YouTube Data API v3 enable karo.",
        "2. OAuth consent screen: External, app naam do, apna email test user me jodo (unverified warning aayegi — Google ka niyam hai).",
        "3. Credentials → OAuth client ID → Android → package com.jarvis.autonomous + neeche wala SHA-1 daalo. Client secret banta hi nahi — kuch paste nahi karna.",
        "4. Yahan wapas aakar 'YouTube connect karo' dabao → Google consent me haan karo.",
        "5. Chat likhna/broadcast chahiye to Kadam B wala button dabao.",
        "6. YouTube Studio me channel par live streaming enable ho (pehli baar ~24 ghante lag sakte hain).",
    )
}
