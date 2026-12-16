package com.jarvis.autonomous.agent

/**
 * 2.0.5-PRO (vc170) — Brain hybrid routing (pure, unit-tested).
 *
 * Faisla 2026-12-15: Brain naya provider "Brain, bina key" — chat /
 * research / image / video / long-term / website / code / details
 * Brain lane se, executor loop BYOK key se, key na ho to Brain-only
 * imaandaar label. Chaaro Brain provider (ChatGPT/Flow/Gemini/AI Mode)
 * + login/guest dono mode user settings me chunta hai; ye object har
 * kaam ko sahi provider/mode par bhejta hai:
 * - ChatGPT/Gemini: chat/research/code/long-term, login+guest dono.
 * - Flow: video/image, login (guest par saaf human_required).
 * - AI Mode: live-info + file, guest.
 * - Auto: SDK ka apna router (chat/research), image Gemini, video Flow.
 */
enum class BrainLaneProvider(val displayName: String, val sdkName: String) {
    AUTO("Auto (Brain khud chune)", "auto"),
    CHATGPT("ChatGPT", "chatgpt"),
    GEMINI("Gemini", "gemini"),
    FLOW("Flow (image/video)", "flow"),
    AI_MODE("AI Mode (live/file guest)", "aimode")
}

enum class BrainMode(val displayName: String, val sdkName: String) {
    // 2.0.6: default Auto — login session ho to login, warna guest;
    // fail par dusra mode khud (BrainAuto). Choice settings me rehti hai.
    AUTO("Auto (khud chune)", "auto"),
    LOGIN("Login", "login"),
    GUEST("Guest (bina login)", "guest")
}

enum class BrainWork {
    CHAT, RESEARCH, DECIDE, LONGTERM, WEBSITE, CODE, DETAILS,
    IMAGE, VIDEO, LIVE_INFO, FILE, EXECUTOR
}

enum class BrainLane { BRAIN, BYOK, BRAIN_ONLY }

data class BrainMedia(
    val kind: String = "",
    val fileName: String = "",
    val localPath: String = "",
    val fileUri: String = "",
    val mime: String = "",
    val size: Long = 0L
)

data class BrainParsed(
    val text: String = "",
    val files: List<BrainMedia> = emptyList(),
    val state: String = "",
    val hostAction: BrainCommandPolicy.HostAction? = null,
    val countMismatch: String = "",
    val settingsReport: String = ""
)

object BrainRouting {

    /** Kaam kis lane se jayega. Executor BYOK, baaki Brain (on/chuna ho to). */
    fun laneFor(
        work: BrainWork,
        brainEnabled: Boolean,
        brainSelected: Boolean,
        hasByokKey: Boolean
    ): BrainLane {
        val brainOn = brainEnabled || brainSelected
        return when (work) {
            BrainWork.EXECUTOR -> when {
                hasByokKey -> BrainLane.BYOK
                brainOn -> BrainLane.BRAIN_ONLY
                else -> BrainLane.BYOK // key nahi + Brain off: purana saaf NO_KEY error
            }
            else -> if (brainOn) BrainLane.BRAIN else BrainLane.BYOK
        }
    }

    /** Key na ho to imaandaar Brain-only label; key ho to null. */
    fun brainOnlyLabel(hasByokKey: Boolean, brainEnabled: Boolean, brainSelected: Boolean): String? =
        if (!hasByokKey && (brainEnabled || brainSelected)) {
            "Brain-only mode (bina API key): chat/research/image/video Brain se chalega, " +
                "phone ke kaam (executor) bhi Brain se honge — dheere ho sakte hain. " +
                "Tez kaam ke liye AI Brain me apni API key daal do."
        } else null

    /** SDK provider naam — har kaam sahi jagah. */
    fun sdkProvider(work: BrainWork, choice: BrainLaneProvider): String = when (work) {
        BrainWork.VIDEO -> "flow"
        BrainWork.LIVE_INFO -> "aimode"
        BrainWork.IMAGE -> when (choice) {
            BrainLaneProvider.FLOW -> "flow"
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.AI_MODE -> "gemini" // AI Mode image login mangta hai; Gemini sahi jagah
            else -> "gemini"
        }
        BrainWork.FILE -> when (choice) {
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.AI_MODE -> "aimode"
            else -> "gemini"
        }
        // CHAT/RESEARCH/DECIDE/LONGTERM/WEBSITE/CODE/DETAILS/EXECUTOR
        else -> when (choice) {
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.GEMINI -> "gemini"
            BrainLaneProvider.AI_MODE -> "aimode"
            BrainLaneProvider.FLOW -> "gemini" // Flow chat ke liye nahi hai
            BrainLaneProvider.AUTO -> "auto"
        }
    }

    /** SDK mode naam — live-info hamesha AI Mode guest, baaki user choice. */
    fun sdkMode(work: BrainWork, choice: BrainLaneProvider, mode: BrainMode): String = when {
        work == BrainWork.LIVE_INFO -> "guest"
        mode == BrainMode.AUTO -> "guest" // asal Auto kram BrainAuto.plan me hai
        else -> mode.sdkName
    }

    /**
     * Pehle se saaf mana — jo guest me ho hi nahi sakta wahan jhoothi
     * koshish nahi, seedha human_required wajah. Null = aage badho.
     */
    fun preCheck(work: BrainWork, choice: BrainLaneProvider, mode: BrainMode): String? {
        if (mode == BrainMode.GUEST && work == BrainWork.VIDEO) {
            return "Video ke liye login chahiye bhai — guest me video nahi banta, " +
                "aur tumne Guest chuna hai isliye bina bole login rasta nahi chalaya. " +
                "Mode Auto/Login karke Brain login dabao, login hote hi video khud bana dunga."
        }
        if (mode == BrainMode.GUEST && work == BrainWork.IMAGE &&
            choice == BrainLaneProvider.FLOW
        ) {
            return "Chuna hua provider guest me image nahi bana sakta bhai — " +
                "bina bole dusra provider nahi chalaya. Mode Auto/Login karo ya provider Auto karo."
        }
        return null
    }

    /** Sakht timeout — Brain lane dheemi hai par atki kabhi nahi rahegi. */
    fun timeoutMs(work: BrainWork): Long = when (work) {
        BrainWork.CHAT, BrainWork.DECIDE -> 90_000L
        BrainWork.RESEARCH, BrainWork.DETAILS, BrainWork.LIVE_INFO -> 120_000L
        BrainWork.LONGTERM, BrainWork.WEBSITE, BrainWork.CODE -> 240_000L
        BrainWork.IMAGE, BrainWork.FILE -> 300_000L
        BrainWork.VIDEO -> 600_000L
        BrainWork.EXECUTOR -> 90_000L
    }

    /** Long-term/website/code/details ke liye prompt ki sahi jagah wali hidayat. */
    fun promptPrefix(work: BrainWork): String = when (work) {
        BrainWork.WEBSITE ->
            "Tum website banane wale expert ho. Pura code bundle dhache me do: " +
                "har file ===FILE: path=== se, SQL bhi file ke roop me, " +
                "aakhir me ===END===. Chhota badlav ===PATCH: path=== " +
                "---OLD---/---NEW--- se. Aadha code kabhi nahi, " +
                "details invent mat karo.\n\n"
        BrainWork.CODE ->
            "Tum code likhne wale expert ho. Sahi, chalne wala code do, saath me chhoti " +
                "samajh bhi. Galti ho to wajah saaf likho, jhootha daava mat karo.\n\n"
        BrainWork.LONGTERM ->
            "Ye long-term kaam hai. Pehle pura plan banao (phase-wise checklist), phir har " +
                "phase ka kaam saaf likho — kya hua, kya bacha, kya user ko karna hai.\n\n"
        BrainWork.DETAILS ->
            "Neeche diye text/page se details nikaalo — sirf jo asal me likha hai wahi, " +
                "guess bilkul nahi. Jo detail nahi mili wo 'nahi mili' saaf likho.\n\n"
        BrainWork.RESEARCH ->
            "Research karke jawab do — pakki jaankari aur andaza alag-alag saaf likho, " +
                "source mile to naam likho.\n\n"
        else -> ""
    }

    /** Har Brain galti ka saaf Hinglish jawab — kabhi chup nahi. */
    fun errorLine(code: String, wajah: String): String {
        val w = BrainTrainPolicy.sanitizeWajah(wajah)
        return when (code.trim().lowercase()) {
            "human_required", "login_chahiye", "login_required" ->
                "Brain ko login chahiye bhai — Settings me Brain login dabakar khud sign in karo " +
                    "(password/OTP/captcha tum khud doge), phir dobara bolo." +
                    if (w.isNotBlank()) " Wajah: $w" else ""
            "quota_exceeded", "quota" ->
                "Muft seema (quota) khatm ho gayi bhai — kuch der baad dobara bolo, " +
                    "main khud phir koshish karunga, ya apni API key se chalao." +
                    if (w.isNotBlank()) " Wajah: $w" else ""
            "timeout" ->
                "Jawab dene me bahut der lag gayi bhai — dobara bolo, " +
                    "main khud dusre raste se koshish karunga."
            "lane_busy" ->
                "Brain par pehle se kaam chal raha hai bhai — thodi der ruk kar dobara bolo."
            "provider_unavailable", "unavailable" ->
                "Abhi jawab nahi aa raha bhai — thodi der baad dobara bolo, " +
                    "main khud phir koshish karunga." + if (w.isNotBlank()) " Wajah: $w" else ""
            "kill_switch" ->
                "Brain band kiya gaya hai bhai — Settings me Brain ON karke dobara bolo."
            "bad_request" ->
                "Brain ko bheja gaya kaam sahi nahi laga bhai — simple shabdon me dobara bolo." +
                    if (w.isNotBlank()) " Wajah: $w" else ""
            else ->
                if (w.isNotBlank()) "Brain se jawab nahi aaya bhai — $w"
                else "Brain se jawab nahi aaya bhai — dobara bolo, ya apni API key se chalao."
        }
    }

    /** SDK result map -> Jarvis dhacha (text + files). Pure. */
    fun parseResult(result: Map<String, Any?>): BrainParsed {
        val delivery = result["delivery"] as? Map<*, *>
        val text = listOf(
            delivery?.get("text"), result["reply"], result["text"],
            result["answer"], result["summary"]
        ).firstOrNull { it is String && it.isNotBlank() } as? String ?: ""
        val files = mutableListOf<BrainMedia>()
        fun addMedia(m: Map<*, *>) {
            val media = BrainMedia(
                kind = (m["kind"] as? String) ?: "",
                fileName = (m["file_name"] as? String) ?: (m["name"] as? String) ?: "",
                localPath = (m["local_path"] as? String) ?: "",
                fileUri = (m["file_uri"] as? String) ?: (m["shared_uri"] as? String) ?: "",
                mime = (m["mime"] as? String) ?: "",
                size = (m["size"] as? Number)?.toLong() ?: 0L
            )
            if (media.fileName.isNotBlank() || media.localPath.isNotBlank() ||
                media.fileUri.isNotBlank()
            ) files.add(media)
        }
        (delivery?.get("media") as? Map<*, *>)?.let { addMedia(it) }
        (delivery?.get("media_items") as? List<*>)?.forEach {
            (it as? Map<*, *>)?.let { m -> addMedia(m) }
        }
        (delivery?.get("files") as? List<*>)?.forEach {
            (it as? Map<*, *>)?.let { m -> addMedia(m) }
        }
        (result["files"] as? List<*>)?.forEach {
            (it as? Map<*, *>)?.let { m -> addMedia(m) }
        }
        val state = (result["state"] as? String) ?: ""
        val host = BrainCommandPolicy.hostAction(result)
        val mismatch = when {
            delivery?.get("mismatch") == true ->
                (delivery["wajah"] as? String) ?: "jitni file mangi thi utni nahi aayi"
            delivery?.get("count_mismatch") != null ->
                delivery["count_mismatch"].toString()
            else -> ""
        }
        val report = (result["settings_report"] ?: delivery?.get("settings_report"))
            ?.toString()?.take(300) ?: ""
        val line = when {
            BrainCommandPolicy.isHostActionState(state) && host != null ->
                BrainCommandPolicy.hostActionLine(host)
            BrainCommandPolicy.isConfirmationState(state) ->
                BrainCommandPolicy.confirmationLine(text.trim())
            else -> text.trim()
        }
        return BrainParsed(
            text = line,
            files = files.distinctBy { it.localPath + "|" + it.fileUri + "|" + it.fileName },
            state = state,
            hostAction = host,
            countMismatch = mismatch,
            settingsReport = report
        )
    }
}

/**
 * 2.0.5 — Google AI Studio API key policy (pure).
 * Signin user khud karega; key sirf phone par, kabhi log/hub me nahi.
 * Guest me Google account hi nahi hota, isliye guest API key asal me
 * banti hi nahi — ye sach saaf bola jayega, jhootha daava kabhi nahi.
 */
object AiStudioKeyPolicy {
    const val APIKEY_URL = "https://aistudio.google.com/apikey"

    private val KEY_REGEX = Regex("""(AIza[0-9A-Za-z_\-]{30,}|AQ\.[0-9A-Za-z_\-]{20,})""")

    /** Page text se asal key; masked (••••) key kabhi nahi milegi. */
    fun extractKey(pageText: String): String? =
        KEY_REGEX.find(pageText)?.value?.takeIf { it.length >= 30 }

    fun isSignInPage(url: String, pageText: String): Boolean {
        val u = url.lowercase()
        if (u.contains("accounts.google.com")) return true
        val t = pageText.lowercase()
        return t.contains("sign in to continue") || t.contains("sign in - google") ||
            (t.contains("sign in") && !t.contains("create api key"))
    }

    fun guestKeySachLine(): String =
        "Sach ye hai bhai: guest mode me Google account hi nahi hota, isliye guest se " +
            "API key asal me banti hi nahi — main jhoothi key nahi dunga. Pehle Brain login " +
            "se khud signin karo, phir 'AI Studio se API key khud banao' wala button dabao; " +
            "key khud ban ke set ho jayegi. Ya haath se key daalne ka box hamesha hai."

    fun successLine(): String =
        "API key ban gayi aur set ho gayi bhai ✅ — key sirf is phone par hai, " +
            "kahin bahar nahi gayi. Ab executor tez chalega."

    fun failLine(reason: String): String =
        "API key khud nahi ban payi bhai — $reason " +
            "Haath se key daalne ka box AI Brain me hamesha hai, wahan paste karke Save kar do."

    fun signInNeededLine(): String =
        "AI Studio par signin nahi mila bhai — pehle Brain login button se khud sign in karo " +
            "(password/OTP/captcha tum khud doge, automation nahi karega), phir ye button dobara dabao."
}
