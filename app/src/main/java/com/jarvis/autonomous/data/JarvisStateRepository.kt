package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.ChatLoopGuard
import com.jarvis.autonomous.agent.ChatSurface1960
import com.jarvis.autonomous.agent.ContextKeeper2040
import com.jarvis.autonomous.agent.Samajh2040
import com.jarvis.autonomous.ui.overlay.HudLive233
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AgentRunState {
    IDLE,
    LISTENING,
    THINKING,
    EXECUTING_STEP,
    WAITING_USER_REPLY,
    SPEAKING
}

/**
 * 1.4.13 WAVE-2 (§D-8): TRUE playback state, distinct from
 * [AgentRunState.SPEAKING] (which the engine sets at speak
 * REQUEST time, i.e. before any audio exists). PREPARING =
 * speak requested/acquired but no audio yet (the
 * SPK_START→first-audio gap); SPEAKING = audio is really
 * playing (first-audio/streaming until marker/done/cancel);
 * IDLE = no speak in flight. The indicator must show
 * "speaking" ONLY in SPEAKING; PREPARING is its own visible
 * state, never hidden, never merged into SPEAKING. Set by
 * speakWrapped (PREPARING at SPK_START/SPK_ACQUIRED, IDLE in
 * its finally), by Swara at SWARA_FIRST_AUDIO/SWARA_STREAMING,
 * and by the system-TTS fallback at utterance onStart. A
 * speak that fails before first audio goes PREPARING→IDLE
 * (never SPEAKING) via speakWrapped's finally.
 */
enum class PlaybackState {
    IDLE,
    PREPARING,
    SPEAKING
}

data class ChatEntry(
    val id: Long = System.currentTimeMillis(),
    val sender: String, // "You", "Jarvis", "System"
    val message: String,
    // 1.35.0: tsMs is the source of truth for display/export.
    // tsMs == -1 means unknown (pre-1.35.0 entries) — timestamp is
    // then "" and the UI/export show "samay pata nahi", never a
    // fabricated time.
    val tsMs: Long = System.currentTimeMillis(),
    val sectionId: String = "",
    val timestamp: String = if (tsMs < 0) "" else SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(tsMs))
)

/** 1.4.2 bug-catcher: one structured diagnostics line. `area` is one
 *  of mic|overlay|llm|nav|crash. `message` must NEVER contain secrets
 *  (API keys, tokens, full licence keys, passwords, contact/message
 *  text, URLs carrying ?key=) — [addDiagnostic] strips key query
 *  params defensively, but callers must still pass clean values. */
data class DiagnosticEntry(
    val time: String,
    val area: String,
    val code: String,
    val message: String
)

/** 1.4.2: a mic failure the user must SEE (banner + spoken
 *  reason + Retry), not a log line. `code` carries the real
 *  system SpeechRecognizer error code (1.4.23-PRO step 2b);
 *  -1 means no code applies, and the banner hides the code
 *  line when code < 0. */
data class MicFatalState(
    val reason: String,
    val code: Int,
    val timeMs: Long = System.currentTimeMillis()
)

data class NotificationItem(
    val packageName: String,
    val title: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

// ---- 3c captcha assist (D3 human-assist-first) ----
// 2.1.2: SOLVING (auto-solve) haalat hata di — captcha user khud solve karega.
enum class CaptchaStatus { ACTIVE, SOLVED, TIMED_OUT, ABORTED }
enum class CaptchaSource { LOCAL_WEBVIEW, HUB_EVENT }

/** One live captcha assist (D3 §3.3). `screenshotB64` is a Base64
 *  PNG (<200KB) or null when the WebView could not be captured —
 *  the card degrades to site + task + countdown without an image.
 *  No solution/token value is ever stored here. */
data class CaptchaAssistState(
    val taskId: String,
    val site: String,
    val taskName: String,
    val url: String = "",
    val screenshotB64: String? = null,
    val receivedAtMs: Long,
    val status: CaptchaStatus,
    val source: CaptchaSource,
    val assistCount: Int = 1,
    /**
     * R3.7: the mapped hub challenge type for this challenge
     * ("recaptcha_grid" / "hcaptcha_grid" / "text" / "slider" /
     * "geetest" / "" when unmapped). Shown on the assist card so
     * the user knows what was detected; slider/geetest are
     * human-only (D3 lock — never auto-solved).
     */
    val challengeType: String = ""
)

// ---- 3c doc confirm (3b /confirm contract) ----
enum class DocConfirmStatus { PENDING, CONFIRMED, ERROR }

/** One doc-confirm card: the /api/docs/extract response
 *  (doc_job_id + fields + missing[] + confidence). `fields` holds
 *  extracted values as strings; `missing` names the fields the
 *  user must fill before Confirm & Proceed. */
data class DocConfirmState(
    val docJobId: Long,
    val fields: Map<String, String>,
    val missing: List<String>,
    val confidence: Double,
    val status: DocConfirmStatus = DocConfirmStatus.PENDING,
    val message: String = ""
)

object JarvisStateRepository {
    private val _agentState = MutableStateFlow(AgentRunState.IDLE)
    val agentState: StateFlow<AgentRunState> = _agentState.asStateFlow()

    private val _currentGoal = MutableStateFlow("")
    val currentGoal: StateFlow<String> = _currentGoal.asStateFlow()

    private val _currentStepInfo = MutableStateFlow("Ready — Say 'Hey Jarvis' or tap the Core")
    val currentStepInfo: StateFlow<String> = _currentStepInfo.asStateFlow()

    // 2.0.4 HUD live status: current step + subagent linein.
    // Khali list = HUD bar chhupa. Kaam badle to turant update.
    private val _hudLiveLines = MutableStateFlow<List<String>>(emptyList())
    val hudLiveLines: StateFlow<List<String>> = _hudLiveLines.asStateFlow()
    private val hudSubagentLines = mutableListOf<String>()

    fun setHudSubagentLine(line: String) {
        // 2.3.1 P0: "" asal saaf kare, status line ek hi update ho.
        synchronized(hudSubagentLines) {
            val updated = com.jarvis.autonomous.agent
                .MissFix231Policy.hudUpdate(hudSubagentLines.toList(), line)
            hudSubagentLines.clear()
            hudSubagentLines.addAll(updated)
        }
        refreshHudLive()
    }

    fun clearHudSubagentLines() {
        synchronized(hudSubagentLines) { hudSubagentLines.clear() }
        refreshHudLive()
    }

    private fun refreshHudLive() {
        val subs = synchronized(hudSubagentLines) { hudSubagentLines.toList() }
        _hudLiveLines.value = Samajh2040.hudLines(
            _agentState.value.name, _currentStepInfo.value, subs)
    }

    private val _isAccessibilityConnected = MutableStateFlow(false)
    val isAccessibilityConnected: StateFlow<Boolean> = _isAccessibilityConnected.asStateFlow()

    private val _isForegroundRunning = MutableStateFlow(false)
    val isForegroundRunning: StateFlow<Boolean> = _isForegroundRunning.asStateFlow()

    private val _chatHistory = MutableStateFlow<List<ChatEntry>>(
        listOf(
            ChatEntry(
                sender = "Jarvis",
                message = "Aur bhai! Main Jarvis ready hoon. Koi bhi app kholna ho, WhatsApp pe baat karni ho, ya normal gup-shup karni ho—bas bol de!"
            )
        )
    )
    val chatHistory: StateFlow<List<ChatEntry>> = _chatHistory.asStateFlow()

    // 1.35.0 (chat sections): the sections list + detector. Sections
    // are loaded by the restore paths (engine / FGS / MainActivity)
    // via restoreChatSections(); the detector is seeded from the
    // restored history there. Persistence is the caller's job
    // (engine.persistChat saves history + sections together;
    // MainActivity persists after gestures).
    private val _chatSections = MutableStateFlow<List<ChatSection>>(emptyList())
    val chatSections: StateFlow<List<ChatSection>> = _chatSections.asStateFlow()
    private val sectionDetector = SectionDetector()

    // 1.35.0 (§1.2.1): the browser task currently running (set by
    // the engine's runBrowserTask, cleared in its finally). While
    // set, turns form that task's section. Single slot, last writer
    // wins — concurrent tasks can misattribute lines in the overlap
    // window; the user can move them (manual beats automatic).
    @Volatile
    private var activeTaskSection: Pair<String, String>? = null

    fun setActiveTaskSection(taskId: String?, goal: String?) {
        // 1.91.0 (user order): a browser task NEVER creates a
        // section. Task turns land in the user's current section;
        // only the user creates sections (Naya chat / command).
        activeTaskSection = if (taskId != null) taskId to (goal ?: "") else null
    }

    // 1.91.0: the section the user SELECTED in the UI. Before
    // this, currentSectionId() was always the LAST section, so
    // tapping a section changed only the view filter while new
    // messages kept landing in the last section — "section
    // select nahi hota / click khulta nahi" ka root.
    @Volatile
    private var selectedSectionId1910: String? = null

    fun setSelectedSection(sectionId: String?) {
        selectedSectionId1910 = sectionId
    }

    fun selectedSectionId(): String? = selectedSectionId1910

    fun clearActiveTaskSection(taskId: String) {
        if (activeTaskSection?.first == taskId) activeTaskSection = null
    }

    // 1.36.7 (Work tab §1.1): the browser-task list, live. The
    // engine publishes it from saveBrowserTaskRecord — the single
    // choke point every task write already passes through (start /
    // every step / finish) — so the Work tab recomposes on every
    // change with no polling and no manual refresh. The tab also
    // calls refreshBrowserTasks() on first open, so tasks from a
    // previous process run show immediately. The Store section
    // (`browser_tasks`) stays the durable source; this flow is its
    // in-memory mirror, never a second store.
    private val _browserTasks = MutableStateFlow<List<BrowserTaskRecord>>(emptyList())
    val browserTasks: StateFlow<List<BrowserTaskRecord>> = _browserTasks.asStateFlow()

    fun setBrowserTasks(tasks: List<BrowserTaskRecord>) {
        _browserTasks.value = tasks
    }

    fun refreshBrowserTasks() {
        _browserTasks.value = runCatching {
            BrowserTaskStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS))
        }.getOrDefault(emptyList())
    }

    /** The running section's id: the user's selected section
     *  when it still exists, else the last section ("" when no
     *  section exists yet). */
    fun currentSectionId(): String {
        val selected = selectedSectionId1910
        if (selected != null && _chatSections.value.any { it.id == selected }) {
            return selected
        }
        return _chatSections.value.lastOrNull()?.id ?: ""
    }

    /**
     * 1.79.0 (vc144): recent-conversation lines for the CURRENT
     * section only — another section's context never leaks into
     * this section's planner prompt. No section yet = all lines
     * (fresh install / migration).
     */
    fun sectionChatLines(): List<String> {
        val sectionId = currentSectionId()
        return _chatHistory.value
            .filter { com.jarvis.autonomous.agent.SectionMemoryPolicy.entryInSection(it.sectionId, sectionId) }
            .map { "${it.sender}: ${it.message}" }
    }

    private val _executionLogs = MutableStateFlow<List<String>>(emptyList())
    val executionLogs: StateFlow<List<String>> = _executionLogs.asStateFlow()

    // 1.4.2 diagnostics store (bug catcher). In-memory mirror of the
    // persisted diagnostics.jsonl file (see JarvisDiagnosticsFile);
    // the file survives a crash, this list does not — both are
    // written on every event so a crash never loses the trail.
    private val _diagnostics = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val diagnostics: StateFlow<List<DiagnosticEntry>> = _diagnostics.asStateFlow()

    // 1.4.2: last LLM failure, surfaced verbatim (HTTP code + body
    // message) in AI Brain — never the key, never the request URL.
    private val _lastLlmError = MutableStateFlow<String?>(null)
    val lastLlmError: StateFlow<String?> = _lastLlmError.asStateFlow()

    // 1.4.2: terminal mic death + live mic state, written by the
    // foreground service, read by the command-tab banner.
    private val _micFatal = MutableStateFlow<MicFatalState?>(null)
    val micFatal: StateFlow<MicFatalState?> = _micFatal.asStateFlow()

    private val _micLoopEnabled = MutableStateFlow(false)
    val micLoopEnabled: StateFlow<Boolean> = _micLoopEnabled.asStateFlow()

    // 2.0.2 (vc167): persisted mic intent HELD at fresh-process
    // launch (mic never auto-starts) — visible pending state until
    // the user taps mic. True only while held, never while listening.
    private val _micResumePending = MutableStateFlow(false)
    val micResumePending: StateFlow<Boolean> = _micResumePending.asStateFlow()

    private val _micListening = MutableStateFlow(false)

    // 1.68.0 (§7.3): hold-to-talk state — the FGS publishes the
    // live partial and the final transcript here; the Command tab
    // reads them (partial shown live in the field, final sent as
    // a text turn on finger-up). takeHoldFinal() consumes the
    // final exactly once, so a re-composition never re-sends it.
    private val _holdPartial = MutableStateFlow("")
    val holdPartial: StateFlow<String> = _holdPartial.asStateFlow()
    private val _holdFinal = MutableStateFlow<String?>(null)
    val holdFinal: StateFlow<String?> = _holdFinal.asStateFlow()

    fun setHoldPartial(text: String) {
        _holdPartial.value = text
    }

    // 1.76.0 (vc141 point 5): always-on loop live partial —
    // the transcript shows in a chat bubble BEFORE any action
    // (vc140 loop partials were HUD-only). Cleared on turn
    // complete / loop stop.
    private val _loopPartial = MutableStateFlow("")
    val loopPartial: StateFlow<String> = _loopPartial.asStateFlow()

    fun setLoopPartial(text: String) {
        _loopPartial.value = text
    }

    // 1.76.0 (vc141): AI Mode session-health TEXT for Jarvis
    // Home (the hidden backend browser itself is never shown).
    private val _aiModeHealth = MutableStateFlow("AI Mode session abhi check nahi hua")
    val aiModeHealth: StateFlow<String> = _aiModeHealth.asStateFlow()

    fun setAiModeHealth(line: String) {
        _aiModeHealth.value = line
    }

    fun setHoldFinal(text: String?) {
        _holdFinal.value = text
    }

    fun takeHoldFinal(): String? {
        val text = _holdFinal.value
        _holdFinal.value = null
        return text
    }

    fun clearHold() {
        _holdPartial.value = ""
        _holdFinal.value = null
    }

    /**
     * 1.68.0 (§8.2): the retained screen frame for "Screen
     * dikhao" — a downscaled JPEG copy of the screen SHOW_SCREEN
     * read, published alongside the OCR text line. The image is
     * on-device only (never uploaded, never synced, never filed)
     * and is published ONLY after the sensitive exclusions pass
     * (excluded frames clear it instead). One frame only — the
     * latest SHOW_SCREEN replaces the previous one.
     */
    data class ScreenFrame(
        val jpegBytes: ByteArray,
        val atMs: Long,
        val packageName: String,
        val screenKind: String,
        /** "Phone screen" | "Browser tab" */
        val source: String
    )

    private val _screenFrame = MutableStateFlow<ScreenFrame?>(null)
    val screenFrame: StateFlow<ScreenFrame?> = _screenFrame.asStateFlow()

    fun setScreenFrame(frame: ScreenFrame?) {
        _screenFrame.value = frame
    }
    val micListening: StateFlow<Boolean> = _micListening.asStateFlow()

    // 1.4.3: live STT path + switch reason + last transcript
    // script, written by the mic manager (and mirrored by the
    // service's onSttPathChanged), read by the Diagnostics
    // report. Values only — never a key.
    // 1.4.23-PRO (Item 1 staged): system SpeechRecognizer ONLY
    // — the path is always "system" once started; "not
    // started" before the first user-enabled start.
    private val _sttPath = MutableStateFlow("not started")
    val sttPath: StateFlow<String> = _sttPath.asStateFlow()

    private val _sttPathReason = MutableStateFlow("not started")
    val sttPathReason: StateFlow<String> = _sttPathReason.asStateFlow()

    // 1.36.3-PRO: TTS suspension state — true while Jarvis speaks
    // or inside the 500ms tail gate (mic suspended, own voice
    // never heard). Written by the mic manager, read by the
    // Diagnostics report's STT line, so the next user report
    // shows version + path + mic state in one line.
    private val _micSuspended = MutableStateFlow(false)
    val micSuspended: StateFlow<Boolean> = _micSuspended.asStateFlow()

    private val _micSuspendedReason = MutableStateFlow("listening")
    val micSuspendedReason: StateFlow<String> = _micSuspendedReason.asStateFlow()

    // 1.4.5 part 3: mic auto-reconnect state (1.4.23-PRO policy:
    // transient recognizer failures NEVER silently kill the loop).
    // Non-null reason = the loop is user-enabled but currently
    // reconnecting (amber banner, Retry + Mic off offered);
    // null = connected, or loop off. Set by the service's
    // onMicReconnecting / onMicRecovered.
    private val _micReconnecting = MutableStateFlow<String?>(null)
    val micReconnecting: StateFlow<String?> = _micReconnecting.asStateFlow()

    fun setMicReconnecting(reason: String?) {
        _micReconnecting.value = reason
    }

    // 1.4.5 part 3: Swara ON/OFF as Compose state. prefs
    // .swaraEnabled is a plain SharedPreferences read — it does
    // NOT trigger recomposition, so the persistent Swara-OFF
    // header card stayed stale after an AI Brain Save (the Save
    // only recomposed the settings screen, never the parent).
    // This flow is the single source the card reads; it is set
    // from prefs at MainActivity launch and on every Save that
    // changes the toggle.
    private val _swaraEnabled = MutableStateFlow(true)
    val swaraEnabled: StateFlow<Boolean> = _swaraEnabled.asStateFlow()

    /**
     * 1.4.12: Swara latch state for the AI Brain card. True
     * while the bounded-recovery latch is tripped (3
     * consecutive failed speaks) — the card shows the fallback
     * banner until Test Voice / reset / toggle-on / cooldown
     * reopens it. Set ONLY by SwaraTtsClient.
     */
    private val _swaraLatched = MutableStateFlow(false)
    val swaraLatched: StateFlow<Boolean> = _swaraLatched.asStateFlow()

    /**
     * 1.4.11: Test Voice live stage display (AI Brain Swara
     * card, Test Voice button ke neeche). StateFlow from
     * TestVoiceStageTracker — null until the first test tap,
     * then the live stage ("…") during a test and the frozen
     * terminal result (stage trail + stuck point + kaaran)
     * until the next test. Derived from existing tts markers
     * only; Diagnostics tab content is untouched.
     */
    val testVoiceStage: StateFlow<TestVoiceStageDisplay?> =
        TestVoiceStageTracker.stage

    /**
     * 1.4.12: NO :tts stage relay any more. Swara runs in the
     * main process, so its markers flow through addDiagnostic
     * directly (TestVoiceStageTracker.onDiagnostic) — the old
     * ttsStageListener hook (set only by the deleted :tts
     * service during a speak) is deleted with it. Old
     * diagnostics history is tolerated: loadPersistedDiagnostics
     * seeds the mirror directly and never routes through
     * TestVoiceStageTracker, so stale markers in history can
     * never be misread as a Swara stage.
     */


    fun setSwaraLatched(value: Boolean) {
        _swaraLatched.value = value
    }

    fun setSwaraEnabled(value: Boolean) {
        _swaraEnabled.value = value
    }

    // 1.4.5 part 3: bounce detection as observable state
    // (research: atomic detection + durable evidence). The old
    // design kept the result in LaunchSession @Volatile vars
    // that Compose never observed, so a card composed before
    // the background detection finished stayed empty forever.
    // The single claiming detector thread sets these; all cards
    // collect them and recompose when detection lands.
    private val _bounceReport = MutableStateFlow<PreviousBounce?>(null)
    val bounceReport: StateFlow<PreviousBounce?> = _bounceReport.asStateFlow()

    private val _bounceChecked = MutableStateFlow(false)
    val bounceChecked: StateFlow<Boolean> = _bounceChecked.asStateFlow()

    private val _bounceFilePath = MutableStateFlow("")
    val bounceFilePath: StateFlow<String> = _bounceFilePath.asStateFlow()

    fun setBounceReport(report: PreviousBounce?, filePath: String) {
        _bounceReport.value = report
        _bounceFilePath.value = filePath
        _bounceChecked.value = true
    }

    private val _lastTranscriptScript = MutableStateFlow("latin")
    val lastTranscriptScript: StateFlow<String> = _lastTranscriptScript.asStateFlow()

    // 1.4.5 circuit breaker: true on the launch where greeting
    // speak was skipped because the previous process died during
    // greeting speak. In-memory only (main process); the skip
    // itself writes no GREET_START, so the breaker self-clears
    // on the next launch. Read by the Command-tab breaker card.
    private val _greetSkippedAfterSpeakDeath = MutableStateFlow(false)
    val greetSkippedAfterSpeakDeath: StateFlow<Boolean> = _greetSkippedAfterSpeakDeath.asStateFlow()

    fun setGreetSkippedAfterSpeakDeath(value: Boolean) {
        _greetSkippedAfterSpeakDeath.value = value
    }

    fun setSttPath(path: String, reason: String) {
        _sttPath.value = path
        _sttPathReason.value = reason
    }

    fun setMicSuspended(value: Boolean, reason: String) {
        _micSuspended.value = value
        _micSuspendedReason.value = reason
    }

    fun setLastTranscriptScript(script: String) {
        _lastTranscriptScript.value = script
    }

    /** Strip anything that could carry a secret: ?key= / &key= query
     *  params and full URLs with query strings are reduced to the
     *  path, so a request URL can never leak a key into a report.
     *  1.4.3: also strips "Authorization: Token ..." header values
     *  (legacy cloud STT) and any token-like value after the word Token.
     *  1.4.10 (Step 6): SINGLE implementation — JarvisDiagnosticsFile
     *  delegates here (its old second copy drifted and missed these).
     *  Added coverage: Bearer values, licence-shaped JARVIS-XXXX-…
     *  keys, field-name/value pairs (apiKey=/password:/secret=…),
     *  and /token/… / /key/… / /auth/… path segments. Honest limit:
     *  opaque path segments that are not recognisably tokens are
     *  NOT redacted (indistinguishable from IDs). */
    fun sanitizeDiagnosticMessage(raw: String): String {
        var out = raw
        out = out.replace(Regex("[?&]key=[^&\\s]*"), "")
        out = out.replace(Regex("https?://[^\\s]*\\?[^\\s]*"), "[url-with-query-stripped]")
        out = out.replace(Regex("(?i)Authorization:\\s*Token\\s+[^\\s]+"), "Authorization: Token [redacted]")
        out = out.replace(Regex("(?i)Token\\s+[A-Za-z0-9._\\-]{16,}"), "Token [redacted]")
        out = out.replace(Regex("(?i)Authorization:\\s*Bearer\\s+[^\\s]+"), "Authorization: Bearer [redacted]")
        out = out.replace(Regex("JARVIS-[A-Z0-9]{4}(?:-[A-Z0-9]{4}){3}"), "[licence-redacted]")
        out = out.replace(Regex("(?i)(api[_-]?key|deepgram[_-]?key|password|passwd|secret|auth[_-]?token|github[_-]?pat|supabase[_-]?pat|supabase[_-]?project[_-]?ref|vercel[_-]?token)\\s*[:=]\\s*[^\\s,;]+"), "$1=[redacted]")
        out = out.replace(Regex("ghp_[A-Za-z0-9]{16,}"), "[github-pat-redacted]")
        // 2.4.4 seema mel {10,} (rok/card/log se mel).
        out = out.replace(Regex("github_pat_[A-Za-z0-9_]{10,}"), "[github-pat-redacted]")
        out = out.replace(Regex("sbp_[A-Za-z0-9]{16,}"), "[supabase-pat-redacted]")
        out = out.replace(Regex("(?i)(/(?:token|key|auth)/)[^/\\s]+"), "$1[redacted]")
        return out.take(500)
    }

    fun addDiagnostic(area: String, code: String, message: String) {
        val clean = sanitizeDiagnosticMessage(message)
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = DiagnosticEntry(time, area, code, clean)
        _diagnostics.value = (_diagnostics.value + entry).takeLast(150)
        // 1.4.11: Test Voice stage display derives from the
        // existing tts marker stream (no new speak path, no
        // polling). runCatching: display tracking must never
        // break diagnostics. 1.4.12: Swara markers arrive here
        // directly (main process — no relay any more).
        if (area == "tts") {
            runCatching { TestVoiceStageTracker.onDiagnostic(area, code, clean) }
        }
        runCatching { JarvisDiagnosticsFile.append(entry) }
        if (area == "llm") _lastLlmError.value = "$code: $clean"
    }

    /**
     * Sync variant: same mirror update, but the file write is
     * fsynced (see JarvisDiagnosticsFile.appendSync). Used by
     * speak-path stage markers so the marker naming a killing
     * stage survives even a device crash.
     */
    fun addDiagnosticSync(area: String, code: String, message: String) {
        val clean = sanitizeDiagnosticMessage(message)
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = DiagnosticEntry(time, area, code, clean)
        _diagnostics.value = (_diagnostics.value + entry).takeLast(150)
        // 1.4.11: same Test Voice stage hook as addDiagnostic
        // (1.4.12: Swara markers arrive directly — no relay).
        if (area == "tts") {
            runCatching { TestVoiceStageTracker.onDiagnostic(area, code, clean) }
        }
        runCatching { JarvisDiagnosticsFile.appendSync(entry) }
        if (area == "llm") _lastLlmError.value = "$code: $clean"
    }

    /**
     * 1.4.5 part 3 — durable evidence for a fresh launch
     * (research: in-memory mirror khaali dikhta hai). On a fresh
     * process the mirror starts empty, so the Diagnostics
     * section showed nothing until NEW entries arrived — a
     * post-bounce launch looked evidence-free. This seeds the
     * mirror from the persisted file (last 150 lines, parsed
     * back into entries). Called once from MainActivity launch
     * on a background thread; never re-appends to the file.
     */
    fun loadPersistedDiagnostics() {
        runCatching {
            val lines = JarvisDiagnosticsFile.readLast(150)
            if (lines.isEmpty()) return
            val parsed = lines.mapNotNull { parseDiagnosticLine(it) }
            if (parsed.isNotEmpty()) {
                _diagnostics.value = parsed.takeLast(150)
            }
        }
    }

    private fun parseDiagnosticLine(line: String): DiagnosticEntry? {
        fun field(name: String): String? {
            val key = "\"$name\":\""
            val start = line.indexOf(key)
            if (start < 0) return null
            var i = start + key.length
            val sb = StringBuilder()
            while (i < line.length) {
                val c = line[i]
                if (c == '\\' && i + 1 < line.length) {
                    val n = line[i + 1]
                    when (n) {
                        '\\' -> sb.append('\\')
                        '"' -> sb.append('"')
                        'n' -> sb.append(' ')
                        'r' -> sb.append(' ')
                        else -> sb.append(n)
                    }
                    i += 2
                } else if (c == '"') {
                    return sb.toString()
                } else {
                    sb.append(c)
                    i++
                }
            }
            return null
        }
        val ts = field("ts") ?: return null
        val area = field("area") ?: return null
        val code = field("code") ?: return null
        val msg = field("msg") ?: return null
        // File ts is yyyy-MM-dd HH:mm:ss; mirror shows HH:mm:ss.
        val time = ts.takeLast(8).takeIf { it.length == 8 } ?: ts
        return DiagnosticEntry(time, area, code, msg)
    }

    fun clearDiagnostics() {
        _diagnostics.value = emptyList()
        _lastLlmError.value = null
        runCatching { JarvisDiagnosticsFile.clear() }
    }

    fun setMicFatal(state: MicFatalState?) {
        _micFatal.value = state
    }

    fun setMicLoopEnabled(enabled: Boolean) {
        _micLoopEnabled.value = enabled
    }

    fun setMicResumePending(pending: Boolean) {
        _micResumePending.value = pending
    }

    fun setMicListening(listening: Boolean) {
        _micListening.value = listening
    }

    // 1.4.8 (G8 F2): LIVE wake-session state (not the preference).
    // The bug report used to print mode=wake whenever the
    // wake-word preference was ON, even if the session never
    // started or died (no key, no permission, backoff) — a
    // report could claim "wake" while nothing listened. This
    // flow is true only while the wake pump is actually
    // running (set at pump start, cleared on stop/restart
    // backoff), so the report's mode reflects reality.
    private val _wakeListening = MutableStateFlow(false)
    val wakeListening: StateFlow<Boolean> = _wakeListening.asStateFlow()

    fun setWakeListening(listening: Boolean) {
        _wakeListening.value = listening
    }

    private val _planState = MutableStateFlow<PlanView?>(null)
    val planState: StateFlow<PlanView?> = _planState.asStateFlow()

    /** 1.4.21 Agent Mode: publishes the current plan snapshot for
     *  the plan card and the FGS notification. Set ONLY by the
     *  plan executor / store load; null = no plan. */
    fun setPlanState(view: PlanView?) {
        _planState.value = view
    }

    // ---- 3c captcha assist (D3 human-assist-first) ----
    // One live assist at a time (a second CAPTCHA_ASSIST replaces
    // the first — the server caps 3 assists per task, the phone
    // shows the newest). Null = no assist showing.
    private val _captchaAssist = MutableStateFlow<CaptchaAssistState?>(null)
    val captchaAssist: StateFlow<CaptchaAssistState?> = _captchaAssist.asStateFlow()

    fun setCaptchaAssist(state: CaptchaAssistState?) {
        _captchaAssist.value = state
    }

    fun updateCaptchaAssist(transform: (CaptchaAssistState) -> CaptchaAssistState) {
        _captchaAssist.value?.let { _captchaAssist.value = transform(it) }
    }

    // 1.44.0 (Browser agent P1 — captcha HUD surfacing): the
    // payload the HUD shows when a captcha appears (see
    // browser/CaptchaHudSurfacePolicy.kt — CaptchaHudPayload maps
    // 1:1 onto the 1.38.0 HUD's HudPermissionRequest kind/key/
    // title/detail). The 1.38.0 HUD reads this flow at rebase;
    // until then the Browser tab's CaptchaAssistCard + chat +
    // voice + hub WS carry the user. String = the payload JSON
    // (CaptchaHudSurfacePolicy.toJson); null = nothing to show.
    private val _captchaHudNudge = MutableStateFlow<String?>(null)
    val captchaHudNudge: StateFlow<String?> = _captchaHudNudge.asStateFlow()

    fun setCaptchaHudNudge(payloadJson: String?) {
        _captchaHudNudge.value = payloadJson
    }

    // ---- 3c doc confirm (3b /confirm contract) ----
    // Set by DocConfirmClient.loadExtract (3c entry point in the
    // Command tab); null = no confirm card showing.
    private val _docConfirm = MutableStateFlow<DocConfirmState?>(null)
    val docConfirm: StateFlow<DocConfirmState?> = _docConfirm.asStateFlow()

    fun setDocConfirm(state: DocConfirmState?) {
        _docConfirm.value = state
    }

    // ---- R2.4 (1.17.0-PRO) memory push ----
    // The hub sends a MEMORY_PUSH notice (ids/counts only, never
    // content) when shared memory changes. The Trained tab observes
    // this version and pulls the new rows via MemoryClient. A bump
    // is a notice, not data — no content ever flows through here.
    private val _memoryPushVersion = MutableStateFlow(0)
    val memoryPushVersion: StateFlow<Int> = _memoryPushVersion.asStateFlow()

    fun bumpMemoryPushVersion() {
        _memoryPushVersion.value = _memoryPushVersion.value + 1
    }

    // ---- R3.10 Talker cards --------------------------------------
    // One card at a time (last publish wins). The Talker (engine)
    // publishes; the Command tab renders. Cleared when the loop
    // exits (reportExecutorOutcome), the task is cancelled, a new
    // command starts, or the answer is consumed.
    private val _talkerCard = MutableStateFlow<TalkerCard?>(null)
    val talkerCard: StateFlow<TalkerCard?> = _talkerCard.asStateFlow()

    fun setTalkerCard(card: TalkerCard?) {
        _talkerCard.value = card
    }

    fun clearTalkerCard() {
        _talkerCard.value = null
    }

    // ---- R3.3 overlay → Trained tab action ---------------------------
    // The overlay panel's ＋ Document / ＋ Photo / ＋ Link opens
    // MainActivity on the Trained tab and asks it to launch the
    // matching picker. One-shot: the Trained tab consumes + clears.
    enum class OverlayAction { ADD_DOC, ADD_IMAGE, ADD_LINK }

    private val _overlayAction = MutableStateFlow<OverlayAction?>(null)
    val overlayAction: StateFlow<OverlayAction?> = _overlayAction.asStateFlow()

    fun setOverlayAction(action: OverlayAction?) {
        _overlayAction.value = action
    }

    // ---- R3.3/R3.9 intent-driven tab switch -------------------------
    // A launch intent (overlay action / FCM tap) asks the app to
    // show a tab. One-shot: JarvisMainApp consumes + clears.
    private val _openTabRequest = MutableStateFlow<Int?>(null)
    val openTabRequest: StateFlow<Int?> = _openTabRequest.asStateFlow()

    fun requestOpenTab(tab: Int) {
        _openTabRequest.value = tab
    }

    fun clearOpenTabRequest() {
        _openTabRequest.value = null
    }

    // ---- 1.36.10: one-shot permission requests ---------------------
    // The engine asks for a runtime permission the agent needs
    // (Health Connect, SMS) the same way intents ask for a tab:
    // one-shot, MainActivity consumes + clears. The engine asks
    // ONCE per turn and stops — it never loops the request, never
    // opens Settings itself, and never proceeds without the grant.
    enum class PermissionKind { HEALTH, SMS, LOCATION }

    private val _pendingPermissionRequest = MutableStateFlow<PermissionKind?>(null)
    val pendingPermissionRequest: StateFlow<PermissionKind?> = _pendingPermissionRequest.asStateFlow()

    fun requestPermission(kind: PermissionKind) {
        _pendingPermissionRequest.value = kind
    }

    fun clearPermissionRequest() {
        _pendingPermissionRequest.value = null
    }

    // ---- 1.38.0 HUD redesign: permission / detail / mini-screen /
    // stored-text / show-request flows ------------------------------
    // The engine (and the Trained tab, for the stored doc) publish;
    // the foreground service collects and drives the floating
    // overlay. One pending permission / detail question / stored doc
    // at a time (last publish wins); the show request is a timestamp
    // trigger (the service acts on each new value).

    /** One document Jarvis just saw and stored (see-once-remember):
     *  the stored text's title, how many characters were read, a
     *  snippet of the stored text, and the hub-sync note. */
    data class IngestedDocView(
        val docId: String,
        val title: String,
        val chars: Int,
        val snippet: String,
        val d1Note: String,
        val atMs: Long
    )

    private val _pendingHudPermission = MutableStateFlow<HudPermissionRequest?>(null)
    val pendingHudPermission: StateFlow<HudPermissionRequest?> =
        _pendingHudPermission.asStateFlow()

    fun requestHudPermission(request: HudPermissionRequest) {
        _pendingHudPermission.value = request
    }

    fun clearHudPermission() {
        _pendingHudPermission.value = null
    }

    private val _miniScreenUrl = MutableStateFlow<String?>(null)
    val miniScreenUrl: StateFlow<String?> = _miniScreenUrl.asStateFlow()

    fun setMiniScreenUrl(url: String?) {
        _miniScreenUrl.value = url
    }

    // 2.3.3 L1: draw_on_hud — Live tool ke commands HUD canvas
    // par asal draw hon. Overlay seedha ye flow collect karta
    // hai (FGS beech me nahi chahiye); atMs har nayi drawing ko
    // alag pehchan deta hai taaki wahi commands dobara bhi aayein
    // to canvas refresh ho.
    data class HudDrawRequest(
        val title: String,
        val commandsJson: String,
        val atMs: Long
    )

    private val _hudDraw = MutableStateFlow<HudDrawRequest?>(null)
    val hudDraw: StateFlow<HudDrawRequest?> = _hudDraw.asStateFlow()

    fun setHudDraw(title: String, commandsJson: String) {
        _hudDraw.value = HudDrawRequest(
            title.trim().take(80), commandsJson,
            System.currentTimeMillis())
    }

    fun clearHudDraw() {
        _hudDraw.value = null
    }

    // 2.3.3 L1: Live partial transcript HUD par bade akshar.
    // GeminiLiveSession har transcription tukda yahan jodta hai
    // (input/output alag buffer, dohra tukda HudLive233.join
    // rokta hai); turn khatm par clear — purani line atki nahi.
    private val _hudTranscriptLine = MutableStateFlow<String?>(null)
    val hudTranscriptLine: StateFlow<String?> =
        _hudTranscriptLine.asStateFlow()
    private val liveTranscriptBuffers = mutableMapOf<Boolean, String>()

    fun appendLiveTranscript(isInput: Boolean, chunk: String) {
        if (chunk.isBlank()) return
        synchronized(liveTranscriptBuffers) {
            val joined = HudLive233.join(
                liveTranscriptBuffers[isInput].orEmpty(), chunk)
            liveTranscriptBuffers[isInput] = joined
            _hudTranscriptLine.value = HudLive233.line(isInput, joined)
        }
    }

    fun clearLiveTranscript() {
        synchronized(liveTranscriptBuffers) {
            liveTranscriptBuffers.clear()
            _hudTranscriptLine.value = null
        }
    }

    // 2.3.3 L1: Brain partial (setLivePartialChat) bhi HUD bade
    // akshar line par — transcript na ho tab ye dikhta hai.
    private val _hudPartialLine = MutableStateFlow<String?>(null)
    val hudPartialLine: StateFlow<String?> = _hudPartialLine.asStateFlow()

    // 1.65.0 (§6.3): the hidden run's HUD progress. The engine
    // publishes the current hidden-run line (null = no hidden run
    // active) and the latest still (~1 fps, caller-throttled);
    // the FGS collects and forwards both to the overlay. The
    // frame is a Base64 JPEG of the hidden display only — never
    // the main screen.
    private val _hiddenRunLine = MutableStateFlow<String?>(null)
    val hiddenRunLine: StateFlow<String?> = _hiddenRunLine.asStateFlow()

    fun setHiddenRunLine(line: String?) {
        _hiddenRunLine.value = line
    }

    private val _hiddenRunFrame = MutableStateFlow<String?>(null)
    val hiddenRunFrame: StateFlow<String?> = _hiddenRunFrame.asStateFlow()

    fun setHiddenRunFrame(base64Jpeg: String?) {
        _hiddenRunFrame.value = base64Jpeg
    }

    // 1.65.0 (§3.10): the "needs your OK" request. The engine
    // publishes it when a confirm question is asked; the FGS
    // collects it and posts the notification (Approve/Deny, or —
    // for money/security/delete — review-in-app only). Null clears
    // it (the answer arrived, or the wait timed out).
    data class NeedsOkRequest(val question: String, val tier: String)

    private val _needsOk = MutableStateFlow<NeedsOkRequest?>(null)
    val needsOk: StateFlow<NeedsOkRequest?> = _needsOk.asStateFlow()

    fun setNeedsOk(request: NeedsOkRequest?) {
        _needsOk.value = request
    }

    private val _pendingDetailQuestion = MutableStateFlow<String?>(null)
    val pendingDetailQuestion: StateFlow<String?> = _pendingDetailQuestion.asStateFlow()

    fun setPendingDetailQuestion(question: String?) {
        _pendingDetailQuestion.value = question
    }

    private val _lastIngestedDoc = MutableStateFlow<IngestedDocView?>(null)
    val lastIngestedDoc: StateFlow<IngestedDocView?> = _lastIngestedDoc.asStateFlow()

    fun setLastIngestedDoc(view: IngestedDocView?) {
        _lastIngestedDoc.value = view
    }

    private val _hudShowRequest = MutableStateFlow<Long?>(null)
    val hudShowRequest: StateFlow<Long?> = _hudShowRequest.asStateFlow()

    fun requestShowHud() {
        _hudShowRequest.value = System.currentTimeMillis()
    }

    // ---- 1.36.10: agent-staged export ------------------------------
    // The CHAT_EXPORT branch stages its file here (path + name) so
    // the Command tab export card can offer Share/Save on it —
    // the same card the UI-only export uses. One-shot: the card
    // consumes + clears. The file itself lives in JarvisExports
    // (external files dir); the repository holds no bytes.
    data class AgentExport(val path: String, val name: String)

    private val _pendingAgentExport = MutableStateFlow<AgentExport?>(null)
    val pendingAgentExport: StateFlow<AgentExport?> = _pendingAgentExport.asStateFlow()

    fun setPendingAgentExport(export: AgentExport) {
        _pendingAgentExport.value = export
    }

    fun clearPendingAgentExport() {
        _pendingAgentExport.value = null
    }

    private val _recentNotifications = MutableStateFlow<List<NotificationItem>>(emptyList())
    val recentNotifications: StateFlow<List<NotificationItem>> = _recentNotifications.asStateFlow()

    private val _playbackState = MutableStateFlow(PlaybackState.IDLE)
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    /** WAVE-2 (§D-8): publishes the true playback state (see [PlaybackState]). */
    fun setPlaybackState(state: PlaybackState) {
        _playbackState.value = state
    }

    fun setAgentState(state: AgentRunState, stepDescription: String? = null) {
        _agentState.value = state
        if (stepDescription != null) {
            // 1.96.0: progress/HUD shows only a clean summary —
            // internal step text stays in the background log.
            _currentStepInfo.value = ChatSurface1960.progressSummary(stepDescription)
        }
        if (state == AgentRunState.IDLE) {
            synchronized(hudSubagentLines) { hudSubagentLines.clear() }
        }
        refreshHudLive()
    }

    // 1.4.17: Live mode label only — sets the overlay/pill step
    // line WITHOUT touching AgentRunState (Live is not an agent
    // task, so setAgentState would misreport task state).
    fun setCurrentStepInfo(text: String) {
        _currentStepInfo.value = ChatSurface1960.progressSummary(text)
        refreshHudLive()
    }

    fun setCurrentGoal(goal: String) {
        _currentGoal.value = goal
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _isAccessibilityConnected.value = connected
    }

    fun setForegroundRunning(running: Boolean) {
        _isForegroundRunning.value = running
    }

    // 1.79.0 (vc144): surface loop-breaker state — last post time
    // per exact Jarvis line (bounded map, pruned on write).
    private val lastJarvisLineAtMs = mutableMapOf<String, Long>()

    // 2.3.1 chat me partial live likhna: ek entry update hoti
    // rahe, final aane par hat jaye (engine final post karega).
    private const val LIVE_PARTIAL_ID = -231001L

    fun setLivePartialChat(text: String) {
        if (text.isBlank()) return
        // 2.3.3 L1: wahi partial HUD bade akshar line par bhi.
        _hudPartialLine.value = HudLive233.line(false, text)
        val entry = ChatEntry(
            id = LIVE_PARTIAL_ID, sender = "Jarvis",
            message = text.take(4000),
            tsMs = System.currentTimeMillis(),
            sectionId = currentSectionId())
        val history = _chatHistory.value
        // 2.3.2 A-P0-5: cap per-section hai, global 80 nahi.
        _chatHistory.value = if (history.any { it.id == LIVE_PARTIAL_ID })
            history.map { if (it.id == LIVE_PARTIAL_ID) entry else it }
        else ChatHistoryCap232.trim(history + entry) { it.sectionId }.first
    }

    fun clearLivePartialChat() {
        // 2.3.3 L1: kaam khatm — HUD partial line bhi saaf.
        _hudPartialLine.value = null
        _chatHistory.value = _chatHistory.value
            .filter { it.id != LIVE_PARTIAL_ID }
    }

    fun addChatMessage(sender: String, rawMessage: String) {
        if (rawMessage.isBlank()) return
        val now = System.currentTimeMillis()
        // 1.79.0 (vc144, CHAT_ANALYSIS P6/P7/P9/P10): the single
        // chat choke shapes every Jarvis line — raw API errors,
        // credential asks, internal leakage and bare ack/process
        // lines never reach the user; duplicates inside their
        // window are suppressed (164x follow-up spam root fix).
        // 1.96.0 (vc161, U1-U6): EVERY non-You sender passes the
        // same surface rule — the old sender=="Jarvis" gate let
        // System/other lines into chat unshaped. ChatLoopGuard
        // first (credential/error/claim), then ChatSurface1960:
        // user/detail lines to chat, internal/system/subagent
        // lines to the background log (Diagnostics), never lost.
        val message = if (sender != "You") {
            val guarded = ChatLoopGuard.shapeChatLine(rawMessage) ?: run {
                addLog("background: " + rawMessage.take(300))
                return
            }
            val surface = ChatSurface1960.shape(guarded)
            if (surface.backgroundText.isNotBlank()) {
                addLog("background: " + surface.backgroundText.take(500))
            }
            val shaped = surface.chatText ?: return
            synchronized(lastJarvisLineAtMs) {
                if (ChatLoopGuard.isDuplicate(shaped, lastJarvisLineAtMs, now)) return
                lastJarvisLineAtMs[ChatLoopGuard.duplicateKey(shaped)] = now
                if (lastJarvisLineAtMs.size > 200) {
                    val cutoff = now - 24L * 60L * 60L * 1000L
                    lastJarvisLineAtMs.entries.removeAll { it.value < cutoff }
                }
            }
            shaped
        } else rawMessage
        // 2.0.4 Context Keeper: Jarvis ka sawaal pending slot me
        // bandho (section-wise, Store persist — restart ke baad
        // bhi jawab usi sawaal se judega, 'kis liye' kabhi nahi).
        if (sender != "You" && message.trim().endsWith("?") &&
            message.length < 240) {
            runCatching {
                val sid = currentSectionId().ifBlank { "default" }
                val all = ContextKeeper2040.decodeAll(
                    (JarvisStore.getSection(JarvisStore.SEC_CONTEXT_KEEPER)
                        as? org.json.JSONObject)?.optString("data", "") ?: "")
                    .toMutableMap()
                val ctx = all[sid] ?: ContextKeeper2040.SectionContext(sid)
                all[sid] = ContextKeeper2040.onJarvisQuestion(ctx, message)
                JarvisStore.setSection(
                    JarvisStore.SEC_CONTEXT_KEEPER,
                    org.json.JSONObject().put(
                        "data", ContextKeeper2040.encodeAll(all)))
            }
        }
        // 2.0.4 fake-You dedupe: wahi You line 60s ke andar
        // dobara = injection/loop, chat me ek hi baar.
        if (sender == "You") {
            val lastYou = _chatHistory.value.lastOrNull { it.sender == "You" }
            if (lastYou != null &&
                Samajh2040.norm(lastYou.message) == Samajh2040.norm(message) &&
                now - lastYou.tsMs < 60_000L
            ) return
        }
        val task = activeTaskSection
        var history = _chatHistory.value
        val sectionId: String = when {
            // 1.35.0 (§1.2.1): a running browser task's turns form
            // the task's section.
            task != null -> {
                // 1.91.0: task turns stay in the user's section.
                sectionDetector.noteTurn(now)
                currentSectionId()
            }
            sender == "You" -> {
                val decision = sectionDetector.onUserTurn(message, now, null, null)
                when {
                    decision.retitleTitle != null -> {
                        renameSection(currentSectionId(), decision.retitleTitle)
                        currentSectionId()
                    }
                    decision.newSection -> {
                        val id = ChatSectionStore.newId(now, _chatSections.value.size)
                        _chatSections.value = _chatSections.value + ChatSection(id, decision.title, now)
                        id
                    }
                    else -> currentSectionId()
                }
            }
            else -> {
                // Jarvis / System lines inherit the running section
                // and never start one (§1.2.6).
                sectionDetector.noteTurn(now)
                currentSectionId()
            }
        }
        var finalSectionId = sectionId
        if (finalSectionId.isBlank()) {
            // No section yet (fresh install, first turn): create one.
            val id = ChatSectionStore.newId(now, 0)
            val title = if (sender == "You") ChatSectionTitles.titleFor(message, now)
                else ChatSectionStore.MIGRATION_TITLE
            _chatSections.value = _chatSections.value + ChatSection(id, title, now)
            sectionDetector.seedFrom(listOf(message to now), now)
            finalSectionId = id
        }
        // Pre-section lines (the greeting seed) join the running section.
        if (history.any { it.sectionId.isBlank() }) {
            history = history.map { if (it.sectionId.isBlank()) it.copy(sectionId = finalSectionId) else it }
        }
        val combined = history + ChatEntry(sender = sender, message = message, tsMs = now, sectionId = finalSectionId)
        // G10 (1.30.0): rolling summary — the turns that fall off
        // the cap are summarised BEFORE they are dropped
        // (see chatTrimHook, wired by the FGS: MemoryIndex +
        // ChatSummary.summarize, ON-DEVICE only, never pushed to
        // the hub). The hook runs best-effort and must never break
        // the chat write itself.
        // 2.3.2 A-P0-5: cap PER-SECTION (ChatHistoryCap232) —
        // dusra section is section ki purani baat nahi khayega.
        val (keptHistory, dropped) =
            ChatHistoryCap232.trim(combined) { it.sectionId }
        _chatHistory.value = keptHistory
        if (dropped.isNotEmpty()) {
            runCatching { chatTrimHook?.invoke(dropped) }
        }
    }

    /**
     * G10 (1.30.0): rolling-summary hook — invoked with the chat
     * turns that just fell off the 80-turn cap, BEFORE they are
     * gone. Set once by the foreground service (it owns the
     * Context for MemoryIndex); null until then, in which case
     * trimming behaves exactly as before. The hook must dispatch
     * its own indexing off the calling thread (indexTurn does
     * disk I/O) and must never throw.
     */
    var chatTrimHook: ((List<ChatEntry>) -> Unit)? = null

    // 1.15.0 memory-loss fix (F1): restore exactly once per process,
    // guarded by a dedicated flag — NOT by the in-memory size. The old
    // size <= 1 guard let any single addChatMessage before the restore
    // (Talker ack, mic line, captcha line) disable restore for the
    // whole process, while the next persistChat() then overwrote the
    // saved history on disk. If lines were added before the restore
    // runs, MERGE: saved entries first, then the new lines, deduped
    // (same sender+message adjacent duplicates dropped) — never refuse
    // and never overwrite a live conversation with a stale one.
    private val chatRestored = java.util.concurrent.atomic.AtomicBoolean(false)

    fun restoreChatHistory(entries: List<ChatEntry>) {
        if (entries.isEmpty()) return
        // 2.0.1: dedupe process-death ke paar bhi zinda — restored
        // Jarvis lines ke timestamp se seed, warna har FGS restart
        // par accessibility/process line phir aa jati thi.
        synchronized(lastJarvisLineAtMs) {
            entries.filter { it.sender != "You" && it.tsMs > 0L }.forEach {
                val k = ChatLoopGuard.duplicateKey(it.message)
                val prev = lastJarvisLineAtMs[k] ?: 0L
                if (it.tsMs > prev) lastJarvisLineAtMs[k] = it.tsMs
            }
        }
        if (!chatRestored.compareAndSet(false, true)) return
        // 2.3.2 A-P0-5: restore par bhi per-section cap.
        val (saved, savedDropped) =
            ChatHistoryCap232.trim(entries) { it.sectionId }
        val current = _chatHistory.value
        if (current.size <= 1) {
            _chatHistory.value = saved
            // G10 (1.30.0): a restore that itself drops turns
            // summarises the dropped ones through the same hook
            // as addChatMessage.
            if (savedDropped.isNotEmpty()) {
                runCatching { chatTrimHook?.invoke(savedDropped) }
            }
            return
        }
        // Merge: saved first, then lines added pre-restore (usually
        // the greeting + one fresh turn), deduped, capped at 80.
        // G10: the merge can also drop turns (saved + fresh > 80)
        // — the dropped head of the merged list goes through the
        // same hook, computed here from the merged list itself.
        // 1.35.0: ChatEntry now carries tsMs/sectionId, so distinct()
        // would no longer dedupe the same line — dedupe on
        // (sender, message) explicitly.
        val mergedAll = (saved + current).distinctBy { it.sender to it.message }
        val (mergedKept, mergedDropped) =
            ChatHistoryCap232.trim(mergedAll) { it.sectionId }
        _chatHistory.value = mergedKept
        if (mergedDropped.isNotEmpty()) {
            runCatching { chatTrimHook?.invoke(mergedDropped) }
        }
    }

    /**
     * 1.35.0: load the sections (called by the restore paths right
     * after restoreChatHistory). Seeds the detector from the
     * restored turns of the running section; entries with a blank
     * sectionId join the running (last) section. Exactly once per
     * process, like restoreChatHistory — later calls are no-ops so
     * in-memory renames/moves are never clobbered by stale disk
     * state (persistChat calls ensureChatRestored on every save).
     */
    private val chatSectionsRestored = java.util.concurrent.atomic.AtomicBoolean(false)

    fun restoreChatSections(sections: List<ChatSection>) {
        if (!chatSectionsRestored.compareAndSet(false, true)) return
        if (sections.isNotEmpty()) _chatSections.value = sections
        val runningId = currentSectionId()
        if (runningId.isNotBlank() && _chatHistory.value.any { it.sectionId.isBlank() }) {
            _chatHistory.value = _chatHistory.value.map {
                if (it.sectionId.isBlank()) it.copy(sectionId = runningId) else it
            }
        }
        reseedDetector()
    }

    /** Re-seed the detector from the running section's last 3 user turns. */
    private fun reseedDetector() {
        val runningId = currentSectionId()
        val userTurns = _chatHistory.value
            .filter { it.sender == "You" && (runningId.isBlank() || it.sectionId == runningId) }
            .map { it.message to it.tsMs }.takeLast(3)
        val lastTurnMs = _chatHistory.value.maxOfOrNull { it.tsMs } ?: -1L
        sectionDetector.seedFrom(userTurns, lastTurnMs)
    }

    // 1.35.0 (§1.4): manual section control — always beats
    // auto-detection. Callers persist (history + sections) after.
    fun renameSection(sectionId: String, newTitle: String) {
        val title = newTitle.trim().replace(Regex("\\s+"), " ").take(40)
        if (sectionId.isBlank() || title.isBlank()) return
        _chatSections.value = _chatSections.value.map {
            if (it.id == sectionId) it.copy(title = title) else it
        }
    }

    fun moveMessageToSection(entryId: Long, sectionId: String) {
        if (sectionId.isBlank()) return
        if (_chatSections.value.none { it.id == sectionId }) return
        _chatHistory.value = _chatHistory.value.map {
            if (it.id == entryId) it.copy(sectionId = sectionId) else it
        }
        reseedDetector()
    }

    /** Creates an empty section (the "+" chip). Returns its id. The
     *  next user turn retitles it from its own text (§1.4). */
    fun createEmptySection(): String {
        val now = System.currentTimeMillis()
        val id = ChatSectionStore.newId(now, _chatSections.value.size)
        _chatSections.value = _chatSections.value + ChatSection(
            id = id,
            title = SectionDetector.COMMAND_TITLE,
            createdAtMs = now
        )
        sectionDetector.armRetitle()
        selectedSectionId1910 = id
        return id
    }

    fun mergeSectionIntoPrevious(sectionId: String) {
        val sections = _chatSections.value
        val idx = sections.indexOfFirst { it.id == sectionId }
        if (idx <= 0) return
        val prevId = sections[idx - 1].id
        _chatHistory.value = _chatHistory.value.map {
            if (it.sectionId == sectionId) it.copy(sectionId = prevId) else it
        }
        _chatSections.value = sections.filter { it.id != sectionId }
        reseedDetector()
    }

    /**
     * 1.68.0 (§5.2): delete a section AND its messages (confirm
     * first, SL-2 — the UI owns the confirm dialog). The migration
     * section ("Purani baat-cheet") can be renamed but NOT deleted
     * — it holds pre-section history. Returns false when nothing
     * was deleted (unknown id or migration section). Callers persist
     * (history + sections) after, and prune the section's archive
     * entries via `JarvisPreferences.removeChatArchiveSection`
     * (the archive lives in the Store, not in this flow).
     */
    fun deleteSection(sectionId: String): Boolean {
        // 1.68.0 (§5.2): the rule lives in ChatSectionOps (pure,
        // harness-tested) — the repository only maps the kept
        // indices back onto the live history.
        val (keptSections, keptIndices) = ChatSectionOps.deleteSectionPure(
            _chatSections.value,
            _chatHistory.value.map { it.sectionId },
            sectionId
        ) ?: return false
        val history = _chatHistory.value
        _chatHistory.value = keptIndices.map { history[it] }
        _chatSections.value = keptSections
        reseedDetector()
        return true
    }

    /** Split the section at this message: the message and every later
     *  message of the same section move into a new section right
     *  after the original in the list. */
    fun splitSectionAt(entryId: Long) {
        val history = _chatHistory.value
        val idx = history.indexOfFirst { it.id == entryId }
        if (idx <= 0) return
        val entry = history[idx]
        val now = System.currentTimeMillis()
        val id = ChatSectionStore.newId(now, _chatSections.value.size)
        val title = ChatSectionTitles.titleFor(entry.message, now)
        val movedIds = history.drop(idx)
            .filter { it.sectionId == entry.sectionId }
            .map { it.id }.toSet()
        if (movedIds.isEmpty()) return
        _chatHistory.value = history.map {
            if (it.id in movedIds) it.copy(sectionId = id) else it
        }
        val sections = _chatSections.value.toMutableList()
        val at = sections.indexOfFirst { it.id == entry.sectionId }.takeIf { it >= 0 }
            ?: (sections.size - 1)
        sections.add(at + 1, ChatSection(id = id, title = title, createdAtMs = now))
        _chatSections.value = sections
        reseedDetector()
    }

    fun addLog(log: String) {
        // 2.1.3 G5 no-store: log text kahin nahi, sirf ginati.
        if (com.jarvis.autonomous.agent.SessionModes213.noStore) {
            com.jarvis.autonomous.agent.SessionModes213.droppedLogCount++
            return
        }
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = "[$time] $log"
        _executionLogs.value = (_executionLogs.value + entry).takeLast(150)
        // 1.98.0-PRO (vc163): workflow log (browser/subagent/executor)
        // ab file me bhi — restart ke baad Logs section me pura
        // workflow dikhe. Sanitized choke wahi hai jo diagnostics ka.
        runCatching {
            JarvisDiagnosticsFile.append(
                DiagnosticEntry(time, "workflow", "LOG", sanitizeDiagnosticMessage(log))
            )
        }
    }

    fun clearLogs() {
        _executionLogs.value = emptyList()
    }

    fun addNotification(item: NotificationItem) {
        _recentNotifications.value = (_recentNotifications.value + item).takeLast(25)
    }

    // ---- 1.26.0: call state + M0 probe results --------------------

    private val _callState = MutableStateFlow(CallPower.JarvisCallState())
    val callState: StateFlow<CallPower.JarvisCallState> = _callState.asStateFlow()

    fun setCallState(state: CallPower.JarvisCallState) {
        _callState.value = state
    }

    fun updateCallState(transform: (CallPower.JarvisCallState) -> CallPower.JarvisCallState) {
        _callState.update(transform)
    }

    private val _probeResults = MutableStateFlow<List<CallPower.ProbeResult>>(emptyList())
    val probeResults: StateFlow<List<CallPower.ProbeResult>> = _probeResults.asStateFlow()

    fun setProbeResults(results: List<CallPower.ProbeResult>) {
        _probeResults.value = results
    }
}
