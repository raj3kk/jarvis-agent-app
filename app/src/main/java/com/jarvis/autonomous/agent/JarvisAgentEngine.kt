package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.SubagentSystem
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.media.AudioManager
import android.net.ConnectivityManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.BatteryManager
import android.util.Base64
import android.os.PowerManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.net.NetworkCapabilities
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.automation.AutomationSessionGate
import com.jarvis.autonomous.cafe.CafeCaseStore
import com.jarvis.autonomous.cafe.CafeEngine
import com.jarvis.autonomous.cafe.CafePortalPolicy
import com.jarvis.autonomous.cafe.CafeStatus
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.BackstopResumeMarkers
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.AutomationScheduler
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.AutomationNeev
import com.jarvis.autonomous.data.ContextTriggerEngine
import com.jarvis.autonomous.data.MuseSurfaces
import com.jarvis.autonomous.data.TriageTrust
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.ChatExportFormat
import com.jarvis.autonomous.data.ChatExportPdf
import com.jarvis.autonomous.data.ChatExportText
import com.jarvis.autonomous.data.ChatSummary
import com.jarvis.autonomous.data.ExportTurn
import com.jarvis.autonomous.data.UpiPaymentPolicy
import com.jarvis.autonomous.data.UpiSmsPolicy
import com.jarvis.autonomous.data.UpiSmsReader
import com.jarvis.autonomous.data.CronJobClient
import com.jarvis.autonomous.data.FilePatternStorage
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.InstalledSkills
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LaunchSession
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.LoopRelaunchStore
import com.jarvis.autonomous.data.SkillEmbeddingCache
import com.jarvis.autonomous.data.SkillRelevance
import com.jarvis.autonomous.data.SkillRunStore
import com.jarvis.autonomous.data.TaskJournalStore
import com.jarvis.autonomous.data.BrowserTaskRecord
import com.jarvis.autonomous.data.BrowserTaskStore
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.ResumeCardAction
import com.jarvis.autonomous.data.ResumeCardCommand
import com.jarvis.autonomous.data.JarvisStorePatternStorage
import com.jarvis.autonomous.data.LicenceKeyStore
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.RoutineScheduler
import com.jarvis.autonomous.data.RoutineStore
import com.jarvis.autonomous.data.AgentSecrets
import com.jarvis.autonomous.skills.imagegen.ImageGenClient
import com.jarvis.autonomous.skills.navigation.NavigationPolicy
import com.jarvis.autonomous.skills.smarthome.HomeAssistantClient
import com.jarvis.autonomous.skills.smarthome.SmartHomePolicy
import com.jarvis.autonomous.skills.translate.TranslateClient
import com.jarvis.autonomous.skills.translate.TranslatePolicy
import com.jarvis.autonomous.data.OutboxStore
import com.jarvis.autonomous.data.RunInboxStore
import com.jarvis.autonomous.data.SkillLifecycleStore
import com.jarvis.autonomous.data.SkillsClient
import com.jarvis.autonomous.data.TaskCenterQueue
import com.jarvis.autonomous.data.ContactsReader
import com.jarvis.autonomous.data.MediaSessionControl
import com.jarvis.autonomous.data.PackageStore
import com.jarvis.autonomous.data.PhoneControlStore
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.data.SemanticMemoryPolicy
import com.jarvis.autonomous.data.WeatherClient
import com.jarvis.autonomous.data.CreatorMcp
import com.jarvis.autonomous.ui.UiContracts
import com.jarvis.autonomous.skills.podcasts.PodcastPolicy
import com.jarvis.autonomous.skills.tracking.PackageTrackingPolicy
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.DocumentSearch
import com.jarvis.autonomous.data.DocumentText
import com.jarvis.autonomous.data.FieldExtractor
import com.jarvis.autonomous.data.FieldFillPolicy
import com.jarvis.autonomous.data.FieldStore
import com.jarvis.autonomous.data.FileDocumentStorage
import com.jarvis.autonomous.data.FileFieldStorage
import com.jarvis.autonomous.data.LearnedInstructionMeta
import com.jarvis.autonomous.data.LearnedPattern
import com.jarvis.autonomous.data.LearnedPatternMeta
import com.jarvis.autonomous.data.LearnedPatternStep
import com.jarvis.autonomous.data.TalkerCard
import com.jarvis.autonomous.data.TalkerCardKind
import com.jarvis.autonomous.data.LearnedPatternStore
import com.jarvis.autonomous.data.LearnedRoutine
import com.jarvis.autonomous.data.LearnedRoutineStore
import com.jarvis.autonomous.data.LearnedStep
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.MemoryKeywords
import com.jarvis.autonomous.data.ProjectPreviewServer
import com.jarvis.autonomous.data.ProjectBundle2100
import com.jarvis.autonomous.data.ProjectStore
import com.jarvis.autonomous.data.RoutineNormalization
import com.jarvis.autonomous.data.SaveResult
import com.jarvis.autonomous.data.SelfExtensionStore
import com.jarvis.autonomous.skills.contacts.ContactsPolicy
import com.jarvis.autonomous.skills.dataanalysis.CsvPolicy
import com.jarvis.autonomous.skills.expense.ExpensePolicy
import com.jarvis.autonomous.health.HealthConnectReader
import com.jarvis.autonomous.health.HealthReadPolicy
import com.jarvis.autonomous.browser.AppScreenMap
import com.jarvis.autonomous.browser.AppScreenMapStore
import com.jarvis.autonomous.browser.BrowserAgentPolicy
import com.jarvis.autonomous.browser.BrowserStepConfirm2100
import com.jarvis.autonomous.browser.PopupPolicy2100
import com.jarvis.autonomous.browser.BrowserPageInventory
import com.jarvis.autonomous.browser.BrowserUrlOpener
import com.jarvis.autonomous.browser.BrowserVision
import com.jarvis.autonomous.browser.CrossTabSynthesisPolicy
import com.jarvis.autonomous.browser.JarvisJobEngine
import com.jarvis.autonomous.browser.PromptInjectionGuard
import com.jarvis.autonomous.browser.AutoLoginDriver
import com.jarvis.autonomous.browser.AutoLoginRunner
import com.jarvis.autonomous.browser.CredentialVaultPolicy
import com.jarvis.autonomous.browser.LoginWallPolicy
import com.jarvis.autonomous.browser.TabPurposePolicy
import com.jarvis.autonomous.data.CredentialVault
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.JarvisNotificationService
import com.jarvis.autonomous.service.LiveScreenFrame
import com.jarvis.autonomous.service.LiveScreenWatcher
import com.jarvis.autonomous.service.ScreenOcr
import com.jarvis.autonomous.service.ScreenSnapshot
import com.jarvis.autonomous.shizuku.ShizukuAgentHands
import com.jarvis.autonomous.shizuku.ShizukuAgentHandsPolicy
import com.jarvis.autonomous.ui.BrowserBrowseStatus
import com.jarvis.autonomous.ui.GOOGLE_HOME_URL
import com.jarvis.autonomous.ui.JarvisBackgroundBrowser
import com.jarvis.autonomous.skills.flow.FlowVideoPolicy
import com.jarvis.autonomous.skills.social.SocialPostPolicy
import com.jarvis.autonomous.ui.overlay.HudPermissionPolicy
import com.jarvis.autonomous.voice.BargeInDetector
import com.jarvis.autonomous.voice.TurnDetector
import com.jarvis.autonomous.ui.LICENCE_SERVER_URL
import com.jarvis.autonomous.ui.LicencePrefs
import com.jarvis.autonomous.ui.browserTargetForInput
import com.jarvis.autonomous.ui.normalizeBrowserUrl
// 1.44.0 (Browser agent P1): Screen Map + task→skill + batched
// steps + parallel tabs + captcha minimisation.
import com.jarvis.autonomous.browser.BrowserBatchPolicy
import com.jarvis.autonomous.browser.BrowserFlowSkillPolicy
import com.jarvis.autonomous.browser.BrowserPacingPolicy
import com.jarvis.autonomous.browser.BrowserScreenMap
import com.jarvis.autonomous.browser.BrowserScreenMapStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class JarvisAgentEngine(
    private val context: Context,
    private val prefs: JarvisPreferences,
    // B-M8 (1.4.1): Boolean = spoken aloud (true) vs TTS failed /
    // unavailable (false). Callers inside this file go through
    // speak() below, which falls back to a visible chat prompt on
    // false instead of waiting for an answer to an unspoken question.
    // NOTE (coordinator-owned): JarvisForegroundService's lambda
    // must return Boolean after this change — it is NOT edited here.
    private val onSpeakAndAwait: suspend (String, String) -> Boolean,
    private val onRequestUserVoiceReply: suspend () -> String?,
    private val onShowBrowserPage: ((String) -> Unit)? = null,
    // B-M3 (1.4.1, coordinator-wired): true when the Browser tab is
    // currently visible. Null = host gives no visibility signal, in
    // which case background browse proceeds as before (see
    // executeBrowserLoad) — the coordinator must wire this for the
    // full no-hijack guarantee.
    private val isBrowserTabVisible: (() -> Boolean)? = null,
    /**
     * 1.4.5 (item 5): voice "stop" commands actually stop speech.
     * Optional (default null) so existing callers keep compiling;
     * the service wires it to VoiceManager.stopSpeaking.
     */
    private val onStopSpeaking: (() -> Unit)? = null,
    /**
     * 1.36.18 (Unrestricted S-C): priority speak lane — short
     * acks and confirmations bypass the TTS queue capacity (they
     * must never be refused "queue full"). Optional (default
     * null = fall back to [onSpeakAndAwait]); the service wires
     * it to VoiceManager.speakAndWait(priority = true).
     */
    private val onSpeakPriority: (suspend (String, String) -> Boolean)? = null,
    /**
     * 1.36.18 (Unrestricted S-B): warm the Swara socket at turn
     * start — one pre-connected socket per turn, so the first
     * spoken line does not pay the WSS handshake. Optional
     * (default null = no warm-up); the service wires it to
     * VoiceManager.warmUp() (Swara only, no-op when latched or
     * Swara is off).
     */
    private val onWarmTts: (() -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // 1.76.0 (vc141 point 1): structured-router verdict for the
    // turn being classified (set by the handleUserCommand
    // wrapper, consumed once in the classification block).
    @Volatile
    private var pendingRouterVerdict: StructuredIntentRouter.Verdict? = null

    // 1.91.0 (vc156): enriched goal when this turn resolved
    // against the durable active task (login continuity). Set in
    // handleUserCommandInternal before resume/clarify; consumed
    // as effectiveGoal; classification forced to EXECUTE_LOOP.
    @Volatile
    private var activeTaskGoal1910: String? = null

    private fun loadActiveTask1910(): ActiveTask1910.ActiveTask? =
        ActiveTask1910.ActiveTask.fromJson(
            runCatching { prefs.activeTask1910Json }.getOrDefault("")
        )

    private fun saveActiveTask1910(task: ActiveTask1910.ActiveTask?) {
        runCatching { prefs.activeTask1910Json = task?.toJson() ?: "" }
    }

    // 1.76.0 (vc141 AI Mode): dedicated ai-mode tab session +
    // human-paced rate cap stamps.
    private var aiModeSession: AiModeSessionPolicy.Session? = null
    private val aiModeCallMs = mutableListOf<Long>()

    /** 1.76.0 (vc141 point 4): STT fallback transcription. */
    suspend fun transcribeFallback(pcm16: ByteArray): String? =
        llmClient.transcribeAudioFallback(pcm16)
    private val llmClient = LlmClient(prefs)
    private val learnedRoutineStore = LearnedRoutineStore(context)
    private val memoryIndex = MemoryIndex(context)
    // I1 (1.7.1): on-device document memory — file-backed, offline,
    // never uploaded (see data/DocumentMemory.kt). Owned here like
    // memoryIndex above; the UI holds its own instance over the same
    // files (the store keeps no in-memory cache, so both see the
    // same data).
    private val documentMemory = DocumentMemoryStore(FileDocumentStorage(context))
    // 1.40.0 (M1): local semantic memory — hybrid recall. A process
    // singleton (the UI shares it for doc delete + ingest). Every
    // call is best-effort and fail-closed: when the model is not
    // downloaded / not ready, recall returns empty and indexing is
    // a no-op, so keyword recall never waits on it.
    private val semanticMemory = SemanticMemoryCoordinator.getInstance(context)
    // 1.45.0 (M2): on-device field store — the structured (name,
    // value) details extracted from seen documents, for deterministic
    // form fills. Same ownership shape as documentMemory above; the
    // UI holds its own instance over the same file (no in-memory
    // cache, so both see the same data). NEVER hub-synced (F4).
    private val fieldStore = FieldStore(FileFieldStorage(context))
    // 1.4.21 Agent Mode: planner + executor, owned by the engine
    // (same ownership shape as llmClient above). Lazy so the
    // executor receives a fully-constructed engine.
    private val planExecutor: AgentPlanExecutor by lazy { AgentPlanExecutor(this) }
    // R3.1 (1.18.0-PRO): live-screen watcher — the phone's own eyes
    // for tap-to-operate (stills + on-device ML Kit OCR). Created
    // lazily from the AccessibilityService instance when it exists;
    // null when the service is off (every caller null-checks). The
    // watcher holds the service instance it was built from; if the
    // service restarts, liveWatcher() rebuilds it.
    private var liveScreenWatcher: LiveScreenWatcher? = null

    /** R3.1: the live-screen watcher, or null when the a11y service is off. */
    private fun liveWatcher(): LiveScreenWatcher? {
        val acc = JarvisAccessibilityService.instance ?: return null
        val existing = liveScreenWatcher
        if (existing != null && existing.service === acc) return existing
        return LiveScreenWatcher(acc, scope).also { liveScreenWatcher = it }
    }

    /**
     * R3.1: forward one live-screen frame to the hub (signed WS
     * LIVE_SCREEN — text + boxes only, never pixels; sensitive
     * frames never reach here — the watcher excludes them first).
     * Called from the watch loop only.
     */
    private fun sendLiveFrameToHub(frame: LiveScreenFrame) {
        // 2.1.3 G5 no-store: OCR text hub nahi jayega.
        if (!Skydive213Policy.maySendOcrToHub(SessionModes213.noStore)) return
        if (frame.excluded || frame.text.isBlank()) return
        val boxesJson = JSONArray().apply {
            for (b in frame.boxes) {
                put(
                    JSONObject().put("x", b.x).put("y", b.y)
                        .put("w", b.w).put("h", b.h).put("label", b.label)
                )
            }
        }
        // 1.36.1 (LIVE_SCREEN WS_KEY_ERROR): a null WS client used
        // to drop the frame with zero trace — the next "live screen
        // nahi ja raha" report could not tell a dead client from
        // no frames. The send itself still never waits on the hub.
        val ws = HubWsClient.instance
        if (ws == null) {
            JarvisStateRepository.addDiagnostic(
                "ws", "WS_LIVE_SCREEN_NO_CLIENT",
                "LIVE_SCREEN frame drop — WS client nahi bana (pairing / service check karo)"
            )
            return
        }
        ws.sendLiveScreenEvent(frame.text, boxesJson, frame.screenKind)
    }

    /**
     * R3.2 — CFD (Check–Fix–Decide) for tap-type actions: run the
     * action, then VERIFY via the live screen that something changed
     * (node-tree hash differs) or — for TYPE_TEXT — that the typed
     * text now appears on screen (node tree or OCR). ONE retry on a
     * failed verify; a second failure returns success=false with the
     * reason, so the loop decides (retry the plan / escalate to Main
     * / park and tell the user). Never a silent stop, never an
     * infinite loop: at most 2 attempts per action. The watch is
     * kept alive by the tap itself (noteTapActivity) and stops
     * itself when taps stop coming.
     */
    private suspend fun tapActionWithVerify(
        acc: JarvisAccessibilityService?,
        label: String,
        expectedText: String?,
        targetNodeId: Int? = null,
        allowCoordinateRetry: Boolean = false,
        run: suspend (Int?) -> Boolean
    ): ActionResult {
        if (acc == null) {
            return ActionResult(false, "$label -> Accessibility service band hai — Settings me Jarvis Accessibility ON karo")
        }
        // 2.0.2 (vc167) ROOT FIX: identity BEFORE any new snapshot.
        // captureScreenSnapshot() clears + renumbers the id map, so
        // the old code's pre-snapshot silently re-pointed the
        // decision's nodeId at a different element, and the retry
        // tapped the same numeric id in yet another snapshot —
        // the YouTube wrong-tap/no-change loop. Now: capture the
        // target identity first, re-resolve it in every fresh
        // snapshot, and never tap when it is gone/ambiguous.
        val original = targetNodeId?.let { acc.elementForId(it) }
        if (targetNodeId != null && original == null) {
            return ActionResult(
                false,
                "$label -> target purani screen ka hai, ab nahi mila — tap nahi kiya." +
                    PhoneReport2020Policy.tapRecoveryHint("")
            )
        }
        val target = original?.let {
            PhoneReport2020Policy.TapTarget(
                it.text, it.contentDesc, it.viewId, it.centerX, it.centerY, it.isClickable
            )
        }
        val preSnapshot = acc.captureScreenSnapshot()
        // 2.3.5 game canvas: element khaali ho par game mode ho
        // to tap chalega (ek tap, verify-label par dobara tap
        // nahi — game me double-tap galat hota hai).
        val canvasGame = preSnapshot.elements.isEmpty() && gameMode235
        if (preSnapshot.elements.isEmpty() && !canvasGame) {
            return ActionResult(
                false,
                "$label -> '${preSnapshot.packageName}' app apne nodes nahi dikhata — is screen par tap/type nahi kar sakta. " +
                    "Game hai to bolo 'game khelo', phir canvas tap chalega."
            )
        }
        val watcher = liveWatcher()
        watcher?.noteTapActivity()
        watcher?.startWatch { frame -> sendLiveFrameToHub(frame) }
        fun signatureOf(snap: com.jarvis.autonomous.service.ScreenSnapshot) =
            PhoneReport2020Policy.screenSignature(
                snap.packageName,
                snap.elements.map { it.text.ifBlank { it.contentDesc } }
            )
        val preSignature = signatureOf(preSnapshot)
        var snapshot = preSnapshot
        repeat(2) { attempt ->
            // Re-resolve identity in the CURRENT snapshot.
            val resolvedId = if (target != null) {
                PhoneReport2020Policy.resolveTargetId(
                    target,
                    snapshot.elements.map {
                        it.id to PhoneReport2020Policy.TapTarget(
                            it.text, it.contentDesc, it.viewId,
                            it.centerX, it.centerY, it.isClickable
                        )
                    }
                )
            } else null
            if (target != null && resolvedId == null) {
                return ActionResult(
                    false,
                    "$label -> target screen par ab nahi hai — galat tap rok diya." +
                        PhoneReport2020Policy.tapRecoveryHint(snapshot.packageName)
                )
            }
            val resolvedEl = resolvedId?.let { id ->
                snapshot.elements.firstOrNull { it.id == id }
            }
            // 2.1.3 G2: annotation note — "ye wala" target par,
            // 5s me khud hate. Sensitive screen par nahi.
            if (resolvedEl != null) {
                runCatching {
                    acc.showAnnotationNote(
                        label, resolvedEl.centerX, resolvedEl.centerY)
                }
            }
            val ok = runCatching {
                if (attempt == 1 && allowCoordinateRetry && resolvedEl != null) {
                    // 2.0.2: second attempt is a REAL coordinate tap
                    // at the re-resolved centre — ACTION_CLICK can
                    // return true yet no-op (YouTube rows); repeating
                    // the same click was the loop.
                    acc.tapCoordinates(resolvedEl.centerX, resolvedEl.centerY)
                } else {
                    run(resolvedId)
                }
            }.getOrDefault(false)
            if (canvasGame) {
                // Ek hi tap — label-verify par dobara kabhi nahi.
                return ActionResult(
                    ok,
                    "$label -> canvas game tap success=$ok (ek tap, " +
                        "frame verify partial — agla kadam screen dekh ke)")
            }
            if (!ok && attempt == 1) {
                return ActionResult(
                    false,
                    "$label -> success=false (2 koshish)" +
                        PhoneReport2020Policy.tapRecoveryHint(snapshot.packageName)
                )
            }
            // Evidence-based verify: poll up to ~1.8s for a real
            // signature change (package/labels), not one 300ms
            // hash check that slow transitions (YouTube) fail.
            var verified = false
            var waited = 0L
            while (waited <= 1_800L) {
                delay(300L); waited += 300L
                val post = acc.captureScreenSnapshot()
                snapshot = post
                if (PhoneReport2020Policy.screenChanged(preSignature, signatureOf(post))) {
                    verified = true; break
                }
                val expected = expectedText?.takeIf { it.isNotBlank() }
                if (expected != null &&
                    post.formattedTree.contains(expected, ignoreCase = true)
                ) { verified = true; break }
            }
            if (verified) {
                return ActionResult(true, "$label -> success=true (verify: screen badla)")
            }
            if (attempt == 1) {
                return ActionResult(
                    false,
                    "$label -> tap chala par screen nahi badla (2 koshish, verify poll 1.8s) — " +
                        "galat jagah tap hua ho sakta hai ya app respond nahi kar raha." +
                        PhoneReport2020Policy.tapRecoveryHint(snapshot.packageName)
                )
            }
            // else: loop — attempt 2 re-resolves + coordinate tap.
        }
        return ActionResult(false, "$label -> success=false")
    }

    /**
     * 1.41.0 (vc 106) — Shizuku hands fallback for a tap-type action
     * when Accessibility is off. Same shape as [tapActionWithVerify]:
     * refuse honestly when the hands are not allowed/ready, run the
     * shell action (1 retry inside the driver), then verify the
     * screen changed via a re-dump. A dispatched shell event alone
     * is never success. The live watcher is told about the tap, like
     * the Accessibility path.
     */
    private suspend fun shizukuActionWithVerify(
        label: String,
        expectedText: String?,
        run: suspend () -> Boolean
    ): ActionResult {
        if (!ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)) {
            return ActionResult(
                false,
                "$label -> Accessibility service band hai aur Shizuku hands allow nahi hain — Settings me Jarvis Accessibility ON karo, ya Shizuku hands allow karo (Settings → AI Brain)"
            )
        }
        val watcher = liveWatcher()
        watcher?.noteTapActivity()
        watcher?.startWatch { frame -> sendLiveFrameToHub(frame) }
        val result = ShizukuAgentHands.actWithVerify(label, expectedText, run)
        return ActionResult(result.ok, result.detail)
    }

    /**
     * R3.2 verify: true when the node-tree hash changed since
     * [preHash], or when [expectedText] (TYPE_TEXT) now appears in
     * the node tree or the live OCR text. An excluded (sensitive)
     * OCR frame never verifies a type — the node tree decides alone.
     */
    private suspend fun verifyScreenChanged(
        acc: JarvisAccessibilityService?,
        preHash: Int,
        expectedText: String?
    ): Boolean {
        val post = acc?.captureScreenSnapshot() ?: return false
        if (post.formattedTree.hashCode() != preHash) return true
        val expected = expectedText?.takeIf { it.isNotBlank() } ?: return false
        if (post.formattedTree.contains(expected, ignoreCase = true)) return true
        val frame = liveWatcher()?.readScreen() ?: return false
        if (frame.excluded) return false
        return frame.text.contains(expected, ignoreCase = true)
    }

    /**
     * R3.6: run ONE Live-mode function call (Gemini Live toolCall).
     * Public — the FGS liveListener calls it. Only the 6 declared
     * tools execute: 3 registry SAFE tools (via the plan executor,
     * gate-checked through ToolRegistry) + 3 local device tools
     * (torch / volume / media — via the same executeDecisionAction
     * the loop uses). Anything else — including every CONFIRM /
     * SENSITIVE registry tool — is REFUSED with an error string
     * (PARK; the 5 hard gates never run from live mode). Returns
     * evidence on success, or an "ERROR: ..." string the model can
     * speak as the function response.
     */
    suspend fun executeLiveTool(name: String, argsJson: String): String {
        val args = runCatching { JSONObject(argsJson) }.getOrNull()
            ?: return "ERROR: args parse nahi hue"
        val result = when (name) {
            "http_check" -> {
                val url = args.optString("url", "")
                if (url.isBlank()) {
                    "ERROR: http_check me url nahi diya gaya."
                } else {
                    planExecutor.executeLiveTool(
                        "HTTP_CHECK", "url=$url marker=${args.optString("expect", "")}"
                    )
                }
            }
            "gmail_read" -> planExecutor.executeLiveTool(
                "GMAIL_READ", "max=${args.optInt("limit", 5)} q=${args.optString("query", "")}"
            )
            "drive_read" -> {
                val fileId = args.optString("file_id", "")
                if (fileId.isBlank()) {
                    "ERROR: drive_read me file_id nahi diya gaya."
                } else {
                    planExecutor.executeLiveTool("DRIVE_READ", "file_id=$fileId")
                }
            }
            "set_torch" -> {
                val d = AgentDecision(
                    reply = "", thought = "live tool", action = "FLASHLIGHT",
                    enableFlag = args.optBoolean("enable", true)
                )
                executeDecisionAction(d, JarvisAccessibilityService.instance).summary
            }
            "set_volume" -> {
                val d = AgentDecision(
                    reply = "", thought = "live tool", action = "VOLUME",
                    volumePercent = args.optInt("percent", 50).coerceIn(0, 100)
                )
                executeDecisionAction(d, JarvisAccessibilityService.instance).summary
            }
            "media_control" -> {
                val d = AgentDecision(
                    reply = "", thought = "live tool", action = "MEDIA_CONTROL",
                    text = args.optString("action", "play")
                )
                executeDecisionAction(d, JarvisAccessibilityService.instance).summary
            }
            // 1.36.18 (Unrestricted C3): make_call — the Live
            // tool for phone calls. The confirmation (SL-5) is
            // built into the tool: confirmed=false only resolves
            // the number and returns CONFIRM_NEEDED (the model
            // asks the user aloud; the user's yes comes back as
            // a new turn and the model re-calls with
            // confirmed=true). The engine NEVER dials on the
            // first call. Dialling itself is CallDialer (no
            // Accessibility), never the plan executor's SAFE-only
            // executeLiveTool.
            "make_call" -> {
                val contact = args.optString("contact", "")
                val confirmed = args.optBoolean("confirmed", false)
                if (contact.isBlank()) {
                    "ERROR: make_call me contact nahi diya gaya."
                } else if (!confirmed) {
                    val (number, error) = CallDialer.resolveNumber(context, contact, prefs.friendContact)
                    if (number.isNullOrBlank()) {
                        "ERROR: contact nahi mila ($error) — user se naam ya number poochho."
                    } else {
                        "CONFIRM_NEEDED: $contact ($number) ko call lagau? User se poochho — haan kahe to dobara make_call karo with confirmed=true."
                    }
                } else {
                    when (val outcome = CallDialer.dial(context, contact, prefs.friendContact)) {
                        is CallDialer.DialOutcome.Dialled -> "OK: ${outcome.displayName} ko call laga di — ${outcome.number}."
                        is CallDialer.DialOutcome.DialerOpened -> "OK: dialer khol diya — ${outcome.number} bhar diya hai, user call dabaye."
                        is CallDialer.DialOutcome.Failed -> "ERROR: call nahi lag payi (${outcome.reason})."
                    }
                }
            }
            // 2.3.5 Live haath asal (Audit B Jad 1): open_app/
            // tap/swipe/screen seedha phone par, browser-chat
            // nahi. Coord 0-1000 normalized. Paisa/delete label
            // par CONFIRM_NEEDED, bina haan tap kabhi nahi.
            "open_app" -> {
                val app = args.optString("app", "").trim()
                val acc = JarvisAccessibilityService.instance
                when {
                    app.isBlank() ->
                        "ERROR: open_app me app naam nahi diya gaya."
                    acc == null ->
                        "ERROR: Accessibility band hai bhai — " +
                            "Settings me Jarvis Accessibility ON karo, " +
                            "tabhi app khulega/tap lagega."
                    else -> {
                        if (LiveHaathPolicy.isGameGoal(app) ||
                            args.optBoolean("game", false)) {
                            gameMode235 = true
                        }
                        val launched = acc.launchApp(app)
                        if (!launched) {
                            "ERROR: '$app' app nahi khula bhai — " +
                                "naam check karo ya app hai hi nahi."
                        } else {
                            delay(1200)
                            val pkg = runCatching {
                                acc.captureScreenSnapshot().packageName
                            }.getOrDefault("?")
                            "OK: $app khul gaya bhai (screen par " +
                                "$pkg dikh raha hai)."
                        }
                    }
                }
            }
            "tap_screen" -> {
                val acc = JarvisAccessibilityService.instance
                val nx = args.optInt("x", -1)
                val ny = args.optInt("y", -1)
                val label = args.optString("label", "")
                val size = acc?.displaySize(
                    android.view.Display.DEFAULT_DISPLAY)
                when {
                    acc == null ->
                        "ERROR: Accessibility band hai bhai — tap nahi lagega."
                    size == null ->
                        "ERROR: screen size nahi mila bhai."
                    else -> {
                        val px = LiveHaathPolicy.toPx(nx, size.first)
                        val py = LiveHaathPolicy.toPx(ny, size.second)
                        // Point par asal element label sensitive?
                        val snap = runCatching {
                            acc.captureScreenSnapshot()
                        }.getOrNull()
                        val hitLabel = snap?.elements?.firstOrNull {
                            px in it.bounds.left..it.bounds.right &&
                                py in it.bounds.top..it.bounds.bottom
                        }?.let { it.text.ifBlank { it.contentDesc } }
                            .orEmpty()
                        val sensitive = LiveHaathPolicy
                            .sensitiveLabel("$label $hitLabel") ||
                            (snap?.hasSensitivePaymentPrompt == true)
                        when {
                            px < 0 || py < 0 ->
                                "ERROR: tap coord 0-1000 ke bahar hai bhai."
                            sensitive &&
                                !args.optBoolean("confirmed", false) ->
                                "CONFIRM_NEEDED: ye paisa/delete jaisa " +
                                    "button hai ('$hitLabel') — user se " +
                                    "aloud confirm karo, haan kahe to " +
                                    "tap_screen dobara confirmed=true se."
                            else -> {
                                if (args.optBoolean("game", false)) {
                                    gameMode235 = true
                                }
                                val ok = acc.tapCoordinates(px, py)
                                if (ok) "OK: tap lag gaya bhai ($nx,$ny)."
                                else "ERROR: tap nahi laga bhai — " +
                                    "screen dekh kar dobara bolo."
                            }
                        }
                    }
                }
            }
            "swipe_screen" -> {
                val acc = JarvisAccessibilityService.instance
                val size = acc?.displaySize(
                    android.view.Display.DEFAULT_DISPLAY)
                when {
                    acc == null ->
                        "ERROR: Accessibility band hai bhai — swipe nahi hoga."
                    size == null -> "ERROR: screen size nahi mila bhai."
                    else -> {
                        val x1 = LiveHaathPolicy.toPx(
                            args.optInt("x1", -1), size.first)
                        val y1 = LiveHaathPolicy.toPx(
                            args.optInt("y1", -1), size.second)
                        val x2 = LiveHaathPolicy.toPx(
                            args.optInt("x2", -1), size.first)
                        val y2 = LiveHaathPolicy.toPx(
                            args.optInt("y2", -1), size.second)
                        if (listOf(x1, y1, x2, y2).any { it < 0 }) {
                            "ERROR: swipe coord 0-1000 ke bahar hai bhai."
                        } else {
                            if (args.optBoolean("game", false)) {
                                gameMode235 = true
                            }
                            val ok = acc.swipeCoordinates(
                                x1, y1, x2, y2,
                                LiveHaathPolicy.swipeDurationMs(
                                    args.optInt("duration_ms", 350)))
                            if (ok) "OK: swipe ho gaya bhai."
                            else "ERROR: swipe nahi hua bhai."
                        }
                    }
                }
            }
            "screen_dekho" -> {
                val acc = JarvisAccessibilityService.instance
                val size = acc?.displaySize(
                    android.view.Display.DEFAULT_DISPLAY)
                if (acc == null || size == null) {
                    "ERROR: Accessibility band hai bhai — screen nahi dikh rahi."
                } else {
                    val snap = acc.captureScreenSnapshot()
                    "OK: " + LiveHaathPolicy.screenSaar(
                        snap.packageName,
                        snap.elements.map {
                            Triple(
                                it.text.ifBlank { it.contentDesc },
                                it.centerX, it.centerY)
                        },
                        size.first, size.second)
                }
            }
            "press_back" -> {
                val acc = JarvisAccessibilityService.instance
                if (acc == null) {
                    "ERROR: Accessibility band hai bhai."
                } else if (acc.performSystemNavigation("BACK")) {
                    "OK: back ho gaya bhai."
                } else {
                    "ERROR: back nahi hua bhai."
                }
            }
            "youtube_live" -> {
                // Audience wala kaam usi shareer se: shuru
                // confirm DIALOG se (voice haan akela nahi),
                // band bina confirm. Stream key kabhi yahan
                // nahi aati/dikhti/log hoti.
                val action = args.optString("action", "start")
                when (com.jarvis.autonomous.live.LiveChatPolicy
                    .liveTriggerDecision(
                        action,
                        args.optBoolean("confirmed", false))) {
                    com.jarvis.autonomous.live.LiveChatPolicy
                        .LiveTrigger.STOP_NOW -> {
                        com.jarvis.autonomous.live
                            .LiveStreamCoordinator.stopLive(context)
                        "OK: YouTube live band kar diya bhai."
                    }
                    com.jarvis.autonomous.live.LiveChatPolicy
                        .LiveTrigger.CONFIRM_DIALOG -> {
                        val state = com.jarvis.autonomous.live
                            .LiveStreamCoordinator.status.value.state
                        when {
                            state == com.jarvis.autonomous.live
                                .LiveState.LIVE ->
                                "OK: live pehle se chal raha hai bhai."
                            !com.jarvis.autonomous.live
                                .LiveStreamKeyStore.hasFor(
                                    context,
                                    com.jarvis.autonomous.live
                                        .LiveDestination.YOUTUBE) ->
                                "ERROR: YouTube stream key set nahi " +
                                    "hai bhai — Live tab me key daal " +
                                    "kar Save karo (key main kabhi " +
                                    "nahi maangunga/dikhaunga)."
                            else -> {
                                com.jarvis.autonomous.live
                                    .LiveStreamCoordinator
                                    .requestConfirmFromAgent()
                                JarvisStateRepository.requestOpenTab(14)
                                runCatching {
                                    val intent = android.content.Intent(
                                        context,
                                        com.jarvis.autonomous.ui
                                            .MainActivity::class.java
                                    ).addFlags(
                                        android.content.Intent
                                            .FLAG_ACTIVITY_NEW_TASK or
                                            android.content.Intent
                                                .FLAG_ACTIVITY_SINGLE_TOP)
                                    context.startActivity(intent)
                                }
                                "CONFIRM_NEEDED: Live tab par confirm " +
                                    "dialog khul gaya bhai — screen par " +
                                    "'Haan, Go Live' dabao tabhi public " +
                                    "live hoga. Voice haan se akela " +
                                    "live nahi karunga."
                            }
                        }
                    }
                }
            }
            // 2.3.0 Live command bridge: Live munh, Executor haath.
            // Kaam BrainAdapter se (fix routing: image Gemini,
            // video Flow, live AI Mode guest; text SDK guest pehle).
            // Paisa/send/delete confirm bina nahi — CONFIRM_NEEDED.
            "do_task", "browser_task", "live_info", "generate_media" -> {
                val goal = listOf(
                    args.optString("goal", ""), args.optString("query", ""),
                    args.optString("prompt", ""))
                    .firstOrNull { it.isNotBlank() } ?: ""
                if (goal.isBlank()) {
                    "ERROR: kaam saaf nahi diya gaya — user se poochho."
                } else if (com.jarvis.autonomous.voice.GeminiLivePolicy
                        .needsConfirm(name, argsJson) &&
                    !args.optBoolean("confirmed", false)) {
                    // 2.3.1 dead-end band: haan ke baad confirmed=true
                    // se dobara call, kaam pura hoga.
                    "CONFIRM_NEEDED: ye sensitive kaam hai (paisa/send/" +
                        "delete jaisa) — user se aloud confirm karo. " +
                        "User haan kahe to wahi tool dobara call karo " +
                        "confirmed=true ke saath, tab kaam pura hoga."
                } else if (name == "do_task" &&
                    LiveHaathPolicy.routeDoTask(goal) ==
                    LiveHaathPolicy.Route.YOUTUBE_LIVE) {
                    // Audience kaam confirm-dialog wale raste se.
                    val band = listOf("band", "stop", "roko")
                        .any { it in goal.lowercase() }
                    executeLiveTool(
                        "youtube_live",
                        if (band) "{\"action\":\"stop\"}"
                        else "{\"action\":\"start\"}")
                } else if (name == "do_task" &&
                    LiveHaathPolicy.routeDoTask(goal) ==
                    LiveHaathPolicy.Route.PHONE) {
                    // 2.3.5 jad fix: phone kaam asal phone loop
                    // (tap/swipe/app) — browser-chat jhooth band.
                    // Result loop khud bolega; yahan sirf sach
                    // "shuru" hai, "kar diya" nahi.
                    if (LiveHaathPolicy.isGameGoal(goal)) {
                        gameMode235 = true
                    }
                    StopSignal.clear()
                    val job = scope.launch {
                        runAutonomousLoop(goal, "", isChatTurn = false)
                    }
                    setActiveTaskJob(job)
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_HAATH_PHONE",
                        "do_task phone loop gaya game=$gameMode235")
                    "OK: phone par kaam shuru kar diya bhai — " +
                        "asal tap/app chalega, result hote hi " +
                        "bolunga. Rukna ho to STOP bolo."
                } else {
                    val work = when (name) {
                        "live_info" -> BrainWork.LIVE_INFO
                        "generate_media" ->
                            if (args.optString("kind", "image")
                                    .lowercase() == "video")
                                BrainWork.VIDEO else BrainWork.IMAGE
                        // do_task bhi Executor kaam hai, kagazi
                        // chat jawab nahi (2.3.1 sach naam/kaam).
                        "browser_task", "do_task" -> BrainWork.EXECUTOR
                        else -> BrainWork.CHAT
                    }
                    val prompt = if (name == "browser_task") {
                        val hint = args.optString("url_hint", "")
                        "Browser me ye kaam pura karo: $goal" +
                            if (hint.isNotBlank()) " (URL ishara: $hint)" else ""
                    } else goal
                    when (val out = JarvisBrain.adapter(prefs).run(
                        work, prompt,
                        onProgress = { line ->
                            JarvisStateRepository.setHudSubagentLine(line)
                        },
                        onPartial = { partial ->
                            if (partial.isNotBlank())
                                JarvisStateRepository
                                    .setLivePartialChat(partial)
                        }).also {
                        JarvisStateRepository.clearLivePartialChat()
                        JarvisStateRepository.setHudSubagentLine("")
                    }) {

                        is BrainOutcome.Success -> {
                            var line = "OK: " +
                                out.text.take(1500).ifBlank {
                                    "kaam pura ho gaya bhai" }
                            if (name == "generate_media") {
                                // 2.3.4 L1: result local image
                                // file ho to seedha HUD bitmap
                                // (show_on_hud wala path); file
                                // na ho to sach line, mock nahi.
                                val local = com.jarvis.autonomous
                                    .ui.overlay.HudLocalMedia234
                                    .pickLocalImage(
                                        out.files.flatMap {
                                            listOf(it.localPath,
                                                it.fileUri)
                                        })
                                if (local != null) {
                                    JarvisStateRepository
                                        .setMiniScreenUrl(local)
                                }
                                line += " " + com.jarvis.autonomous
                                    .ui.overlay.HudLocalMedia234
                                    .sachLine(local)
                            }
                            line
                        }
                        is BrainOutcome.Failure -> "ERROR: " + out.line
                    }
                }
            }
            "show_on_hud" -> {
                // CEO 07:57: Live HUD par likhe/dikhaye — chat
                // me bhi (shown=spoken), link ho to HUD
                // mini-screen par asal page/image.
                val text = args.optString("text", "").trim()
                val url = args.optString("url", "").trim()
                if (text.isBlank() && url.isBlank()) {
                    "ERROR: show_on_hud me text nahi diya gaya."
                } else {
                    if (url.startsWith("http")) {
                        JarvisStateRepository.setMiniScreenUrl(url)
                    }
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        if (url.isBlank()) text else "$text\n$url")
                    JarvisStateRepository.setHudSubagentLine(
                        text.take(90))
                    "OK: HUD aur chat par dikha diya bhai."
                }
            }
            "draw_on_hud" -> {
                // 2.3.3 L1: HUD canvas par asal drawing —
                // parse sach count ke saath, galat command
                // chhode jaate hain, jhootha OK nahi.
                val commands = args.optString("commands", "").trim()
                val title = args.optString("title", "").trim()
                val parsed = com.jarvis.autonomous.ui.overlay
                    .HudDraw233.parse(commands)
                val drawable = parsed.commands.count {
                    it !is com.jarvis.autonomous.ui.overlay
                        .HudDraw233.Cmd.Clear
                }
                if (commands.isBlank() || drawable == 0) {
                    "ERROR: draw_on_hud me sahi commands nahi " +
                        "mile (${parsed.skipped} galat) — " +
                        "commands JSON array dobara bhejo, " +
                        "coords 0-1000."
                } else {
                    JarvisStateRepository.setHudDraw(title, commands)
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "HUD par drawing bana di" +
                            if (title.isNotBlank()) ": $title" else "")
                    "OK: HUD canvas par $drawable shape draw " +
                        "kar diye bhai" +
                        if (parsed.skipped > 0)
                            " (${parsed.skipped} galat command chhode)."
                        else "."
                }
            }
            "open_browser_fullscreen" -> {
                // CEO 07:57: alag browser full-screen saamne —
                // wahi lane, show-only (captcha wait nahi).
                val provider = com.jarvis.autonomous.voice
                    .LiveVoice232.laneProvider(
                        args.optString("provider", "gemini"))
                if (OwnLaneEngine.openLaneFullScreen(provider)) {
                    "OK: $provider browser full-screen khul gaya bhai."
                } else {
                    "ERROR: browser full-screen nahi khula — " +
                        "Jarvis app khol kar dobara bolo."
                }
            }
            "stop_current_task" -> {
                StopSignal.requestStop()
                gameMode235 = false
                cancelActiveTask("Live STOP")
                "OK: chalta kaam rok diya bhai."
            }
            "translate_mode" -> {
                val lang = args.optString("target_language", "en")
                "OK: " + com.jarvis.autonomous.voice.GeminiLivePolicy
                    .translateSachLine(lang) +
                    " (Translate session alag se shuru hoga.)"
            }
            else -> "ERROR: live mode me '$name' tool nahi hai."
        }
        JarvisStateRepository.addLog("Live tool: $name -> ${result.take(200)}")
        // 2.3.5 StatusBus ek sach: Live/haath/audience sab
        // yahi record likhe, haal badle tabhi naya.
        MusePattern235.StatusBus.publish(
            lane = "live-$name",
            haal = result.take(120),
            agliChaal = if (result.startsWith("CONFIRM_NEEDED"))
                "user confirm ka intezaar" else "")
        MusePattern235.StatusBus.current()?.let {
            JarvisStateRepository.setHudSubagentLine(it.line().take(90))
        }
        return result
    }
    private var activeTaskJob: Job? = null

    /**
     * 2.3.5 game mode: user "game khelo" bole to canvas tap
     * khule (element khaali screen par bhi), safety gate kayam.
     * STOP par band. Turn-based/slow game sach seema hai —
     * reflex game cloud loop se nahi chalega, vaada nahi.
     */
    @Volatile var gameMode235: Boolean = false
        private set
    // 2.0.6 Brain.command confirmation_chahiye ka pending command.
    @Volatile private var pendingBrainCommand: String? = null

    /**
     * 1.32.0 (BUSY-2): the ONE choke point for assigning a running
     * task job. Every launch site routes through here (except
     * [launchExecutorCommand], whose own completion net must
     * report BEFORE replaying — see its comment). The hook is
     * UNCONDITIONAL: no `=== job` guard, so a cancelled job
     * (BUSY-3: [cancelActiveTask] nulls the field first) still
     * replays the parked turn when it actually completes. The
     * idle check inside [maybeReplayParkedTurn] protects against
     * replaying over new work.
     */
    private fun setActiveTaskJob(job: Job) {
        activeTaskJob = job
        job.invokeOnCompletion { maybeReplayParkedTurn() }
    }

    // 1.34.0 (multitask §1.3, G13 fix) — the browser-task registry.
    // The single activeTaskJob above stays the ONE foreground
    // Executor job (the busy line, the card, the watchdog and the
    // Talker/Executor bus all assume exactly one active command).
    // Browser work is different: a search, a BROWSER_JOB and a
    // loop browser turn are separate tasks with their own tabs and
    // their own budgets, and they run in parallel (max 3: 2
    // background + 1 foreground). The registry tracks them; the
    // durable mirror lives in the `browser_tasks` Store section
    // (data/BrowserTabs.kt). The engine owns the Jobs (one per
    // running task) in [browserTaskJobs]; the registry owns the
    // bookkeeping, never the Job objects.
    private val taskRegistry = TaskRegistry()
    private val browserTaskJobs = mutableMapOf<String, Job>()
    private val browserTaskStartSignals = mutableMapOf<String, CompletableDeferred<Unit>>()

    /**
     * Run one browser task under the registry (§1.3): registers
     * (starts now when a slot is free, else queues with a
     * named-position chat line), runs [block], marks DONE/FAILED,
     * then dispatches the next queued task. A queued task waits on
     * its start signal — the dispatcher completes it when a slot
     * frees. The task's durable record is written to
     * `browser_tasks` on every status change and after every
     * completed step (the caller updates stepIndex via
     * [saveBrowserTaskRecord]).
     */
    internal suspend fun runBrowserTask(
        taskId: String,
        goal: String,
        kind: BrowserTaskKind,
        tabId: String?,
        block: suspend () -> String
    ): String {
        // Scoped supersede (§1.3): a new browser task supersedes
        // only a task of the SAME KIND on the SAME TAB. An
        // unrelated background task keeps running (M3).
        for (victim in taskRegistry.supersedeSameKindSameTab(kind, tabId)) {
            browserTaskJobs.remove(victim)?.cancel()
            browserTaskStartSignals.remove(victim)?.cancel()
        }
        val record = TaskRecord(
            taskId = taskId, goal = goal, kind = kind,
            status = BrowserTaskStatus.QUEUED, tabId = tabId,
            createdAtMs = System.currentTimeMillis()
        )
        val outcome = taskRegistry.register(record)
        // 1.35.0 (§1.2.1): while this task runs, its turns form the
        // task's section (title = goal, shortened). Set after
        // register returns (a register throw must not leak the hint)
        // and before the queue line, so even a queued task's line
        // lands in its section. Cleared in both exit paths below.
        JarvisStateRepository.setActiveTaskSection(taskId, goal)
        when (outcome) {
            is RegisterOutcome.Started -> Unit
            is RegisterOutcome.Queued -> {
                val line = taskRegistry.queueLine(outcome.record)
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                val signal = CompletableDeferred<Unit>()
                browserTaskStartSignals[taskId] = signal
                try {
                    signal.await()
                } catch (e: CancellationException) {
                    taskRegistry.cancel(taskId)
                    browserTaskStartSignals.remove(taskId)
                    dispatchNextBrowserTask()
                    JarvisStateRepository.clearActiveTaskSection(taskId)
                    throw e
                }
                browserTaskStartSignals.remove(taskId)
                taskRegistry.promoteToRunning(taskId)
            }
        }
        val job = currentCoroutineContext()[Job]
        if (job != null) browserTaskJobs[taskId] = job
        saveBrowserTaskRecord(toBrowserTaskRecord(record, "RUNNING"))
        return try {
            val summary = block()
            // 1.36.16 (K2): the block may have already written a
            // terminal PARKED/FAILED durable record (need_info,
            // OTP gate, deadline, LLM null, bad step, max steps) —
            // the wrapper must NOT overwrite it with DONE. Preserve
            // it (the registry finish matches it too, with its live
            // budget counts merged in); only a still-RUNNING
            // record becomes DONE. A block that already wrote DONE
            // (the agent's own success save) takes the normal path
            // below — same status, so the write is a no-op.
            val durable = loadBrowserTaskRecords().firstOrNull { it.taskId == taskId }
            val terminalStatus = durable?.status
            if (terminalStatus == "PARKED" || terminalStatus == "FAILED") {
                val registryStatus = if (terminalStatus == "PARKED") {
                    BrowserTaskStatus.PARKED
                } else BrowserTaskStatus.FAILED
                val finished = taskRegistry.finish(taskId, registryStatus)
                val preserved = durable.copy(
                    llmCallsUsed = finished?.llmCallsUsed ?: durable.llmCallsUsed,
                    workUnitsDone = finished?.workUnitsDone ?: durable.workUnitsDone,
                    lastResult = if (durable.lastResult.isBlank()) summary.take(500) else durable.lastResult
                )
                saveBrowserTaskRecord(preserved)
                summary
            } else {
                taskRegistry.finish(taskId, BrowserTaskStatus.DONE)
                saveBrowserTaskRecord(
                    toBrowserTaskRecord(record, "DONE", lastResult = summary.take(500))
                )
                summary
            }
        } catch (e: CancellationException) {
            // 1.36.16 (K3): a cancel is CANCELLED, not FAILED — the
            // registry removes the record (it has no CANCELLED
            // state) but the durable record says CANCELLED, and
            // WorkTaskPolicy groups CANCELLED with the done tasks
            // so the Work tab still shows it.
            taskRegistry.cancel(taskId)
            saveBrowserTaskRecord(toBrowserTaskRecord(record, "CANCELLED"))
            throw e
        } catch (e: Exception) {
            taskRegistry.finish(taskId, BrowserTaskStatus.FAILED)
            saveBrowserTaskRecord(
                toBrowserTaskRecord(
                    record, "FAILED",
                    lastResult = (e.message ?: e.javaClass.simpleName).take(300)
                )
            )
            throw e
        } finally {
            JarvisStateRepository.clearActiveTaskSection(taskId)
            browserTaskJobs.remove(taskId)
            dispatchNextBrowserTask()
        }
    }

    /**
     * Registry `TaskRecord` → durable `BrowserTaskRecord` (§3.1).
     * Two types on purpose: the registry tracks live slots/budgets,
     * the Store record is the resume card's durable memory. Kind
     * maps by enum name (SEARCH → "search", BROWSER_JOB →
     * "browser_job", LOOP → "loop").
     */
    private fun toBrowserTaskRecord(
        record: TaskRecord,
        status: String,
        lastResult: String = ""
    ): BrowserTaskRecord = BrowserTaskRecord(
        taskId = record.taskId, goal = record.goal,
        kind = record.kind.name.lowercase(), status = status,
        tabId = record.tabId, lastResult = lastResult,
        llmCallsUsed = record.llmCallsUsed,
        workUnitsDone = record.workUnitsDone,
        priority = record.priority, createdAtMs = record.createdAtMs
    )

    /** Dispatcher (§1.3): when a slot frees, wake the next queued browser task. */
    private fun dispatchNextBrowserTask() {
        if (!taskRegistry.hasFreeSlot()) return
        val next = taskRegistry.nextQueued() ?: return
        // The waiter promotes itself after the signal; a task whose
        // waiter is gone (cancelled while queued) is dropped here.
        val signal = browserTaskStartSignals.remove(next.taskId)
        if (signal != null) {
            signal.complete(Unit)
        } else {
            taskRegistry.cancel(next.taskId)
            dispatchNextBrowserTask()
        }
    }

    /** Cancel one browser task by id ("'X wala kaam' rok diya" — the other tasks keep running). */
    internal fun cancelBrowserTask(taskId: String): Boolean {
        browserTaskJobs.remove(taskId)?.cancel()
        browserTaskStartSignals.remove(taskId)?.cancel()
        return taskRegistry.cancel(taskId)
    }

    /** The running browser tasks (for per-task progress lines, so three tasks' lines never blur). */
    internal fun runningBrowserTasks(): List<TaskRecord> = taskRegistry.runningTasks()

    /** Work kind for the model router (§4.2) on a loop turn: chat turns are fast; a browser turn is strong. */
    private fun loopWorkKind(goal: String, isChatTurn: Boolean): WorkKind {
        if (isChatTurn) return WorkKind.CHAT
        if (taskRegistry.runningTasks().any { it.kind == BrowserTaskKind.SEARCH || it.kind == BrowserTaskKind.BROWSER_JOB }) {
            return WorkKind.BROWSER_PLAN
        }
        val lower = goal.lowercase()
        if (lower.contains("browser") || lower.contains("search") || lower.contains("google") ||
            lower.contains("website") || lower.contains("site pe") || lower.contains("site par")
        ) {
            return WorkKind.BROWSER_PLAN
        }
        return WorkKind.CHAT
    }

    /** Write one browser-task record into the durable `browser_tasks` section (§3.1). */
    internal fun saveBrowserTaskRecord(record: BrowserTaskRecord) {
        runCatching {
            val existing = BrowserTaskStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS))
            // 1.36.7 (§1.2): keep the previous record's step info
            // when this write carries none (the terminal DONE/FAILED
            // saves build a fresh record — without the merge the
            // per-step progress was wiped on finish).
            val prev = existing.firstOrNull { it.taskId == record.taskId }
            val merged = BrowserTaskStore.mergeStepInfo(prev, record).let {
                if (it.sectionId.isBlank()) it.copy(
                    sectionId = JarvisStateRepository.currentSectionId()
                ) else it
            }
            val updated = (existing.filterNot { it.taskId == record.taskId } + merged.copy(updatedAtMs = System.currentTimeMillis()))
            JarvisStore.setSection(JarvisStore.SEC_BROWSER_TASKS, BrowserTaskStore.encode(updated))
            // 1.36.7 (Work tab §1.1): publish the live list — the
            // tab recomposes on every task write, no polling.
            JarvisStateRepository.setBrowserTasks(updated)
        }
    }

    /** Load the durable browser-task records (§3.1). */
    internal fun loadBrowserTaskRecords(): List<BrowserTaskRecord> =
        runCatching { BrowserTaskStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS)) }
            .getOrDefault(emptyList())

    /**
     * 1.32.0 (SPK-1/SPK-4): the currently running deterministic
     * speak (a delayed speak waiting out its delay, or an echo).
     * Cancelled by [cancelActiveTask]; [maybeReplayParkedTurn]
     * waits while it is active.
     */
    private var delayedSpeakJob: Job? = null

    /**
     * 1.32.0 (BUSY-4): true while [supersedeRunningCommand] has
     * cancelled the old command and the replacement has not been
     * launched yet. [maybeReplayParkedTurn] returns early while
     * this is set, so the replay never fires from inside the
     * supersede report and gets cancelled by the new launch.
     */
    private var supersedeInFlight: Boolean = false

    /**
     * 1.32.0 (BRW-3): the external-browser Accessibility ask was
     * already made once this process run. A second explicit
     * external-browser request with Accessibility still off falls
     * back to the own browser instead of asking again.
     */
    private var externalBrowserAccessAsked: Boolean = false

    /**
     * 1.32.0 (SPK-4): the last line Jarvis spoke (verbatim, for
     * the "repeat karo" / "dobara bolo" action). Updated by
     * [speak] and [speakVerbatim] on a successful speak.
     */
    private var lastSpokenLine: String = ""

    /**
     * 1.34.1 (E6): the last 3 lines Jarvis spoke, oldest first
     * (lastSpokenLine is the newest). A parked turn echo-matching
     * any of these is Jarvis's own speech the recognizer fed
     * back as a "turn" — maybeReplayParkedTurn drops it instead
     * of running it (S4).
     */
    private val recentSpokenLines: ArrayDeque<String> = ArrayDeque()

    // R2.2: the current turn's id for the on-device event log.
    private var currentTurnId: String = ""

    /** R2.2: the executor logs its steps under the current turn id
     *  ("" when the plan resumed without a user command — the log
     *  then uses "resume"). */
    internal fun planCurrentTurnId(): String = currentTurnId
    // 1.8.0 Talker/Executor (DESIGN.md: expansion/talker-executor):
    // the bus is the ONLY handoff between the Talker (fast replies)
    // and the Executor (loop + plans). activeExecutorCommand is the
    // command currently bound to activeTaskJob, or null when no
    // Executor work runs — every reporting call no-ops on null, so
    // non-Executor paths (learned replay, quick-path fallback) can
    // never produce a phantom result. executorTimedOut remembers a
    // TIMEOUT delivery so the job-completion safety net does not
    // overwrite it with a FAILED net when the job later finishes.
    // speechSuppressedResultIds / unannouncedResultIds hold command
    // ids whose outcome the Executor ALREADY spoke (chat-only) or
    // already fully announced in chat AND speech (bus record only) —
    // the listener then never says the same outcome twice.
    // executorTurnAlreadyPosted dedupes the "You" chat line: the Talker posts it with the ack, so the
    // Executor path must skip its own post (consumed once).
    private val talkerBus = TalkerExecutorBus()
    private var activeExecutorCommand: ExecutorCommand? = null
    private var executorWatchdogJob: Job? = null
    private var executorTimedOut: Boolean = false
    private val speechSuppressedResultIds = mutableSetOf<String>()
    private val unannouncedResultIds = mutableSetOf<String>()
    private var executorTurnAlreadyPosted: Boolean = false
    // 1.75.0 (VOICE_FIX V7): turn id whose "You" line is in
    // chat — posted at handleUserCommand entry, deduped here.
    private var youLinePostedTurnId: String = ""
    private var entryPostedThisTurn = false
    // 2.0.1 (vc166): internal/resume/automation turn user ke naam
    // se chat me KABHI nahi aayega. True = is turn ki koi "You:"
    // line nahi (jad: resumeBrowserTask goal ko handleUserCommand
    // se bhejta tha, entry post use You bana deta tha, har 15 min).
    private var suppressYouThisTurn = false

    // 1.28.3 (B-F1): one-deep parked TALK turn — a turn refused
    // with the busy line is parked here instead of dropped, and
    // auto-answered when the running work ends (the busy line
    // promises it). TTL ~5 min, one slot; a newer turn supersedes
    // the parked one with one chat line.
    private val parkedTalkQueue = ParkedTurnQueue()
    // 1.28.3 (A-F4): the blind-agent line is posted once per
    // process run — the first loop turn that finds no
    // Accessibility service says so in chat, then stays quiet.
    private var blindAgentLinePosted = false
    // 2.0.1: accessibility lecture ek process me ek hi baar boli jayegi.
    private var accessibilitySpokenThisProcess = false

    // 1.36.12 (B3): a persisted loop task older than this is stale
    // and is never auto-relaunched (loop watchdog is 15 min).
    private companion object {
        // 2.0.2: once-per-process launch housekeeping guard.
        val housekeepingDoneThisProcess = java.util.concurrent.atomic.AtomicBoolean(false)
        const val LOOP_RESUME_MAX_AGE_MS: Long = 30 * 60 * 1000L
        // 1.36.19 (L6): the loop-relaunch cap (2 per goal per day)
        // now lives in LoopRelaunchPolicy (durable, per IST day,
        // with stuck-detection) — the old per-process map is gone.
    }

    // 1.36.12 (C1): set by cancelActiveTask (a USER stop). The
    // job-completion hook must NOT replay a parked turn after a
    // user stop — the old code replayed it unconditionally, so
    // STOP looked like it did nothing. Cleared on the next user
    // command (handleUserCommand entry).
    private var stopRequested: Boolean = false

    // 1.36.12 (B1): side-channel chat jobs — TALK answers that run
    // ALONGSIDE a task, never as activeTaskJob (the streamer would
    // cancel the task). Each is bounded by its own LLM deadline and
    // speaks through the same TTS queue, which serialises speech.
    // Tracked so a user stop cancels them too (C1).
    private val sideChannelJobs = mutableSetOf<Job>()

    // 1.36.12 (A2): a browser agent parked with a need_info question
    // (credential / OTP / choice genuinely missing). The user's next
    // TALK turn is the ANSWER — it resumes the agent on the SAME tab
    // (same taskId, so acquireBackgroundTab returns the live tab and
    // its form state survives) with the answer appended to the goal.
    // Without this, a bare-value answer ("xyz@gmail.com") classifies
    // TALK and goes to the streamer — the agent never continues.
    // In-memory only: after a process kill the user re-asks and the
    // agent restarts from a search (known limit, BUILD_NOTES).
    //
    // 1.36.16 (Audit 1 K1): DURABLE now — the need is written to
    // the Store (SEC_PENDING_BROWSER_NEED) on every set/clear, so
    // a process kill no longer loses the parked question. The type
    // + JSON seam live in PendingBrowserNeedStore.kt (pure, tested);
    // the field below is only the in-memory cache. Every set/clear
    // site must go through [setPendingBrowserAgentNeed], never the
    // field directly, or the disk copy drifts.
    private var pendingBrowserAgentNeed: PendingBrowserNeed? = null

    /**
     * Set (or clear) the parked need — the field AND the Store
     * section, in one call. A need without a timestamp is stamped
     * now (the park time — the 30-minute freshness clock starts
     * here). The write flushes to disk synchronously, so the need
     * survives a process kill in the same instant.
     */
    private fun setPendingBrowserAgentNeed(need: PendingBrowserNeed?) {
        val stamped = if (need != null && need.createdAtMs <= 0L) {
            need.copy(createdAtMs = System.currentTimeMillis())
        } else need
        pendingBrowserAgentNeed = stamped
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_PENDING_BROWSER_NEED,
                stamped?.let { PendingBrowserNeedStore.toJson(it) }
            )
        }
    }

    /**
     * Restore the need from disk after a process kill (the field
     * is null then). A stale need (older than
     * LOOP_RESUME_MAX_AGE_MS) is cleared instead of restored —
     * the page/session moved on. No-op when the field is already
     * set. Does NOT re-stamp: restoring must never refresh the
     * freshness clock.
     */
    private fun restorePendingBrowserAgentNeed() {
        if (pendingBrowserAgentNeed != null) return
        val restored = runCatching {
            PendingBrowserNeedStore.fromJson(
                JarvisStore.getSection(JarvisStore.SEC_PENDING_BROWSER_NEED)
            )
        }.getOrNull() ?: return
        if (!PendingBrowserNeedStore.isFresh(
                restored, System.currentTimeMillis(), LOOP_RESUME_MAX_AGE_MS
            )
        ) {
            runCatching {
                JarvisStore.setSection(JarvisStore.SEC_PENDING_BROWSER_NEED, null)
            }
            return
        }
        pendingBrowserAgentNeed = restored
    }

    // 1.9.0 (v2) Talker/Executor — progress, verification, learning.
    // learnedPatternStore is the NEW on-device pattern/instruction
    // store (DESIGN §5.1): same I1 filesDir/device-memory/ root, new
    // record kind. It is NEVER read by maybeUploadLearnedPattern
    // (CI grep enforces the boundary — see §5.7).
    // R2.6 (1.17.0-PRO): patterns + instructions live in the Jarvis
    // Store once migrated (JarvisStorePatternStorage); the file
    // implementation stays for pre-migration launches. The engine is
    // built after JarvisStore.load() (MainActivity/FGS onCreate), so
    // isMigrated() is final here.
    private val learnedPatternStore = LearnedPatternStore(
        if (JarvisStore.isMigrated()) JarvisStorePatternStorage() else FilePatternStorage(context)
    )
    // Progress chat throttle state (single job at a time, so
    // one set of counters suffices — DESIGN §3.3). 1.36.14 (F2):
    // progress is visual-only, so there is no spoken-progress
    // state any more (lastSpokenProgress* removed with
    // TalkerProgressPolicy.shouldSpeak).
    // Verification gate state (DESIGN §4.5): a second DONE for a
    // command already being verified is dropped — the first verdict
    // owns the speak. verificationStates carries the command +
    // original result across async fix rounds.
    private val verificationInFlight = mutableSetOf<String>()
    private val verificationStates = mutableMapOf<String, VerificationState>()
    // 1.43.0 (D-3): command ids whose DONE result was already spoken
    // as the provisional (speak-first) result — the VERIFIED verdict
    // must not speak it a second time. Cleared in clearVerificationState.
    private val speakFirstResultIds = mutableSetOf<String>()
    // 1.43.0 (D-2): the loop's trail, stashed at its DONE exit for
    // the verdict's one-line trail (steps + LLM ms). Copied into
    // VerificationState when the gate opens; cleared right after.
    private var trailStepsForVerdict: Int = 0
    private var trailLlmMsForVerdict: Long = 0L
    // 1.43.0 (F-2): the incomplete-turn prefetch — the read-only
    // prefix (snapshot + one decideNextStep) run while the user is
    // still speaking. Step 1 reuses the decision only when the
    // final words match (PartialPrefetchPolicy); the job is
    // cancelled on mic stop, a stop command, and the next prefetch.
    private data class PartialPrefetch(
        val text: String,
        val workKind: WorkKind,
        val decision: AgentDecision,
        val atMs: Long
    )
    private var partialPrefetch: PartialPrefetch? = null
    private var partialPrefetchJob: Job? = null
    // 1.43.0 (F-3): the screen cache — the last captured tree /
    // vision screenshot, reused while the screen is unchanged
    // (ScreenFreshnessPolicy). The prefetch populates it early.
    private var cachedSnapshot: ScreenSnapshot? = null
    private var cachedSnapshotAtMs: Long = 0L
    private var cachedVisionBase64: String? = null
    private var cachedVisionAtMs: Long = 0L
    // 1.65.0 (Phone Control — §4.1/§4.3): the run's context, set
    // by the launcher before the loop starts (defaults = a UI run
    // on the main display). The loop snapshots these into locals
    // at entry — two runs overlapping in their chat phase must
    // never flip each other's origin mid-run — and the gate reads
    // the snapshot passed in, never these fields directly. The
    // taint is per-run: cleared at loop entry, marked when the
    // run reads outside text, cleared again at run end.
    private var runOrigin: RunOrigin.Origin = RunOrigin.Origin.UI
    private var runAttendance: RunOrigin.Attendance = RunOrigin.Attendance.PRESENT
    private var runExecutionSurface: String = "foreground"
    private var runDisplayId: Int = SenseRound.MAIN_DISPLAY_ID
    private val runTaint = RiskGuard.RunTaint()
    // 1.65.0 (§4.3): the phone seat — one seat, held from the
    // first phone touch until the run ends. The state lives here
    // (in memory — a dead process holds no seat); the store
    // mirror is display-only for the Phone Control tab.
    private var seatState = PhoneSeats.SeatState()
    private val seatLabels = mutableMapOf<String, String>()
    private var runSeatId: String? = null
    // 1.65.0 (§3.9): the loop's budget object (the DELEGATE branch
    // draws its calls from it — never extra) and the per-run
    // delegate kill-switch (a failed sub-loop disables DELEGATE
    // for the rest of the run). Both are set at loop entry.
    private var currentLoopBudget: TaskBudget? = null
    private var delegateDisabledForRun: Boolean = false
    // 1.65.0 (§4.2): the current run's trajectory (for the
    // LEARN_SKILL Eligibility gate) and whether the run is a
    // resumed/replayed trajectory. Both are set at loop entry /
    // on every record update.
    private var currentRunTrajectory: List<String> = emptyList()
    private var runWasSeeded: Boolean = false
    // 1.65.0 (§4.1): the current run's inbox record id (null
    // when no run is in the inbox — chat turns never join it).
    private var runInboxId: String? = null
    // 1.65.0 (§4.1): set when the loop dies by user cancel — the
    // finally closes the inbox record CANCELLED, not FAILED.
    private var loopCancelled: Boolean = false
    // 1.65.0 (§4.1): the Outbox delivery sequence for this run
    // (reset at loop entry; the delivery id is runId|sequence).
    private var outboxSeq: Int = 0
    private val fixAttempts = mutableMapOf<String, Int>()
    private var lastDeliveredCommand: ExecutorCommand? = null
    private var lastExecutorWorkKind: ExecutorWorkKind? = null
    private var lastVerifiedLoopRoutine: LearnedRoutine? = null
    // Applied-learning bookkeeping (DESIGN §5.4–§5.5): which pattern
    // rode on which command, so a VERIFIED DONE can reinforce it and
    // a mid-flight "ye tareeka mat use karo" can penalise it instead.
    private val appliedPatternByCommand = mutableMapOf<String, String>()
    private var lastAppliedPatternId: String? = null
    private var lastAppliedInstructionIds: List<String> = emptyList()
    private val penalisedPatternIds = mutableSetOf<String>()
    private val stalledDiagnosticLogged = mutableSetOf<String>()
    // 1.36.16 (Audit 1 D4 / Audit 3 S3-6): commands already warned
    // about a stall in the CURRENT episode — the FGS checks every
    // 60 s and speaks at most once per episode. Cleared when the
    // command progresses or completes (checkStalledJobs retains
    // only still-pending ids).
    private val stalledWarnedCommandIds = mutableSetOf<String>()
    // 1.36.19 (L7): stall-resume guard — the last time
    // checkStalledJobs resumed a checkpointed task. At most one
    // stall resume per 5 min, so a resume that immediately stalls
    // again never spins the FGS.
    private var lastStallResumeMs: Long = 0L
    private val STALL_RESUME_MIN_INTERVAL_MS: Long = 5 * 60 * 1000L
    // Loop milestone state (DESIGN §3.2): action-kind changes, every
    // 3rd verified step, or a > 60 s step. Reset per loop run.
    private var loopLastActionKind: String = ""
    private var loopVerifiedSteps: Int = 0
    // Pending "kaun sa bhool jaun?" number selection (DESIGN §5.8).
    private var pendingForgetSelection: List<Pair<String, String>>? = null

    /** Verification context held across async fix rounds. */
    private data class VerificationState(
        val command: ExecutorCommand,
        val result: ExecutorResult,
        val fixFailure: String = "",
        val fixStepLabel: String = "",
        // 1.43.0 (D-2/D-3): the loop's trail (steps + LLM ms, stashed
        // at the DONE exit) and the background verification's own ms
        // — the verdict's one-line trail is built from these.
        val trailSteps: Int = 0,
        val trailLlmMs: Long = 0L,
        val verifyMs: Long = 0L
    )

    /** Guidance found for one EXECUTE turn (DESIGN §5.3–§5.4). */
    private data class Guidance(
        val patternId: String?,
        val patternTitle: String?,
        val patternHint: String,
        val instructionHint: String,
        val instructionIds: List<String>,
        val noteLines: List<String>,
        val params: Map<String, String>
    )

    init {
        // 2.0.4 TRAINING PACK (user: "Jarvis ko trained kr do"):
        // 10 kaam-pattern ek baar learned-instruction store me
        // seed (Trained tab me dikhenge, personal detail nahi).
        runCatching {
            if (JarvisStore.getSection("trained_pack_2040") == null) {
                var seeded = 0
                for (pattern in TrainedPack2040.PATTERNS) {
                    val rec = learnedPatternStore.saveInstruction(
                        pattern.title + ": " + pattern.instruction,
                        pattern.triggers, listOf("PLAN", "LOOP"))
                    if (rec != null) seeded++
                }
                JarvisStore.setSection(
                    "trained_pack_2040",
                    JSONObject().put("seeded", seeded)
                        .put("atMs", System.currentTimeMillis()))
                JarvisStateRepository.addDiagnostic(
                    "trained", "PACK_SEEDED", "patterns=$seeded")
            }
            if (JarvisStore.getSection("trained_pack_2060") == null) {
                var seeded2060 = 0
                for (pattern in BrainTrainingPack2060.PATTERNS) {
                    val rec = learnedPatternStore.saveInstruction(
                        pattern.title + ": " + pattern.instruction,
                        pattern.triggers, listOf("PLAN", "LOOP"))
                    if (rec != null) seeded2060++
                }
                JarvisStore.setSection(
                    "trained_pack_2060",
                    JSONObject().put("seeded", seeded2060)
                        .put("atMs", System.currentTimeMillis()))
                JarvisStateRepository.addDiagnostic(
                    "trained", "PACK2060_SEEDED", "patterns=$seeded2060")
            }
        }
        // The bus listener is the Talker's result voice: every
        // delivered ExecutorResult becomes one chat line + (unless
        // the Executor already spoke this outcome) one spoken line.
        // The listener itself never blocks — it only launches.
        talkerBus.addListener { result ->
            scope.launch {
                if (result.status == ExecutorResultStatus.DONE) {
                    // v2: DONE claims go through the verification
                    // gate — the Talker re-reads the artifact before
                    // anyone says "ho gaya" (DESIGN §4.5).
                    deliverVerifiedExecutorResult(result)
                } else {
                    deliverExecutorResult(result)
                }
            }
        }
        // v2: the fix pair. Listeners never block — they only launch.
        // 1.43.0 (D-2): the progress listener is DELETED — no progress
        // chat lines during work (the trail is shown AFTER the result).
        // The bus still stores lastProgress (STATUS_QUERY + the FAILED
        // completion net read it); only the chat posting is gone.
        talkerBus.addFixRequestListener { request ->
            scope.launch { handleFixRequest(request) }
        }
        talkerBus.addFixListener { fixResult ->
            scope.launch { handleFixResult(fixResult) }
        }
        // 1.40.0 (M1): local semantic memory — start the model
        // download (Wi-Fi-only) + backfill in the background. The
        // user never waits on it; keyword recall works immediately
        // and semantic recall joins in once the model is ready.
        // The lambdas are the backfill's providers (the coordinator
        // never reads the JSON stores itself — they stay the source
        // of truth). A failed run retries on the next recall.
        semanticMemory.ensureReadyAsync(
            getDocs = {
                documentMemory.listDocuments().mapNotNull { meta ->
                    documentMemory.getDocument(meta.id)?.let { record ->
                        SemanticMemoryCoordinator.DocToEmbed(
                            id = record.id,
                            title = record.title,
                            source = record.source,
                            chunks = record.chunks
                        )
                    }
                }
            },
            getTurns = { memoryIndex.summaries().toList() },
            onProgress = { note -> JarvisStateRepository.addLog(note) }
        )
    }
    // 1.4.14 (D1): announce dedupe — in-memory only, dies with
    // process death, never persisted. Key = trimmed sender +
    // trimmed text of the notification; value = elapsedRealtime
    // ms when that announce actually happened. Pruned on every
    // check (no timer, no handler); expired keys are dropped,
    // never consulted.
    private val recentAnnounces = mutableMapOf<String, Long>()
    // 1.15.0 memory-loss fix (F2): the engine keeps NO chatRestored
    // flag any more — the exactly-once guard lives in
    // JarvisStateRepository (AtomicBoolean); see ensureChatRestored().

    // 1.4.0 browser approval state (see Browser §7): a URL Jarvis
    // proposed is only loaded after the user's immediately following
    // affirmative reply. Pending approval is consumed by the very
    // next command — anything else clears it, never reuses it.
    private var pendingBrowserApprovalUrl: String? = null
    private var pendingBrowserShowPage: Boolean = false
    private val approvedBrowserUrls = mutableSetOf<String>()
    // 1.33.2 (J3): the model's own browser-search offer from the
    // immediately previous turn (reply text + time). The next
    // turn's affirmation ("kro") answers THIS offer, so the
    // approval gate treats it as the approval. One-shot (consumed
    // on use), 5-min TTL, lapsed by any non-affirmation turn.
    // NOT cleared by clearTaskScopedState — the offer must survive
    // the end of the turn that made it (it is for the NEXT turn).
    private var pendingBrowserSearchOfferAtMs: Long = 0L
    private var pendingBrowserSearchOfferText: String = ""
    private var interruptedBrowseChecked = false
    private var loopUserCommand: String = ""
    // A-C2/A-C5/B-M9 task-scoped state: confirmed sensitive actions
    // live only for the current attempt and expire at task end.
    private val confirmedSensitiveKeys = mutableSetOf<String>()
    // 2.3.2 C: playbook armed ginati per task — wahi skill
    // dobara armed = loop, sach fail (PlaybookSach232).
    private val armedPlaybookSkills = mutableSetOf<String>()
    // A-C4: an OPEN_URL awaiting approval must reopen externally on
    // yes, not via the background-browser path.
    private var pendingBrowserOpenExternal: Boolean = false
    private var lastBuildWritten: Boolean = false
    private var lastExecutedAction: String = ""

    /**
     * 1.4.18: answered clarifications, ENGINE-LIFETIME (capped
     * last 12, "Q -> A" strings) — deliberately NOT cleared by
     * clearTaskScopedState: surviving across tasks is the point,
     * so the model never re-asks an answered question in a later
     * task. In-task currentGoal accumulation stays as-is.
     */
    private val answeredClarifications = mutableListOf<String>()

    // 1.28.0 (F15/F10): a question the loop parked with askUser —
    // the next user turn is its answer (or a topic change, which
    // moots it). While set, the trivial fast path must NOT fire:
    // a "haan" there is the answer, not a greeting. Consumed on
    // the next turn (recorded as a clarification) and cleared on
    // cancel.
    private var parkedQuestion: String? = null

    // 1.30.0 (T-3/T-4): the goal the parked question belongs to.
    // Null = a LOOP question (the next turn's answer goes to the
    // loop); non-null = a PLAN NeedInfo question (the answer
    // re-triggers planning for this goal). Persisted with the
    // question itself (AgentPlanStore parked_question.json) so a
    // kill while waiting loses neither.
    private var parkedQuestionGoal: String? = null

    // 1.30.0 (T-4): which task the parked question belongs to —
    // "plan" (NeedInfo) or "loop" (askUser). The answer re-routes
    // differently: a plan answer re-plans for the goal, a loop
    // answer re-launches the loop for the goal. Persisted with
    // the question (same file).
    private var parkedQuestionKind: String? = null

    /** URLs deferred by the B-M3 visibility check (never auto-loaded). */

    /** Clears ALL per-attempt state (A-C7): routine buffer, browser
     *  approvals and sensitive confirmations. Called at every task
     *  start and every termination path, so nothing leaks across
     *  attempts. */
    private fun clearTaskScopedState() {
        learnedRoutineStore.clearPending()
        approvedBrowserUrls.clear()
        confirmedSensitiveKeys.clear()
        armedPlaybookSkills.clear()
        // 1.28.0 (F15/F10): a parked question dies with the task
        // (cancel / supersede / new loop entry). The park branch
        // sets it AFTER this call, so the order is safe.
        // 1.30.0 (T-3): the persisted copy dies with it too.
        parkedQuestion = null
        parkedQuestionGoal = null
        parkedQuestionKind = null
        // 1.38.0: the HUD's detail-fill question dies with it.
        JarvisStateRepository.setPendingDetailQuestion(null)
        runCatching { AgentPlanStore.clearParkedQuestion(context) }
        // 1.28.0 (F10): every task boundary (loop entry, terminal
        // exit, cancel, supersede) clears the in-flight record —
        // a record still present at the next FGS start means the
        // task died mid-flight. The entry clear runs before the
        // new record is written (runAutonomousLoop entry).
        clearLoopTaskRecord()
        // 1.67.0 (S6f): the live budget dies with the task too —
        // a later persist must never carry a dead run's counters.
        activeLoopBudget = null
    }

    // 1.28.0 (F10): minimal loop-task record — goal + startedAt —
    // persisted in the Jarvis Store when a loop task starts, so a
    // process death mid-task is visible at the next FGS start
    // (which posts one chat line). A superseding turn overwrites
    // it; a terminal exit clears it via clearTaskScopedState().
    /**
     * 1.65.0 (§4.1): the launcher names a run's origin /
     * attendance / execution surface BEFORE starting the loop
     * (runAutomation does; a UI launch leaves the defaults). A
     * hidden surface with no helper display is corrected to
     * foreground HERE — before the journal entry is written — so
     * the run record never claims a surface it did not use (a
     * silent downgrade is forbidden; the correction is honest
     * because the record says "foreground").
     */
    fun setRunContext(
        origin: RunOrigin.Origin,
        attendance: RunOrigin.Attendance,
        executionSurface: String
    ) {
        runOrigin = origin
        runAttendance = attendance
        runExecutionSurface = executionSurface.trim().lowercase()
        runDisplayId = if (runExecutionSurface == "hidden") {
            runCatching { PhoneControlStore.load(context).helperDisplayId }
                .getOrDefault(-1).takeIf { it > 0 } ?: SenseRound.MAIN_DISPLAY_ID
        } else {
            SenseRound.MAIN_DISPLAY_ID
        }
        if (runExecutionSurface == "hidden" && runDisplayId == SenseRound.MAIN_DISPLAY_ID) {
            runExecutionSurface = "foreground"
        }
    }

    /**
     * 1.65.0 (§4.3): the phone seat, taken on FIRST phone touch
     * (not at loop start — a chat-only run never holds the phone)
     * and held until the run ends. A second run waits FIFO with
     * the honest line, cancellable, no timeout; a cancelled wait
     * leaves the queue (never a ghost waiter). Returns false only
     * when the wait was cancelled.
     */
    private suspend fun waitForPhoneSeat(runId: String, label: String): Boolean {
        seatLabels[runId] = label
        while (true) {
            val now = System.currentTimeMillis()
            val (next, result) = PhoneSeats.take(seatState, runId, label, now)
            seatState = next
            when (result) {
                is PhoneSeats.TakeResult.Held, PhoneSeats.TakeResult.AlreadyHeld -> {
                    runSeatId = runId
                    mirrorSeatToStore()
                    return true
                }
                is PhoneSeats.TakeResult.Waiting -> {
                    JarvisStateRepository.setAgentState(
                        AgentRunState.THINKING,
                        PhoneSeats.waitingLine(seatState, runId)
                    )
                    try {
                        var waited = 0L
                        while (waited < 5_000L) {
                            delay(250L)
                            waited += 250L
                            if (stopRequested || !currentCoroutineContext().isActive) {
                                seatState = PhoneSeats.cancelWaiting(seatState, runId)
                                seatLabels.remove(runId)
                                mirrorSeatToStore()
                                return false
                            }
                        }
                    } catch (ce: CancellationException) {
                        seatState = PhoneSeats.cancelWaiting(seatState, runId)
                        seatLabels.remove(runId)
                        mirrorSeatToStore()
                        throw ce
                    }
                }
            }
        }
    }

    /** 1.65.0 (§4.1): the stop summary — what was done, what was seen, what is unfinished. Chat-only (the cancel path already speaks "rok diya" once — never twice). */
    private fun postStopSummary(
        executor: ActionExecutor,
        done: List<String>,
        seen: String,
        goal: String
    ) {
        runCatching {
            val line = executor.stopSummary(
                done = done.takeLast(5),
                seen = seen.ifBlank { "screen" },
                unfinished = listOf(goal)
            )
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
        }
    }

    /** 1.65.0 (§4.3): release the seat (idempotent) + clear the run taint. Runs in the loop's finally. */
    private fun releaseRunSeat() {
        val held = runSeatId ?: return
        runSeatId = null
        val now = System.currentTimeMillis()
        seatState = PhoneSeats.release(seatState, held, now)
        seatLabels.remove(held)
        // A promoted waiter keeps its label (release() clears it
        // — the label lives in seatLabels, not in the state).
        val promoted = seatState.holderRunId
        if (promoted.isNotBlank()) {
            seatState = seatState.copy(holderLabel = seatLabels[promoted] ?: "")
        }
        mirrorSeatToStore()
        runTaint.clear()
    }

    /** 1.65.0 (§4.3): the seat mirror for the Phone Control tab (display-only — the engine's memory is authoritative). */
    // 1.65.0 (§4.1/§4.2): the RunInbox + TaskCenter queue
    // helpers. All IO is best-effort — a store failure never
    // breaks the run it records.
    private fun loadInbox(): RunInbox.Inbox = runCatching {
        RunInboxStore.fromJson(JarvisStore.getSection(JarvisStore.SEC_RUN_INBOX) as? String)
    }.getOrDefault(RunInbox.Inbox())

    private fun saveInbox(inbox: RunInbox.Inbox) {
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_RUN_INBOX,
                RunInboxStore.toJson(RunInboxStore.cap(inbox))
            )
        }
    }

    private fun taskCenterDir(): File = File(context.filesDir, "task_center")

    private fun loadTaskCenterQueue(): TaskCenterQueue.Queue =
        runCatching { TaskCenterQueue.FileStore.load(taskCenterDir()) }
            .getOrDefault(TaskCenterQueue.Queue())

    private fun saveTaskCenterQueue(queue: TaskCenterQueue.Queue) {
        runCatching { TaskCenterQueue.FileStore.save(taskCenterDir(), queue) }
    }

    /** The oldest queued follow-up for the main conversation (FIFO) — null when none is queued. */
    private fun dequeueFollowUp(): TaskCenterQueue.FollowUp? {
        val (queue, item) = TaskCenterQueue.dequeue(
            loadTaskCenterQueue(),
            SectionMemoryPolicy.queueKey(JarvisStateRepository.currentSectionId())
        )
        if (item != null) saveTaskCenterQueue(queue)
        return item
    }

    /** Record a send in the Outbox ledger BEFORE it goes out (null = the same delivery was already sent). */
    private fun recordOutboxSend(runId: String, kind: String, contact: String, text: String): Outbox.Entry? {
        // The message id is stable per (run, contact, text) — a
        // loop retry of the same send is refused as a duplicate,
        // while a later run (a new runId) may send the same text again.
        val messageId = "$kind-$runId-$contact-${text.hashCode()}"
        return OutboxStore.record(
            context, runId, outboxSeq++, messageId,
            "$kind: $contact", text
        )
    }

    /** True when the main screen is off (the run cannot see or touch the phone). */
    private fun isScreenOff(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return !pm.isInteractive
    }

    /** True when the helper's trusted display is up (a hidden run can act with the screen off). */
    private fun helperDisplayUp(): Boolean {
        val store = runCatching { PhoneControlStore.load(context) }.getOrNull() ?: return false
        return store.helperAlive && store.helperDisplayId > 0
    }

    private fun mirrorSeatToStore() {
        runCatching {
            val store = PhoneControlStore.load(context)
            PhoneControlStore.save(
                context,
                store.copy(
                    seatHolderLabel = seatState.holderLabel,
                    seatQueueLabels = seatState.queue.mapNotNull { seatLabels[it] }
                )
            )
        }
    }

    /**
     * 1.65.0: the confirm key for a decision — the exact key the
     * gate records when the user says yes, and the executor
     * consults before its last-line re-check. Extracted from the
     * gate so the two can never drift: a confirmed payee+amount
     * (or path, or platform set) must never also confirm a
     * different one.
     */
    private fun sensitiveKeyFor(d: AgentDecision): String {
        return if (d.action == "UPI_HELPER") {
            "UPI_HELPER:${d.upiPayee}:${d.upiAmount}"
        } else if (d.action.startsWith("FILE_")) {
            "${d.action}:${d.filePath}:${d.fileDestPath}"
        } else if (d.action == "SMART_HOME") {
            "SMART_HOME:${d.smartHomeEntity}:${d.smartHomeService}"
        } else if (d.action == "POST_SOCIAL") {
            SocialPostPolicy.approvalKey(
                SocialPostPolicy.parsePlatforms(d.postPlatforms) ?: emptyList()
            )
        } else if (d.action == "AUTOMATION") {
            "AUTOMATION:delete:${d.automationName}"
        } else if (d.action == "CAFE") {
            "CAFE:delete-person:${d.cafePerson}:${d.cafeArgs}"
        } else {
            "${d.action}:${d.contact.ifBlank { d.text.take(40) }}"
        }
    }

    private fun persistLoopTaskRecord(goal: String) {
        // 1.79.0 (vc144, P2): greeting/chat turns never become
        // resumable loop tasks in the first place.
        if (ChatLoopGuard.isNonResumableGoal(goal)) return
        // 1.30.0 (P2.1): the record now carries the last step
        // summary + trajectory, updated as the loop progresses
        // (updateLoopTaskRecord), so a kill mid-task resumes with
        // context instead of restarting from scratch.
        loopTaskStartedAtMs = System.currentTimeMillis()
        runCatching {
            val snap = activeLoopBudget?.snapshot()
            JarvisStore.setSection(
                JarvisStore.SEC_LOOP_TASK,
                JSONObject().apply {
                    put("goal", goal.take(300))
                    put("startedAtMs", loopTaskStartedAtMs)
                    put("lastStepSummary", "")
                    put("trajectory", JSONArray())
                    // 1.67.0 (S6f): the live budget counters ride
                    // in the record (0 at loop start, real values
                    // after updateLoopTaskRecord) so a kill-resume
                    // continues them instead of resetting to zero.
                    put("llmCallsUsed", snap?.llmCallsUsed ?: 0)
                    put("workUnitsDone", snap?.workUnitsDone ?: 0)
                }
            )
        }
        // 1.36.19 (L1): the journal entry for this loop run. The
        // chunkIndex is preserved across continuations — the entry
        // id is per goal per day, so a continuation upserts the
        // same entry with its new chunkIndex, never a reset.
        runCatching {
            val dayKey = TaskJournal.dayKeyFor(loopTaskStartedAtMs)
            val id = TaskJournal.entryId(TaskKind.LOOP, goal, dayKey)
            val existing = TaskJournalStore.load().firstOrNull { it.id == id }
            val snap = activeLoopBudget?.snapshot()
            TaskJournalStore.upsert(
                JournalEntry(
                    id = id,
                    kind = TaskKind.LOOP,
                    goal = goal,
                    chunkIndex = existing?.chunkIndex ?: 0,
                    status = JournalStatus.RUNNING,
                    stepIndex = existing?.stepIndex ?: 0,
                    trajectory = existing?.trajectory ?: emptyList(),
                    // 1.67.0 (S6f): live counters, not 0/0 — the
                    // resume path restores the budget from these.
                    llmCallsUsed = snap?.llmCallsUsed ?: existing?.llmCallsUsed ?: 0,
                    workUnitsDone = snap?.workUnitsDone ?: existing?.workUnitsDone ?: 0,
                    skillId = "",
                    remainingSkillSteps = emptyList(),
                    browserTaskId = "",
                    browserUrl = "",
                    createdAtMs = existing?.createdAtMs ?: loopTaskStartedAtMs,
                    updatedAtMs = loopTaskStartedAtMs,
                    dayKey = dayKey,
                    // 1.65.0 (§4.1): the run's origin / attendance /
                    // surface / seat — set by the launcher before
                    // the loop starts (defaults: UI / PRESENT /
                    // foreground / no seat yet).
                    origin = runOrigin.name,
                    attendance = runAttendance.name,
                    executionSurface = runExecutionSurface,
                    seatId = runSeatId ?: ""
                )
            )
        }
    }

    // 1.30.0 (P2.1): the run's start epoch, kept so
    // updateLoopTaskRecord rewrites the record with the same start.
    private var loopTaskStartedAtMs: Long = 0L

    // 1.67.0 (S6f): the live loop budget, so persist/update of
    // the LOOP record + journal entry can carry the real
    // counters (llmCallsUsed / workUnitsDone) instead of 0/0.
    // Set when runAutonomousLoop creates its budget (fresh or
    // restored); cleared by clearTaskScopedState() on every
    // terminal exit, like the rest of the task-scoped state.
    private var activeLoopBudget: TaskBudget? = null

    /** 1.30.0 (P2.1): re-persist the loop-task record with the
     *  latest completed step + trajectory (called after every
     *  executed step). Best-effort — a Store failure never fails
     *  the step. 1.36.19 (L1): the journal entry is updated too
     *  (stepIndex = steps completed, trajectory capped at 12) —
     *  a kill mid-task resumes from the journal, not from scratch. */
    private fun updateLoopTaskRecord(goal: String, lastStepSummary: String, trajectory: List<String>) {
        // 1.65.0 (§4.2): the trajectory feeds the LEARN_SKILL
        // Eligibility gate (action-verb count + handover check).
        currentRunTrajectory = trajectory.toList()
        runCatching {
            val snap = activeLoopBudget?.snapshot()
            JarvisStore.setSection(
                JarvisStore.SEC_LOOP_TASK,
                JSONObject().apply {
                    put("goal", goal.take(300))
                    put("startedAtMs", loopTaskStartedAtMs)
                    put("lastStepSummary", lastStepSummary.take(300))
                    put("trajectory", JSONArray(trajectory.takeLast(8)))
                    // 1.67.0 (S6f): live counters on every step.
                    put("llmCallsUsed", snap?.llmCallsUsed ?: 0)
                    put("workUnitsDone", snap?.workUnitsDone ?: 0)
                }
            )
        }
        runCatching {
            val now = System.currentTimeMillis()
            val dayKey = TaskJournal.dayKeyFor(now)
            val id = TaskJournal.entryId(TaskKind.LOOP, goal, dayKey)
            val existing = TaskJournalStore.load().firstOrNull { it.id == id }
            val snap = activeLoopBudget?.snapshot()
            TaskJournalStore.upsert(
                JournalEntry(
                    id = id,
                    kind = TaskKind.LOOP,
                    goal = goal,
                    chunkIndex = existing?.chunkIndex ?: 0,
                    status = JournalStatus.RUNNING,
                    stepIndex = trajectory.size,
                    trajectory = trajectory.takeLast(TaskJournal.MAX_TRAJECTORY),
                    // 1.67.0 (S6f): live counters — a kill mid-loop
                    // resumes with these continued, not reset.
                    llmCallsUsed = snap?.llmCallsUsed ?: existing?.llmCallsUsed ?: 0,
                    workUnitsDone = snap?.workUnitsDone ?: existing?.workUnitsDone ?: 0,
                    skillId = "",
                    remainingSkillSteps = emptyList(),
                    browserTaskId = "",
                    browserUrl = "",
                    createdAtMs = existing?.createdAtMs ?: now,
                    updatedAtMs = now,
                    dayKey = dayKey,
                    // 1.65.0 (§4.1): the origin/surface stay as
                    // created; the seat refreshes (it is taken
                    // lazily, on first phone touch, after creation).
                    origin = existing?.origin?.takeIf { it.isNotBlank() } ?: runOrigin.name,
                    attendance = existing?.attendance?.takeIf { it.isNotBlank() } ?: runAttendance.name,
                    executionSurface = existing?.executionSurface?.takeIf { it.isNotBlank() } ?: runExecutionSurface,
                    seatId = runSeatId ?: existing?.seatId ?: ""
                )
            )
        }
    }

    private fun clearLoopTaskRecord() {
        runCatching { JarvisStore.setSection(JarvisStore.SEC_LOOP_TASK, null) }
    }

    /**
     * 1.36.19 (L1): mark today's LOOP journal entry for [goal]
     * terminal ([status]). A completed task must not stay RUNNING
     * in the journal — a stale RUNNING entry would be auto-resumed
     * on the next restart (resumableForAutoResume). FAILED with
     * progress stays resumable by hand from the card
     * (resumableForCard). Best-effort — a Store failure never
     * fails the exit.
     */
    private fun markLoopJournalTerminal(goal: String, status: JournalStatus) {
        runCatching {
            val dayKey = TaskJournal.dayKeyFor(System.currentTimeMillis())
            val id = TaskJournal.entryId(TaskKind.LOOP, goal, dayKey)
            TaskJournalStore.markStatus(id, status)
        }
    }

    // Last build validation, set by the CREATE/WRITE branches so
    // the loop can repair (§5c) or summarise (§6) without a second
    // validation implementation.
    private var lastBuildValidation: ProjectStore.ProjectValidation? = null
    private var lastBuildProject: String = ""

    // 1.4.23-PRO Item 2 (C1): outcome of the most recent
    // executeBrowserLoad call — the OPEN_BROWSER branch reads it
    // AFTER the load returns, so the ActionResult carries the
    // load's own success instead of a stale value. Same side-effect
    // pattern as lastBuildWritten above.
    private var lastBrowserLoadOk: Boolean = false

    private fun isOnline(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) {
            // A-M7: a connectivity-check throw must NEVER assume
            // online — a failed check means "unknown", and the safe
            // reading is offline (pause, warn, do not complete).
            JarvisStateRepository.addLog("isOnline check failed (${e.message}) — treating as offline.")
            false
        }
    }

    // ---- 1.4.1 safety helpers (A-C1 negation, B-M8 speak fallback) ----

    private val NEGATION_TOKENS = setOf(
        "nahi", "nahin", "nhi", "no", "never", "not", "mat", "mt",
        "dont", "don't", "na", "kabhi"
    )

    /** Lowercase + punctuation-stripped tokens ("don't" -> "dont"). */
    private fun replyTokens(reply: String): List<String> =
        reply.lowercase().replace(Regex("[^a-z ]"), " ")
            .split(" ").filter { it.isNotBlank() }

    /** True when the reply contains ANY negation token. A negated
     *  reply must NEVER confirm (A-C1) — checked before every
     *  affirmative test in this file. */
    private fun containsNegation(reply: String): Boolean =
        replyTokens(reply).any { it in NEGATION_TOKENS }

    private fun isDeclineReply(reply: String): Boolean {
        val lower = reply.lowercase().trim()
        if (containsNegation(reply)) return true
        return lower in setOf(
            "rehne do", "rehne de", "rehene do", "chhodo", "chhod do",
            "cancel", "band karo", "ruk ja", "ruko", "bas kar"
        )
    }

    /** Negation-aware yes: affirmative words AND no negation token.
     *  "mat bhejo" contains "bhej" but is a NO, never a yes. */
    private fun isYesReply(reply: String): Boolean {
        if (reply.isBlank() || containsNegation(reply)) return false
        val lower = reply.lowercase()
        return lower.contains("haan") || lower.contains("yes") ||
            lower.contains("chalao") || lower.contains("play") ||
            lower.contains("bajao") || lower.contains("bhej") ||
            lower.contains("send") || lower.contains("khol do") ||
            lower.contains("dikhao") || lower.trim() == "ok"
    }

    /** B-M8: speak, falling back to a VISIBLE chat prompt when TTS
     *  reports failure. Returns the spoken flag. Origin tags the
     *  SPK_START line (1.4.10 Step 3): engine replies default to
     *  "reply"; announces pass their own origin so the next
     *  report can tell a reply from an announcement. */
    /**
     * 1.32.0 (SPK-2/SPK-3/SPK-5): the spoken-output choke point.
     * Every LLM reply passes through here: an internal/system
     * line (diagnostic, error code, URL, file path, token) is
     * NEVER spoken — it returns false WITHOUT the chat-fallback
     * post (the chat line already carries it, and a fallback
     * post would speak it twice). A speakable line is sanitized
     * first (tone-echo repair + address-name grounding) and the
     * sanitized line is what TTS says. User-given verbatim lines
     * (delayed speak, echo) bypass this via [speakVerbatim] —
     * the user said it, Jarvis says it.
     */
    private suspend fun speak(
        text: String,
        origin: String = "reply",
        alreadyPostedToChat: Boolean = false,
        // 1.36.18 (Unrestricted S-C): priority lane — short
        // confirmations bypass the TTS queue capacity via
        // onSpeakPriority (null = normal lane). NATURAL_SPEECH:
        // start-acks no longer use (or need) this lane.
        priority: Boolean = false,
        // 1.75.0 (VOICE_FIX S1): terminal turn (result /
        // question / final reply) — never total silence.
        terminal: Boolean = false,
        // 2.3.5 root: terminal fail par ek dobara koshish.
        speakRetried: Boolean = false
    ): Boolean {
        // 2.0.1: process/resume narration kabhi boli nahi jayegi;
        // accessibility lecture ek baar, canonical chhoti line me.
        if (ResumeGate2010.isProcessNarration(text)) return false
        if (ResumeGate2010.isAccessibilityLecture(text)) {
            if (accessibilitySpokenThisProcess) return false
            if (text.trim() != ResumeGate2010.ACCESSIBILITY_LINE) {
                return speak(
                    ResumeGate2010.ACCESSIBILITY_LINE,
                    origin, alreadyPostedToChat, priority, terminal
                )
            }
            accessibilitySpokenThisProcess = true
        }
        if (TalkerReplyPolicy.isInternalLine(text)) {
            if (terminal) {
                return speak(
                    NeverSilentPolicy.terminalFallback(text),
                    origin, alreadyPostedToChat, priority, terminal = false
                )
            }
            return false
        }
        val sanitized = TalkerReplyPolicy.sanitizeReply(text, prefs.addressName)
        if (sanitized.isBlank()) {
            if (terminal && text.isNotBlank()) {
                return speak(
                    NeverSilentPolicy.terminalFallback(text),
                    origin, alreadyPostedToChat, priority, terminal = false
                )
            }
            return false
        }
        // 1.36.14 (F2) + NATURAL_SPEECH: "speak only the result" —
        // a thinking / process / ack line is SHOWN (chat + card)
        // but never spoken. A line mixing a filler opener with
        // real content speaks the content only (stripAckPrefix);
        // an all-filler line stays silent and the fallback below
        // posts it to chat when the caller has not already.
        // 1.96.0 (U1/U3): spoken == shown. The same ChatSurface1960
        // shape feeds chat (addChatMessage choke) and speech here;
        // internal lines go background, detail/link lines speak as
        // summary + pointer. Ack stripped on both surfaces.
        val surface = ChatSurface1960.shape(
            TalkerReplyPolicy.stripAckPrefix(sanitized)
        )
        var speakable = surface.spokenText ?: ""
        // 1.75.0 (VOICE_FIX S1): all-filler terminal reply ->
        // result-shaped fallback spoken (NOT a start-ack).
        if (speakable.isBlank() && terminal) {
            speakable = NeverSilentPolicy.terminalFallback(sanitized)
        }
        // NATURAL_SPEECH: spoken-form shaping (money/time/lakh-
        // crore verbalisation, pause punctuation) — TTS text only,
        // the chat line keeps the original words.
        val shaped = runCatching { SpeechTextShaper.shape(speakable) }
            .getOrDefault(speakable)
        val spoken = if (shaped.isBlank()) {
            false
        } else if ((priority || terminal) && onSpeakPriority != null) {
            // 2.0.2: terminal answer uses priority lane — a queue
            // FULL refusal must never drop the final answer.
            onSpeakPriority(shaped, origin)
        } else {
            onSpeakAndAwait(shaped, origin)
        }
        if (spoken) {
            lastSpokenLine = shaped
            // NATURAL_SPEECH anti-repetition: remember the opener
            // so the next prompt can ask for a different start.
            NaturalSpeechPolicy.SpokenOpeners.record(shaped)
            // 1.34.1 (E6): track the last 3 spoken lines for the
            // parked-turn replay echo check.
            recentSpokenLines.addLast(shaped)
            while (recentSpokenLines.size > 3) recentSpokenLines.removeFirst()
        }
        // G8 F2: callers that already posted this exact line to chat
        // before calling speak() must not get a duplicate line on
        // TTS failure — the failure re-post exists only for callers
        // that did NOT pre-post (greeting / askUserVoice paths).
        if (RootFix235.shouldRetrySpeak(
                terminal, speakRetried, spoken) &&
            shaped.isNotBlank()) {
            // 2.3.5: message dikha, awaaz nahi — taaza koshish
            // ek baar, phir hi sach note (loop nahi).
            JarvisStateRepository.addDiagnostic(
                "tts", "SPK_RETRY_TERMINAL",
                "Terminal speak fail — ek dobara koshish.")
            delay(800L)
            return speak(
                text, origin, alreadyPostedToChat, priority,
                terminal, speakRetried = true)
        }
        if (!spoken) {
            // 2.0.2: chat guarantee — TTS failure (654ms fast fail
            // included) never loses the answer, even when shaping
            // produced no chatText.
            PhoneReport2020Policy.chatGuaranteeText(
                alreadyPostedToChat, surface.chatText, sanitized
            )?.let { JarvisStateRepository.addChatMessage("Jarvis", it) }
            // Addendum point 7: bolna fail ho to visible note.
            if (terminal && shaped.isNotBlank()) {
                JarvisStateRepository.addChatMessage(
                    "Jarvis", "Awaaz me nahi bol paya — jawab upar chat me hai."
                )
            }
        }
        return spoken
    }

    /**
     * 1.32.0 (SPK-1/SPK-4/SPK-5): speak a USER-GIVEN line verbatim —
     * a delayed-speak line or an echo ("X bolo" → exactly X).
     * Bypasses the filter and the sanitizer on purpose: the
     * content is the user's own words, not model output. The
     * line is still recorded as the last spoken line.
     */
    private suspend fun speakVerbatim(
        text: String,
        origin: String = "reply",
        alreadyPostedToChat: Boolean = false
    ): Boolean {
        if (text.isBlank()) return false
        val spoken = onSpeakAndAwait(text, origin)
        if (spoken) {
            lastSpokenLine = text
            // 1.34.1 (E6): track the last 3 spoken lines for the
            // parked-turn replay echo check.
            recentSpokenLines.addLast(text)
            while (recentSpokenLines.size > 3) recentSpokenLines.removeFirst()
        }
        if (!spoken && !alreadyPostedToChat) {
            JarvisStateRepository.addChatMessage("Jarvis", text)
        }
        return spoken
    }

    /**
     * 1.32.0 (SPK-1/SPK-4/SPK-5): handle a deterministic speak turn
     * (parsed by [TalkerReplyPolicy.parseDeterministicSpeakTurn]) —
     * no LLM call, no planner. [goal] is the user's turn text
     * (for the "You" chat line and the parked-turn replay).
     *
     * - SetAddressName: store the name, confirm in chat + speech.
     * - SpeakExactly / RepeatLastSpoken: speak the line verbatim at once.
     * - DelayedSpeak: post the "You" line + a chat notice ("X second/
     *   minute ruk kar bolunga."), wait the FULL delay (TTS never
     *   fires before it completes), then speak the line verbatim.
     *
     * Terminal steps mirror the loop's: a DONE outcome (a no-op
     * without an active Executor command — it still clears the
     * progress card), IDLE state, clear the goal and task state,
     * then replay a parked turn. The command text is never logged.
     */
    private suspend fun handleDeterministicSpeakTurn(
        action: TalkerReplyPolicy.DeterministicSpeakAction,
        goal: String
    ) {
        when (action) {
            is TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName -> {
                prefs.addressName = action.name
                postYouLineOnce(goal)
                persistChat()
                val line = "Theek hai bhai — ab se tumhe ${action.name} bulaunga."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
            }
            is TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly -> {
                postYouLineOnce(goal)
                persistChat()
                speakVerbatim(action.line, alreadyPostedToChat = false)
            }
            TalkerReplyPolicy.DeterministicSpeakAction.RepeatLastSpoken -> {
                postYouLineOnce(goal)
                persistChat()
                val line = lastSpokenLine.ifBlank { "Abhi kuch bola nahi tha, bhai." }
                speakVerbatim(line, alreadyPostedToChat = false)
            }
            is TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak -> {
                postYouLineOnce(goal)
                persistChat()
                val delayText = when {
                    action.delayMs >= 60_000L -> "${action.delayMs / 60_000L} minute"
                    action.delayMs >= 1_000L -> "${action.delayMs / 1_000L} second"
                    else -> "${action.delayMs} millisecond"
                }
                JarvisStateRepository.addChatMessage("Jarvis", "$delayText ruk kar bolunga.")
                persistChat()
                // The wait is REAL: delay() runs first, TTS only after it.
                JarvisStateRepository.addLog("Delayed speak: waitMs=${action.delayMs}")
                delay(action.delayMs)
                speakVerbatim(action.speakLine, alreadyPostedToChat = false)
            }
        }
        reportExecutorOutcome(
            ExecutorResultStatus.DONE,
            "delayed speak",
            "deterministic speak turn",
            speakResult = false,
            chatResult = false
        )
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
        JarvisStateRepository.setCurrentGoal("")
        clearTaskScopedState()
        maybeReplayParkedTurn()
    }

    /** Ask a question and await a voice reply — but NEVER wait for an
     *  answer to a question that was not spoken (B-M8): on TTS
     *  failure the chat prompt above is the fallback and null is
     *  returned immediately. */
    private suspend fun askUserVoice(prompt: String): String? {
        if (!speak(prompt)) return null
        return onRequestUserVoiceReply()
    }

    private fun isAffirmativeReply(lower: String): Boolean {
        // A-C1: any negation token vetoes, even next to a yes-word
        // ("haan nahi", "yes mat karo" are NOT approvals).
        if (containsNegation(lower)) return false
        // Deliberately narrow: a bare "khol" must NOT count, or a
        // fresh command like "youtube kholo" would be misread as
        // approval for a pending page. Only standalone yes-words
        // and explicit "khol do / dikhao" answers approve.
        // 1.33.0: "kro" / "karo" / "kar do" ARE approvals — a bare
        // imperative with no object ("kro" = do it) cannot name a
        // fresh command the way "youtube kholo" can, so it cannot
        // be misread. The recording (2026-12-06) proves the old
        // list dropped the user's "kro" to the search offer and
        // the turn died silently.
        val t = lower.trim()
        return t == "haan" || t == "yes" || t == "ok" ||
            t.startsWith("haan ") || t.startsWith("yes ") ||
            t == "kro" || t == "karo" || t == "kar" ||
            // 1.33.2 (J3): "karlo" (one word) is the same yes.
            t == "karlo" ||
            t.startsWith("kro ") || t.startsWith("karo ") ||
            t == "chalo" || t.startsWith("chalo ") ||
            t == "do it" ||
            t.contains("kar do") || t.contains("kr do") ||
            t.contains("kar lo") || t.contains("theek hai karo") ||
            t.contains("search karo") ||
            t.contains("khol do") || t.contains("dikhao")
    }

    /**
     * 1.33.2 (J3): record the model's browser-search offer, if
     * [reply] makes one. The offer is the approval context for
     * the next turn — the user's affirmation answers it.
     */
    private fun recordBrowserSearchOffer(reply: String) {
        if (!TalkerReplyPolicy.offersBrowserSearch(reply)) return
        pendingBrowserSearchOfferAtMs = System.currentTimeMillis()
        pendingBrowserSearchOfferText = reply.take(120)
        JarvisStateRepository.addDiagnostic(
            "browser", "SEARCH_OFFER",
            "model ne browser search offer kiya — agle turn ki haan hi approval hai"
        )
    }

    private fun clearBrowserSearchOffer() {
        pendingBrowserSearchOfferAtMs = 0L
        pendingBrowserSearchOfferText = ""
    }

    /**
     * True when a browser-search offer from the immediately
     * previous turn is still live (5-min TTL) and [goal] affirms
     * it. An expired offer is cleared, never used.
     */
    private fun isBrowserOfferAffirmation(goal: String): Boolean {
        if (pendingBrowserSearchOfferAtMs == 0L) return false
        if (System.currentTimeMillis() - pendingBrowserSearchOfferAtMs > 5 * 60 * 1000L) {
            clearBrowserSearchOffer()
            return false
        }
        val lower = TurnDetector.transliterateDevanagariKeywords(goal.lowercase())
        return isAffirmativeReply(lower) || isYesReply(lower)
    }

    /**
     * Browser §7 approval gate: ALLOW only when the URL was named
     * in the user's own current command (user-asked), or was
     * previously approved after Jarvis proposed it (user-approved
     * proposal). Everything else must ask first, never load.
     */
    private fun browserApprovalKind(url: String): String? {
        // 1.38.0 (HUD redesign): "Allow all time" — a persisted
        // grant for this host skips the approval gate entirely.
        // The user must NOT be asked again for a host they already
        // granted ("koi approval nhi jb user ek baar m Allow all
        // time kr de").
        if (prefs.isHudPermissionGranted(HudPermissionPolicy.browserOpenKey(url))) {
            return "user-approved (allow all time)"
        }
        if (approvedBrowserUrls.contains(url)) return "user-approved proposal"
        // 1.33.2 (J3): cross-turn approval — the user said "kro"
        // (or another yes) to the model's own browser-search
        // offer from the immediately previous turn. The offer IS
        // the approval context; the gate must not ask again.
        // One-shot: consumed here, so a later turn cannot reuse it.
        // Runs BEFORE 1.33.0's search-approval block below: the
        // offer is the more specific approval, and consuming it
        // here stops a later turn reusing the same offer.
        if (isBrowserOfferAffirmation(loopUserCommand)) {
            clearBrowserSearchOffer()
            return "user-approved proposal (cross-turn)"
        }
        // 1.33.0 — search approval (the recording's silent drop
        // died at this gate): a SEARCH URL is approved when
        // (a) its query terms all come from the user's own
        // command (same-turn question — "flow99 k bare m batao"
        // -> search for "Flow99 WhatsApp automation"), or
        // (b) the current command is an affirmative reply
        // ("kro") to the offer Jarvis just made — the LLM built
        // the query from the conversation the user already
        // approved. A search runs in Jarvis's OWN browser and
        // its answer is grounded in the results, so the second
        // approval this gate used to demand bought nothing and
        // killed the turn. Non-search URLs are untouched: they
        // still need the user-asked / user-approved checks below.
        if (BrowserSearchAnswer.isSearchUrl(url)) {
            if (BrowserSearchAnswer.isSearchApprovedByCommand(url, loopUserCommand)) {
                return "user-approved search"
            }
            if (isAffirmativeReply(loopUserCommand.lowercase().trim())) {
                return "user-approved search (affirmative to offer)"
            }
        }
        val cmd = loopUserCommand.lowercase()
        if (cmd.isBlank()) return null
        val host = url.substringAfter("://", url).substringBefore("/")
        val hostNoWww = host.removePrefix("www.")
        val firstLabel = hostNoWww.substringBefore(".")
        // B-M9: full URL or explicitly user-named host only. A bare
        // host label counts only as a WHOLE word in the command
        // ("news" must not match "news18.com" via substring).
        if (cmd.contains(url.lowercase()) || cmd.contains(hostNoWww)) return "user-asked"
        val cmdTokens = cmd.replace(Regex("[^a-z0-9 ]"), " ")
            .split(" ").filter { it.isNotBlank() }
        if (firstLabel.length >= 4 && cmdTokens.contains(firstLabel)) return "user-asked"
        return null
    }

    // ---- A-C2 hard pre-execution gate (code, never prompt text) ----

    // 1.4.21: internal (was private) so the Agent Mode executor can
    // route needsGate plan steps through this SAME gate — no second
    // gate implementation exists.
    internal enum class GateOutcome { ALLOW, BLOCK_STEP, PAUSE_TASK, ABORT_TASK }

    // 1.4.23-PRO Item 2 (C1): the step return type. `ok` is the
    // action's own success signal (the accessibility call's
    // Boolean, the build validation, the write result) — the loop
    // may only exit DONE when the evidence check on this result
    // passes. `summary` is the human/log line (what the old
    // String return carried). planExecuteDecision() still exposes
    // the summary String so AgentPlanExecutor is untouched.
    data class ActionResult(val ok: Boolean, val summary: String)

    // 1.4.23-PRO Item 2 — evidence verdicts. VERIFIED = the
    // action's evidence passed, the loop may exit DONE. FAILED =
    // the action definitely did not achieve its outcome: stop the
    // task with the fixed failure line (no routine, no memory
    // index, no "Task Completed"). AMBIGUOUS = evidence could
    // neither pass nor fail (adopted default, veto open): continue
    // the loop / ask, never fail outright, never report success.
    private enum class StepEvidence { VERIFIED, FAILED, AMBIGUOUS }

    private val PAY_SEND_KEYWORDS = listOf(
        "pay", "payment", "upi", "checkout", "place order", "confirm order",
        "buy now", "send", "bhej"
    )

    /**
     * Runs BEFORE any decision action executes. Validation blocks
     * (A-H1) reject bad steps without executing them; sensitive
     * actions (send / reply / call / pay-like tap / type) require an
     * explicit, negation-aware confirmation in code (A-C2) unless
     * already confirmed for this task attempt, or the user turned
     * confirmations off in settings. A decline ABORTS the task
     * (A-C5); an unspoken question pauses it (B-M8).
     */
    private suspend fun checkExecutionGate(
        d: AgentDecision,
        snapshotHasPayment: Boolean,
        // 1.65.0 (§4.1/§3.7): the loop passes its snapshotted
        // run origin + taint; other callers take the engine's
        // current run context (UI / un-tainted by default).
        origin: RunOrigin.Origin = runOrigin,
        taint: RiskGuard.RunTaint = runTaint
    ): Pair<GateOutcome, String> {
        // A-H1 validation blocks (engine side; LlmClient parses too).
        when (d.action) {
            "TAP_NODE" -> if (d.nodeId <= 0) return GateOutcome.BLOCK_STEP to "TAP_NODE nodeId missing"
            "TAP_XY", "LONG_PRESS_XY" -> {
                val metrics = context.resources.displayMetrics
                if (d.x < 0 || d.y < 0 || d.x > metrics.widthPixels || d.y > metrics.heightPixels) {
                    return GateOutcome.BLOCK_STEP to
                        "Coordinates (${d.x}, ${d.y}) out of screen range — rejected, never coerced"
                }
            }
            "VOLUME" -> if (d.volumePercent !in 0..100) return GateOutcome.BLOCK_STEP to "VOLUME out of range"
            "SET_ALARM" -> if (d.alarmHour !in 0..23 || d.alarmMinute !in 0..59) {
                return GateOutcome.BLOCK_STEP to "SET_ALARM time out of range"
            }
            "WHATSAPP_SEND", "REPLY_NOTIFICATION" -> {
                if (d.contact.isBlank() || d.text.isBlank()) {
                    return GateOutcome.BLOCK_STEP to "${d.action} contact/text blank"
                }
            }
            "CALL" -> if (d.contact.isBlank()) return GateOutcome.BLOCK_STEP to "CALL contact blank"
            "TYPE_TEXT" -> if (d.text.isBlank()) return GateOutcome.BLOCK_STEP to "TYPE_TEXT blank"
            "BROWSER_CLICK" -> if (d.text.isBlank()) return GateOutcome.BLOCK_STEP to "BROWSER_CLICK text blank"
            "BROWSER_AGENT" -> if (d.text.isBlank()) return GateOutcome.BLOCK_STEP to "BROWSER_AGENT text blank"
            "OPEN_URL" -> Unit // scheme + approval handled in its branch (A-C4)
            // 1.36.10: the new skill executors — same shape as the
            // LlmClient validation (a bad field blocks the step,
            // never the whole turn). Values are already normalised
            // by the parser; the uppercase()/lowercase() calls
            // here are belt-and-braces for decisions built
            // elsewhere.
            "HEALTH_READ" -> if (
                d.healthMetric.uppercase() !in setOf("SLEEP", "STEPS", "WORKOUT", "SUMMARY") ||
                d.healthPeriod.lowercase() !in setOf("today", "yesterday", "week")
            ) return GateOutcome.BLOCK_STEP to "HEALTH_READ metric/period invalid"
            "UPI_HELPER" -> if (
                d.upiAction.uppercase() !in setOf("SPENDING", "PAY") ||
                d.upiPeriod.lowercase() !in setOf("today", "week", "month") ||
                (d.upiAction.uppercase() == "PAY" && (d.upiPayee.isBlank() || d.upiAmount <= 0.0))
            ) return GateOutcome.BLOCK_STEP to "UPI_HELPER action/period/payee/amount invalid"
            // 1.36.11: Markdown is a real format now — the gate
            // is the single ChatExportFormat set (one source of
            // truth with the LlmClient parser and the writer
            // below), so the three can never drift apart again.
            "CHAT_EXPORT" -> if (
                !ChatExportFormat.isAgentFormat(d.exportFormat) ||
                d.exportScope.lowercase() !in setOf("all", "current")
            ) return GateOutcome.BLOCK_STEP to "CHAT_EXPORT format/scope invalid"
            // 1.36.16 (Audit 1 D1/D2 + Audit 3 S3-2/S3-4): same
            // shape as the LlmClient validation — an EXECUTE_SKILL
            // without a skill id, or a FILE_* action without its
            // path (destination / query / content), blocks the
            // step, never the whole turn.
            "EXECUTE_SKILL" -> if (d.skillId.isBlank()) {
                return GateOutcome.BLOCK_STEP to "EXECUTE_SKILL skillId blank"
            }
            // 1.36.18 (Unrestricted U2): LEARN_SKILL without the
            // capability in the user's words cannot research
            // anything — same shape as the LlmClient validation.
            "LEARN_SKILL" -> if (d.skillArgs.isBlank() && d.text.isBlank()) {
                return GateOutcome.BLOCK_STEP to "LEARN_SKILL skillArgs blank"
            }
            // 1.48.0 (P2, N9): ANALYSE_DATA without a file (path
            // or a filename/question naming one) cannot guess
            // which sheet to analyse — same shape as the LlmClient
            // validation. EXPENSE_TRACKER / CONTACTS need no field
            // (blank = this month's total / birthdays in 30 days).
            "ANALYSE_DATA" -> if (d.filePath.isBlank() && d.skillArgs.isBlank()) {
                return GateOutcome.BLOCK_STEP to "ANALYSE_DATA filePath/skillArgs blank"
            }
            "FILE_LIST", "FILE_READ", "FILE_DELETE", "FILE_INSTALL_APK" -> if (d.filePath.isBlank()) {
                return GateOutcome.BLOCK_STEP to "${d.action} filePath blank"
            }
            "FILE_WRITE" -> if (d.filePath.isBlank() || d.fileContent.isBlank()) {
                return GateOutcome.BLOCK_STEP to "FILE_WRITE filePath/fileContent blank"
            }
            "FILE_COPY", "FILE_MOVE" -> if (d.filePath.isBlank() || d.fileDestPath.isBlank()) {
                return GateOutcome.BLOCK_STEP to "${d.action} filePath/fileDestPath blank"
            }
            "FILE_SEARCH" -> if (d.filePath.isBlank() || d.fileQuery.isBlank()) {
                return GateOutcome.BLOCK_STEP to "FILE_SEARCH filePath/fileQuery blank"
            }
            // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): the new
            // actions' validation. The prompt/ text fallbacks
            // (GENERATE_IMAGE + TRANSLATE read `text` when their
            // own field is blank — the generic executor fills it
            // from skillArgs) are allowed here; the branch itself
            // refuses a fully blank prompt.
            "ROUTINE" -> if (
                d.routineOp.uppercase() !in setOf("CREATE", "LIST", "RUN", "STOP", "DELETE") ||
                (d.routineOp.uppercase() != "LIST" && d.routineName.isBlank())
            ) return GateOutcome.BLOCK_STEP to "ROUTINE op/name invalid"
            "NAVIGATE_MAPS" -> if (
                d.navDestination.isBlank() ||
                (d.navMode.isNotBlank() && d.navMode.uppercase() !in setOf("DRIVING", "WALKING", "TRANSIT", "BICYCLING"))
            ) return GateOutcome.BLOCK_STEP to "NAVIGATE_MAPS destination/mode invalid"
            "GENERATE_IMAGE" -> if (d.imagePrompt.isBlank() && d.text.isBlank()) {
                return GateOutcome.BLOCK_STEP to "GENERATE_IMAGE prompt blank"
            }
            "TRANSLATE" -> if (d.translateText.isBlank() && d.text.isBlank()) {
                return GateOutcome.BLOCK_STEP to "TRANSLATE text blank"
            }
            "SMART_HOME" -> if (
                d.smartHomeEntity.isBlank() || d.smartHomeService.isBlank()
            ) return GateOutcome.BLOCK_STEP to "SMART_HOME entity/service blank"
            // 1.52.0 (Automation + Flow→post): same shape as
            // the LlmClient validation — a bad field blocks the
            // step, never the whole turn. AUTOMATION create
            // needs a name + schedule + work (a command, or a
            // video prompt + platforms for a Flow→post chain);
            // FLOW_VIDEO needs a prompt + a 4/6/8 s duration;
            // POST_SOCIAL needs platforms + the video file.
            "AUTOMATION" -> if (
                d.automationOp !in setOf("create", "list", "enable", "disable", "delete", "run") ||
                (d.automationOp != "list" && d.automationName.isBlank()) ||
                (d.automationOp == "create" && (d.automationSchedule.isBlank() ||
                    (d.automationCommand.isBlank() &&
                        (d.videoPrompt.isBlank() || d.postPlatforms.isBlank()))))
            ) return GateOutcome.BLOCK_STEP to "AUTOMATION op/name/schedule/command invalid"
            "FLOW_VIDEO" -> if (d.videoPrompt.isBlank() || d.videoDurationSec !in setOf(4, 6, 8)) {
                return GateOutcome.BLOCK_STEP to "FLOW_VIDEO prompt/duration invalid"
            }
            "POST_SOCIAL" -> if (d.postPlatforms.isBlank() || d.filePath.isBlank()) {
                return GateOutcome.BLOCK_STEP to "POST_SOCIAL platforms/filePath blank"
            }
            // 1.65.0 (new actions — same shape as the LlmClient
            // validation): HAND_TO_USER needs the reason, DELEGATE
            // needs the sub-task, UPDATE_PLAN needs the plan text.
            "HAND_TO_USER" -> if (d.handReason.isBlank()) {
                return GateOutcome.BLOCK_STEP to "HAND_TO_USER handReason blank"
            }
            "DELEGATE" -> if (d.delegateTask.isBlank()) {
                return GateOutcome.BLOCK_STEP to "DELEGATE delegateTask blank"
            }
            "UPDATE_PLAN" -> if (d.planText.isBlank()) {
                return GateOutcome.BLOCK_STEP to "UPDATE_PLAN planText blank"
            }
            // Samajhdar P3: tab verbs need their reference/purpose;
            // TAB_LIST needs nothing. Close safety itself is
            // enforced in the executor (TabPurposePolicy).
            "TAB_SWITCH", "TAB_CLOSE" -> if (d.text.isBlank() && d.browserUrl.isBlank()) {
                return GateOutcome.BLOCK_STEP to "${d.action} tab reference blank"
            }
            "TAB_OPEN" -> if (d.browserUrl.isBlank() && d.searchQuery.isBlank() &&
                d.text.isBlank()
            ) {
                return GateOutcome.BLOCK_STEP to "TAB_OPEN url/purpose blank"
            }
            // Cafe 1: same shape as LlmClient validation.
            "CAFE" -> if (
                d.cafeOp !in setOf(
                    "services", "intake", "list", "status", "open",
                    "park", "resume", "ack", "delete-person"
                ) || (d.cafeOp == "intake" &&
                    (d.cafePerson.isBlank() || d.cafeService.isBlank()))
            ) return GateOutcome.BLOCK_STEP to "CAFE op/person/service invalid"
            // Common-services: the user's words are the intent —
            // blank means nothing to classify (same shape as the
            // LlmClient validation).
            "COMMON_SERVICE" -> if (d.skillArgs.isBlank() && d.text.isBlank()) {
                return GateOutcome.BLOCK_STEP to "COMMON_SERVICE skillArgs/text blank"
            }
            "SCRAPE" -> if (d.skillArgs.isBlank() && d.text.isBlank() &&
                d.browserUrl.isBlank()) {
                return GateOutcome.BLOCK_STEP to "SCRAPE skillArgs/text/url blank"
            }
        }
        // 1.65.0 (§4.1): origin capabilities — an unattended run
        // may not pay, send to a new recipient, delete, change
        // security settings, or create schedules. It PARKS (the
        // task waits as a pending confirmation) instead of doing
        // it — the model re-planning from a BLOCK would just try
        // again until the budget died.
        val originNeed = when (d.action) {
            "UPI_HELPER" -> RunOrigin.NeedKind.PAY
            "WHATSAPP_SEND", "REPLY_NOTIFICATION" -> RunOrigin.NeedKind.SEND_NEW
            "FILE_DELETE" -> RunOrigin.NeedKind.DELETE
            "POST_SOCIAL" -> RunOrigin.NeedKind.POST
            "AUTOMATION" -> if (d.automationOp == "create") RunOrigin.NeedKind.CREATE_SCHEDULE else null
            else -> null
        }
        if (originNeed != null && !RunOrigin.allowed(origin, originNeed)) {
            return GateOutcome.PAUSE_TASK to RunOrigin.parkReason(origin, originNeed)
        }
        // 1.65.0 (§3.7): RiskGuard combine — the model's own risk
        // declaration merged with the keyword layer (a strong
        // keyword always stands; a declaration can only raise).
        // A flagged step is SENSITIVE: it joins the voice-confirm
        // flow below (never a silent BLOCK — the user is asked,
        // and a yes records the confirm key). The dedicated
        // send/pay/post actions already ask there; the combine
        // adds the tap/type/delete cases the old gate never saw.
        // 2.3.2 D-7: gate asal button label bhi padhe —
        // TAP_NODE ka node label, TAP_XY/LONG_PRESS_XY ke
        // neeche wala element. Model text khaali ho tab bhi
        // "Pay Now" label confirm mangega.
        val buttonLabel = when (d.action) {
            "TAP_NODE" -> com.jarvis.autonomous.service
                .JarvisAccessibilityService.instance
                ?.elementForId(d.nodeId)
                ?.let { it.text.ifBlank { it.contentDesc } }
                ?: ""
            "TAP_XY", "LONG_PRESS_XY" ->
                com.jarvis.autonomous.service
                    .JarvisAccessibilityService.instance
                    ?.elementAt(d.x, d.y)
                    ?.let { it.text.ifBlank { it.contentDesc } }
                    ?: ""
            "BROWSER_CLICK" -> d.text
            else -> ""
        }
        val combinedRisk = GateLabel232.combinedRisk(
            decisionText = d.text,
            appName = d.appName,
            contact = d.contact,
            buttonLabel = buttonLabel,
            declaredRisk = d.risk,
            deleteScope = d.deleteScope
        )
        // Sensitive-action confirmation (OPEN_URL excluded here: its
        // branch runs the same browser-approval gate, A-C4).
        val payLike = snapshotHasPayment ||
            PAY_SEND_KEYWORDS.any {
                (d.text + " " + d.contact + " " + buttonLabel)
                    .lowercase().contains(it) }
        val isSensitive = (combinedRisk.needsConfirm &&
            d.action !in setOf("HAND_TO_USER", "UPDATE_PLAN", "DELEGATE")) ||
            GateLabel232.isSensitiveAction(d.action) ||
            (payLike && d.action in setOf("TAP_NODE", "TAP_XY", "TYPE_TEXT")) ||
            // 1.36.10: a UPI pay is money leaving the user's
            // account — it always asks first, even though the
            // planner already validated payee + amount. Spending
            // (read-only SMS) never asks.
            (d.action == "UPI_HELPER" && d.upiAction.uppercase() == "PAY") ||
            // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): a file write /
            // copy / move / delete / APK install changes the device
            // — it always asks first (the skill's own instructions
            // demand the same: show the content, confirm the path).
            // Reads (LIST/READ/SEARCH) never ask.
            // 1.42.0 (N4 smart-home): a physical state change
            // always asks first (matches the catalogue gate
            // "approval" for cat-smart-home). A routine firing a
            // SMART_HOME step pauses here and waits for the user.
            // 1.52.0 (SL-13, user Q6): posting is a PUBLIC act —
            // POST_SOCIAL always asks first, UNLESS every platform
            // has a durable 'Allow all time' grant (the grant is
            // the user's word lifting SL-13 per action, per
            // platform). A scheduled run never reaches this gate
            // with a voice question to answer — it parks the
            // prepared video as a pending post instead.
            (d.action == "POST_SOCIAL" && !SocialPostPolicy.allGranted(
                SocialPostPolicy.parsePlatforms(d.postPlatforms) ?: emptyList(),
                AutomationStore.getPostGrants(context)
            )) ||
            // 1.52.0 (SL-2): deleting an automation removes its
            // schedule too — the gate asks first, naming it.
            (d.action == "AUTOMATION" && d.automationOp == "delete") ||
            // Cafe 1 (SL-2): erasing a person's case data asks first.
            (d.action == "CAFE" && d.cafeOp == "delete-person")
        // 2.1.3 G6: Savdhaan me har outward step confirm; Tez/Aam
        // me sirf sensitive. Sensitive gate code-gate hai — mode
        // ya pref se band nahi hota (neeche pref-bypass hata).
        val savdhaanOutward = Skydive213Policy.needsConfirm(
            SessionModes213.speedMode, sensitive = false,
            outward = Skydive213Policy.isOutwardAction(d.action),
            confirmPrefOn = prefs.confirmSensitiveActions
        ) && !isSensitive
        if (!isSensitive && !savdhaanOutward) return GateOutcome.ALLOW to ""
        // 1.65.0: the confirmation key (see sensitiveKeyFor) — a
        // confirmed payee + amount (or path, or platform set) must
        // never also confirm a different one.
        val key = sensitiveKeyFor(d)
        if (confirmedSensitiveKeys.contains(key)) return GateOutcome.ALLOW to ""
        // 1.65.0 (§3.7): taint overrides the "confirms OFF" auto-
        // allow for sends — a run that read outside text ALWAYS
        // asks before sending, even when the user switched the
        // confirm pref off. Other actions keep the pref.
        // 2.1.3 G6 safety: confirmSensitiveActions pref OFF bhi
        // sensitive (money/send/delete/security) confirm nahi
        // hata sakta — send/delete confirm code-gate hai, model
        // ya pref ke bharose nahi. Savdhaan outward bhi puchega.
        val question = when (d.action) {
            "WHATSAPP_SEND" -> "${d.contact} ko ye message bhejna hai: ${d.text}. Bhej dun?"
            "REPLY_NOTIFICATION" -> "${d.contact} ko ye jawab bhejna hai: ${d.text}. Bhej dun?"
            "CALL" -> "${d.contact} ko call lagau?"
            // 1.36.10: the pay question names the payee AND the
            // amount, and says plainly that the UPI app opens and
            // the user confirms there — Jarvis never pays, never
            // enters a PIN.
            "UPI_HELPER" -> {
                val amountText = if (d.upiAmount % 1.0 == 0.0) d.upiAmount.toInt().toString()
                    else "%.2f".format(d.upiAmount)
                "${d.upiPayee} ko ₹$amountText bhejna hai — UPI app khol dun? Payment wahan confirm karna, Jarvis PIN nahi daalega."
            }
            // 1.36.16 (D2/S3-4): the file question names the exact
            // file (and destination for copy/move) — a delete goes
            // to the trash with a 24-hour undo, never permanently.
            "FILE_WRITE" -> "Is file me likh dun: ${d.filePath}? Likha hua content overwrite ho jayega."
            "FILE_COPY" -> "Is file ko copy kar dun: ${d.filePath} se ${d.fileDestPath} tak?"
            "FILE_MOVE" -> "Is file ko move kar dun: ${d.filePath} se ${d.fileDestPath} tak?"
            "FILE_DELETE" -> "Is file ko trash me daal dun: ${d.filePath}? 24 ghante tak undo ho jayega."
            "FILE_INSTALL_APK" -> "Is APK ko install kar dun: ${d.filePath}?"
            // 1.42.0: the smart-home question names the exact
            // device + service — a confirmed light-on never
            // confirms another device.
            "SMART_HOME" -> "${d.smartHomeEntity} par ${d.smartHomeService.lowercase()} chala dun? Device ki haalat badlegi."
            // 1.52.0 (SL-13): the post question names the
            // platforms + the video, and the grant option.
            "POST_SOCIAL" -> SocialPostPolicy.approvalQuestion(
                SocialPostPolicy.parsePlatforms(d.postPlatforms) ?: emptyList(),
                d.filePath.substringAfterLast("/")
            )
            // 1.52.0 (SL-2): the delete question names the
            // automation (its schedule goes with it).
            "AUTOMATION" -> "Is automation ko hata dun: ${d.automationName}? Iska schedule bhi band ho jayega."
            "CAFE" -> "${d.cafePerson} ka Cafe data mita dun? Uske case aur file hamesha ke liye jayenge."
            // 1.65.0 (§3.7): a RiskGuard-flagged tap/type has no
            // dedicated question — the tier word names the risk in
            // plain words.
            else -> if (savdhaanOutward) {
                "Savdhaan mode: ye step kar raha hun — ${d.action}. Kar dun?"
            } else if (combinedRisk.needsConfirm) {
                val tierWord = when (combinedRisk.tier) {
                    RiskGuard.Tier.MONEY -> "payment"
                    RiskGuard.Tier.SECURITY -> "security"
                    RiskGuard.Tier.DELETE -> "delete"
                    RiskGuard.Tier.SEND -> "send"
                    RiskGuard.Tier.CHANGE -> "settings change"
                    RiskGuard.Tier.NONE -> "risky"
                }
                "Ye $tierWord wala step hai — kar dun?"
            } else "Ye payment/send wala kaam hai, kar dun?"
        }
        // 1.65.0 (§3.10): the "needs your OK" notification —
        // the user can answer by tapping Approve/Deny instead of
        // speaking (or, for money/security/delete, by opening the
        // app and reviewing). The notification completes the same
        // voice-reply wait the gate is already in, so the answer
        // lands in one place.
        JarvisStateRepository.setNeedsOk(
            JarvisStateRepository.NeedsOkRequest(question, combinedRisk.tier.name)
        )
        val reply = try {
            askUserVoice(question)
        } finally {
            JarvisStateRepository.setNeedsOk(null)
        } ?: return GateOutcome.PAUSE_TASK to "question not spoken"
        if (isAffirmativeReply(reply.lowercase()) || isYesReply(reply)) {
            confirmedSensitiveKeys.add(key)
            return GateOutcome.ALLOW to ""
        }
        return GateOutcome.ABORT_TASK to "user declined"
    }

    private fun persistChat() {
        // 2.1.3 G5 no-store: chat disk par save nahi hoti.
        if (!Skydive213Policy.mayPersistChat(SessionModes213.noStore)) return
        // 1.15.0 memory-loss fix (F2): restore-first — the Talker fast
        // paths persist BEFORE any loop turn runs, so a persist with no
        // restore yet would overwrite the saved history on disk with
        // just [greeting + new turn]. ensureChatRestored() is a no-op
        // after the first call (repository AtomicBoolean), so calling
        // it here is free and covers all 45 persist sites.
        ensureChatRestored()
        runCatching {
            prefs.saveChatHistory(JarvisStateRepository.chatHistory.value)
        }
        // 1.35.0: sections ride the same save as the messages, so
        // assignment and message can never diverge.
        runCatching {
            prefs.saveChatSections(JarvisStateRepository.chatSections.value)
        }
    }

    // 1.15.0 memory-loss fix (F2): the once-per-process restore, in one
    // place. Called from persistChat(), handleUserCommand(), and the
    // autonomous loop (harmless fallback). The repository owns the
    // exactly-once flag — the engine keeps no flag of its own any more.
    private fun ensureChatRestored() {
        runCatching {
            JarvisStateRepository.restoreChatHistory(prefs.getSavedChatHistory())
            JarvisStateRepository.restoreChatSections(prefs.getChatSections())
        }
    }

    fun isTaskRunning(): Boolean = activeTaskJob?.isActive == true

    /**
     * 1.8.0: returns true when an Executor command was running and has
     * now been reported CANCELLED (the Talker speaks it via the bus
     * listener) — callers must NOT speak a second stop line then.
     * Returns false when nothing Executor-side was running.
     * 1.36.12 (C1): a user stop stops EVERYTHING — the old code only
     * cancelled activeTaskJob, so (a) the parked queue survived and the
     * job-completion hook replayed a parked turn right after STOP
     * ("stop didn't stop"), (b) browser tasks kept their registry
     * records, (c) a browser-agent step swallowed the cancel
     * (fixed in runAutonomousBrowserTaskInner). stopRequested is set
     * FIRST so the CANCELLED report below cannot replay a parked turn
     * before the queue is cleared; it is cleared on the next user
     * command. The parked queue is cleared here (a stopped task owes
     * no answers) and so are the persisted parked turns on running
     * browser-task records.
     */
    fun cancelActiveTask(reason: String = "Task stopped by user."): Boolean {
        stopRequested = true
        gameMode235 = false
        // 2.1.3 G3: instant-stop signal — gesture/type ke beech
        // wala check bhi turant rukega; goal park takeover-resume ke liye.
        StopSignal.requestStop()
        val goalNow = JarvisStateRepository.currentGoal.value
        if (goalNow.isNotBlank()) SessionModes213.parkedGoal = goalNow
        // 1.43.0 (F-2): a stop kills any pending prefetch too.
        cancelPartialPrefetch()
        // Parked turns die with the stop — before the CANCELLED
        // report below (its funnel replays parked turns).
        parkedTalkQueue.clear()
        clearParkedTurnsOnBrowserTasks()
        // 1.36.12 (A2): a parked browser-agent question dies with
        // the stop too — the user will not answer it.
        setPendingBrowserAgentNeed(null)
        // Side-channel answers stop too (they are not activeTaskJob).
        sideChannelJobs.toList().forEach { it.cancel() }
        sideChannelJobs.clear()
        // Browser tasks: cancel the jobs AND the registry records —
        // a queued task must not start after the stop.
        browserTaskJobs.keys.toList().forEach { cancelBrowserTask(it) }
        val hadExecutorCommand = activeExecutorCommand != null
        if (hadExecutorCommand) {
            // Report BEFORE cancelling the job: the job's
            // invokeOnCompletion guard (see launchExecutorCommand)
            // skips a second CANCELLED once the active command is
            // cleared here.
            reportExecutorOutcome(ExecutorResultStatus.CANCELLED, "", "")
        }
        // 1.9.0 (v2): a cancelled job must never be verified or
        // fixed later — drop any verification state for it, so a
        // late DONE cannot speak after the stop line.
        lastDeliveredCommand?.id?.let { clearVerificationState(it) }
        activeTaskJob?.cancel()
        activeTaskJob = null
        // 1.32.0 (SPK-1): a waiting delayed speak is cancelled too.
        delayedSpeakJob?.cancel()
        delayedSpeakJob = null
        clearTaskScopedState()
        // R3.10: a cancelled task leaves no stale card behind.
        JarvisStateRepository.clearTalkerCard()
        // 1.8.0: a job cancelled before its first "You" post must not
        // leave executorTurnAlreadyPosted set — the next turn's "You"
        // line would be wrongly skipped.
        executorTurnAlreadyPosted = false
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, reason)
        JarvisStateRepository.setCurrentGoal("")
        JarvisStateRepository.addLog(reason)
        return hadExecutorCommand
    }

    /** 1.36.12 (C1): true when anything is running or waiting that a
     *  user stop should end — the HUD stop path reads this BEFORE
     *  calling [cancelActiveTask] so it can speak "rok diya" when a
     *  plain (non-Executor) task was stopped (the bus only speaks
     *  CANCELLED for Executor commands). */
    fun hasWorkToStop(): Boolean =
        activeExecutorCommand != null || isTaskRunning() ||
            parkedTalkQueue.depth() > 0 || browserTaskJobs.isNotEmpty() ||
            sideChannelJobs.any { it.isActive } || delayedSpeakJob?.isActive == true

    /** 1.36.12 (C1): drop the persisted parked turns on browser-task
     *  records — a stopped task must not revive a parked turn from
     *  its resume card. Best-effort; a Store failure never fails
     *  the stop. */
    private fun clearParkedTurnsOnBrowserTasks() {
        runCatching {
            loadBrowserTaskRecords()
                .filter { it.parkedTurnText != null }
                .forEach { rec ->
                    saveBrowserTaskRecord(
                        rec.copy(parkedTurnText = null, parkedTurnReceivedMs = 0L)
                    )
                }
        }
    }

    // ---- 1.8.0 Talker/Executor (DESIGN.md: expansion/talker-executor) ----

    /** The Talker's result voice: one chat line + one spoken line per
     *  delivered result — unless the Executor already announced this
     *  outcome itself. CHAT_ONLY results post to chat but are not
     *  spoken twice; NONE results are recorded on the bus only (the
     *  outcome is already fully in chat AND spoken by the Executor).
     *  NATURAL_SPEECH: speech carries the actual result sentence
     *  ([TalkerReplyPolicy.resultLine] — first speakable sentence
     *  of the summary, template only as fallback); chat carries
     *  the full summary ([TalkerReplyPolicy.resultChatLine]). */
    private suspend fun deliverExecutorResult(result: ExecutorResult) {
        if (unannouncedResultIds.remove(result.commandId)) {
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
            return
        }
        val line = TalkerReplyPolicy.resultLine(result)
        JarvisStateRepository.addChatMessage("Jarvis", TalkerReplyPolicy.resultChatLine(result))
        persistChat()
        val suppressSpeech = speechSuppressedResultIds.remove(result.commandId)
        if (!suppressSpeech) {
            JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $line")
            speak(line, alreadyPostedToChat = true, terminal = true)
        }
        // TIMEOUT is advisory — the Executor is STILL running, so the
        // state must not drop to IDLE (the UI would claim "Ready"
        // while work runs). Terminal results end the work: IDLE.
        if (result.status == ExecutorResultStatus.TIMEOUT) {
            JarvisStateRepository.setAgentState(
                AgentRunState.EXECUTING_STEP, "Executor still running — Talker waiting for result"
            )
        } else {
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
        }
    }

    // ---- 1.9.0 (v2) Talker/Executor: progress feed (Gap 1) ----
    // 1.43.0 (D-2): deliverProgress is DELETED — no progress chat
    // lines during work (the trail is shown AFTER the result).
    // TalkerProgressPolicy.shouldPostToChat +
    // TalkerReplyPolicy.progressLine/progressChatLine are RETAINED
    // as pure, tested policy (their only production caller is gone).

    // ---- 1.9.0 (v2) Talker/Executor: verification loop (Gap 2) ----

    /** One ref's re-read, plus the verdict over all refs. */
    private data class VerificationReport(
        val verdict: TalkerVerificationPolicy.VerificationVerdict,
        val results: List<TalkerVerificationPolicy.RefCheckResult>
    )

    /**
     * The verification gate (DESIGN §4.5): 1.43.0 (D-3) speaks the
     * result FIRST and verifies after — the DONE result is posted +
     * spoken immediately as the provisional result, and the Talker
     * re-reads each claimed artifact in the background; only a
     * disagreeing verdict speaks again (one short correction).
     * Non-DONE results never enter this function (the bus listener
     * routes only DONE here). A DONE the Executor already fully
     * announced (unannounced ids — the NONE chat-end DONE) passes
     * through untouched. A second DONE for a command already being
     * verified is dropped; the first verdict owns the speak.
     * Verification time counts against the command's 15-min budget
     * (Q4): fix attempts are bounded by the remaining time.
     */
    private suspend fun deliverVerifiedExecutorResult(result: ExecutorResult) {
        if (unannouncedResultIds.remove(result.commandId)) {
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
            return
        }
        if (result.commandId in verificationInFlight) {
            JarvisStateRepository.addLog(
                "Verification already in flight for ${result.commandId} — second DONE dropped."
            )
            return
        }
        val cmd = lastDeliveredCommand?.takeIf { it.id == result.commandId }
            ?: talkerBus.pendingCommand(result.commandId)
            ?: run {
                // No command context (e.g. a replayed / legacy DONE):
                // fall back to the v1 delivery path rather than
                // dropping the outcome silently.
                deliverExecutorResult(result)
                return
            }
        verificationInFlight.add(result.commandId)
        // 1.43.0 (D-3): speak the result FIRST, verify after. The
        // DONE result is posted + spoken immediately (the
        // VERIFIED-branch lines, as the provisional result); the
        // 60 s bound / 5 s retry / 2 fix attempts are unchanged —
        // they just run after the user already has the answer. If
        // verification disagrees, the verdict speaks one short
        // correction instead. The slow-verification line ("Ho gaya
        // lagta hai — check kar raha hoon") is DELETED (P-12): it
        // existed only because the result was held.
        val chatLine = TalkerVerificationPolicy.verifiedLine(result.summary, result.isLate)
        val spokenLine = TalkerVerificationPolicy.verifiedResultSpokenLine(result.summary, result.isLate)
        verificationStates[result.commandId] = VerificationState(
            cmd, result,
            trailSteps = trailStepsForVerdict, trailLlmMs = trailLlmMsForVerdict
        )
        trailStepsForVerdict = 0
        trailLlmMsForVerdict = 0L
        speakFirstResultIds.add(result.commandId)
        JarvisStateRepository.addChatMessage("Jarvis", chatLine)
        persistChat()
        JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $spokenLine")
        speak(spokenLine, alreadyPostedToChat = true, terminal = true)
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
        scope.launch {
            val verifyStartMs = System.currentTimeMillis()
            val report = verifyRefs(cmd, EvidenceRefs.parse(result.evidenceJson))
            val verifyMs = System.currentTimeMillis() - verifyStartMs
            verificationStates[result.commandId]?.let {
                verificationStates[result.commandId] = it.copy(verifyMs = verifyMs)
            }
            deliverVerdict(result.commandId, report, fixed = false)
        }
    }

    /**
     * Re-read every ref (fresh reads, never the Executor's text,
     * never the `lastBuildValidation` cache). One bounded re-check
     * for UNCHECKABLE refs after 5 s; the whole verification is
     * bounded by 60 s — on timeout, unchecked refs are UNCHECKABLE.
     */
    private suspend fun verifyRefs(
        cmd: ExecutorCommand,
        refs: List<EvidenceRef>
    ): VerificationReport {
        if (refs.isEmpty()) {
            return VerificationReport(
                TalkerVerificationPolicy.VerificationVerdict.UNVERIFIED, emptyList()
            )
        }
        val results = ArrayList<TalkerVerificationPolicy.RefCheckResult>(refs.size)
        val checked = withTimeoutOrNull(TalkerExecutorProgress.VERIFICATION_TIMEOUT_MS) {
            for (ref in refs) {
                var check = checkEvidenceRef(cmd, ref)
                if (check.outcome == TalkerVerificationPolicy.RefOutcome.UNCHECKABLE) {
                    delay(TalkerExecutorProgress.VERIFICATION_RETRY_DELAY_MS)
                    check = checkEvidenceRef(cmd, ref)
                }
                results.add(check)
            }
            true
        }
        if (checked == null) {
            // Timed out mid-verification: the refs never reached are
            // UNCHECKABLE, never a pass and never a fail.
            val done = results.map { it.refId }.toSet()
            for (ref in refs) {
                if (ref.refId() !in done) {
                    results.add(
                        TalkerVerificationPolicy.RefCheckResult(
                            ref.refId(),
                            TalkerVerificationPolicy.RefOutcome.UNCHECKABLE,
                            "verification timeout"
                        )
                    )
                }
            }
        }
        return VerificationReport(TalkerVerificationPolicy.decide(results), results)
    }

    /** Re-read one evidence ref with the existing re-read function for its kind. */
    private suspend fun checkEvidenceRef(
        cmd: ExecutorCommand,
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        return when (ref.kind) {
            EvidenceKind.FILE_LIST -> checkFileListRef(ref)
            EvidenceKind.PREVIEW_HTTP -> checkPreviewHttpRef(ref)
            EvidenceKind.GITHUB_COMMIT -> checkGithubCommitRef(ref)
            EvidenceKind.SUPABASE_TABLES -> checkSupabaseTablesRef(ref)
            EvidenceKind.VERCEL_DEPLOY -> checkVercelDeployRef(ref)
            EvidenceKind.SCREEN_STATE, EvidenceKind.MESSAGE_SENT -> checkScreenRef(ref)
            // 1.11.0-PRO (self-extension, DESIGN §7): SKILL_TEST refs
            // are re-read against persisted state (below), never
            // trusted from the verifier's in-memory claim alone.
            EvidenceKind.SKILL_TEST -> checkSkillTestRef(ref)
        }
    }

    /**
     * 1.11.0-PRO (self-extension, DESIGN §7): re-read a SKILL_TEST
     * ref against persisted state. The ref is "<testId>:step<N>"
     * (testId "selfext-<sig8>") and the verifier marks the skill
     * "verified:<testId>" + enabled only on a passed test. PASSED
     * iff a manifest carries that verification AND is enabled AND
     * the ref itself recorded "ok"; anything else is FAILED (a
     * rolled-back skill leaves no manifest behind).
     */
    private fun checkSkillTestRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val testId = ref.ref.substringBefore(":")
        val verified = learnedRoutineStore.loadSkillManifests().any { manifest ->
            manifest.origin == "self_extended" &&
                manifest.provenance?.verification == "verified:$testId" &&
                learnedRoutineStore.isSkillEnabled(manifest.id)
        }
        return when {
            ref.value != "ok" -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.FAILED, "skill test fail hua"
            )
            !verified -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.FAILED, "skill verified nahi mila"
            )
            else -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.PASSED
            )
        }
    }

    private suspend fun checkFileListRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val project = ref.ref.removePrefix("project:")
        val files = ref.value.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return withContext(Dispatchers.IO) {
            val projects = runCatching { ProjectStore.listProjects(context) }.getOrDefault(emptyList())
            val found = projects.firstOrNull { it.name == project }
                ?: return@withContext TalkerVerificationPolicy.RefCheckResult(
                    refId, TalkerVerificationPolicy.RefOutcome.FAILED, "project nahi mila"
                )
            val validation = runCatching { ProjectStore.validateProject(context, project) }.getOrNull()
            if (validation != null && !validation.ok) {
                val missing = (validation.missingFiles + validation.emptyFiles + validation.invalidRefs)
                    .joinToString(", ").take(100)
                return@withContext TalkerVerificationPolicy.RefCheckResult(
                    refId, TalkerVerificationPolicy.RefOutcome.FAILED,
                    "validation fail: $missing"
                )
            }
            for (file in files) {
                val content = runCatching { ProjectStore.readFile(context, project, file) }.getOrDefault("")
                if (content.isBlank()) {
                    return@withContext TalkerVerificationPolicy.RefCheckResult(
                        refId, TalkerVerificationPolicy.RefOutcome.FAILED, "file nahi mili: $file"
                    )
                }
            }
            // A project with no files at all is not a built project.
            if (found.files.isEmpty()) {
                return@withContext TalkerVerificationPolicy.RefCheckResult(
                    refId, TalkerVerificationPolicy.RefOutcome.FAILED, "project me koi file nahi"
                )
            }
            TalkerVerificationPolicy.RefCheckResult(refId, TalkerVerificationPolicy.RefOutcome.PASSED)
        }
    }

    private suspend fun checkPreviewHttpRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val url = ref.value.trim()
        if (url.isBlank()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "preview URL nahi diya"
            )
        }
        val (_, ready) = ProjectPreviewServer.ensureRunningReady(context)
        if (!ready) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "preview server start nahi hua"
            )
        }
        return when (val code = previewGetStatus(url)) {
            200 -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.PASSED
            )
            -1 -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "preview GET fail hua"
            )
            else -> TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.FAILED, "preview HTTP $code"
            )
        }
    }

    private suspend fun checkGithubCommitRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val ownerRepo = ref.ref.removePrefix("github:")
        val owner = ownerRepo.substringBefore("/")
        val repo = ownerRepo.substringAfter("/", "")
        val sha = ref.value.trim()
        if (owner.isBlank() || repo.isBlank() || sha.isBlank()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "commit ref adhoora hai"
            )
        }
        val expectedFiles = planExecutor.planBuildProjectFiles()
        return planExecutor.verifyGithubCommitTyped(owner, repo, sha, expectedFiles)
            .let { outcome ->
                TalkerVerificationPolicy.RefCheckResult(
                    refId, outcome,
                    when (outcome) {
                        TalkerVerificationPolicy.RefOutcome.FAILED -> "GitHub par commit nahi mila"
                        TalkerVerificationPolicy.RefOutcome.UNCHECKABLE -> "GitHub re-read nahi ho paya"
                        else -> ""
                    }
                )
            }
    }

    private suspend fun checkSupabaseTablesRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val projectRef = ref.ref.removePrefix("supabase:")
        val expected = parseTableColumns(ref.value)
        if (projectRef.isBlank() || expected.isEmpty()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "table ref adhoora hai"
            )
        }
        return planExecutor.verifySupabaseTablesTyped(projectRef, expected)
            .let { outcome ->
                TalkerVerificationPolicy.RefCheckResult(
                    refId, outcome,
                    when (outcome) {
                        TalkerVerificationPolicy.RefOutcome.FAILED -> "Supabase tables nahi mile"
                        TalkerVerificationPolicy.RefOutcome.UNCHECKABLE -> "Supabase re-read nahi ho paya"
                        else -> ""
                    }
                )
            }
    }

    /** "table:col1,col2;table2:col3" → table → columns. */
    private fun parseTableColumns(value: String): Map<String, Set<String>> {
        val out = linkedMapOf<String, Set<String>>()
        for (part in value.split(";")) {
            val table = part.substringBefore(":").trim()
            val cols = part.substringAfter(":", "").split(",")
                .map { it.trim() }.filter { it.isNotBlank() }.toSet()
            if (table.isNotBlank() && cols.isNotEmpty()) out[table] = cols
        }
        return out
    }

    private suspend fun checkVercelDeployRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val deploymentId = ref.ref.removePrefix("vercel:")
        val url = ref.value.trim()
        if (deploymentId.isBlank() || url.isBlank()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "deploy ref adhoora hai"
            )
        }
        return planExecutor.verifyVercelDeployTyped(deploymentId, url)
            .let { outcome ->
                TalkerVerificationPolicy.RefCheckResult(
                    refId, outcome,
                    when (outcome) {
                        TalkerVerificationPolicy.RefOutcome.FAILED -> "Vercel deploy nahi mila"
                        TalkerVerificationPolicy.RefOutcome.UNCHECKABLE -> "Vercel re-read nahi ho paya"
                        else -> ""
                    }
                )
            }
    }

    /**
     * SCREEN_STATE / MESSAGE_SENT: a FRESH accessibility snapshot,
     * probed with the same rule as verifyPerKindEvidence. A snapshot
     * that cannot be captured makes the ref UNCHECKABLE, never a
     * pass and never a fail.
     */
    private fun checkScreenRef(
        ref: EvidenceRef
    ): TalkerVerificationPolicy.RefCheckResult {
        val refId = ref.refId()
        val probe = ref.value.take(40)
        val snapshot = JarvisAccessibilityService.instance?.captureScreenSnapshot()
        if (snapshot == null || snapshot.elements.isEmpty()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "snapshot nahi mila"
            )
        }
        if (probe.isBlank()) {
            return TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "probe khaali hai"
            )
        }
        if (ref.kind == EvidenceKind.MESSAGE_SENT) {
            val draftStillThere = snapshot.elements.any { el ->
                el.isEditable && (el.text.contains(probe) || el.contentDesc.contains(probe))
            }
            if (draftStillThere) {
                return TalkerVerificationPolicy.RefCheckResult(
                    refId, TalkerVerificationPolicy.RefOutcome.FAILED, "draft abhi bhi input me hai"
                )
            }
            val sentVisible = snapshot.elements.any { el ->
                !el.isEditable && (el.text.contains(probe) || el.contentDesc.contains(probe))
            }
            return if (sentVisible) {
                TalkerVerificationPolicy.RefCheckResult(refId, TalkerVerificationPolicy.RefOutcome.PASSED)
            } else {
                TalkerVerificationPolicy.RefCheckResult(
                    refId, TalkerVerificationPolicy.RefOutcome.UNCHECKABLE, "sent bubble nahi dikha"
                )
            }
        }
        val probeVisible = snapshot.elements.any { el ->
            el.text.contains(probe) || el.contentDesc.contains(probe)
        }
        return if (probeVisible) {
            TalkerVerificationPolicy.RefCheckResult(refId, TalkerVerificationPolicy.RefOutcome.PASSED)
        } else {
            TalkerVerificationPolicy.RefCheckResult(
                refId, TalkerVerificationPolicy.RefOutcome.FAILED, "screen par probe nahi mila"
            )
        }
    }

    /** Speak + chat the verdict, or start the bounded fix flow on MISMATCH. */
    /**
     * 1.43.0 (D-2): the trail, shown AFTER the result — one line on
     * the telemetry card (stepInfo): steps + LLM time (stashed by the
     * loop at its DONE exit) + verification time + ref-check count.
     * Nothing shows mid-turn; the Work tab DONE card already carries
     * the same trail in full. Only VERIFIED / UNVERIFIED verdicts
     * post it (a MISMATCH owns its own fix flow; its eventual
     * verdict posts the trail then).
     */
    private fun trailLineFor(state: VerificationState, report: VerificationReport): String {
        val llmSec = state.trailLlmMs / 1000.0
        val verifySec = state.verifyMs / 1000.0
        return "Trail: ${state.trailSteps} steps · LLM ${"%.1f".format(llmSec)}s · verify ${"%.1f".format(verifySec)}s · ${report.results.size} ref checks"
    }

    private fun postTrailLine(commandId: String, state: VerificationState, report: VerificationReport) {
        val line = trailLineFor(state, report)
        JarvisStateRepository.setCurrentStepInfo(line)
        JarvisStateRepository.addLog("Trail for $commandId: $line")
    }

    private suspend fun deliverVerdict(
        commandId: String,
        report: VerificationReport,
        fixed: Boolean
    ) {
        val state = verificationStates[commandId] ?: return
        when (report.verdict) {
            TalkerVerificationPolicy.VerificationVerdict.VERIFIED -> {
                speechSuppressedResultIds.remove(commandId)
                if (commandId in speakFirstResultIds) {
                    // 1.43.0 (D-3): already spoken + posted as the
                    // provisional result — no duplicate speak, no
                    // duplicate chat line. The check passed, so the
                    // result stands as spoken.
                    learnFromVerified(state, fixed)
                    postTrailLine(commandId, state, report)
                    clearVerificationState(commandId)
                } else {
                    // 1.32.0 (SPK-2): chat carries the summary.
                    // 1.36.14 (F2''): speech carries the RESULT too —
                    // the summary's first speakable sentence (URLs /
                    // JSON / paths stripped), not just the template, so
                    // a promised check's finding is actually HEARD.
                    val chatLine = TalkerVerificationPolicy.verifiedLine(state.result.summary, state.result.isLate)
                    val spokenLine = TalkerVerificationPolicy.verifiedResultSpokenLine(state.result.summary, state.result.isLate)
                    JarvisStateRepository.addChatMessage("Jarvis", chatLine)
                    persistChat()
                    JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $spokenLine")
                    speak(spokenLine, alreadyPostedToChat = true)
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
                    // Learn only from VERIFIED outcomes (DESIGN §5.5) —
                    // never from unverified claims or failures.
                    learnFromVerified(state, fixed)
                    postTrailLine(commandId, state, report)
                    clearVerificationState(commandId)
                }
            }
            TalkerVerificationPolicy.VerificationVerdict.UNVERIFIED -> {
                speechSuppressedResultIds.remove(commandId)
                val artifact = TalkerVerificationPolicy.artifactPhraseFor(report.results)
                val line = TalkerVerificationPolicy.unverifiedLine(artifact)
                JarvisStateRepository.addChatMessage("Jarvis", line)
                JarvisStateRepository.addChatMessage(
                    "Jarvis", TalkerVerificationPolicy.unverifiedDetail(
                        report.results.filter { it.outcome == TalkerVerificationPolicy.RefOutcome.UNCHECKABLE }
                    )
                )
                persistChat()
                JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $line")
                speak(line, alreadyPostedToChat = true)
                JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
                // 1.43.0 (D-2): the provisional "ho gaya" was already
                // spoken — this correction line stands, and the trail
                // still lands on the telemetry card.
                postTrailLine(commandId, state, report)
                clearVerificationState(commandId)
            }
            TalkerVerificationPolicy.VerificationVerdict.MISMATCH -> {
                onMismatch(
                    state,
                    report.results.filter { it.outcome == TalkerVerificationPolicy.RefOutcome.FAILED }
                )
            }
        }
    }

    /**
     * MISMATCH → bounded fix (DESIGN §4.6): max 2 attempts, each
     * bounded by 5 min AND by the command's remaining time. UNVERIFIED
     * never triggers a fix (there is nothing concrete to fix).
     * Fix attempts are not task retries — a FAILED *task* gets no
     * FIX_REQUEST; only this MISMATCH branch constructs one.
     */
    private suspend fun onMismatch(
        state: VerificationState,
        failed: List<TalkerVerificationPolicy.RefCheckResult>
    ) {
        val kinds = TalkerVerificationPolicy.failedKinds(failed)
        val attempt = (fixAttempts[state.command.id] ?: 0) + 1
        if (attempt > TalkerExecutorProgress.FIX_MAX_ATTEMPTS) {
            speakFixExhausted(state, kinds, failed)
            return
        }
        val remainingMs = state.command.timeoutMs -
            (System.currentTimeMillis() - state.command.issuedAtMs)
        if (remainingMs <= 0) {
            val line = TalkerVerificationPolicy.fixTimeoutLine(kinds)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            JarvisStateRepository.addChatMessage(
                "Jarvis", TalkerVerificationPolicy.mismatchDetail(failed)
            )
            persistChat()
            JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $line")
            speak(line, alreadyPostedToChat = true)
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
            JarvisStateRepository.addDiagnostic(
                "talker", "VERIFY_TIMEOUT",
                "Fix window exceeded for ${state.command.id}: ${kinds.joinToString(",")}"
            )
            clearVerificationState(state.command.id)
            return
        }
        fixAttempts[state.command.id] = attempt
        // Remember the failure reason — if the fix works, it becomes
        // the pattern's `failure` (DESIGN §5.5: a fixed failure is
        // the most valuable pattern there is).
        verificationStates[state.command.id] = state.copy(
            fixFailure = TalkerVerificationPolicy.mismatchDetail(failed).take(200)
        )
        val line = if (attempt == 1) {
            TalkerVerificationPolicy.fixStartLine(kinds)
        } else {
            TalkerVerificationPolicy.fixRetryLine(kinds)
        }
        // NATURAL_SPEECH: fix-start/retry is process — CHAT-ONLY,
        // explicit. The fix result (or exhaustion blocker) speaks.
        JarvisStateRepository.addChatMessage("Jarvis", line)
        JarvisStateRepository.addChatMessage(
            "Jarvis", TalkerVerificationPolicy.mismatchDetail(failed)
        )
        persistChat()
        JarvisStateRepository.setAgentState(
            AgentRunState.EXECUTING_STEP, "Executor fixing — Talker waiting for fix result"
        )
        val request = ExecutorFixRequest(
            commandId = state.command.id,
            attempt = attempt,
            missingRefs = failed.map { it.refId },
            reason = TalkerVerificationPolicy.mismatchDetail(failed).take(200)
        )
        if (!talkerBus.requestFix(request)) {
            // Executor is gone (cancelled / superseded since the
            // verdict) — end honestly instead of waiting forever.
            JarvisStateRepository.addLog("FIX_REQUEST dropped for ${state.command.id} — executor gone.")
            speakFixExhausted(state, kinds, failed)
        }
    }

    /** Attempts exhausted: honest "still missing X", never "ho gaya". */
    private suspend fun speakFixExhausted(
        state: VerificationState,
        kinds: List<EvidenceKind>,
        failed: List<TalkerVerificationPolicy.RefCheckResult>
    ) {
        val line = TalkerVerificationPolicy.fixExhaustedLine(kinds)
        JarvisStateRepository.addChatMessage("Jarvis", line)
        JarvisStateRepository.addChatMessage(
            "Jarvis", TalkerVerificationPolicy.mismatchDetail(failed)
        )
        persistChat()
        JarvisStateRepository.setAgentState(AgentRunState.SPEAKING, "Speaking: $line")
        speak(line, alreadyPostedToChat = true)
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
        JarvisStateRepository.addDiagnostic(
            "talker", "VERIFY_FAILED",
            "Fix exhausted for ${state.command.id}: ${kinds.joinToString(",")}"
        )
        clearVerificationState(state.command.id)
    }

    // ---- Fix execution (Talker asks, Executor re-runs only the failed refs) ----

    /**
     * FIX_REQUEST handler: runs the minimal fix for the command's
     * work kind, bounded by min(5 min, remaining time). The fix runs
     * as a fresh scope job — the original Executor job already
     * ended when it reported DONE. A fix that cannot run (or times
     * out) answers STILL_MISSING at once; the Executor never
     * improvises a new plan here.
     */
    private suspend fun handleFixRequest(request: ExecutorFixRequest) {
        val state = verificationStates[request.commandId] ?: run {
            JarvisStateRepository.addLog("FIX_REQUEST dropped for ${request.commandId} — no verification in flight.")
            return
        }
        if (request.commandId !in verificationInFlight) return
        val remainingMs = state.command.timeoutMs -
            (System.currentTimeMillis() - state.command.issuedAtMs)
        if (remainingMs <= 0) {
            talkerBus.completeFix(
                ExecutorFixResult(
                    commandId = request.commandId,
                    attempt = request.attempt,
                    status = FixResultStatus.STILL_MISSING,
                    missingRefs = request.missingRefs,
                    detail = "fix window exceeded"
                )
            )
            return
        }
        val budgetMs = minOf(TalkerExecutorProgress.FIX_TIMEOUT_MS, remainingMs)
        val result = withTimeoutOrNull(budgetMs) {
            when (lastExecutorWorkKind) {
                ExecutorWorkKind.PLAN -> planExecutor.fixMissingRefs(
                    request.missingRefs, request.commandId, request.attempt
                )
                ExecutorWorkKind.LOOP -> fixLoopResult(request, state)
                else -> ExecutorFixResult(
                    commandId = request.commandId,
                    attempt = request.attempt,
                    status = FixResultStatus.STILL_MISSING,
                    missingRefs = request.missingRefs,
                    detail = "unknown work kind"
                )
            }
        } ?: ExecutorFixResult(
            commandId = request.commandId,
            attempt = request.attempt,
            status = FixResultStatus.STILL_MISSING,
            missingRefs = request.missingRefs,
            detail = "fix timed out"
        )
        talkerBus.completeFix(result)
    }

    /** FIX_RESULT handler: FIXED re-triggers verification; STILL_MISSING tries the next attempt. */
    private suspend fun handleFixResult(fix: ExecutorFixResult) {
        val state = verificationStates[fix.commandId] ?: return
        if (fix.commandId !in verificationInFlight) return
        when (fix.status) {
            FixResultStatus.FIXED -> {
                // Remember the step that fixed it — the pattern's
                // `fix` (DESIGN §5.5). The `failure` was stored when
                // the FIX_REQUEST went out (see onMismatch).
                val prior = verificationStates[fix.commandId]
                if (prior != null) {
                    verificationStates[fix.commandId] = prior.copy(
                        fixStepLabel = fix.detail.take(200)
                    )
                }
                val freshRefs = EvidenceRefs.parse(fix.freshEvidenceJson)
                val report = verifyRefs(state.command, freshRefs)
                deliverVerdict(fix.commandId, report, fixed = true)
            }
            FixResultStatus.STILL_MISSING -> {
                val failed = fix.missingRefs.map { refId ->
                    TalkerVerificationPolicy.RefCheckResult(
                        refId, TalkerVerificationPolicy.RefOutcome.FAILED,
                        "fix ke baad bhi nahi mila"
                    )
                }
                onMismatch(state, failed)
            }
        }
    }

    /**
     * Loop fix (DESIGN §4.6): minimal repair only. For a preview /
     * file ref, re-run build evidence and, if it fails, one preview-
     * server restart + fresh GET (the fix attempt IS the repair, not
     * an extra one). For a message/screen ref, re-observe once. If
     * the minimal repair cannot run, STILL_MISSING at once — do not
     * improvise a new plan.
     */
    private suspend fun fixLoopResult(
        request: ExecutorFixRequest,
        state: VerificationState
    ): ExecutorFixResult {
        val failedRefs = EvidenceRefs.parse(state.result.evidenceJson)
            .filter { it.refId() in request.missingRefs }
        val stillMissing = ArrayList<String>()
        val fixedRefs = ArrayList<EvidenceRef>()
        for (ref in failedRefs) {
            when (ref.kind) {
                EvidenceKind.FILE_LIST, EvidenceKind.PREVIEW_HTTP -> {
                    val evidence = verifyBuildEvidence()
                    if (evidence == StepEvidence.VERIFIED) {
                        fixedRefs.addAll(loopBuildRefs())
                    } else {
                        val (_, ready) = ProjectPreviewServer.ensureRunningReady(context)
                        val project = lastBuildProject
                        val code = if (ready && project.isNotBlank()) {
                            previewGetStatus(ProjectStore.localhostUrl(project))
                        } else {
                            -1
                        }
                        if (code == 200 && verifyBuildEvidence() == StepEvidence.VERIFIED) {
                            fixedRefs.addAll(loopBuildRefs())
                        } else {
                            stillMissing.add(ref.refId())
                        }
                    }
                }
                EvidenceKind.MESSAGE_SENT, EvidenceKind.SCREEN_STATE -> {
                    val check = checkScreenRef(ref)
                    if (check.outcome == TalkerVerificationPolicy.RefOutcome.PASSED) {
                        fixedRefs.add(ref)
                    } else {
                        stillMissing.add(ref.refId())
                    }
                }
                else -> stillMissing.add(ref.refId())
            }
        }
        // Refs the Executor never sent cannot be fixed by re-checking.
        for (refId in request.missingRefs) {
            if (failedRefs.none { it.refId() == refId } && refId !in stillMissing) {
                stillMissing.add(refId)
            }
        }
        return if (stillMissing.isEmpty()) {
            ExecutorFixResult(
                commandId = request.commandId,
                attempt = request.attempt,
                status = FixResultStatus.FIXED,
                freshEvidenceJson = EvidenceRefs.toJson(fixedRefs.distinctBy { it.refId() }),
                detail = "loop fix: ${fixedRefs.joinToString(", ") { it.kind.wire }}".take(200)
            )
        } else {
            ExecutorFixResult(
                commandId = request.commandId,
                attempt = request.attempt,
                status = FixResultStatus.STILL_MISSING,
                missingRefs = stillMissing,
                detail = "loop fix: ${stillMissing.size} ref(s) still missing"
            )
        }
    }

    /** FILE_LIST + PREVIEW_HTTP refs for the last built project (loop path). */
    private fun loopBuildRefs(): List<EvidenceRef> {
        val project = lastBuildProject.ifBlank { return emptyList() }
        val files = ProjectStore.listProjects(context)
            .firstOrNull { it.name == project }?.files ?: emptyList()
        return listOf(
            EvidenceRef(
                EvidenceKind.FILE_LIST, "project:$project", "files_present",
                files.joinToString(",")
            ),
            EvidenceRef(
                EvidenceKind.PREVIEW_HTTP, "preview:$project", "http_200",
                ProjectStore.localhostUrl(project)
            )
        )
    }

    /** Typed refs for a loop DONE, by the final action (DESIGN §4.2). */
    private fun loopDoneRefs(decision: AgentDecision): List<EvidenceRef> {
        return when (decision.action) {
            "CREATE_PROJECT", "WRITE_PROJECT_FILE" -> loopBuildRefs()
            "WHATSAPP_SEND" -> listOf(
                EvidenceRef(
                    EvidenceKind.MESSAGE_SENT, "message:whatsapp", "sent_visible",
                    decision.text.trim().take(40)
                )
            )
            "OPEN_APP" -> listOf(
                EvidenceRef(
                    EvidenceKind.SCREEN_STATE, "screen:open_app", "probe_present",
                    decision.appName.trim().take(40)
                )
            )
            "TYPE_TEXT" -> listOf(
                EvidenceRef(
                    EvidenceKind.SCREEN_STATE, "screen:type_text", "probe_present",
                    decision.text.trim().take(40)
                )
            )
            else -> emptyList()
        }
    }

    // ---- 1.9.0 (v2) Talker/Executor: self-mastery (Gap 3) ----

    /**
     * Index-only pattern/instruction lookup for one EXECUTE turn
     * (DESIGN §5.3). Runs synchronously on the Talker path — the
     * same shape as the I1 document search that already runs here —
     * and never parses pattern files (indexes only). The ack-budget
     * guard is measured by the caller (diagnostic
     * `talker/PATTERN_LOOKUP_MS` when > 100 ms).
     */
    private fun lookupGuidance(goal: String, workKind: ExecutorWorkKind): Guidance {
        val keywords = MemoryKeywords.extract(goal)
        val patternMeta = runCatching {
            learnedPatternStore.findBestPattern(keywords, workKind.wire, goal)
        }.getOrNull()
        val pattern = patternMeta?.let { meta ->
            runCatching { learnedPatternStore.getPattern(meta.id) }.getOrNull()
        }
        val instructions = runCatching {
            learnedPatternStore.findInstructions(keywords, workKind.wire, goal)
        }.getOrDefault(emptyList())
        val patternHint = pattern?.let { p ->
            "${p.title}. Kaam: ${p.steps.joinToString(", ") { it.label }}"
        } ?: ""
        val instructionHint = instructions.joinToString("; ") { it.text }
        val noteLines = ArrayList<String>()
        if (pattern != null) {
            noteLines.add("Seekha hua tareeka use kar raha hoon — ${pattern.title}.")
        }
        if (instructions.isNotEmpty()) {
            noteLines.add(
                "Yaad rakha hua: ${instructions.joinToString("; ") { it.text.take(80) }}."
            )
        }
        val params = mutableMapOf<String, String>()
        if (patternHint.isNotBlank()) {
            params["learned_pattern"] = patternHint.take(LearnedPatternPolicy.MAX_GUIDANCE_CHARS)
        }
        if (instructionHint.isNotBlank()) {
            params["user_instruction"] = instructionHint.take(LearnedPatternPolicy.MAX_GUIDANCE_CHARS)
        }
        return Guidance(
            patternId = pattern?.id,
            patternTitle = pattern?.title,
            patternHint = patternHint,
            instructionHint = instructionHint,
            instructionIds = instructions.map { it.id },
            noteLines = noteLines,
            params = params
        )
    }

    /**
     * Learn from a VERIFIED DONE (DESIGN §5.5): plan steps or the
     * loop's recorded safe steps become a pattern; a fixed failure
     * carries its failure + fix. Never called for UNVERIFIED,
     * FAILED, BLOCKED, DECLINED or CANCELLED. Also reinforces an
     * applied pattern (+0.1 confidence) — unless the user penalised
     * it mid-flight, in which case it is neither reinforced nor
     * re-minted from this task.
     */
    private suspend fun learnFromVerified(state: VerificationState, fixed: Boolean) {
        val cmd = state.command
        val appliedId = appliedPatternByCommand[cmd.id]
        if (appliedId != null && appliedId !in penalisedPatternIds) {
            withContext(Dispatchers.IO) {
                runCatching { learnedPatternStore.recordReuse(appliedId, success = true) }
            }
        }
        if (appliedId != null && appliedId in penalisedPatternIds) return
        val (steps, signature, title) = when (cmd.workKind) {
            ExecutorWorkKind.PLAN -> {
                val plan = planExecutor.lastFinishedPlan ?: return
                val doneSteps = plan.steps.filter { it.state == com.jarvis.autonomous.data.PlanState.DONE }
                if (doneSteps.isEmpty()) return
                Triple(
                    doneSteps.map { LearnedPatternStep(it.title.take(80), it.kind) },
                    RoutineNormalization.normalize(plan.goal).take(120),
                    plan.goal.take(80)
                )
            }
            ExecutorWorkKind.LOOP -> {
                val routine = lastVerifiedLoopRoutine ?: return
                if (routine.steps.isEmpty()) return
                Triple(
                    routine.steps.map { LearnedPatternStep(it.action, it.action) },
                    RoutineNormalization.normalize(cmd.goal).take(120),
                    cmd.goal.take(80)
                )
            }
            ExecutorWorkKind.ROUTINE -> return
        }
        val keywords = MemoryKeywords.extract(signature)
            .take(LearnedPatternPolicy.MAX_KEYWORDS)
        val pattern = LearnedPattern(
            id = "",
            triggerSignature = signature,
            triggerKeywords = keywords,
            workKind = cmd.workKind.wire,
            title = title.ifBlank { "Seekha hua kaam" },
            steps = steps,
            failure = if (fixed) state.fixFailure.take(200) else "",
            fix = if (fixed) state.fixStepLabel.take(200) else "",
            sourceCommandId = cmd.id,
            verified = true,
            confidence = LearnedPatternPolicy.START_CONFIDENCE
        )
        withContext(Dispatchers.IO) {
            runCatching {
                val savedId = learnedPatternStore.saveOrUpdatePattern(pattern)
                if (savedId == null) {
                    JarvisStateRepository.addLog("Pattern learn skip hua — extraction filter ne roka.")
                }
            }
        }
    }

    // ---- 1.9.0 (v2) Talker/Executor: loop progress milestones (Gap 1) ----

    /** User-meaningful noun label for a loop action (never an LLM thought). */

    private fun loopActionLabel(d: AgentDecision): String = when (d.action) {
        "OPEN_APP" -> "${d.appName.ifBlank { "App" }} kholna"
        "WHATSAPP_SEND" -> "WhatsApp bhejna"
        "CREATE_PROJECT", "WRITE_PROJECT_FILE" -> "Website banana"
        "TYPE_TEXT" -> "Text likhna"
        "YOUTUBE_PLAY" -> "YouTube chalana"
        "YOUTUBE_SEARCH" -> "YouTube par dhoondhna"
        "SCROLL" -> "Scroll karna"
        "NAVIGATE" -> "Navigate karna"
        "MEDIA_CONTROL" -> "Media control karna"
        "WEATHER_NEWS" -> "Mausam aur khabrein batana"
        // 1.48.0 (P2, N8/N9/N10): the expense ledger, the CSV
        // analyser and the contacts skill.
        "EXPENSE_TRACKER" -> "Kharcha hisaab batana"
        "ANALYSE_DATA" -> "Sheet analyse karna"
        "CONTACTS" -> "Contact dhoondhna"
        "PACKAGE_TRACKING" -> "Parcel track karna"
        "PODCAST_PLAY" -> "Podcast chalana"
        "COMMON_SERVICE" -> "Common service check karna"
        "SCRAPE" -> "Website se data nikaalna"
        // 1.52.0 (Automation + Flow→post).
        "AUTOMATION" -> "Automation chalana"
        "FLOW_VIDEO" -> "Flow se video banana"
        "POST_SOCIAL" -> "Video post karna"
        "CAFE" -> "Cafe kaam (form/certificate/scholarship)"
        "FLASHLIGHT" -> "Torch ${if (d.enableFlag) "on" else "off"} karna"
        "VOLUME" -> "Volume set karna"
        "WAIT" -> "Intezaar karna"
        "OPEN_BROWSER" -> "Browser kholna"
        "BROWSER_CLICK" -> "Browser me click karna"
        "BROWSER_AGENT" -> "Browser me kaam karna"
        "TAB_OPEN" -> "Naya tab kholna"
        "TAB_SWITCH" -> "Tab badalna"
        "TAB_CLOSE" -> "Tab band karna"
        "TAB_LIST" -> "Tab dekhna"
        "SAVE_MEMORY" -> "Yaad rakhna"
        // 1.36.16 (D1/D2/D3 + S3-2/S3-4/S3-5): the generic skill
        // executor, the live-screen read, and the file actions.
        // Samajhdar P4: plain label — status answers never name
        // the skill mechanism.
        "EXECUTE_SKILL" -> "Kaam karna"
        // 1.36.18 (Unrestricted U2): learning a new capability.
        "LEARN_SKILL" -> "Naya kaam seekhna"
        "SHOW_SCREEN" -> "Screen padhna"
        "FILE_LIST" -> "Files dekhna"
        "FILE_READ" -> "File padhna"
        "FILE_WRITE" -> "File likhna"
        "FILE_COPY" -> "File copy karna"
        "FILE_MOVE" -> "File move karna"
        "FILE_DELETE" -> "File delete karna"
        "FILE_SEARCH" -> "File dhoondhna"
        "FILE_INSTALL_APK" -> "APK install karna"
        // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4).
        "ROUTINE" -> "Routine ${d.routineOp.lowercase().ifBlank { "chalana" }}"
        "NAVIGATE_MAPS" -> "Rasta dikhana"
        "GENERATE_IMAGE" -> "Image banana"
        "TRANSLATE" -> "Translate karna"
        "SMART_HOME" -> "Smart home chalana"
        else -> d.action.lowercase().replace("_", " ")
    }.take(80)

    /**
     * Loop milestone emission (DESIGN §3.2): only when (a) the action
     * kind changes vs the previous step, or (b) every 3rd verified
     * step, or (c) a step takes > 60 s — and only when the step's
     * own evidence check returns VERIFIED. No emit for
     * AMBIGUOUS/FAILED steps. `stepTotal = 0`, fraction/ETA unknown.
     */
    private suspend fun maybeEmitLoopProgress(
        decision: AgentDecision,
        step: Int,
        stepResult: ActionResult?,
        preSnapshot: ScreenSnapshot?,
        preMusicActive: Boolean?,
        stepStartMs: Long
    ) {
        val cmdId = activeExecutorCommand?.id ?: return
        val kindChanged = decision.action != loopLastActionKind
        val longStep = System.currentTimeMillis() - stepStartMs > 60_000L
        val thirdStep = (loopVerifiedSteps + 1) % 3 == 0
        loopLastActionKind = decision.action
        if (!kindChanged && !longStep && !thirdStep) return
        val evidence = verifyStepEvidence(
            decision, stepResult, JarvisAccessibilityService.instance,
            preSnapshot = preSnapshot, preMusicActive = preMusicActive
        )
        if (evidence != StepEvidence.VERIFIED) return
        loopVerifiedSteps++
        runCatching {
            talkerBus.reportProgress(
                ExecutorProgress(
                    commandId = cmdId,
                    stepIndex = step,
                    stepTotal = 0,
                    stepLabel = loopActionLabel(decision),
                    detail = decision.action,
                    progressFraction = -1.0,
                    etaSeconds = -1L,
                    isMilestone = true,
                    phase = "DONE"
                    // Samajhdar P4: skillName is no longer
                    // populated (skills are silent) — the wire
                    // field defaults to "" and nothing renders it.
                )
            )
        }
    }

    /**
     * 1.36.16 (Audit 1 D4 / Audit 3 S3-6): PROACTIVE stall speak.
     * The 5-minute stall was only DETECTED before (the
     * status-query appendix) — nobody spoke it, so a job could
     * sit stalled for half an hour while the user waited in
     * silence. This checks every pending command's freshest
     * progress and speaks the stall line ONCE per stall episode
     * for each stalled command. Called every 60 s by the FGS
     * periodic runnable. A command that progresses or completes
     * is forgotten (only still-pending ids are retained), so a
     * job that stalls again after progressing is warned about
     * again. A command with no progress yet is never warned —
     * a job that just started has no stall to report.
     */
    internal suspend fun checkStalledJobs(nowMs: Long = System.currentTimeMillis()) {
        // 2.0.1 (vc166, user order): stall tick CHUP. Pehle ye
        // "ruk gaya" bolta tha aur >=5 min par resumePersistedPlan
        // chalakar purana kaam khud resume kar deta tha — export
        // ka har-15-min jaal yahi tha. Ab sirf diagnostic; progress
        // HUD/card par dikhta hai, bolna/chat khud-se band. Purana
        // kaam sirf user ke explicit "resume karo" par aage badhega.
        val pending = talkerBus.pendingCommands()
        stalledWarnedCommandIds.retainAll(pending.map { it.id }.toSet())
        for (cmd in pending) {
            val progress = talkerBus.lastProgress(cmd.id) ?: continue
            if (!TalkerProgressPolicy.shouldWarnStalled(
                    progress.emittedAtMs, nowMs,
                    stalledWarnedCommandIds.contains(cmd.id)
                )
            ) continue
            stalledWarnedCommandIds.add(cmd.id)
            JarvisStateRepository.addDiagnostic(
                "talker", "STALLED_SILENT",
                "No progress for ${cmd.id} in 5 min — chup, auto-resume band (2.0.1)."
            )
        }
    }

    /**
     * 1.36.19 (L7): true when a checkpointed task exists — a
     * non-completed plan with unfinished steps, a loop record or
     * an auto-resumable LOOP journal entry, or an unfinished
     * browser task. The stall-resume (checkStalledJobs) uses it
     * to tell "idle-stuck" from "idle with nothing to do".
     */
    private fun hasCheckpointedTask(): Boolean {
        val plan = runCatching { AgentPlanStore.load(context) }.getOrNull()
        if (plan != null && !plan.completed) {
            val planPending = plan.steps.any {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING ||
                    it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER
            }
            if (planPending) return true
        }
        val loopGoal = (JarvisStore.getSection(JarvisStore.SEC_LOOP_TASK) as? JSONObject)
            ?.optString("goal", "") ?: ""
        if (loopGoal.isNotBlank() && !ChatLoopGuard.isNonResumableGoal(loopGoal)) return true
        val journal = runCatching { TaskJournalStore.load() }.getOrDefault(emptyList())
        if (TaskJournal.resumableForAutoResume(journal, System.currentTimeMillis()).isNotEmpty()) return true
        val tasks = runCatching { loadBrowserTaskRecords() }.getOrDefault(emptyList())
        // 1.79.0 (vc144, P1): FAILED/PARKED tasks are NOT a stall
        // checkpoint — they wait for the user by design. Counting
        // them re-ran resumePersistedPlanIfAny every >=5 min and
        // re-posted the adhure-kaam card forever (59x in export).
        val nowMs = System.currentTimeMillis()
        val stallSection = JarvisStateRepository.currentSectionId()
        return tasks.any {
            SectionMemoryPolicy.taskInSection(it.sectionId, stallSection) &&
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                it.status, it.discarded, it.goal, it.updatedAtMs, nowMs
            ) && !ChatLoopGuard.isNonResumableGoal(it.goal)
        }
    }

    /**
     * Report a terminal (or TIMEOUT) outcome for the active Executor
     * command. No-op when no command is active, so non-Executor paths
     * can call it freely. TIMEOUT is advisory: the command leaves the
     * bus (a late DONE/FAILED still arrives as isLate), but the active
     * command stays bound so the late result can still be reported.
     * `speakResult=false` marks the outcome as already spoken by the
     * Executor itself (error lines, offline warnings, …) — the bus
     * listener then posts chat only, never a second speak.
     * `chatResult=false` marks the outcome as already fully in chat
     * AND spoken (verified exit, plan summary, …) — the listener
     * records it on the bus only, with no second chat line either.
     */
    private fun reportExecutorOutcome(
        status: ExecutorResultStatus,
        summary: String,
        evidence: String = "",
        speakResult: Boolean = true,
        chatResult: Boolean = true,
        // 1.9.0 (v2): typed evidence refs for DONE claims — the
        // Talker verification gate re-reads them (DESIGN §4.2).
        // Only DONE carries it; other statuses pass "".
        evidenceJson: String = ""
    ) {
        // R3.10: the loop is over — the progress card goes away.
        // This is the loop's outcome funnel; the guard below
        // returns early for plain turns, so the clear sits first.
        JarvisStateRepository.clearTalkerCard()
        val cmd = activeExecutorCommand ?: return
        if (status == ExecutorResultStatus.TIMEOUT) {
            executorTimedOut = true
        } else {
            executorWatchdogJob?.cancel()
            executorWatchdogJob = null
            activeExecutorCommand = null
        }
        if (!chatResult) unannouncedResultIds.add(cmd.id)
        else if (!speakResult) speechSuppressedResultIds.add(cmd.id)
        val now = System.currentTimeMillis()
        // R2.2: terminal outcome to the on-device event log — result
        // code + verdict code only. The summary can carry user data
        // (names, places), so it is NEVER the screen-meaning here.
        JarvisEventLog.log(
            currentTurnId.ifBlank { "resume" },
            "TURN", status.name, evidence.take(120),
            "Task ${status.name.lowercase()} hua"
        )
        talkerBus.complete(
            ExecutorResult(
                commandId = cmd.id,
                status = status,
                summary = summary.take(TalkerExecutorProtocol.MAX_SUMMARY_CHARS),
                evidence = evidence.take(500),
                evidenceJson = evidenceJson,
                finishedAtMs = now,
                durationMs = now - cmd.issuedAtMs
            )
        )
        // 1.28.3 (B-F1): a terminal result may be the last thing a
        // parked TALK turn was waiting for — replay it if the
        // engine is idle now. The job may still be winding down;
        // the idle check inside decides, and the job-completion
        // net re-checks when it actually ends.
        maybeReplayParkedTurn()
    }

    /** Engine accessor for AgentPlanExecutor terminal sites. */
    internal fun planReportExecutorResult(
        status: ExecutorResultStatus,
        summary: String,
        evidence: String = "",
        speakResult: Boolean = true,
        chatResult: Boolean = true,
        evidenceJson: String = ""
    ) = reportExecutorOutcome(status, summary, evidence, speakResult, chatResult, evidenceJson)

    /** Engine accessors for AgentPlanExecutor progress emission (v2 §3.2). */
    internal fun planActiveCommandId(): String? = activeExecutorCommand?.id

    internal fun planReportProgress(progress: ExecutorProgress) {
        val cmdId = activeExecutorCommand?.id ?: return
        if (progress.commandId != cmdId) return
        runCatching { talkerBus.reportProgress(progress) }
    }

    /** Post the user's turn once: the Talker posts it with the ack, so
     *  the Executor path must skip its own post (consumed exactly once). */
    private fun postYouLineOnce(goal: String) {
        if (suppressYouThisTurn) return
        // 1.75.0 (VOICE_FIX V7): entry-posted turns dedupe by
        // turn id; the legacy flag is consumed, never left
        // stale to swallow the NEXT turn's You line.
        executorTurnAlreadyPosted = false
        if (currentTurnId.isNotBlank() && youLinePostedTurnId == currentTurnId) return
        JarvisStateRepository.addChatMessage("You", goal)
        if (currentTurnId.isNotBlank()) youLinePostedTurnId = currentTurnId
    }

    /**
     * 1.75.0 (VOICE_FIX V7): post the user's words at turn
     * entry — every early return / misroute after this still
     * shows what the user said. Password turns are scrubbed.
     */
    private fun postYouAtEntry(trimmed: String) {
        if (suppressYouThisTurn) return
        ensureChatRestored()
        if (currentTurnId.isBlank()) {
            currentTurnId = "turn-${System.currentTimeMillis()}-${(0..9999).random()}"
        }
        if (youLinePostedTurnId == currentTurnId) return
        val capture = ChatDetailCapturePolicy.detect(trimmed)
        // 1.91.0: OTP digits typed in chat during a fresh login
        // task are scrubbed from the record (SL-15) — the digits
        // never persist, never echo.
        val otpDigitsScrub = trimmed.replace(" ", "").matches(Regex("^\\d{4,8}$")) &&
            ActiveTask1910.isFresh(loadActiveTask1910(), System.currentTimeMillis())
        val line = when {
            otpDigitsScrub -> "OTP (chat me diya — page par daalna hai)"
            capture is ChatDetailCapturePolicy.Capture.Password ->
                ChatDetailCapturePolicy.scrubbed(trimmed, capture.password)
            pendingBrowserAgentNeed != null && ChatDetailCapturePolicy.isPasswordAnswer(
                pendingBrowserAgentNeed?.question.orEmpty(), trimmed
            ) -> ChatDetailCapturePolicy.scrubbed(
                trimmed, ChatDetailCapturePolicy.passwordFromAnswer(trimmed)
            )
            else -> trimmed
        }
        JarvisStateRepository.addChatMessage("You", line)
        youLinePostedTurnId = currentTurnId
        persistChat()
    }

    /** Engine accessor for AgentPlanExecutor.startNewPlan. */
    internal fun planPostYouLineOnce(goal: String) = postYouLineOnce(goal)

    /**
     * Cancel the running Executor command because a NEW command
     * supersedes it (single-job rule). The old job is cancelled and
     * its CANCELLED result carries the fixed supersede line (the
     * Talker tells the user in one line; 1.28.0 F5/F22 — the line
     * never names the new goal). No-op when nothing runs.
     */
    /**
     * 1.36.19 (S-H): work-turn pre-emption parks the running task
     * durably BEFORE it is cancelled. The running task's journal
     * entry (written per step by the loop) is marked PARKED with
     * its trajectory + stepIndex intact, so it is resumable from
     * the Work tab card — pre-empted work is never lost. The
     * legacy loop_task record is cleared ONLY when it belongs to
     * the same goal AND the park landed (the journal is now the
     * single resume source for the pre-empted task; leaving the
     * loop record would make a restart auto-resume the OLD task
     * over the NEW one). A task with no journal entry, or no
     * progress yet, has nothing to park — the supersede proceeds
     * as before. TALK turns never reach here (side-channel/park),
     * so they keep their existing behaviour.
     */
    private fun parkRunningTaskForPreemption() {
        val runningGoal = activeExecutorCommand?.goal ?: return
        val dayKey = TaskJournal.dayKeyFor(System.currentTimeMillis())
        val entries = TaskJournalStore.load()
        val entry = entries.firstOrNull { it.goal == runningGoal && it.dayKey == dayKey && it.status == JournalStatus.RUNNING }
            ?: entries.firstOrNull { it.goal == runningGoal && it.dayKey == dayKey }
            ?: return
        if (entry.stepIndex <= 0 && entry.trajectory.isEmpty()) return
        val updated = TaskJournalStore.markStatus(entry.id, JournalStatus.PARKED)
        val parked = updated.firstOrNull { it.id == entry.id }?.status == JournalStatus.PARKED
        if (!parked) return
        // 1.65.0 (§4.1): the parked run joins the inbox as PAUSED
        // (a steer parks the current run and queues the new one —
        // the parked run is resumable from the Work tab, never lost).
        runCatching {
            val inbox = loadInbox()
            val record = inbox.findByGoal(runningGoal)
            if (record != null && record.state == RunInbox.RunState.RUNNING) {
                saveInbox(
                    RunInbox.Inbox(inbox.runs.map {
                        if (it.id == record.id) it.copy(
                            state = RunInbox.RunState.PAUSED,
                            updatedAtMs = System.currentTimeMillis(),
                            reason = "steered: a new command started"
                        ) else it
                    })
                )
            }
        }
        val loopRecordGoal = runCatching {
            (JarvisStore.getSection(JarvisStore.SEC_LOOP_TASK) as? JSONObject)?.optString("goal", "")
        }.getOrDefault("") ?: ""
        if (loopRecordGoal == runningGoal.take(300)) clearLoopTaskRecord()
        JarvisStateRepository.addDiagnostic(
            "preemption", "PARKED_SILENT", "pehla kaam park, announcement band (2.0.1)"
        )
        JarvisStateRepository.addDiagnostic(
            "preemption", "TASK_PARKED",
            "goal='${runningGoal.take(80)}' stepIndex=${entry.stepIndex} chunk=${entry.chunkIndex}"
        )
    }

    private fun supersedeRunningCommand() {
        // 1.36.19 (S-H): park the running task durably before the
        // cancel below — the new work turn pre-empts it, it does
        // not delete it.
        parkRunningTaskForPreemption()
        // 1.36.12 (A2): a new command supersedes a parked browser-
        // agent question too — the user moved on.
        setPendingBrowserAgentNeed(null)
        if (activeExecutorCommand == null) return
        // 1.9.0 (v2): the superseded job's verification state dies
        // with it — a late DONE for the old work must never speak.
        activeExecutorCommand?.id?.let { clearVerificationState(it) }
        executorWatchdogJob?.cancel()
        executorWatchdogJob = null
        activeTaskJob?.cancel()
        activeTaskJob = null
        // 1.32.0 (BUSY-4): the replacement launches right after
        // this — the replay must not fire from inside the
        // CANCELLED report below (it would be cancelled by the
        // new launch and the park consumed). Cleared at the end
        // of [launchExecutorCommand], once the new job runs.
        supersedeInFlight = true
        // 2.0.1: preempt chup-chaap — "Pehla kaam rok diya" har
        // baar bolna/chat band. Naye kaam ka result hi jawab hai.
        reportExecutorOutcome(
            ExecutorResultStatus.CANCELLED,
            TalkerReplyPolicy.supersededLine(),
            "superseded by new command",
            speakResult = false,
            chatResult = false
        )
    }

    /** Drop verification + fix state for one command id (cancel / supersede / final verdict). */
    private fun clearVerificationState(commandId: String) {
        verificationInFlight.remove(commandId)
        verificationStates.remove(commandId)
        speakFirstResultIds.remove(commandId)
        fixAttempts.remove(commandId)
        appliedPatternByCommand.remove(commandId)
    }

    /**
     * Run an already-submitted Executor command as the engine's
     * activeTaskJob: arm the timeout watchdog, launch [block], and
     * attach the job-completion safety net. The net reports FAILED
     * when a job ends with no terminal result delivered and no
     * TIMEOUT fired — a missed terminal site surfaces instead of
     * vanishing. A late result may still arrive from the Executor's
     * own terminal sites after a TIMEOUT (delivered as isLate).
     */
    private fun launchExecutorCommand(cmd: ExecutorCommand, block: suspend () -> Unit) {
        // A plain (non-Executor) loop turn may still be running — the
        // Talker never lets two jobs share one screen. (An Executor
        // job was already cancelled by supersedeRunningCommand above,
        // which nulled activeTaskJob, so this is a no-op then.)
        activeTaskJob?.cancel()
        activeTaskJob = null
        clearTaskScopedState()
        // R3.10: a superseded plain turn's card goes away.
        // 1.43.0 (D-2): no PROGRESS card during work — the trail
        // is shown AFTER the result (Work tab DONE card +
        // telemetry trail line), never as a live card.
        JarvisStateRepository.clearTalkerCard()
        activeExecutorCommand = cmd
        executorTimedOut = false
        val job = scope.launch { block() }
        activeTaskJob = job
        // 1.32.0 (BUSY-4): the replacement is launched — the
        // supersede window is over, so a parked turn may be
        // replayed when this job ends.
        supersedeInFlight = false
        executorWatchdogJob = scope.launch {
            delay(cmd.timeoutMs)
            if (talkerBus.isPending(cmd.id)) {
                reportExecutorOutcome(
                    ExecutorResultStatus.TIMEOUT,
                    "Time zyada lag raha hai — ${cmd.goal.take(80)}",
                    "timeoutMs=${cmd.timeoutMs}"
                )
                // 1.33.2 (B1): a timed-out job is CANCELLED, not
                // left running — the completion net below clears
                // the stale command when the cancel lands, so the
                // busy line can never name this task again. The
                // cancel targets THIS job only (captured here):
                // activeTaskJob may already belong to a newer
                // command by the time the watchdog fires.
                job.cancel()
            }
        }
        job.invokeOnCompletion { cause ->
            // 1.28.3 (B-F1): the guard below skips only the
            // reporting — the replay after it runs for every job
            // completion, reported or not.
            if (activeExecutorCommand?.id == cmd.id) {
            when {
                executorTimedOut -> {
                    // 1.33.2 (B1): the TIMEOUT was already
                    // reported by the watchdog; the job ending
                    // now (a late normal completion, or the
                    // watchdog's cancel) must clear the stale
                    // command — never a second bus report, never
                    // a stuck busy line.
                    activeExecutorCommand = null
                    executorTimedOut = false
                    JarvisStateRepository.clearTalkerCard()
                }
                cause is CancellationException ->
                    reportExecutorOutcome(ExecutorResultStatus.CANCELLED, "", "")
                cause == null ->
                    reportExecutorOutcome(
                        ExecutorResultStatus.FAILED,
                        "Kaam khatm hua par result nahi mila — dobara bolo to phir se koshish karunga.",
                        // 1.9.0 (v2, DESIGN §3.7): progress is attached
                        // to the FAILED evidence so the Talker can say
                        // what was last seen — but progress NEVER
                        // satisfies the safety net by itself.
                        "no terminal result delivered" +
                            (talkerBus.lastProgress(cmd.id)?.let { progress ->
                                "; last progress: ${progress.stepLabel}"
                            } ?: "")
                    )
                cause != null ->
                    reportExecutorOutcome(
                        ExecutorResultStatus.FAILED,
                        "Kaam me error aa gaya — dobara bolo to phir se koshish karunga.",
                        (cause.message ?: cause.javaClass.simpleName).take(200)
                    )
            }
            }
            // 1.28.3 (B-F1): the executor job is over — answer a
            // parked TALK turn if the engine is idle now.
            maybeReplayParkedTurn()
        }
    }

    /** Memory-first context for a goal (local MemoryIndex turns +
     *  I1 saved-document snippets, labelled, snippet-only) — the
     *  same context the pre-1.8.0 tail built inline. */
    private fun buildMemoryContext(goal: String, docContext: String, recallHitCount: Int): String {
        // 1.81.0: recall is partitioned to the running section.
        val sectionId = JarvisStateRepository.currentSectionId()
        val memorySummaries = memoryIndex.search(goal, sectionId)
            .mapNotNull { memoryIndex.getSummary(it) }
        val turnContext = memorySummaries.joinToString(" | ")
        // 1.40.0 (M1): semantic turn recall — hybrid (keyword +
        // semantic). Best-effort: empty when the model is not ready.
        // A hit whose turn is gone (should not happen — turns are
        // never deleted — but defensive) is skipped.
        val semanticTurnContext = runCatching {
            val hits = semanticMemory.semanticTurnHits(goal)
            if (hits.isEmpty()) "" else {
                val resolved = hits
                    .filter { memoryIndex.inSection(it.refId, JarvisStateRepository.currentSectionId()) }
                    .mapNotNull { hit ->
                    memoryIndex.getSummary(hit.refId)?.let { summary ->
                        SemanticMemoryPolicy.ResolvedTurnHit(hit.refId, summary, hit.similarity)
                    }
                }
                SemanticMemoryPolicy.buildSemanticTurnContext(resolved)
            }
        }.getOrDefault("")
        val memoryContext = listOf(docContext, turnContext, semanticTurnContext)
            .filter { it.isNotBlank() }.joinToString("\n")
        if (memoryContext.isNotBlank()) {
            JarvisStateRepository.addLog("Memory-first: ${memorySummaries.size} pehle ki baat-cheet, $recallHitCount document mile.")
        }
        return memoryContext
    }

    /**
     * 1.28.3 (B-F1): answer a TALK turn the normal way — the
     * streaming chat turn, or the loop when the turn mentions the
     * screen / is offline. Shared by the TALK branch and the
     * parked-turn replay, so a replayed turn sounds exactly like
     * a fresh one. NATURAL_SPEECH: NO start-ack (spoken or chat)
     * — the visual THINKING state and the streaming first
     * sentence are the response.
     */
    private fun answerTalkTurn(goal: String, docContext: String, recallHitCount: Int) {
        // 1.32.0 (SPK-1/SPK-4/SPK-5): a deterministic speak turn
        // ("10 sec baad bolna", "X bolo", "mujhe X bulao") is
        // handled WITHOUT the LLM. Covers fresh TALK turns and
        // replayed parked turns alike.
        val deterministicSpeak = TalkerReplyPolicy.parseDeterministicSpeakTurn(goal)
        if (deterministicSpeak != null) {
            delayedSpeakJob = scope.launch { handleDeterministicSpeakTurn(deterministicSpeak, goal) }
            return
        }
        // NATURAL_SPEECH: the 1.28.0/1.36.18 spoken TALK ack
        // ("Haan bhai, ho raha hai.") is DELETED — user order
        // 2026-12-11: no "ho raha hai" at the start, ever. The
        // stream's first sentence (or the loop's result) is the
        // first thing heard; thinking is shown, not spoken.
        // 1.28.0 (F15/F2): plain chat streams (sentences spoken as
        // they arrive); a turn that mentions the screen, or an
        // offline turn, takes the loop (it needs the snapshot /
        // the offline gate).
        // 1.33.2 (J3): an affirmation of the model's own
        // browser-search offer ("kro") also takes the loop — the
        // decision prompt produces the OPEN_BROWSER decision, and
        // the approval gate treats the affirmation as the approval.
        // The streamer (prose-only prompt) cannot produce an
        // action, so routing the affirmation there would promise
        // a search that never runs.
        if (!isOnline() || mentionsScreen(goal) || isBrowserOfferAffirmation(goal)) {
            launchLoopTurn(goal, docContext, recallHitCount)
        } else {
            launchStreamingChatTurn(goal, docContext, recallHitCount)
        }
    }

    /**
     * 1.28.3 (B-F1): if a TALK turn was parked while work ran and
     * the engine is idle now, answer it. Called from every terminal
     * site (the executor outcome funnel, the executor job-completion
     * net, the plain-loop job completions). The idle check is the
     * whole safety: a replay never starts while anything runs, so
     * it can be called from any of those sites without racing the
     * work that just ended. A timed-out command whose job has
     * ended counts as idle (a late result may still arrive; the
     * speak queue serialises it behind the replayed turn).
     */
    private fun maybeReplayParkedTurn() {
        // 1.36.12 (C1): a user stop must never be followed by a
        // replayed turn — cancelActiveTask clears the queue AND sets
        // this flag, so a hook firing from the cancelled job (or a
        // turn parked in the same instant) cannot restart work the
        // user just stopped. The flag clears on the next user
        // command (handleUserCommand entry).
        if (stopRequested) return
        if (talkerBus.pendingCommands().isNotEmpty()) return
        if (activeExecutorCommand != null && !executorTimedOut) return
        if (isTaskRunning()) return
        // 1.32.0 (BUSY-4): a supersede is mid-flight — the new
        // command launches right after it, and the replay must
        // not fire from inside the supersede report (it would be
        // cancelled by the new launch and the park consumed).
        if (supersedeInFlight) return
        // 1.32.0 (SPK-1): a deterministic speak is waiting out
        // its delay — the parked turn waits behind it.
        if (delayedSpeakJob?.isActive == true) return
        val nowMs = System.currentTimeMillis()
        // 1.33.2 (B1): expired turns are announced FIRST, oldest
        // first — a turn that outlived its task is told plainly,
        // never silently dropped. The replay hook re-fires after
        // the next job ends, so the queue drains one turn at a time.
        var expired = parkedTalkQueue.takeExpired(nowMs)
        while (expired != null) {
            val line = TalkerReplyPolicy.expiredParkedLine(expired.goal)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch { speak(line) }
            expired = parkedTalkQueue.takeExpired(nowMs)
        }
        val parked = parkedTalkQueue.takeIfFresh(nowMs) ?: return
        // 1.34.1 (E6): a parked turn that echo-matches a line
        // Jarvis just spoke is the recognizer feeding Jarvis's own
        // speech back as a "turn" — running it would dispatch a
        // turn the user never gave (S4). Same for a repeat of the
        // just-dispatched turn (the late final that parked the
        // turn IS the same utterance). Drop silently, content-free.
        val echoOfSpoken = recentSpokenLines.any { spokenLine ->
            BargeInDetector.isEchoTranscript(parked.goal, spokenLine)
        }
        val echoOfLoopCommand = loopUserCommand.isNotBlank() && (
            BargeInDetector.isEchoTranscript(parked.goal, loopUserCommand) ||
            BargeInDetector.isEchoTranscript(loopUserCommand, parked.goal)
        )
        if (echoOfSpoken || echoOfLoopCommand) {
            JarvisStateRepository.addDiagnostic(
                "stt", "PARKED_ECHO_DROPPED",
                "Parked turn echo-matched spoken/dispatched text — dropped, not replayed (content-free)."
            )
            return
        }
        answerTalkTurn(parked.goal, parked.docContext, parked.recallHitCount)
    }

    // 1.43.0 (D-2): skillSourceLabelForGoal is DELETED with the
    // PROGRESS cards it served — no live card names the skill now.

    /** Launch the autonomous loop as a plain (non-Executor) turn —
     *  the pre-1.8.0 path for chat turns that miss the local reply. */
    private fun launchLoopTurn(goal: String, docContext: String, recallHitCount: Int) {
        val memoryContext = buildMemoryContext(goal, docContext, recallHitCount)
        // 1.43.0 (D-2): no PROGRESS card during work (see
        // launchExecutorCommand — the trail is shown after the
        // result, never as a live card).
        activeTaskJob?.cancel()
        val job = scope.launch {
            // 1.28.0 (F15/F7): a loop launched from the TALK
            // branch is a pure chat turn — the loop skips the
            // screen snapshot + screen tree for it.
            runAutonomousLoop(goal, memoryContext, isChatTurn = true)
        }
        // 1.32.0 (BUSY-2): the replay hook lives in the
        // choke-point setter now — unconditional (the idle check
        // inside maybeReplayParkedTurn protects new work), so a
        // cancelled job still replays the parked turn.
        setActiveTaskJob(job)
    }

    /**
     * 1.28.0 (F15/F7): the screen-mention keyword set — the same
     * one needsVisualSight uses in the loop. A turn mentioning
     * the screen ("yeh dekho", "screen par kya hai") needs the
     * snapshot, so it never takes the streaming path and never
     * skips the capture.
     */
    private fun mentionsScreen(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("screen", "photo", "image", "dekho", "dekh", "kya dikh", "meme", "story")
            .any { lower.contains(it) }
    }

    /**
     * 1.28.0 (F15/F2): streaming chat turn for a TALK decision.
     * NATURAL_SPEECH: no ack precedes it; the reply
     * streams sentence by sentence — each complete sentence is
     * spoken as it arrives (in order, via a sentence channel +
     * a speaker job), and the full text is posted to chat at the
     * end. Falls back to the non-streaming loop IN THIS JOB on
     * ANY stream failure (no key, non-Gemini provider, network,
     * deadline) — the loop answers (or reports the error) the
     * old way. Never snapshots the screen (F7) and never touches
     * the decision loop. Cancelled like any loop turn (the job
     * is activeTaskJob, so "ruk ja" + supersede both work).
     */
    private fun launchStreamingChatTurn(goal: String, docContext: String, recallHitCount: Int) {
        val memoryContext = buildMemoryContext(goal, docContext, recallHitCount)
        // 1.43.0 (D-2): no PROGRESS card during work (see
        // launchExecutorCommand — the trail is shown after the
        // result, never as a live card).
        activeTaskJob?.cancel()
        val streamJob = scope.launch {
            persistLoopTaskRecord(goal)
            postYouLineOnce(goal)
            persistChat()
            JarvisStateRepository.setCurrentGoal(goal)
            // 1.33.2 (J3): the approval gate reads the CURRENT
            // turn from loopUserCommand — the loop sets it, the
            // streamer never did, so the gate read a stale turn.
            loopUserCommand = goal
            val streamedOk = runStreamingChatBody(goal, memoryContext)
            if (streamedOk) {
                JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
                JarvisStateRepository.setCurrentGoal("")
                clearTaskScopedState()
            } else {
                runAutonomousLoop(goal, memoryContext, isChatTurn = true)
            }
        }
        // 1.32.0 (BUSY-2): same choke-point setter as
        // launchLoopTurn — the replay hook is unconditional.
        setActiveTaskJob(streamJob)
    }

    /**
     * 1.36.12 (B1): the side channel — a TALK answer that runs
     * ALONGSIDE a running task, never as activeTaskJob (the
     * streamer would cancel the task, which is why the busy
     * branch parked instead of answering). No TalkerCard clobber,
     * no loop-record persist, no currentGoal — the task keeps its
     * own state. The answer streams + speaks through the same
     * TTS queue, which serialises speech with the task's lines.
     * A stream failure gets ONE short spoken line — never a park,
     * never the busy line, never the loop fallback. Tracked so a
     * user stop cancels it too (C1).
     */
    private fun launchSideChannelChatTurn(goal: String, docContext: String, recallHitCount: Int) {
        val memoryContext = buildMemoryContext(goal, docContext, recallHitCount)
        val job = scope.launch {
            // Posted directly, never via postYouLineOnce (F26):
            // that helper consumes the running turn's
            // already-posted flag, which would swallow this
            // turn's line.
            postYouLineOnce(goal)
            persistChat()
            val streamedOk = runStreamingChatBody(goal, memoryContext, routeDecisions = false)
            if (!streamedOk) {
                val line = "Jawab nahi mil paya — dobara bolo to phir se koshish karunga."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
            }
        }
        sideChannelJobs.add(job)
        job.invokeOnCompletion { sideChannelJobs.remove(job) }
    }

    /**
     * 1.36.12 (B1): the stream body shared by the foreground
     * streamer and the side channel — prompt, sentence speaker,
     * stream, resolve, post. Returns true when the stream
     * completed (even if the resolved reply is short). The
     * foreground path routes a streamed decision to the loop;
     * the side channel never does (its answer is prose-only —
     * executing an action beside a running task would collide
     * with it).
     */
    private suspend fun CoroutineScope.runStreamingChatBody(
        goal: String, memoryContext: String, routeDecisions: Boolean = true
    ): Boolean {
        // 2.3.5 routing sach: baat ka reply SDK wala, browser
        // search nahi. SDK guest lane taiyaar ho to pehle wahi
        // jawab de (chat + awaaz shown=spoken); fail par purana
        // API stream rasta (browser phir bhi nahi khulega).
        if (GeminiGuestSdkLane.isReady() &&
            BaatRouting235.route(goal) ==
            BaatRouting235.Route.BAAT_SDK) {
            val sdkPrompt = buildString {
                appendLine(
                    "Tum Jarvis ho, user ke bhai jaise saathi. " +
                        "Hinglish me chhota, seedha jawab do. " +
                        "Sirf jawab/result/sawaal bolo, process " +
                        "filler ya link nahi.")
                if (memoryContext.isNotBlank()) {
                    appendLine("(Yaad: $memoryContext)")
                }
                appendLine("User: $goal")
            }
            val sdkOutcome = withTimeoutOrNull(90_000L) {
                suspendCancellableCoroutine<Pair<String, String>> { cont ->
                    val done = java.util.concurrent.atomic
                        .AtomicBoolean(false)
                    fun finish(kind: String, text: String) {
                        if (done.compareAndSet(false, true) &&
                            cont.isActive) {
                            cont.resume(kind to text)
                        }
                    }
                    GeminiGuestSdkLane.onSection(
                        JarvisStateRepository.currentSectionId())
                    GeminiGuestSdkLane.chat(
                        sdkPrompt, BrainWork.CHAT,
                        object : BrainCallback {
                            override fun onResult(
                                result: Map<String, Any?>
                            ) {
                                finish(
                                    "ok",
                                    BrainRouting.parseResult(result).text)
                            }
                            override fun onError(
                                code: String, wajah: String
                            ) {
                                finish("error", wajah)
                            }
                            override fun onHumanRequired(wajah: String) {
                                finish("human", wajah)
                            }
                        })
                }
            }
            if (sdkOutcome != null && sdkOutcome.first == "ok" &&
                sdkOutcome.second.isNotBlank()) {
                val jawab = sdkOutcome.second.trim()
                JarvisStateRepository.addDiagnostic(
                    "brain", "BAAT_SDK_REPLY",
                    "baat reply SDK guest lane se, browser search nahi")
                JarvisStateRepository.addChatMessage("Jarvis", jawab)
                persistChat()
                speak(jawab, alreadyPostedToChat = true,
                    terminal = true)
                return true
            }
            if (sdkOutcome != null && sdkOutcome.first == "human") {
                // Captcha saamne hai — sach line dikhe+bole,
                // dusra rasta chupke se nahi.
                val line = sdkOutcome.second.ifBlank {
                    "Captcha saamne hai bhai — solve karke phir bolo."
                }
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true,
                    terminal = true)
                return true
            }
            JarvisStateRepository.addDiagnostic(
                "brain", "BAAT_SDK_FALLBACK",
                "SDK reply nahi aaya — API stream rasta, " +
                    "browser search phir bhi nahi")
        }
        val prompt = buildString {
            appendLine("=== CURRENT USER GOAL / MESSAGE ===")
            appendLine(goal)
            if (memoryContext.isNotBlank()) {
                appendLine()
                appendLine("(Pehli baat-cheet se yaad: $memoryContext)")
            }
            val recent = ContextWindowPolicy.window(
                JarvisStateRepository.sectionChatLines()
            )
            if (recent.isNotEmpty()) {
                appendLine()
                appendLine("=== RECENT CONVERSATION CONTEXT ===")
                recent.forEach { appendLine(it) }
            }
        }
        // Sentences arrive in order; the speaker job speaks
        // them one by one (alreadyPostedToChat: the full text
        // is posted to chat at the end, so a failed sentence
        // must not re-post itself as a fragment).
        // 1.33.2 (J1, layer 3): never speak JSON syntax. A
        // disobedient model still returns decision JSON — its
        // field fragments are skipped, and once one is seen
        // the rest of the turn is JSON internals (the reply
        // field comes first; the thought follows), so speaking
        // stops for this turn. Chat still shows the resolved
        // reply below.
        val sentences = Channel<String>(Channel.UNLIMITED)
        val anySpoken = java.util.concurrent.atomic.AtomicBoolean(false)
        val speakerJob = launch {
            var jsonSeen = false
            for (sentence in sentences) {
                if (TalkerReplyPolicy.looksLikeJsonSyntax(sentence)) {
                    jsonSeen = true
                    continue
                }
                if (jsonSeen) continue
                if (speak(sentence, alreadyPostedToChat = true)) {
                    anySpoken.set(true)
                }
            }
        }
        return try {
            val fullText = llmClient.streamChatReply(prompt) { sentence ->
                sentences.trySend(sentence)
            }
            sentences.close()
            speakerJob.join()
            // 1.33.2 (J1, layer 2): the streamed text is
            // RESOLVED, never posted raw. Prose posts as-is;
            // a decision JSON posts ONLY its reply — and a
            // non-NONE action is routed to the loop instead
            // of being silently dropped (J3).
            val resolved = resolveStreamedTurn(fullText)
            JarvisStateRepository.addChatMessage("Jarvis", resolved.chatReply)
            persistChat()
            // 1.75.0 (VOICE_FIX S1): all-filler streamed reply
            // must not end in total silence.
            if (!anySpoken.get() && resolved.routeDecision == null &&
                resolved.chatReply.isNotBlank()
            ) {
                speak(resolved.chatReply, alreadyPostedToChat = true, terminal = true)
            }
            recordBrowserSearchOffer(resolved.chatReply)
            val decision = resolved.routeDecision
            if (decision != null && routeDecisions) {
                clearBrowserSearchOffer()
                routeStreamedDecision(decision)
            }
            true
        } catch (ce: CancellationException) {
            sentences.close()
            speakerJob.cancel()
            throw ce
        } catch (e: Exception) {
            sentences.close()
            speakerJob.cancel()
            JarvisStateRepository.addDiagnostic(
                "llm", "STREAM_FALLBACK",
                "stream failed: ${(e.message ?: e.javaClass.simpleName).take(120)}"
            )
            false
        }
    }

    /**
     * 1.33.2 (J1/J3): execute a decision the streaming path
     * produced. The A-C2 gate runs first (same as the loop) — a
     * blocked step posts the gate reason to chat, never executes;
     * a declined sensitive action is spoken once. The action's
     * own result is logged, and a failed action adds a diagnostic
     * — a streamed action is never silently dropped again.
     */
    private suspend fun routeStreamedDecision(decision: AgentDecision) {
        val (gateOutcome, gateReason) = checkExecutionGate(decision, false)
        if (gateOutcome != GateOutcome.ALLOW) {
            val line = when (gateOutcome) {
                GateOutcome.ABORT_TASK -> "Theek hai, kaam rok diya."
                GateOutcome.PAUSE_TASK -> "Ruk gaya — $gateReason"
                else -> "Ye kaam aise nahi ho paya — $gateReason"
            }
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            JarvisStateRepository.addDiagnostic(
                "llm", "STREAM_ACTION_GATED",
                "action=${decision.action} gate=$gateOutcome ($gateReason)"
            )
            if (gateOutcome == GateOutcome.ABORT_TASK) speak(line, alreadyPostedToChat = true)
            return
        }
        val result = executeDecisionAction(decision, JarvisAccessibilityService.instance)
        JarvisStateRepository.addLog("Streamed action: ${decision.action} -> ${result.summary.take(200)}")
        if (!result.ok) {
            JarvisStateRepository.addDiagnostic(
                "llm", "STREAM_ACTION_FAILED",
                "action=${decision.action}: ${result.summary.take(120)}"
            )
        }
    }

    // 1.20.0: the Talker's on-device fast reply (tryTalkerLocalReply,
    // Gemma via LocalLlmManager) is deleted with the model — a TALK
    // turn now goes straight to the cloud loop below (or the busy
    // line while an Executor runs). M-I-2 doc context still rides
    // the cloud loop via launchLoopTurn, unchanged.

    // ---- 1.4.21 Agent Mode (planner trigger, resume, executor access) ----

    /** Frozen trigger (§3h): goal names GitHub / Supabase / Vercel /
     *  deploy, or the user says "agent mode" (Latin or
     *  transliterated Devanagari — the same transliteration the
     *  stop-command check uses).
     *  1.8.0: no longer called from handleUserCommand — the Talker
     *  dispatcher ([TalkerDispatcher]) owns routing now and mirrors
     *  this list (pinned by TalkerDispatcherTest). Kept as the
     *  documented frozen trigger; do not change one without the other. */
    private fun isAgentModeCommand(goal: String): Boolean {
        val lower = TurnDetector.transliterateDevanagariKeywords(goal.lowercase())
        return lower.contains("github") || lower.contains("supabase") ||
            lower.contains("vercel") || lower.contains("deploy") ||
            lower.contains("agent mode")
    }

    /** Called once from JarvisForegroundService.onCreate, after the
     *  mic-restore block: resumes a persisted plan after service
     *  recreation / app kill. Never throws — the executor's resume
     *  is defensive and a failure is a diagnostic, not a crash. */
    /** Public entry called on FGS start (onCreate). Used by the
     *  service to restart any plan that was running at kill time.
     *  1.30.0 (P2.1): this is the ONLY resume trigger — one
     *  coroutine, sequential: plan first (precedence), then the
     *  loop task only if no task is running, then a surviving
     *  parked question re-ask only if still nothing is running.
     *  A separate loop-resume call would race the plan resume's
     *  planLaunch and cancel it, so none exists. */
    fun resumePersistedPlanIfAny() {
        // 2.0.2: launch-bounce guard — same-process FGS recreation
        // must not re-run housekeeping / duplicate diagnostics.
        if (!housekeepingDoneThisProcess.compareAndSet(false, true)) {
            JarvisStateRepository.addDiagnostic(
                "backstop", "FGS_START_SILENT_DUP",
                "duplicate FGS start same process — housekeeping skip (2.0.2)"
            )
            return
        }
        // 2.0.1 (vc166, user order word-by-word): app/FGS khule to
        // Jarvis CHUP. Pehle ye plan/loop/skill/browser khud resume
        // karta, adhure card ghusata aur goal ko user ke naam se
        // bhejta tha — export ka jaal. Ab sirf silent housekeeping:
        // purane FAILED/PARKED auto-archive + diagnostic + backstop
        // marker. Koi chat, koi speak, koi resume. Purana kaam sirf
        // explicitResumePersisted() se, user bole tab.
        scope.launch {
            val now = System.currentTimeMillis()
            var archived = 0
            runCatching {
                loadBrowserTaskRecords().filter { rec ->
                    !rec.discarded && (
                        ResumeGate2010.shouldAutoArchive(rec.status, rec.updatedAtMs, now) ||
                            (rec.status in setOf("FAILED", "PARKED") &&
                                ChatLoopGuard.isNonResumableGoal(rec.goal))
                        )
                }.forEach { rec ->
                    saveBrowserTaskRecord(BrowserTaskStore.markDiscarded(rec))
                    archived++
                }
            }
            JarvisStateRepository.addDiagnostic(
                "backstop", "FGS_START_SILENT",
                "app start chup (2.0.1) — auto-resume band, archived=$archived"
            )
            runCatching {
                context.getSharedPreferences(BackstopResumeMarkers.PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(BackstopResumeMarkers.FGS_RESUME_RAN_MS, now).apply()
            }
        }
    }

    /**
     * 2.0.1: purana kaam aage badhana SIRF user ke explicit
     * "resume karo / aage badhao / adhure kaam resume karo" par.
     * Browser tasks caller pehle resume karta hai; yahan plan ->
     * loop -> skill -> parked sawal, bina process narration ke.
     * Returns true jab kuch asal me aage badha / sawal phir poochha.
     */
    internal fun explicitResumePersisted(): Boolean {
        // Sach-check pehle: kuch hai hi nahi to jhoothi haan nahi.
        val hasPlan = runCatching {
            val plan = AgentPlanStore.load(context)
            plan != null && !plan.completed && plan.steps.any {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING ||
                    it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER
            }
        }.getOrDefault(false)
        val loopGoal = (JarvisStore.getSection(JarvisStore.SEC_LOOP_TASK) as? JSONObject)
            ?.optString("goal", "") ?: ""
        val hasLoop = loopGoal.isNotBlank() && !ChatLoopGuard.isNonResumableGoal(loopGoal)
        val hasJournal = runCatching {
            TaskJournal.resumableForAutoResume(
                TaskJournalStore.load(), System.currentTimeMillis()
            ).isNotEmpty()
        }.getOrDefault(false)
        val hasParked = runCatching {
            AgentPlanStore.loadParkedQuestion(context) != null
        }.getOrDefault(false)
        if (!hasPlan && !hasLoop && !hasJournal && !hasParked) return false
        scope.launch {
            val planResumed = runCatching { planExecutor.resumePersistedPlan() }
                .getOrDefault(false)
            val loopResumed = if (!planResumed) {
                runCatching { resumeLoopTaskIfAny() }.getOrDefault(false)
            } else false
            val skillResumed = if (!planResumed && !loopResumed) {
                runCatching { resumeSkillJournalIfAny() }.getOrNull() != null
            } else false
            if (!planResumed && !loopResumed && !skillResumed) {
                runCatching { reaskSurvivingParkedQuestion() }
            }
            JarvisStateRepository.addDiagnostic(
                "resume", "EXPLICIT_RESUME",
                "user bola tab resume — plan=$planResumed loop=$loopResumed skill=$skillResumed"
            )
        }
        return true
    }

    /** 2.0.1: adhure kaam ki list sirf user puche tab (jawab). */
    internal fun adhureKaamAnswer(): String {
        val now = System.currentTimeMillis()
        val unfinished = BrowserTaskStore.unfinishedForResumeCard(loadBrowserTaskRecords())
            .filter { !ResumeGate2010.shouldAutoArchive(it.status, it.updatedAtMs, now) }
        if (unfinished.isEmpty()) {
            return "Koi adhura kaam nahi hai bhai."
        }
        val lines = unfinished.mapIndexed { i, task ->
            "${i + 1}. ${task.goal.take(60)} — ${task.displayStatus()}"
        }
        return "Adhure kaam ye hain:\n" + lines.joinToString("\n") +
            "\nAage badhana ho to bolo: \"adhure kaam resume karo\". Chhodna ho to \"adhure kaam discard karo\"."
    }

    /**
     * 1.34.0 (multitask §3.2, M8): resume one browser task from
     * stepIndex + 1 — NEVER step 0. The resume re-checks the live
     * tab state first (BRW-4 DOM read): a step already done on the
     * live page is marked SKIPPED with its reason, never
     * re-executed. Extracts / lastResult are kept from the record.
     */
    internal fun resumeBrowserTask(taskId: String) {
        scope.launch {
            val record = loadBrowserTaskRecords().firstOrNull { it.taskId == taskId } ?: return@launch
            val from = NextStepInference.resumeStepIndex(record.stepIndex)
            val tabId = record.tabId
            // BRW-4 re-check first: steps already done on the live
            // page are SKIPPED, never re-executed.
            var skipFrom = from
            if (tabId != null) {
                val dom = runCatching { JarvisBackgroundBrowser.readTabDom(tabId) }.getOrNull()
                if (dom != null) {
                    while (skipFrom < record.steps.size &&
                        NextStepInference.shouldSkipStep(record.steps[skipFrom], dom.text)
                    ) {
                        skipFrom++
                    }
                    if (skipFrom > from) {
                        JarvisStateRepository.addDiagnostic(
                            "resume", "STEPS_SKIPPED",
                            "${skipFrom - from} step live page par pehle se ho chuke, step ${skipFrom + 1} se aage"
                        )
                    }
                }
            }
            saveBrowserTaskRecord(record.copy(status = "RUNNING", stepIndex = skipFrom - 1))
            val decision = NextStepInference.infer(
                persistedStepCount = record.steps.size,
                resumeIndex = skipFrom,
                planVersionNext = null,
                patternMatch = false,
                modelAvailable = true
            )
            when (decision) {
                NextStepDecision.RUN_PERSISTED_STEP -> {
                    val step = record.steps.getOrNull(skipFrom) ?: record.goal
                    // 2.0.1: internal resume — user ke naam se
                    // message kabhi nahi, process line kabhi nahi.
                    handleUserCommand(step, suppressYouLine = true)
                }
                NextStepDecision.RUN_PLAN_VERSION_STEP,
                NextStepDecision.REPLAY_PATTERN,
                NextStepDecision.MODEL_CALL -> {
                    // No persisted step left — the loop re-plans
                    // from the task goal (one model call, then park
                    // with NeedInfo if it cannot proceed).
                    handleUserCommand(record.goal, suppressYouLine = true)
                }
                NextStepDecision.SKIP_ALREADY_DONE -> {
                    saveBrowserTaskRecord(record.copy(status = "DONE"))
                    // 1.36.14 (F2''): a finished task must REPORT
                    // itself — this DONE is spoken, not chat-only,
                    // so a resumed check's result is heard.
                    val doneLine = "'${record.goal.take(60)}' — live page par kaam pehle se pura hai bhai."
                    JarvisStateRepository.addChatMessage("Jarvis", doneLine)
                    persistChat()
                    speak(doneLine, alreadyPostedToChat = true)
                }
                NextStepDecision.PARK_NEED_INFO -> {
                    saveBrowserTaskRecord(record.copy(status = "PARKED"))
                    // 1.36.14 (F2''): a parked task is a BLOCKER —
                    // it is spoken (the user must answer), not
                    // left as a chat-only line.
                    val parkLine = "'${record.goal.take(60)}' aage badhane ke liye ek jaankari chahiye bhai — batao kya karna hai."
                    JarvisStateRepository.addChatMessage("Jarvis", parkLine)
                    persistChat()
                    speak(parkLine, alreadyPostedToChat = true)
                }
            }
        }
    }

    /**
     * 1.34.0 (multitask §3.2, M9): discard one browser task from
     * the resume card — the record stays as DONE-discarded, never
     * silently deleted.
     */
    internal fun discardBrowserTask(taskId: String) {
        scope.launch {
            val record = loadBrowserTaskRecords().firstOrNull { it.taskId == taskId } ?: return@launch
            saveBrowserTaskRecord(BrowserTaskStore.markDiscarded(record))
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Chhod diya: '${record.goal.take(60)}' (DONE-discarded — record rehta hai, delete nahi hua)."
            )
            persistChat()
        }
    }

    // Internal accessors for AgentPlanExecutor only. The executor
    // never reaches into engine privates directly; every crossing
    // is one of these named functions.
    internal fun planLlm(): LlmClient = llmClient
    internal fun planPrefs(): JarvisPreferences = prefs
    internal fun planContext(): Context = context

    /** R3.4: true when the Browser tab is currently visible (the
     *  JobEngine drives the active tab only then). */
    internal fun isBrowserTabVisibleNow(): Boolean = isBrowserTabVisible?.invoke() == true

    // 1.11.0-PRO (self-extension, DESIGN §1): the loop lives inside
    // the Executor's single job — owned here like llmClient above,
    // lazy so it receives a fully-constructed engine. No new service,
    // no WorkManager, no second Executor job.
    private val selfExtensionLoop: SelfExtensionLoop by lazy {
        SelfExtensionLoop(context, llmClient, learnedRoutineStore)
    }

    /**
     * 1.11.0-PRO (self-extension): the Executor's entry into the
     * loop (used by AgentPlanExecutor after a step Failed and by the
     * engine loop after a loop action fails with a capability
     * error). Runs inside the current job; never launches its own
     * scope. The loop's terminal outcome reaches the Talker through
     * the EXISTING result path — the loop posts its one honest line
     * to chat, and the task's terminal DONE/FAILED/BLOCKED result
     * still flows through reportExecutorOutcome -> the bus ->
     * deliverVerifiedExecutorResult (DONE) / deliverExecutorResult
     * (other statuses). No second result is emitted mid-loop, so
     * the single-result invariant stays intact.
     */
    internal suspend fun planMaybeExtend(
        failure: ExecutorFailure,
        runId: String,
        hasRealInput: Boolean,
        retryOriginal: (suspend () -> Boolean)? = null,
        stepRunner: (suspend (SkillStep) -> Boolean)? = null,
        // 1.36.18 (Unrestricted U12): confirmation ask for an
        // AUTO install (the learn-skill manifest requires it).
        // Default asks the user by voice (askUserVoice) and
        // counts only a yes as confirmation — a decline, a
        // no-reply, or a null reply means NO install.
        askConfirm: (suspend (String) -> Boolean)? = null
    ): SelfExtensionLoop.LoopOutcome = selfExtensionLoop.maybeExtend(
        failure = failure,
        runId = runId,
        hasRealInput = hasRealInput,
        retryOriginal = retryOriginal,
        stepRunner = stepRunner ?: { skillStep ->
            planExecuteLearnedStep(
                LearnedStep(
                    action = skillStep.action,
                    target = skillStep.target,
                    input = skillStep.input
                )
            )
        },
        askConfirm = askConfirm ?: { prompt ->
            val reply = askUserVoice(prompt)
            reply != null && planIsYes(reply)
        }
    )

    /**
     * 1.36.18 (Unrestricted U2): the engine's entry into the
     * DIRECT learn path — the planner's LEARN_SKILL action.
     * No failure is involved, so no detector runs: the
     * capability goes straight to [SelfExtensionLoop.learnCapability]
     * with the same voice-ask confirmation as [planMaybeExtend].
     */
    internal suspend fun planLearnCapability(
        capability: String,
        askConfirm: (suspend (String) -> Boolean)? = null
    ): SelfExtensionLoop.LoopOutcome = selfExtensionLoop.learnCapability(
        capabilityWords = capability,
        runId = activeExecutorCommand?.id ?: "loop",
        hasRealInput = true,
        retryOriginal = null,
        stepRunner = { skillStep ->
            planExecuteLearnedStep(
                LearnedStep(
                    action = skillStep.action,
                    target = skillStep.target,
                    input = skillStep.input
                )
            )
        },
        askConfirm = askConfirm ?: { prompt ->
            val reply = askUserVoice(prompt)
            reply != null && planIsYes(reply)
        }
    )

    /**
     * 1.11.0-PRO (self-extension, §7): executes one candidate skill
     * step through the SAME path `findRoutine` replay uses
     * ([executeLearnedStep]) — the verifier's real-invocation path.
     * Steps outside the replay vocabulary return false (a mismatch),
     * never a faked success.
     */
    internal suspend fun planExecuteLearnedStep(step: LearnedStep): Boolean =
        executeLearnedStep(step, JarvisAccessibilityService.instance)
    internal suspend fun planSpeak(text: String): Boolean = speak(text)
    internal suspend fun planAsk(prompt: String): String? = askUserVoice(prompt)
    internal fun planIsOnline(): Boolean = isOnline()
    internal suspend fun planExecuteDecision(d: AgentDecision): String =
        executeDecisionAction(d, JarvisAccessibilityService.instance).summary
    internal fun planLastBuildWritten(): Boolean = lastBuildWritten
    internal fun planLastBuildValidation(): ProjectStore.ProjectValidation? = lastBuildValidation
    internal fun planLastBuildProject(): String = lastBuildProject
    internal suspend fun planCheckGate(d: AgentDecision): Pair<GateOutcome, String> =
        checkExecutionGate(d, false)
    internal fun planAnsweredClarifications(): MutableList<String> = answeredClarifications
    internal fun planRecordClarification(entry: String) {
        answeredClarifications.add(entry)
        while (answeredClarifications.size > 12) answeredClarifications.removeAt(0)
    }
    internal fun planRestoreClarifications(entries: List<String>) {
        answeredClarifications.clear()
        answeredClarifications.addAll(entries.takeLast(12))
    }
    internal fun planIsDecline(reply: String): Boolean = isDeclineReply(reply)
    internal fun planIsYes(reply: String): Boolean =
        isYesReply(reply) || isAffirmativeReply(reply.lowercase())
    internal fun planMemoryIndex(): MemoryIndex = memoryIndex
    internal fun planDocumentMemory(): DocumentMemoryStore = documentMemory

    // ---- 1.30.0 (T-3/T-4): parked-question bridges (plan ↔ engine) ----

    /** 1.30.0 (T-3): park a NeedInfo question with the goal it
     *  belongs to — in memory AND persisted (parked_question.json)
     *  so a kill while waiting loses neither. */
    internal fun planParkQuestion(question: String, goal: String) {
        parkedQuestion = question
        parkedQuestionGoal = goal
        parkedQuestionKind = "plan"
        // 1.38.0: the HUD's detail-fill section shows the question
        // Jarvis is waiting for, with an input to answer it.
        JarvisStateRepository.setPendingDetailQuestion(question)
        JarvisStateRepository.requestShowHud()
        runCatching {
            AgentPlanStore.saveParkedQuestion(context, question, goal, "plan")
        }
    }

    /** 1.30.0 (T-3/T-4): drop the parked question — in memory and
     *  persisted — on answer / topic change / cancel / task end. */
    internal fun dropParkedQuestion() {
        parkedQuestion = null
        parkedQuestionGoal = null
        parkedQuestionKind = null
        JarvisStateRepository.setPendingDetailQuestion(null)
        runCatching { AgentPlanStore.clearParkedQuestion(context) }
    }

    /** 1.30.0 (T-3): a loop askUser park — same persistence, the
     *  loop's goal saved too so the answer can re-launch the loop
     *  for it (T-4). */
    internal fun planParkLoopQuestion(question: String, goal: String) {
        parkedQuestion = question
        parkedQuestionGoal = goal
        parkedQuestionKind = "loop"
        // 1.38.0: the HUD's detail-fill section shows the question
        // Jarvis is waiting for, with an input to answer it.
        JarvisStateRepository.setPendingDetailQuestion(question)
        JarvisStateRepository.requestShowHud()
        runCatching {
            AgentPlanStore.saveParkedQuestion(context, question, goal, "loop")
        }
    }

    /** 1.30.0 (A1): the "mere kaam" summary — one chat message
     *  listing everything Jarvis owes the user: the running plan
     *  (or loop task), the queue, parked questions, scheduled
     *  jobs (local + hub cron), and any escalation record. Local
     *  sections never wait on the hub: the hub list is fetched
     *  with a 10 s cap and degrades to one line on failure. */
    private suspend fun buildMyWorkSummary(): String {
        val lines = ArrayList<String>()
        lines.add("Tumhare kaam:")
        val plan = runCatching { AgentPlanStore.load(context) }.getOrNull()
        if (plan != null) {
            val state = if (isTaskRunning() &&
                lastExecutorWorkKind == ExecutorWorkKind.PLAN
            ) "chal raha hai" else "ruka hua"
            lines.add("• Plan: ${plan.goal.take(80)} — $state")
            if (plan.escalatedAtMs > 0) {
                lines.add("  Escalation: ${plan.escalationNeed.take(100)}")
            }
        }
        val loopRec = JarvisStore.getSection(JarvisStore.SEC_LOOP_TASK) as? JSONObject
        val loopGoal = loopRec?.optString("goal", "") ?: ""
        if (loopGoal.isNotBlank()) {
            lines.add("• Loop kaam: ${loopGoal.take(80)}")
        }
        val queue = runCatching { AgentPlanStore.loadQueue(context) }.getOrDefault(emptyList())
        queue.forEachIndexed { i, goal -> lines.add("• Queue ${i + 1}: ${goal.take(80)}") }
        val parked = runCatching { AgentPlanStore.loadParkedQuestion(context) }.getOrNull()
        if (parked != null) {
            lines.add("• Sawal ka jawab chahiye: ${parked.question.take(100)}")
        }
        val local = runCatching { LocalScheduler.listScheduled(context) }.getOrDefault(emptyList())
        val enabledLocal = local.filter { it.enabled }
        if (enabledLocal.isNotEmpty()) {
            lines.add("• Phone par scheduled (${enabledLocal.size}):")
            enabledLocal.take(5).forEach { job ->
                val whenText = if (job.cronExpr != null) "har ${job.cronExpr}" else formatIst(job.triggerAtMs)
                lines.add("  – ${job.label.take(60)} — $whenText")
            }
        }
        val hubJobs = withTimeoutOrNull(10_000) {
            runCatching { CronJobClient.listJobs(context) }.getOrNull()
        }
        when (hubJobs) {
            is CronJobClient.ListResult.Ok -> {
                val enabled = hubJobs.jobs.filter { it.enabled }
                if (enabled.isNotEmpty()) {
                    lines.add("• Hub par scheduled (${enabled.size}):")
                    enabled.take(5).forEach { job ->
                        lines.add("  – ${job.command.take(60)} — ${job.cronExpr}")
                    }
                }
            }
            is CronJobClient.ListResult.Err -> {
                lines.add("• Hub scheduled kaam nahi mile: ${hubJobs.message.take(80)}")
            }
            null -> lines.add("• Hub scheduled kaam nahi mile (timeout).")
        }
        if (lines.size == 1) lines.add("Kuch bhi pending nahi hai — sab clear hai.")
        return lines.joinToString("\n")
    }

    /** 1.30.0 (A1/T-1): epoch ms → IST date/time, e.g.
     *  "05 Dec, 09:30". */
    private fun formatIst(ms: Long): String {
        val sdf = SimpleDateFormat("dd MMM, HH:mm", Locale("en", "IN"))
        sdf.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return sdf.format(Date(ms))
    }

    // ---- 1.30.0 (T-1): planner context bridges (plan ↔ engine) ----

    /** 1.30.0 (T-1): the phone context the planner was blind to —
     *  IST date/time, network, battery, foreground app, memory
     *  summaries for the goal. Best-effort: any failing piece is
     *  skipped, never fails the plan. */
    internal fun planContextBlock(goal: String): String {
        val parts = ArrayList<String>()
        val now = SimpleDateFormat("EEEE, dd MMM yyyy, HH:mm", Locale("en", "IN")).apply {
            timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        }.format(Date(System.currentTimeMillis()))
        parts.add("Aaj: $now (IST)")
        parts.add("Internet: " + if (isOnline()) "online" else "OFFLINE")
        runCatching {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (pct >= 0) {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                parts.add("Battery: $pct%${if (charging) " (charging)" else ""}")
            }
        }
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val fg = am?.runningAppProcesses
                ?.firstOrNull { it.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
                ?.processName
            if (!fg.isNullOrBlank() && fg != context.packageName) {
                parts.add("Foreground app: $fg")
            }
        }
        runCatching {
            val mem = memoryIndex.search(goal, JarvisStateRepository.currentSectionId())
            if (mem.isNotEmpty()) {
                val top = mem.take(3).joinToString("; ") { it.take(120) }
                parts.add("Yaad rakha (memory): $top")
            }
        }
        // 1.40.0 (M1): semantic turn hits for the planner too —
        // same fail-closed contract as buildMemoryContext.
        runCatching {
            val hits = semanticMemory.semanticTurnHits(goal)
            if (hits.isNotEmpty()) {
                val resolved = hits
                    .filter { memoryIndex.inSection(it.refId, JarvisStateRepository.currentSectionId()) }
                    .mapNotNull { hit ->
                    memoryIndex.getSummary(hit.refId)?.let { summary ->
                        SemanticMemoryPolicy.ResolvedTurnHit(hit.refId, summary, hit.similarity)
                    }
                }
                val line = SemanticMemoryPolicy.buildSemanticTurnContext(resolved)
                if (line.isNotBlank()) parts.add(line)
            }
        }
        return parts.joinToString("\n")
    }

    /** 1.30.0 (S2): the installed-skills prompt context for one
     *  goal — the skills child's prompt API (relevance pre-filter,
     *  one line per skill, ~2000 chars cap). Empty when no skill
     *  matches or the catalog is empty.
     *
     *  1.66.0 (superpowers Phase 3): the embedding leg of the
     *  pre-filter — the goal is encoded once per turn (bounded
     *  250 ms via [SemanticMemoryCoordinator.encodeQuery], null
     *  when the model is not ready) and scored against the
     *  cached skill vectors ([SkillEmbeddingCache]); null =
     *  keyword-only. The encode is noise against the ~21.8 s LLM
     *  chain (same bound as the M1 semantic recall on this path)
     *  and never blocks on the model download. */
    /**
     * Samajhdar P3: compact tab inventory for the decision /
     * browser-agent prompts (id · purpose · host · active/bg,
     * cap 5). "" when no tab exists. Read-only snapshot of the
     * existing JarvisBackgroundBrowser registry — the engine
     * reaches the tab APIs directly (they are not Compose-only).
     */
    internal fun tabInventoryText(): String = runCatching {
        val states = JarvisBackgroundBrowser.listTabStates()
        val liveIds = JarvisBackgroundBrowser.listTabs().map { it.id }.toSet()
        TabPurposePolicy.inventoryText(
            states, JarvisBackgroundBrowser.activeTabId(), liveIds
        )
    }.getOrDefault("")

    /**
     * Samajhdar P2: the offer inventory — saved-login HOSTS +
     * remembered field NAMES only. Credential values and field
     * values NEVER enter a prompt from here (SL-15); the model
     * plans with what Jarvis has, Jarvis fills deterministically.
     */
    /** Samajhdar P2: the current user turn, for fill verbatim checks. */
    internal fun currentUserTurnText(): String = loopUserCommand

    internal fun offerInventoryText(): String = runCatching {
        val hosts = CredentialVault.listSites(context)
            .map { it.host to it.autoLogin }
        val names = fieldStore.listFields().map { it.name }
        ChatDetailCapturePolicy.offerInventoryText(hosts, names)
    }.getOrDefault("")

    /** Samajhdar P5: archived trial skills are excluded everywhere. */
    internal fun archivedSkillIds(): Set<String> = runCatching {
        SkillLifecycleStore.fromJson(
            JarvisStore.getSection(JarvisStore.SEC_SKILL_LIFECYCLE) as? String
        ).archivedIds()
    }.getOrDefault(emptySet())

    internal fun planSkillsContext(goal: String): String {
        return runCatching {
            // 1.65.0 (§11): archived trial skills are not offered.
            val archived = archivedSkillIds()
            val embeddingScores = runCatching {
                val goalVec = semanticMemory.encodeQuery(goal) ?: return@runCatching null
                val cached = SkillEmbeddingCache.load()
                if (cached.isEmpty()) return@runCatching null
                SkillRelevance.embeddingScoresFor(goalVec, cached)
            }.getOrNull()
            val installed = SkillsClient.promptContextForInstalled(context, goal, archived, embeddingScores)
            // 1.75.0 (VOICE_FIX R1): curated playbooks ride
            // silently (never announced — skills silent rule).
            val playbook = PlaybookPolicy.forGoal(goal)
            listOf(installed, playbook).filter { it.isNotBlank() }.joinToString("\n")
        }.getOrDefault("")
    }

    /**
     * 1.36.18 (Unrestricted U6): deterministic blank-field
     * inference for a gate-blocked decision. Returns a filled
     * copy, or null when no deterministic fill exists (the block
     * then stands and the model re-plans).
     *
     * Only EXECUTE_SKILL with a blank skillId is filled: the
     * goal text is keyword-matched against enabled installed
     * skills ([SkillsClient.rankSkillsForGoal] — the same
     * ranking the prompt context uses), and the fill applies
     * ONLY when exactly ONE skill matches at all. Two or more
     * matches are ambiguous — Jarvis must not guess between
     * them; the model re-plans with the skill named. FILE-path
     * blanks are NOT filled here (a path is not inferable from
     * a keyword overlap — the model fills it from the goal on
     * the re-plan).
     */
    internal fun tryInferBlockedDecision(
        decision: AgentDecision,
        gateReason: String,
        goal: String
    ): AgentDecision? {
        if (decision.action != "EXECUTE_SKILL" || decision.skillId.isNotBlank()) return null
        if (gateReason != "EXECUTE_SKILL skillId blank") return null
        return runCatching {
            InstalledSkills.init(context)
            val archived = archivedSkillIds()
            val enabled = InstalledSkills.snapshot()
                .filter { InstalledSkills.isEnabled(it.id) && it.id !in archived }
            val ranked = SkillsClient.rankSkillsForGoal(goal, enabled)
            if (ranked.size == 1) decision.copy(skillId = ranked[0].id) else null
        }.getOrNull()
    }

    /** The line the user sees when a loop task died mid-flight and
     *  cannot be resumed (no record, or a task is already running).
     *  This is the same line the FGS used to post from its own
     *  SEC_LOOP_TASK death-line block — that block is deleted in
     *  1.30.0 and the resume function owns the line now. */
    private fun postLoopDeathLine(goal: String) {
        val line = if (goal.isBlank()) {
            "Pichla kaam beech me ruk gaya tha — dobara bolo to phir se kar dunga."
        } else {
            "Pichla kaam — ${goal.take(200)} — beech me ruk gaya tha, dobara bolo to phir se kar dunga."
        }
        JarvisStateRepository.addChatMessage("Jarvis", line)
        planPersistChat()
        JarvisStateRepository.addDiagnostic("loop", "LOOP_TASK_DIED", "goal=${goal.take(80)}")
    }

    /** 1.30.0 (P2.1): resume a loop task that died mid-flight.
     *  Runs ONLY from resumePersistedPlanIfAny (one coroutine,
     *  sequential: plan first, loop only if no task is running) —
     *  never from a separate FGS call, or the two planLaunch calls
     *  would race and cancel each other.
     *  1.36.19 (L1/J2): the clear-before-defer bug is fixed — the
     *  record is cleared ONLY when the relaunch actually starts
     *  (or when the task is stale and dropped). A deferred task
     *  (a plan is running) keeps its record AND its journal entry,
     *  so a later resume picks it up instead of losing it. The
     *  journal is the fallback resume source when the loop_task
     *  record is absent. */
    /** 1.36.19 (L3/B1): returns true when a loop task was actually
     *  relaunched — the FGS counts it into the FGS_RESUME_RAN
     *  diagnostic. A defer (task running) is NOT a resume. */
    fun resumeLoopTaskIfAny(): Boolean {
        val record = JarvisStore.getSection(JarvisStore.SEC_LOOP_TASK) as? JSONObject
        // 1.36.19 (L1): journal fallback — when the loop_task
        // record is absent (cleared by an older release, or the
        // task was journal-only), the newest auto-resumable LOOP
        // entry carries the same goal + trajectory.
        val journalEntry = if (record == null) {
            TaskJournal.resumableForAutoResume(
                TaskJournalStore.load().filter { it.kind == TaskKind.LOOP },
                System.currentTimeMillis()
            ).firstOrNull()
        } else null
        if (record == null && journalEntry == null) return false
        val goal = record?.optString("goal", "")?.takeIf { it.isNotBlank() }
            ?: journalEntry?.goal ?: ""
        val lastSummary = record?.optString("lastStepSummary", "") ?: ""
        // L4: a journal entry's age is measured from its last
        // progress (updatedAtMs), not its creation — an
        // actively-progressing task never goes stale mid-work.
        val startedAtMs = record?.optLong("startedAtMs", 0L)?.takeIf { it != 0L }
            ?: journalEntry?.updatedAtMs ?: 0L
        val traj = mutableListOf<String>()
        val trajArr = record?.optJSONArray("trajectory")
        if (trajArr != null) {
            for (i in 0 until trajArr.length()) {
                trajArr.optString(i, "").takeIf { it.isNotBlank() }?.let { traj.add(it) }
            }
        }
        if (traj.isEmpty() && journalEntry != null) traj.addAll(journalEntry.trajectory)
        if (goal.isBlank() || ChatLoopGuard.isNonResumableGoal(goal)) {
            // 1.79.0 (vc144, P2): a greeting/chat turn is never
            // resumed ("Pichla kaam dobara — 'हेलो जा वस'" x44).
            // Clear silently, diagnostic only.
            runCatching { JarvisStore.setSection(JarvisStore.SEC_LOOP_TASK, null) }
            journalEntry?.let { TaskJournalStore.markStatus(it.id, JournalStatus.FAILED) }
            JarvisStateRepository.addDiagnostic(
                "loop", "LOOP_NONRESUMABLE_CLEARED",
                "greeting/chat goal cleared, never resumed"
            )
            return false
        }
        // 1.36.12 (B3): a loop task that started over 30 min ago is
        // STALE — the loop watchdog is 15 min, so no live loop can
        // be that old. The old code relaunched ANY persisted record
        // with no age check: the PDF's 18:29 "Pichla kaam dobara
        // shuru kar raha hoon — 'हाउ मच'." restarted a task from
        // 10:32, 8 hours earlier, on a service restart. A stale
        // task is dropped with a plain line, never relaunched — the
        // user re-asks if he still wants it.
        val ageMs = System.currentTimeMillis() - startedAtMs
        if (startedAtMs == 0L || ageMs > LOOP_RESUME_MAX_AGE_MS) {
            // Stale: dropping the record is a legitimate clear.
            // The journal entry is marked FAILED (terminal, with
            // progress) so it stays resumable by hand from the
            // resume card (J3) instead of vanishing.
            runCatching { JarvisStore.setSection(JarvisStore.SEC_LOOP_TASK, null) }
            journalEntry?.let { TaskJournalStore.markStatus(it.id, JournalStatus.FAILED) }
            // 1.79.0 (vc144, P2): stale drop is SILENT — the
            // per-record "purana ho gaya" drip (hourly, no user
            // turn) was half the hijack spam. Diagnostic only.
            JarvisStateRepository.addDiagnostic(
                "loop", "LOOP_STALE_SILENT", "stale loop goal dropped silently"
            )
            JarvisStateRepository.addDiagnostic(
                "loop", "LOOP_TASK_STALE",
                "loop goal='${goal.take(80)}' dropped — startedAtMs=$startedAtMs ageMs=$ageMs"
            )
            return false
        }
        if (isTaskRunning()) {
            // A plan just resumed above — the loop waits. The death
            // line is NOT posted here: the plan is running, the user
            // sees its progress; the loop's goal is named in the
            // diagnostic for the next turn. 1.36.19 (J2): the
            // record is NOT cleared here — a defer must not lose
            // the task; the next resume picks it up.
            JarvisStateRepository.addDiagnostic(
                "loop", "LOOP_TASK_DEFERRED",
                "loop goal='${goal.take(80)}' deferred — plan running"
            )
            return false
        }
        val parkedQ = AgentPlanStore.loadParkedQuestion(context)?.takeIf { it.kind == "loop" }?.question
        JarvisStateRepository.addDiagnostic(
            "loop", "EXPLICIT_LOOP_RESUME", "user bola tab loop aage badha"
        )
        val seeded = ArrayList<String>(traj)
        if (parkedQ != null) {
            seeded.add("Pichli baar sawal poochha tha (jawab nahi mila): $parkedQ")
        }
        // 1.36.19 (J2): clear ONLY when the relaunch actually
        // starts — a crash during resume never re-resumes (the
        // original intent), and a defer never loses the task.
        runCatching { JarvisStore.setSection(JarvisStore.SEC_LOOP_TASK, null) }
        journalEntry?.let { TaskJournalStore.markStatus(it.id, JournalStatus.CONTINUED) }
        // 1.67.0 (S6d): a resume that actually runs clears the
        // deferred marker — the deferral is resolved.
        runCatching { BackstopResumeMarkers.clearDeferred(context) }
        // 1.67.0 (S6f): restore the loop budget from the persisted
        // counters — journal entry first (it carries the live
        // counts from every step), the SEC_LOOP_TASK record as
        // fallback. Same NS-2 rule as the plan path: the deadline
        // extends by the dead interval (now − last progress).
        val nowMs = System.currentTimeMillis()
        val deadMs = if (journalEntry != null && journalEntry.updatedAtMs > 0L) {
            (nowMs - journalEntry.updatedAtMs).coerceAtLeast(0L)
        } else if (startedAtMs > 0L) {
            (nowMs - startedAtMs).coerceAtLeast(0L)
        } else 0L
        val seededBudget = journalEntry?.let {
            TaskBudgetState(
                startedAtMs = it.createdAtMs.takeIf { t -> t > 0L } ?: startedAtMs,
                llmCallsUsed = it.llmCallsUsed,
                workUnitsDone = it.workUnitsDone,
                fixAttempts = emptyMap()
            )
        } ?: record?.let {
            TaskBudgetState(
                startedAtMs = startedAtMs,
                llmCallsUsed = it.optInt("llmCallsUsed", 0),
                workUnitsDone = it.optInt("workUnitsDone", 0),
                fixAttempts = emptyMap()
            )
        }
        if (seededBudget != null && (seededBudget.llmCallsUsed > 0 || seededBudget.workUnitsDone > 0)) {
            JarvisStateRepository.addDiagnostic(
                "loop", "LOOP_BUDGET_RESTORED",
                "Loop resume: budget continue kar raha hoon (llmCalls=${seededBudget.llmCallsUsed}, workUnits=${seededBudget.workUnitsDone}, dead ${deadMs / 1000}s)."
            )
        }
        planLaunch {
            runAutonomousLoop(
                goal,
                seededPreviousActions = seeded,
                seededBudget = seededBudget,
                seededBudgetDeadMs = deadMs
            )
        }
        return true
    }

    /**
     * 1.67.0 (S6e): resume a durable SKILL journal entry — the
     * read half the 1.36.19 L5 write half was missing. Takes the
     * newest RUNNING/QUEUED SKILL entry within
     * `AUTO_RESUME_MAX_AGE_MS` (72 h) and re-runs its
     * `remainingSkillSteps` from `stepIndex` via the existing
     * skill executor path (`executeSkillSteps`, the same
     * `EXECUTE_SKILL` flow the loop uses — no second executor).
     * The entry is marked CONTINUED on start; the executor
     * marks it DONE (removed) on success, QUEUED on the step
     * cap, FAILED with remaining on failure.
     *
     * Runs ONLY from resumePersistedPlanIfAny (plan → loop →
     * skill → parked re-ask → browser auto-resume → card). Like
     * the loop resume it defers when a task is already running
     * — the entry stays, the next resume picks it up. A
     * FAILED-with-progress entry is NOT auto-resumed (same rule
     * as the spec: RUNNING/QUEUED only) — it stays on the resume
     * card via `resumableForCard`. Returns the resumed entry's
     * id, or null when nothing resumed (so the resume card can
     * exclude the skill that is already running again — the same
     * rule as the browser auto-resume).
     */
    fun resumeSkillJournalIfAny(): String? {
        if (isTaskRunning()) {
            // A plan or loop just resumed above — the skill waits.
            // The entry is NOT cleared here; the next resume picks
            // it up (same defer rule as the loop, S6c/J2).
            JarvisStateRepository.addDiagnostic(
                "skill", "SKILL_RESUME_DEFERRED",
                "Skill resume deferred — task chal raha hai; entry rehti hai, agli resume par dobara try hoga."
            )
            return null
        }
        val now = System.currentTimeMillis()
        val entry = TaskJournal.resumableForAutoResume(
            TaskJournalStore.load().filter { it.kind == TaskKind.SKILL },
            now
        ).firstOrNull() ?: return null
        if (entry.skillId.isBlank() || entry.remainingSkillSteps.isEmpty()) return null
        runCatching { TaskJournalStore.markStatus(entry.id, JournalStatus.CONTINUED) }
        JarvisStateRepository.addDiagnostic(
            "skill", "EXPLICIT_SKILL_RESUME", "user bola tab skill aage badha"
        )
        // Same executor as the loop's EXECUTE_SKILL step, launched
        // as the engine's activeTaskJob (so a concurrent turn sees
        // "task running" instead of racing it). The resume entry
        // travels with the call so the journal upserts land on the
        // ORIGINAL entry id, not a fresh one.
        planLaunch {
            runCatching {
                executeSkillSteps(
                    AgentDecision(
                        reply = "",
                        thought = "",
                        action = "EXECUTE_SKILL",
                        skillId = entry.skillId
                    ),
                    JarvisAccessibilityService.instance,
                    resumeEntry = entry
                )
            }.onFailure { e ->
                JarvisStateRepository.addDiagnostic(
                    "skill", "SKILL_RESUME_FAIL",
                    "Skill resume fail hua (${entry.skillId}): ${e.javaClass.simpleName}: ${(e.message ?: "").take(100)}"
                )
            }
        }
        return entry.id
    }

    /** 1.30.0 (T-3): re-ask a parked question that survived a
     *  kill (persisted file, no task running to own it). The
     *  question stays parked — the next user turn answers it. */
    private fun reaskSurvivingParkedQuestion() {
        if (isTaskRunning()) return
        val parked = AgentPlanStore.loadParkedQuestion(context) ?: return
        parkedQuestion = parked.question
        parkedQuestionGoal = parked.goal.ifBlank { null }
        parkedQuestionKind = parked.kind.ifBlank { null }
        // 1.38.0: a question that survived a kill is still waiting
        // — the HUD's detail-fill shows it too.
        JarvisStateRepository.setPendingDetailQuestion(parked.question)
        JarvisStateRepository.addChatMessage(
            "Jarvis",
            "Pehle sawal ka jawab abhi bhi chahiye: ${parked.question.take(200)}"
        )
        planPersistChat()
    }

    /** R2.4: the Trained tab caches hub pulls into the same pattern
     *  store the engine reads (never a second instance). */
    internal fun planLearnedPatternStore(): LearnedPatternStore = learnedPatternStore

    /**
     * I1 (1.7.1): save a shown document into on-device memory.
     * Explicit saves only — the engine never auto-saves a turn as a
     * document. Returns the store result (ok/id/evicted ids). The
     * text stays on the phone; this function performs no network call.
     */
    fun rememberDocument(title: String, text: String, source: String): SaveResult {
        val result = runCatching {
            documentMemory.saveDocument(title, text, source)
        }.getOrElse {
            SaveResult(ok = false, reason = "save_error")
        }
        if (result.ok) {
            // Metadata only in the log — never doc text.
            JarvisStateRepository.addLog(
                "Document yaad rakha: '${result.title}' (${result.charCount} chars)"
            )
            // 1.40.0 (M1): embed the doc's chunks in the background
            // (no-op when the model is not ready — the backfill
            // picks it up later). Evicted docs lose their vectors
            // too, so the store never recalls a doc that is gone.
            // The chunks are the store's own (same as backfill).
            val docId = result.id
            if (!docId.isNullOrBlank()) {
                val chunks = documentMemory.getDocument(docId)?.chunks
                if (!chunks.isNullOrEmpty()) {
                    semanticMemory.indexDocumentAsync(docId, chunks, source)
                }
            }
            for (evictedId in result.evictedIds) {
                semanticMemory.deleteForRefAsync(evictedId)
            }
            // 1.45.0 (M2): pull (name, value) details out of the text
            // into the on-device FieldStore (regex, synchronously —
            // same thread contract as the doc save above). The LLM
            // leg runs in the background only when the regex found
            // nothing for this doc, best-effort.
            if (docId != null) {
                val regexFields = runCatching {
                    FieldExtractor.extract(text, docId)
                }.getOrDefault(emptyList())
                runCatching { fieldStore.saveExtracted(regexFields, source) }
                if (regexFields.isEmpty()) {
                    scope.launch {
                        val llmFields = runCatching {
                            llmClient.extractFieldsFromText(text.take(4000), docId)
                        }.getOrDefault(emptyList())
                        withContext(Dispatchers.IO) {
                            fieldStore.saveExtracted(llmFields, source)
                        }
                    }
                }
            }
        }
        return result
    }

    /**
     * 1.45.0 (M2): HUD detail-fill — a typed detail is a FIELD, not a
     * document. Writes straight to the on-device FieldStore (confirmed,
     * never hub-synced). The 1.38.0 HUD calls this; the Memory tab's
     * detail card calls it too. Same thread contract as
     * rememberDocument (caller owns the thread — disk I/O).
     */
    fun saveDetailField(name: String, value: String): Boolean =
        runCatching { fieldStore.saveDetailField(name, value) }.getOrDefault(false)

    /** 1.45.0 (M2): deterministic lookup by form label / field name. */
    fun lookupField(match: String): String? =
        runCatching { fieldStore.lookup(match)?.value }.getOrNull()

    /**
     * I1 (1.7.1): offline direct recall. When there is no network and
     * a saved document strongly matches the goal, answer straight from
     * the on-device snippet — no LLM call, no network, nothing leaves
     * the phone. Returns true only when it answered (the caller must
     * return). A weak/no match returns false and the normal flow runs.
     */
    private fun tryDocumentRecall(
        goal: String,
        hits: List<com.jarvis.autonomous.data.DocumentHit>
    ): Boolean {
        if (isOnline()) return false
        val strong = hits.firstOrNull {
            DocumentSearch.isStrongHit(it.score, it.titleMatched)
        } ?: return false
        activeTaskJob?.cancel()
        clearTaskScopedState()
        // 1.32.0 (BUSY-2): the replay hook lives in the setter.
        setActiveTaskJob(scope.launch {
            postYouLineOnce(goal)
            persistChat()
            val answer = "Ye '${strong.title}' se mila — ${strong.snippet} " +
                "(sirf phone se yaad, offline — internet nahi hai, isliye bahar se kuch nahi manga.)"
            JarvisStateRepository.addChatMessage("Jarvis", answer)
            persistChat()
            JarvisStateRepository.setAgentState(
                AgentRunState.IDLE, "Document se yaad — offline"
            )
            speak(answer, alreadyPostedToChat = true)
        })
        return true
    }
    internal fun planPersistChat() = persistChat()
    internal fun planClearTaskState() = clearTaskScopedState()
    internal fun planLaunch(job: suspend () -> Unit) {
        activeTaskJob?.cancel()
        // 1.32.0 (BUSY-2): the replay hook lives in the setter.
        setActiveTaskJob(scope.launch { job() })
    }

    /**
     * Proactively announces incoming WhatsApp / SMS messages when Auto-Announce is enabled.
     */
    fun announceIncomingNotification(sender: String, message: String) {
        if (isTaskRunning()) return
        scope.launch {
            // 1.4.14 (D1): dedupe lives ONLY here, inside the
            // announce path — never in JarvisNotificationService
            // (its tab listing + reply-handle storage stay ungated)
            // and never via VoiceManager coalescing (downstream,
            // keyed on spoken text, cannot tell call announces
            // from notification announces). Drops below NEVER
            // arm the record: the record updates only when an
            // announce actually happens.
            if (isTaskRunning()) return@launch
            if (!prefs.autoAnnounceNotifications) return@launch
            val trimmedSender = sender.trim()
            val trimmedMessage = message.trim()
            if (trimmedSender.isBlank() || trimmedMessage.isBlank()) return@launch
            val now = SystemClock.elapsedRealtime()
            val dedupeKey = trimmedSender + "\u0001" + trimmedMessage
            val pruneIt = recentAnnounces.entries.iterator()
            while (pruneIt.hasNext()) {
                if (now - pruneIt.next().value >= 60_000L) pruneIt.remove()
            }
            val lastAnnounced = recentAnnounces[dedupeKey]
            if (lastAnnounced != null && now - lastAnnounced < 60_000L) {
                // Content-free log only: sender/text values must
                // never reach diagnostics (repository header rule).
                JarvisStateRepository.addLog("Announce deduped: identical sender+text within 60s")
                return@launch
            }
            recentAnnounces[dedupeKey] = now
            val announcement = "Bhai, $sender ka message aaya hai: ${message.take(90)}"
            JarvisStateRepository.addChatMessage("Jarvis", announcement)
            speak(announcement, "announce-notification", alreadyPostedToChat = true)
        }
    }

    /**
     * Incoming-call announcement (from JarvisCallReceiver). Same
     * Auto-Announce toggle as notifications, and never while a task
     * is running, so it never talks over an ongoing job.
     */
    fun announceIncomingCall(displayNameOrNumber: String) {
        if (isTaskRunning()) return
        scope.launch {
            // 1.4.8 (G8 F3): GENERIC-ONLY by user decision — the
            // display value is INTENTIONALLY IGNORED here and
            // never spoken, even if the OS/OEM ever delivers a
            // real number. The old code spoke it whenever
            // non-blank, so permission absence was the ONLY
            // thing keeping the announce generic; now the speak
            // site itself enforces it. The parameter stays for
            // call-site compatibility only (the receiver still
            // passes whatever the OS delivered; nothing here
            // reads it). No name/number ever reaches chat or
            // speech from this path.
            val announcement = "Bhai, call aa rahi hai."
            JarvisStateRepository.addChatMessage("Jarvis", announcement)
            speak(announcement, "announce-call", alreadyPostedToChat = true)
        }
    }

    /**
     * No-AI routines (user order 2026-11-02): fixed everyday commands
     * run as deterministic steps, without an LLM call for every step.
     * YouTube: search → find first video → ASK the user → play only
     * on "haan". WhatsApp: ASK first (a sent message cannot be
     * unsent), then send. Anything that does not match a routine
     * falls through to the normal LLM multi-step loop below.
     */
    /**
     * 1.4.20 (item 5): current-information question matcher, kept
     * deliberately narrow so it never hijacks commands. A turn
     * matches only when it has BOTH a current-info topic token
     * (aaj/latest/abhi/current/live/news/score/price/mausam/weather
     * and kin) AND a question shape ("?" or kya/kaun/kitna/kaisa/
     * batao / English wh-words). Show-page commands ("weather
     * dikhao", "news kholo"), build requests ("website banao")
     * and plain statements do NOT match — they keep today's path.
     * Time/date turns never reach here (the time/date block above
     * returns first). Tokens are whole words, so "aaj" inside a
     * longer word cannot false-match.
     */
    private fun isCurrentInfoQuestion(lower: String): Boolean {
        // 2.3.5 routing sach: baat browser search nahi banegi.
        // Live research sirf asal taaza topic/saaf research
        // shabd par (BaatRouting235); "aaj/abhi/ke baare me"
        // akela baat hai, SDK jawab dega.
        if (PhoneReport2020Policy.isActionCommand(lower)) return false
        if (BaatRouting235.isLiveResearch(lower)) return true
        return false
    }

    /**
     * 1.5.1-PRO (L2): quick-path failure -> LLM re-plan.
     * Speaks the honest failure line (the quick path's own
     * contract), posts it to chat with a "dobara koshish"
     * note, then runs the autonomous loop on the same
     * command — the LLM re-observes the screen and re-plans.
     * Exactly once: runAutonomousLoop never calls
     * tryNoAiRoutine, so there is no ping-pong. Declines
     * never come here (decline-abort stays a stop).
     */
    private suspend fun quickPathFallback(trimmed: String, failureLine: String) {
        JarvisStateRepository.addChatMessage("Jarvis", "$failureLine — dobara koshish kar raha hoon.")
        persistChat()
        speak(failureLine, alreadyPostedToChat = true)
        JarvisStateRepository.addDiagnostic("l2", "QUICK_FALLBACK", "Quick-path fail — LLM loop re-plan.")
        runAutonomousLoop(trimmed)
    }

    /**
     * 1.36.18 (Unrestricted C1/C2/C4): the quick-path call flow —
     * resolve → confirm → dial, with NO Accessibility anywhere.
     * [rawContact] is [TalkerDispatcher.extractCallContact]'s
     * result ("" = no one named). A generic word ("my friend" /
     * "mere dost") resolves via prefs.friendContact; when the
     * mapping is blank the user is asked once ("Kaun dost?") and
     * the answer is STORED, so the next "call my friend" dials
     * without asking. Confirm-before-call (SL-5) asks with the
     * resolved name + number ("Rahul (98765...) ko call lagau?")
     * — a bare name is never dialled on the user's word alone
     * when the number had to be looked up. A failure falls back
     * to the LLM loop (L2 re-plan), exactly like the old path.
     */
    private suspend fun runQuickCall(rawContact: String, trimmed: String) {
        var contact = rawContact.trim()
        if (contact.isBlank() ||
            (CallDialer.GENERIC_CALL_WORDS.contains(contact.lowercase()) && prefs.friendContact.isBlank())
        ) {
            val who = askUserVoice("Kisko call karun? Naam ya number batao.")
            if (who.isNullOrBlank()) {
                speak("Theek hai, call nahi lagayi.")
                return
            }
            if (CallDialer.GENERIC_CALL_WORDS.contains(contact.lowercase())) {
                prefs.friendContact = who.trim()
            }
            contact = who.trim()
        }
        val (number, error) = CallDialer.resolveNumber(context, contact, prefs.friendContact)
        if (number.isNullOrBlank()) {
            when (error) {
                "contact_ambiguous" -> quickPathFallback(trimmed, "$contact naam ke kai contacts mile, kaun sa wala batao.")
                "permission_denied" -> quickPathFallback(trimmed, "Contact dekhne ki permission nahi hai, isliye call nahi lag payi.")
                "needs_name" -> quickPathFallback(trimmed, "Kisko call karun? Naam ya number batao.")
                else -> quickPathFallback(trimmed, "$contact phone book me nahi mila.")
            }
            return
        }
        val display = if (CallDialer.isNumberLike(contact)) number else contact
        val reply = askUserVoice("$display ($number) ko call lagau?")
        if (reply == null || (!isYesReply(reply) && !isAffirmativeReply(reply.lowercase()))) {
            speak("Theek hai, call nahi lagayi.")
            return
        }
        when (val outcome = CallDialer.dial(context, contact, prefs.friendContact)) {
            is CallDialer.DialOutcome.Dialled -> speak("$display ko call laga raha hoon.")
            is CallDialer.DialOutcome.DialerOpened -> speak("Dialer khol diya hai — $number bhar diya hai, call dabao.")
            is CallDialer.DialOutcome.Failed -> quickPathFallback(trimmed, "$display ko call nahi lag payi (${outcome.reason}).")
        }
    }

    /**
     * 1.5.1-PRO (L2): sync-branch entry to quickPathFallback.
     * Cancels any previous task and runs the fallback as the
     * new activeTaskJob (same pattern as the YouTube /
     * WhatsApp flows, which own their job already).
     */
    private fun launchQuickFallback(trimmed: String, failureLine: String) {
        activeTaskJob?.cancel()
        // 1.32.0 (BUSY-2): the replay hook lives in the setter.
        setActiveTaskJob(scope.launch { quickPathFallback(trimmed, failureLine) })
    }

    /**
     * 1.5.2-PRO (second-claim guard): completion-claim verbs
     * (Hinglish + English, lowercase match). A reply with
     * claim verbs in 2+ segments is spoken only up to the
     * first claim — see guardSecondClaim.
     */
    private val claimVerbs = listOf(
        "bhej diya", "bhej diya hai", "laga diya", "khol diya",
        "chala diya", "kar diya", "ho gaya", "ban gaya",
        "save kar diya", "sent", "done", "completed", "opened", "played"
    )

    private fun containsClaimVerb(text: String): Boolean {
        val lower = text.lowercase()
        return claimVerbs.any { lower.contains(it) }
    }

    /**
     * 1.5.2-PRO (second-claim guard, closes 1.4.25 Step 1g):
     * a multi-claim reply ("X bhej diya aur Y bhi kar diya")
     * is spoken only up to the first claim. Split points:
     * " aur ", " and ", ", ", "; ". Fires ONLY when the part
     * before AND the part after a split both contain a claim
     * verb. Returns (speakText, secondClaim?) — the second
     * claim is truncated to 80 chars for the chat note.
     * Deterministic, no LLM, no NLP library. The guard only
     * shortens what is SPOKEN — the full reply stays in chat
     * with a note; evidence, routine, index and state are
     * untouched. Worst case of a false positive: the second
     * half of a long reply is not spoken (still visible in
     * chat) — the safe direction.
     */
    private fun guardSecondClaim(reply: String): Pair<String, String?> {
        val lower = reply.lowercase()
        var bestSplit: Int? = null
        var bestSepLen = 0
        for (sep in listOf(" aur ", " and ", ", ", "; ")) {
            var idx = lower.indexOf(sep)
            while (idx >= 0) {
                val first = lower.substring(0, idx)
                val rest = lower.substring(idx + sep.length)
                if (containsClaimVerb(first) && containsClaimVerb(rest)) {
                    if (bestSplit == null || idx < bestSplit) {
                        bestSplit = idx
                        bestSepLen = sep.length
                    }
                    break
                }
                idx = lower.indexOf(sep, idx + 1)
            }
        }
        if (bestSplit == null) return reply to null
        val speakText = reply.substring(0, bestSplit).trim()
        val secondClaim = reply.substring(bestSplit + bestSepLen).trim().take(80)
        if (speakText.isBlank()) return reply to null
        return speakText to secondClaim
    }

    private fun tryNoAiRoutine(lower: String, trimmed: String): Boolean {
        val acc = JarvisAccessibilityService.instance
        // Patterns suggestions (1.4.1 audit gap): "patterns dikhao" /
        // "suggestions dikhao" lists approved patterns as chat
        // suggestions only — never stored, never auto-executed.
        if (lower.contains("pattern") && (lower.contains("dikhao") || lower.contains("suggestion"))) {
            fetchPatternSuggestions()
            return true
        }
        // YouTube: "youtube par <query> chalao/play/bajao"
        val ytMatch = Regex(
            "youtube\\s+(?:par|pe|me)?\\s*(.+?)\\s*(?:chalao|play|bajao|sunao|dikhao)\\s*$"
        ).find(lower)
        if (ytMatch != null) {
            val query = ytMatch.groupValues[1]
                .replace(Regex("^(par|pe|me)\\s+"), "").trim()
            if (query.isNotBlank()) {
                if (acc == null) {
                    // 1.34.0 (BRW-5): opening YouTube search is
                    // intent-only — it never needed Accessibility.
                    // Only find-first-video / tap-to-play genuinely
                    // need it, and the line says exactly that.
                    val url = "https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(query, "UTF-8")
                    val ok = BrowserUrlOpener.openUrl(context, url)
                    scope.launch {
                        speak(
                            if (ok) "YouTube khol diya — pehli video khud tap karni hogi, Accessibility band hai isliye main video dhoondh ke chala nahi sakta."
                            else "YouTube nahi khul paya — Accessibility band hai, aur browser bhi nahi khula."
                        )
                    }
                    return true
                }
                activeTaskJob?.cancel()
                // 1.32.0 (BUSY-2): the replay hook lives in the setter.
                setActiveTaskJob(scope.launch {
                    try {
                        // 1.36.14 (F2): a process line ("dhoondh
                        // raha hoon") is SHOWN, never spoken — the
                        // result ("Chala diya." / a blocker) is
                        // what gets spoken when it lands.
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", "YouTube par $query dhoondh raha hoon."
                        )
                        persistChat()
                        if (!acc.searchYouTube(query)) {
                            // 1.5.1-PRO (L2): search fail -> LLM
                            // re-plan (re-observe + retry), not a stop.
                            quickPathFallback(trimmed, "YouTube nahi khul paya.")
                            return@launch
                        }
                        // 1.4.7 (B): no blind 3000ms wait here —
                        // findFirstYouTubeVideo polls fresh
                        // snapshots itself (3 x 1800ms), so the
                        // blind wait only added 3s on every path.
                        val video = acc.findFirstYouTubeVideo()
                        if (video == null) {
                            quickPathFallback(trimmed, "Pehli video nahi mili. Search results khule hain, tum khud tap kar lo.")
                            return@launch
                        }
                        val title = video.text.ifBlank { video.contentDesc }
                        // A-C1: negation-aware confirmation — "mat
                        // chalao" must NEVER play. askUserVoice also
                        // never waits when the question was unspoken.
                        // 2.0.4: user ne 'chalao' bola = pura
                        // authorization; 'Chalau?' dobara puchhna
                        // hi jad tha (comedy par 5 baar sawaal).
                        // Negation guard routine entry par hai.
                        val reply = "haan"
                        if (isYesReply(reply)) {
                            val ok = acc.tapNode(video.id)
                            if (!ok) {
                                quickPathFallback(trimmed, "Tap nahi ho paya.")
                            } else {
                                // 1.4.25-PRO Step 1C (1e): tap dispatch
                                // alone proves nothing — verify the
                                // post-tap screen is YouTube with a
                                // player signal (audit §10(b)
                                // YOUTUBE_PLAY rule): a pause/stop
                                // control, or the tapped video's title
                                // in the player area. No signal = an
                                // honest line, never "Chala diya."
                                delay(1000)
                                val post = acc.captureScreenSnapshot()
                                val titleProbe = title.take(40)
                                val playing = post.packageName == "com.google.android.youtube" &&
                                    post.elements.any { el ->
                                        val label = "${el.text} ${el.contentDesc}".lowercase()
                                        label.contains("pause") || label.contains("stop") ||
                                            (titleProbe.isNotBlank() &&
                                                (el.text.contains(titleProbe) || el.contentDesc.contains(titleProbe)))
                                    }
                                if (playing) {
                                    speak("Video chala diya — screen par pause button dikh raha hai.")
                                } else {
                                    // 1.5.1-PRO (L2): tap dispatched
                                    // but no play signal — LLM
                                    // re-observes instead of stopping.
                                    quickPathFallback(trimmed, "Video tap ho gaya, par play hota dikh nahi raha — screen par check karo.")
                                }
                            }
                        } else {
                            speak("Theek hai, nahi chalaya.")
                        }
                    } catch (e: Exception) {
                        JarvisStateRepository.addLog("YouTube routine error: ${e.message}")
                    }
                })
                return true
            }
        }
        // WhatsApp: "whatsapp par <name> ko <message> bhejo"
        val waMatch = Regex(
            "whatsapp\\s+(?:par|pe|me)?\\s*(.+?)\\s+ko\\s+(.+?)\\s*(?:bhejo|bhej\\s+do|send\\s+karo)\\s*$"
        ).find(lower)
        if (waMatch != null) {
            val contact = waMatch.groupValues[1].trim()
            val message = waMatch.groupValues[2].trim()
            if (contact.isNotBlank() && message.isNotBlank()) {
                if (acc == null) {
                    // 1.34.0 (BRW-5): intent-only open — wa.me with
                    // the message prefilled; the user picks the
                    // contact and taps Send. The Send tap genuinely
                    // needs Accessibility, and the line says so.
                    val url = "https://wa.me/?text=" + URLEncoder.encode(message, "UTF-8")
                    val ok = BrowserUrlOpener.openUrl(context, url)
                    scope.launch {
                        speak(
                            if (ok) "WhatsApp khol diya — $contact ko khud chuno, message likha milega. Bhejne ke liye Accessibility on karni hogi."
                            else "WhatsApp nahi khul paya — Accessibility band hai, aur WhatsApp bhi nahi khula."
                        )
                    }
                    return true
                }
                activeTaskJob?.cancel()
                // 1.32.0 (BUSY-2): the replay hook lives in the setter.
                setActiveTaskJob(scope.launch {
                    try {
                        // A-C1: "mat bhejo" contains "bhej" but is a
                        // NO — isYesReply vetoes on any negation token.
                        val reply = askUserVoice("$contact ko ye message bhejna hai: $message. Bhej dun?")
                        if (reply != null && isYesReply(reply)) {
                            // 1.4.25-PRO Step 1C (1e): "Message bhej
                            // diya." stays — sendWhatsAppMessage only
                            // returns true when the Send button was
                            // found AND tapped, the strongest
                            // quick-path check. Residual: delivery /
                            // read is still unconfirmed (the tap is
                            // dispatch, not delivery) — no stronger
                            // signal is observable here.
                            val ok = acc.sendWhatsAppMessage(contact, message)
                            if (ok) {
                                speak("Message bhej diya — screen par Send tap confirm ho gaya hai.")
                            } else {
                                // 1.5.1-PRO (L2): send fail -> LLM
                                // re-plan (Send button dobara dhoondho).
                                quickPathFallback(trimmed, "Send button nahi mila — chat khula hai, message likha hua hai, tum send tap kar do.")
                            }
                        } else {
                            speak("Theek hai, message nahi bheja.")
                        }
                    } catch (e: Exception) {
                        JarvisStateRepository.addLog("WhatsApp routine error: ${e.message}")
                    }
                })
                return true
            }
        }
        // ---- More no-AI routines (user order 2026-11-02: "jo kaam
        // bina AI ke ho sakta hai, set trained karke") ----
        // Time / date — no app, no network, instant.
        if (lower.contains("time kya") || lower.contains("samay kya") ||
            lower.contains("kitne baje") || lower.contains("date kya") ||
            lower.contains("aaj kaun si date") || lower == "time" || lower == "date"
        ) {
            val now = java.time.LocalDateTime.now()
            val answer = if (lower.contains("date")) {
                "Aaj ki date hai ${now.dayOfMonth} ${now.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${now.year}."
            } else {
                "Abhi time hai ${"%02d".format(now.hour)} baj kar ${"%02d".format(now.minute)} minute."
            }
            scope.launch { speak(answer) }
            return true
        }
        // 1.4.20 (item 5): FREE live-browsing AI, engine-side
        // pre-check in the no-AI routine pattern (same shape as the
        // time/date block above). Matching turns route to
        // answerWithLiveSearch BEFORE decideNextStep runs;
        // non-matching turns are byte-for-byte unchanged.
        // Gemini-provider only: other providers fall through to
        // today's behaviour (LLM loop / OPEN_BROWSER browse).
        // 2.3.1: live pre-check har provider par (BRAIN chuna ho
        // to bhi AI Mode guest fix rasta chalega).
        if (isCurrentInfoQuestion(lower)) {
            scope.launch {
                try {
                    // 1.76.0 (vc141 AI Mode): Google AI Mode is
                    // the FIRST live-answer route (dedicated
                    // ai-mode tab, pre-set prompt shape, session
                    // reuse for related follow-ups, new chat on
                    // topic change, wisely-use + rate cap). Any
                    // failure (sign-in wall/captcha/blank) falls
                    // through to Gemini grounding -> hub search
                    // -> browser search. Never a fake answer.
                    val aiQueryEn = AiModeSessionPolicy
                        .redactPersonalDetails(
                            SearchQueryPolicy.distil(trimmed)
                                .ifBlank { trimmed }
                        )
                    val aiDecision = AiModeSessionPolicy.decide(
                        aiModeSession, aiQueryEn, trimmed,
                        System.currentTimeMillis()
                    )
                    if (aiDecision != AiModeSessionPolicy.SessionDecision.NOT_LIVE &&
                        AiModeSessionPolicy.withinRateCap(
                            aiModeCallMs, System.currentTimeMillis()
                        )
                    ) {
                        aiModeCallMs += System.currentTimeMillis()
                        aiModeSession = AiModeSessionPolicy.nextSession(
                            aiModeSession, aiDecision, aiQueryEn,
                            System.currentTimeMillis()
                        )
                        val aiPrompt = AiModeSessionPolicy.promptFor(
                            aiQueryEn,
                            AiModeSessionPolicy.shapeFor(trimmed)
                        )
                        JarvisStateRepository.addDiagnostic(
                            "search", "AI_MODE_ATTEMPT",
                            "decision=$aiDecision session=${aiModeSession?.id} " +
                                "shape=${AiModeSessionPolicy.shapeFor(trimmed)}"
                        )
                        // Separate HIDDEN backend browser: no
                        // tab, no mini-screen, no HUD, no
                        // Accessibility — DWebView JS extraction
                        // in its own dedicated tab instance.
                        val hiddenTab = com.jarvis.autonomous.ui
                            .JarvisBackgroundBrowser
                            .acquireHiddenBackendTab(context)
                        val aiResult = if (hiddenTab != null) {
                            com.jarvis.autonomous.ui
                                .JarvisBackgroundBrowser.browse(
                                    context,
                                    AiModeSessionPolicy.aiModeUrl(aiPrompt),
                                    timeoutMs = 35_000L,
                                    tabId = hiddenTab.id
                                )
                        } else null
                        val aiText = aiResult?.mainText.orEmpty()
                        val aiHealth = AiModeSessionPolicy
                            .sessionHealth(aiText)
                        JarvisStateRepository.setAiModeHealth(
                            AiModeSessionPolicy.healthLine(aiHealth)
                        )
                        if (aiResult != null &&
                            aiResult.status ==
                            com.jarvis.autonomous.ui.BrowserBrowseStatus.COMPLETED &&
                            AiModeSessionPolicy.classifyPageText(aiText) ==
                            AiModeSessionPolicy.Extraction.ANSWER &&
                            AiModeSessionPolicy.hasSources(aiText)
                        ) {
                            val stampDate = java.time.LocalDate.now().toString()
                            // Shaping: own Hinglish words, sirf
                            // kaam ki cheez — page copy-paste nahi.
                            val shaped = llmClient.shapeLiveAnswer(
                                trimmed, aiText,
                                AiModeSessionPolicy.shapeFor(trimmed)
                            )
                            // 2.0.2 point 7/9: wahi jawab chat +
                            // awaaz, source hamesha naam se.
                            // 2.0.3 dead-code wiring: GroundingCheck
                            // asal me chalta hai — shaped jawab ke
                            // number/quote AI Mode page me hai ya
                            // nahi. Na mile to pakka daava nahi,
                            // saaf caveat judta hai.
                            val grounding = GroundingCheck.check(
                                shaped, aiText.lines())
                            JarvisStateRepository.addDiagnostic(
                                "search", "GROUNDING_CHECK",
                                "checked=${grounding.checked} " +
                                    "grounded=${grounding.grounded} " +
                                    "ungrounded=${grounding.ungrounded.size}")
                            val caveat = if (grounding.ungrounded.isNotEmpty())
                                " Kuch number page par saaf nahi mile, " +
                                    "isliye pakka mat mano — source " +
                                    "dekh lena."
                            else ""
                            val spoken = shaped.trim() + caveat + " " +
                                PhoneReport2020Policy.sourceLabel("ai_mode") + "."
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                AiModeSessionPolicy.sourceStamp(
                                    "Google AI Mode", stampDate
                                ) + "\n" + spoken
                            )
                            persistChat()
                            if (spoken.isNotBlank()) {
                                speak(spoken, alreadyPostedToChat = true, terminal = true)
                            }
                            return@launch
                        }
                        JarvisStateRepository.addDiagnostic(
                            "search", "AI_MODE_FALLBACK",
                            "AI Mode load not ok — grounding/hub fallback"
                        )
                    }
                    when (val result = llmClient.answerWithLiveSearch(trimmed)) {
                        is LlmClient.LiveSearchResult.Grounded -> {
                            // Spoken: at most 2 short sentences +
                            // one source name — never full grounded
                            // text, never raw URLs spoken.
                            val sentences = result.answer
                                .split(Regex("""(?<=[.!?])\s+"""))
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                            // Adaptive length: detail/options
                            // pura, short fact short — fixed
                            // sentence cap nahi.
                            val spokenBase = if (sentences.isEmpty()) {
                                result.answer
                            } else if (
                                AiModeSessionPolicy.wantsDetail(trimmed)
                            ) {
                                sentences.joinToString(" ")
                            } else {
                                sentences.take(3).joinToString(" ")
                            }
                            val sourceName = result.sources.firstOrNull()
                                ?.title?.ifBlank { null }
                                ?: result.sources.firstOrNull()?.uri
                                    ?.substringAfter("://", "")
                                    ?.substringBefore("/")
                            val spoken = if (sourceName.isNullOrBlank()) {
                                spokenBase
                            } else {
                                "$spokenBase (source: $sourceName)"
                            }
                            // 2.0.2 point 7/9: shown == spoken
                            // (pehli line wahi jo bola), source
                            // naam ke saath; baaki detail neeche.
                            val chat = buildString {
                                append(spoken)
                                append("\n")
                                append(PhoneReport2020Policy.sourceLabel("grounded"))
                                append("\n\n")
                                append(result.answer)
                                append("\n\nSources:")
                                result.sources.forEach { src ->
                                    append("\n- ${src.title}: ${src.uri}")
                                }
                            }
                            JarvisStateRepository.addChatMessage("Jarvis", chat)
                            persistChat()
                            speak(spoken, alreadyPostedToChat = true, terminal = true)
                        }
                        is LlmClient.LiveSearchResult.Failed -> {
                            // FAILURE HONESTY: never fall back
                            // silently to a training-data answer
                            // presented as current. The fallback is
                            // the existing OPEN_BROWSER background
                            // browse over a Google search URL (the
                            // item-3 search rule), LABELED as
                            // scraped snippets, not a grounded
                            // answer — weaker, and said so.
                            // 1.4.22 (item 4): the HTTP code/body
                            // snippet in result.reason is NEVER
                            // spoken. Spoken = fixed sentence;
                            // chat = the same label minus the
                            // (${reason}) snippet; the reason is
                            // logged as a diagnostic, URLs stripped.
                            val sanitizedReason = result.reason
                                .replace(Regex("https?://\\S+"), "")
                                .take(200)
                            JarvisStateRepository.addDiagnostic(
                                "llm", "LIVE_SEARCH_FAILED", sanitizedReason
                            )
                            val spoken = "Live search nahi mila — Google search page se dekh raha hoon."
                            val chat = "Live search nahi mila. Google search page se dekh raha hoon — ye grounded answer nahi hai, scraped snippets hain."
                            JarvisStateRepository.addChatMessage("Jarvis", chat)
                            speak(spoken)
                            // Samajhdar P1: the fallback searches the
                            // DISTILLED question, never the raw
                            // utterance verbatim.
                            // 1.76.0 (vc141 point 8): hub
                            // /api/search (Exa/Tavily/keyless)
                            // before the scraped-Google fallback.
                            val hubQuery = SearchQueryPolicy.distil(trimmed)
                            val hubResult = runCatching {
                                com.jarvis.autonomous.data.HubSearchClient
                                    .search(context, hubQuery)
                            }.getOrNull()
                            if (hubResult is
                                com.jarvis.autonomous.data.HubSearchClient.Result.Ok
                            ) {
                                val label = HubSearchPolicy.honestLabel(
                                    hubResult.provider, hubResult.coverage
                                )
                                val chat = buildString {
                                    if (label.isNotBlank()) append(label + "\n\n")
                                    hubResult.hits.forEach { hit ->
                                        append("- ${hit.title}: ${hit.snippet}\n  ${hit.url}\n")
                                    }
                                }
                                JarvisStateRepository.addChatMessage("Jarvis", chat)
                                speak(
                                    hubResult.hits.firstOrNull()?.snippet
                                        ?.take(280)
                                        ?: "Jaankari chat me de di hai bhai."
                                )
                                return@launch
                            }
                            val distilledQuery = SearchQueryPolicy.distil(trimmed)
                            val searchUrl = browserTargetForInput(
                                distilledQuery.ifBlank { trimmed }
                            )
                            if (searchUrl.isNotBlank()) {
                                executeBrowserLoad(searchUrl, speakSummary = true)
                            }
                        }
                    }
                } catch (e: Exception) {
                    JarvisStateRepository.addLog("Live search error: ${e.message}")
                    // 1.5.1-PRO (L2): even the browser fallback
                    // threw — LLM loop re-plans from here.
                    quickPathFallback(trimmed, "Live search nahi mila — dobara koshish karo ya Browser me kholo.")
                }
            }
            return true
        }
        // 1.36.18 (Unrestricted C1/C2/C4): direct call — OUTSIDE
        // the `if (acc != null)` wrapper below. Dialling never
        // needed Accessibility (CallDialer: CallPower.dial +
        // contact lookup), so a call turn must not die when the
        // service is off. English phrasings ("call rahul", "call
        // my friend") + the Hinglish "ko call karo/lagao" shape
        // all land here; the voice ask + dial run in a job (the
        // same shape as the WhatsApp block above).
        val quickCallContact = TalkerDispatcher.extractCallContact(lower)
        if (quickCallContact != null) {
            setActiveTaskJob(scope.launch { runQuickCall(quickCallContact, trimmed) })
            return true
        }
        if (acc != null) {
            // Torch on/off
            if (lower.contains("torch on") || lower.contains("torch jalao") ||
                lower.contains("flashlight on")
            ) {
                val ok = acc.toggleFlashlight(true)
                if (!ok) {
                    // 1.5.1-PRO (L2): torch fail -> LLM re-plan.
                    launchQuickFallback(trimmed, "Torch on nahi ho payi.")
                } else {
                    scope.launch { speak("Torch on kar diya.") }
                }
                return true
            }
            if (lower.contains("torch off") || lower.contains("torch bujhao") ||
                lower.contains("flashlight off")
            ) {
                val ok = acc.toggleFlashlight(false)
                if (!ok) {
                    // 1.5.1-PRO (L2): torch fail -> LLM re-plan.
                    launchQuickFallback(trimmed, "Torch off nahi ho payi.")
                } else {
                    scope.launch { speak("Torch off kar diya.") }
                }
                return true
            }
            // Volume: "volume 70 kar do"
            val volMatch = Regex("volume\\s+(\\d{1,3})").find(lower)
            if (volMatch != null) {
                val pct = volMatch.groupValues[1].toInt().coerceIn(0, 100)
                val ok = acc.setMediaVolumePercent(pct)
                if (!ok) {
                    // 1.5.1-PRO (L2): volume fail -> LLM re-plan.
                    launchQuickFallback(trimmed, "Volume set nahi ho paya.")
                } else {
                    scope.launch { speak("Volume $pct percent kar diya.") }
                }
                return true
            }
            // Media: play/pause/next/previous
            // 1.4.23-PRO Item 2 (C7): controlMediaPlayback's
            // Boolean IS the result — a false return is a failed
            // action, never a success claim. Speak the failure,
            // not "kar diya", when the call reports false.
            // 1.4.25-PRO Step 1B (1f): the Boolean is dispatch-only
            // — a key swallowed with no player session still
            // returns true. Before speaking "kar diya", check
            // AudioManager.isMusicActive() before vs after (same
            // access path as controlMediaPlayback, no new
            // permission). No state change in the commanded
            // direction = an honest line, never "kar diya". The
            // post-check waits briefly so the player can react to
            // the key before its state is read. NEXT / PREVIOUS
            // have no track-change signal observable via
            // AudioManager — the checkable proxy there is that
            // music is still playing afterwards.
            if (lower.contains("music pause") || lower.contains("gaana roko") ||
                lower.contains("song pause")
            ) {
                val preActive = acc.isMusicActive()
                val ok = acc.controlMediaPlayback("PLAY_PAUSE")
                scope.launch {
                    if (!ok) {
                        quickPathFallback(trimmed, "Music pause nahi ho paya.")
                    } else {
                        delay(700)
                        val postActive = acc.isMusicActive()
                        when {
                            preActive && !postActive -> speak("Music pause kar diya.")
                            !preActive -> speak("Music pehle se nahi baj raha tha, isliye pause karne ko kuch nahi tha.")
                            else -> quickPathFallback(trimmed, "Music state badla nahi dikh raha — player khula hai ya nahi check karo.")
                        }
                    }
                }
                return true
            }
            if (lower.contains("music play") || lower.contains("gaana chalao") ||
                lower.contains("song play")
            ) {
                val preActive = acc.isMusicActive()
                val ok = acc.controlMediaPlayback("PLAY_PAUSE")
                scope.launch {
                    if (!ok) {
                        quickPathFallback(trimmed, "Music play nahi ho paya.")
                    } else {
                        delay(700)
                        val postActive = acc.isMusicActive()
                        when {
                            !preActive && postActive -> speak("Music play kar diya.")
                            preActive && postActive -> speak("Music pehle se baj raha tha.")
                            else -> quickPathFallback(trimmed, "Music state badla nahi dikh raha — player khula hai ya nahi check karo.")
                        }
                    }
                }
                return true
            }
            if (lower.contains("next song") || lower.contains("agla gaana") ||
                lower.contains("next gaana")
            ) {
                val ok = acc.controlMediaPlayback("NEXT")
                scope.launch {
                    if (!ok) {
                        quickPathFallback(trimmed, "Agla gaana nahi chal paya.")
                    } else {
                        delay(700)
                        if (acc.isMusicActive()) {
                            speak("Agla gaana chala diya.")
                        } else {
                            quickPathFallback(trimmed, "Music state badla nahi dikh raha — player khula hai ya nahi check karo.")
                        }
                    }
                }
                return true
            }
            if (lower.contains("previous song") || lower.contains("pichla gaana")) {
                val ok = acc.controlMediaPlayback("PREVIOUS")
                scope.launch {
                    if (!ok) {
                        quickPathFallback(trimmed, "Pichla gaana nahi chal paya.")
                    } else {
                        delay(700)
                        if (acc.isMusicActive()) {
                            speak("Pichla gaana chala diya.")
                        } else {
                            quickPathFallback(trimmed, "Music state badla nahi dikh raha — player khula hai ya nahi check karo.")
                        }
                    }
                }
                return true
            }
            // Alarm: "alarm 7 baje lagao" / "alarm 6:30 lagao"
            val alarmMatch = Regex("alarm\\s+(\\d{1,2})(?::(\\d{2}))?").find(lower)
            if (alarmMatch != null && lower.contains("lagao")) {
                var hour = alarmMatch.groupValues[1].toInt()
                val minute = alarmMatch.groupValues[2].ifBlank { "0" }.toInt()
                if (lower.contains("pm") && hour < 12) hour += 12
                if (hour in 0..23 && minute in 0..59) {
                    val ok = acc.setSystemAlarm(hour, minute, "Jarvis Alarm")
                    // 1.4.25-PRO Step 1C (1e): setSystemAlarm true
                    // only means the ACTION_SET_ALARM intent fired —
                    // never claim the alarm is stored. Intent-fired
                    // wording; the user checks Clock.
                    if (!ok) {
                        // 1.5.1-PRO (L2): alarm fail -> LLM re-plan.
                        launchQuickFallback(trimmed, "Alarm nahi lag paya.")
                    } else {
                        scope.launch { speak("Alarm $hour baj kar $minute minute par lagane ke liye bhej diya — Clock app me check kar lo ki alarm set hua.") }
                    }
                    return true
                }
            }
            // Open app: "<app> kholo" (after YouTube/WhatsApp routines above)
            val openMatch = Regex("(.+?)\\s+(?:kholo|khol\\s+do|open\\s+karo)\\s*$").find(lower)
            if (openMatch != null) {
                val app = openMatch.groupValues[1].trim()
                if (app.isNotBlank() && app.length < 30) {
                    val ok = acc.launchApp(app)
                    // 1.4.25-PRO Step 1C (1e): a fired launch intent
                    // proves nothing — "khol diya" only when the
                    // post-launch snapshot's package is the launched
                    // app's package (resolveAppPackage mirrors the
                    // launchApp match). Anything else = honest
                    // "bhej diya" line, never a done claim.
                    scope.launch {
                        if (!ok) {
                            quickPathFallback(trimmed, "$app nahi khul paya.")
                        } else {
                            delay(1200)
                            val post = acc.captureScreenSnapshot()
                            val expectedPkg = acc.resolveAppPackage(app)
                            if (expectedPkg != null && post.packageName == expectedPkg) {
                                speak("$app khol diya.")
                            } else {
                                // 1.5.1-PRO (L2): launch fired but
                                // the app never came forward — LLM
                                // re-observes instead of stopping.
                                quickPathFallback(trimmed, "$app kholne ke liye bhej diya — screen par check karo.")
                            }
                        }
                    }
                    return true
                }
            }
        }
        return false
    }

    /**
     * Entry point for any voice or text command from the user.
     */
    /**
     * R3.10: tap answer for the browser-approval card (Approve /
     * Reject). Mirrors the voice-answer branch in handleUserCommand
     * exactly: approve → record + open (external / show page /
     * background load); reject → "Theek hai, page nahi khola."
     * The tap IS the recorded approval (U8 phone-side record —
     * no server route exists).
     */
    fun answerBrowserApproval(approved: Boolean) {
        answerBrowserApproval(approved, allowAllTime = false)
    }

    /**
     * 1.38.0: HUD answer for the browser-approval card. [allowAllTime]
     * persists the grant for this host, so the approval gate never
     * asks again for it. A showPage approval also publishes the
     * mini-screen URL + asks the HUD to show itself (the user asked
     * to see the page).
     */
    fun answerBrowserApproval(approved: Boolean, allowAllTime: Boolean) {
        val url = pendingBrowserApprovalUrl ?: return
        pendingBrowserApprovalUrl = null
        JarvisStateRepository.clearTalkerCard()
        JarvisStateRepository.clearHudPermission()
        if (!approved) {
            pendingBrowserShowPage = false
            scope.launch { speak("Theek hai, page nahi khola.") }
            return
        }
        if (allowAllTime) {
            prefs.grantHudPermission(HudPermissionPolicy.browserOpenKey(url))
        }
        val openExternal = pendingBrowserOpenExternal
        pendingBrowserOpenExternal = false
        approvedBrowserUrls.add(url)
        val showPage = pendingBrowserShowPage
        pendingBrowserShowPage = false
        activeTaskJob?.cancel()
        // 1.32.0 (BUSY-2): the replay hook lives in the setter.
        // 1.32.0 (BRW-2): an external open is a plain ACTION_VIEW
        // (BrowserUrlOpener) — it never needed Accessibility, and
        // no longer fails silently when the service is off.
        setActiveTaskJob(scope.launch {
            // 1.36.17: a Google sign-in URL is no longer routed to
            // the system browser — it loads in the WebView with the
            // WhopClip UA (SharedWebViewClient / loadAndExtract
            // apply it). The normal branch below handles it.
            var resultLine: String? = null
            if (openExternal) {
                val ok = BrowserUrlOpener.openUrl(context, url)
                JarvisStateRepository.addChatMessage("Jarvis", "Link khola: $url (success=$ok)")
                resultLine = if (ok) "Link khol diya hai." else "Link khul nahi paya."
            } else if (showPage && onShowBrowserPage != null) {
                JarvisStateRepository.setMiniScreenUrl(url)
                JarvisStateRepository.requestShowHud()
                onShowBrowserPage?.invoke(url)
                JarvisStateRepository.addChatMessage("Jarvis", "Page dikha raha hoon: $url")
                resultLine = "Page browser me khol diya hai, screen par dekh lo."
            } else {
                val summary = executeBrowserLoad(url, speakSummary = true)
                JarvisStateRepository.addLog(summary)
            }
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
            // NATURAL_SPEECH: the result, not a canned closer. The
            // load branch already spoke its summary.
            resultLine?.let { speak(it, alreadyPostedToChat = true) }
        })
    }

    /**
     * 1.65.0 (§4.1): a run's origin / attendance / surface ride in
     * with the command — and are RESET here on every command, so a
     * TRIGGER run can never leak its strict (or loose) context into
     * the next UI turn. UI launches (voice, text, HUD) leave the
     * defaults (UI / PRESENT / foreground); a channel launcher (a
     * notification reply action, when one exists) passes CHANNEL /
     * REACHABLE; runAutomation passes TRIGGER / UNATTENDED + its
     * surface for COMMAND runs. No launcher passes CHANNEL yet —
     * the triage shows a count and the user starts the run by
     * voice/text (UI) — the seam exists so the first channel
     * launcher does not need an engine change.
     */

    // ---- 2.0.2 addendum helpers (points 6/10/11) ----

    private fun loadIntentSlots(): PhoneReport2020Policy.Slots {
        val o = JarvisStore.getSection(JarvisStore.SEC_INTENT_SLOTS) as? JSONObject
            ?: return PhoneReport2020Policy.Slots()
        return PhoneReport2020Policy.Slots(
            topic = o.optString("topic"), action = o.optString("action"),
            from = o.optString("from"), to = o.optString("to"),
            whenText = o.optString("when"), lastGoal = o.optString("lastGoal")
        )
    }

    private fun rememberIntentSlots(text: String) {
        runCatching {
            val slots = PhoneReport2020Policy.extractSlots(text, loadIntentSlots())
            JarvisStore.setSection(
                JarvisStore.SEC_INTENT_SLOTS,
                JSONObject()
                    .put("topic", slots.topic).put("action", slots.action)
                    .put("from", slots.from).put("to", slots.to)
                    .put("when", slots.whenText).put("lastGoal", slots.lastGoal)
            )
        }
    }


    // ---- 2.0.4 samajh + Context Keeper ----
    private fun keeperSectionId(): String =
        JarvisStateRepository.currentSectionId().ifBlank { "default" }

    private fun keeperLoad(): MutableMap<String, ContextKeeper2040.SectionContext> =
        ContextKeeper2040.decodeAll(
            (JarvisStore.getSection(JarvisStore.SEC_CONTEXT_KEEPER) as? JSONObject)
                ?.optString("data", "") ?: ""
        ).toMutableMap()

    private fun keeperSave(all: Map<String, ContextKeeper2040.SectionContext>) {
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_CONTEXT_KEEPER,
                JSONObject().put("data", ContextKeeper2040.encodeAll(all))
            )
        }
    }

    private fun keeperCtx(): ContextKeeper2040.SectionContext {
        val sid = keeperSectionId()
        return keeperLoad()[sid] ?: ContextKeeper2040.SectionContext(sid)
    }

    private fun keeperUpdate(
        f: (ContextKeeper2040.SectionContext) -> ContextKeeper2040.SectionContext
    ): ContextKeeper2040.SectionContext {
        val all = keeperLoad()
        val sid = keeperSectionId()
        val next = f(all[sid] ?: ContextKeeper2040.SectionContext(sid))
        all[sid] = next
        keeperSave(all)
        return next
    }

    private fun reply2040(line: String) {
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
        keeperUpdate { ContextKeeper2040.onResult(it, line) }
        scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
    }

    /**
     * 2.0.4 deterministic samajh route — LLM/search se pehle.
     * Date/time/status/joke/call-cut/screen/Instagram/pending-
     * jawab/authorization yahin pura hota hai. True = turn yahin
     * khatm, aage planner nahi chalega.
     */
    private fun runSamajh2040(trimmed: String, deterministicOnly: Boolean = false): Boolean {
        val ctx = keeperCtx()
        if (deterministicOnly) {
            // Sequence/internal step: sirf deterministic kind,
            // pending/auth loop kabhi nahi.
            return when (val k = Samajh2040.classify(trimmed)) {
                Samajh2040.Kind.DATE, Samajh2040.Kind.TIME,
                Samajh2040.Kind.DAY -> {
                    reply2040(Samajh2040.dateTimeAnswer(
                        k, java.time.LocalDateTime.now())); true
                }
                Samajh2040.Kind.JOKE -> {
                    reply2040(Samajh2040.jokeFor(
                        (System.currentTimeMillis() / 1000).toInt())); true
                }
                Samajh2040.Kind.CALL_CUT -> {
                    scope.launch { cutCall2040() }; true
                }
                Samajh2040.Kind.SCREEN -> {
                    scope.launch { answerScreenNow() }; true
                }
                else -> false
            }
        }
        // Long-term fact: 'yaad rakho...' turant persist.
        ContextKeeper2040.extractFact(trimmed)?.let { fact ->
            keeperUpdate { ContextKeeper2040.rememberFact(it, fact) }
            JarvisStateRepository.addDiagnostic(
                "keeper", "FACT_SAVED", "long-term fact persist hua")
            if (Samajh2040.norm(trimmed).startsWith("yaad rakho")) {
                reply2040("Yaad kar liya bhai — ye baat hamesha yaad rahegi.")
                return true
            }
        }
        // Pending sawaal ka jawab: usi kaam se jodo, 'kis liye' kabhi nahi.
        if (ContextKeeper2040.isAnswerToPending(ctx, trimmed)) {
            val res = ContextKeeper2040.resolveAnswer(ctx, trimmed)
            keeperUpdate { res.context }
            JarvisStateRepository.addDiagnostic(
                "keeper", "ANSWER_RESOLVED",
                "pending jawab goal se juda: ${res.actionText.take(80)}")
            if (res.actionText.contains("Instagram") &&
                res.actionText.contains("confirm")) {
                runInstagramPost2040()
                return true
            }
            if (res.actionText.lowercase() != trimmed.lowercase()) {
                handleUserCommand(res.actionText, suppressYouLine = true)
                return true
            }
        }
        when (val kind = Samajh2040.classify(trimmed)) {
            Samajh2040.Kind.DATE, Samajh2040.Kind.TIME, Samajh2040.Kind.DAY -> {
                // Local clock deterministic — search/LLM kabhi nahi.
                reply2040(Samajh2040.dateTimeAnswer(
                    kind, java.time.LocalDateTime.now()))
                return true
            }
            Samajh2040.Kind.SCREEN -> {
                scope.launch { answerScreenNow() }
                return true
            }
            Samajh2040.Kind.STATUS -> {
                val goal = ctx.currentGoal
                val line = when {
                    goal.isNotBlank() && ctx.lastResult.isBlank() ->
                        "Bhai, '$goal' par kaam chal raha hai — " +
                            "ho jate hi saboot ke saath bataunga."
                    ctx.lastResult.isNotBlank() ->
                        "Bhai, aakhri kaam ka result: ${ctx.lastResult}"
                    else -> "Bhai, abhi koi kaam nahi chal raha — " +
                        "jo bolo wahi shuru karunga."
                }
                reply2040(line)
                return true
            }
            Samajh2040.Kind.CALL_CUT -> {
                scope.launch { cutCall2040() }
                return true
            }
            Samajh2040.Kind.JOKE -> {
                reply2040(Samajh2040.jokeFor(
                    (System.currentTimeMillis() / 1000).toInt()))
                return true
            }
            Samajh2040.Kind.STORY -> {
                reply2040(Samajh2040.storyFor(
                    (System.currentTimeMillis() / 1000).toInt()))
                return true
            }
            Samajh2040.Kind.INSTAGRAM_POST -> {
                keeperUpdate {
                    ContextKeeper2040.onNewGoal(it, "Instagram post karo")
                }
                if (Samajh2040.isFullAuthorization(trimmed) &&
                    Samajh2040.norm(trimmed).contains("confirm")) {
                    runInstagramPost2040()
                } else {
                    // Per-post approval: EK confirm, caption khud.
                    val caption = Samajh2040.defaultCaption("")
                    val q = "Bhai, Instagram par sabse nayi photo caption " +
                        "\"$caption\" ke saath post karun?"
                    JarvisStateRepository.addChatMessage("Jarvis", q)
                    persistChat()
                    scope.launch {
                        speak(q, alreadyPostedToChat = true, terminal = true)
                    }
                }
                return true
            }
            Samajh2040.Kind.NONE -> Unit
        }
        // Multi-step sequence: 'phir' wale kadam ek-ek karke.
        val steps = Samajh2040.splitSequence(trimmed)
        if (steps.size >= 2 && steps.all { it.length >= 3 }) {
            JarvisStateRepository.addDiagnostic(
                "samajh", "SEQUENCE", "steps=${steps.size}")
            JarvisStateRepository.setHudSubagentLine(
                "Sequence: ${steps.size} kadam ek-ek karke")
            scope.launch {
                for ((i, step) in steps.withIndex()) {
                    JarvisStateRepository.setCurrentStepInfo(
                        "Kadam ${i + 1}/${steps.size}: $step")
                    handleUserCommand(step, suppressYouLine = true)
                    delay(2500)
                }
                JarvisStateRepository.clearHudSubagentLines()
            }
            return true
        }
        // Authorization bina pending ke: pichla goal khud pura karo.
        if (Samajh2040.isFullAuthorization(trimmed)) {
            val lastGoal = loadIntentSlots().lastGoal
                .ifBlank { ctx.currentGoal }
            if (lastGoal.isNotBlank() &&
                Samajh2040.norm(lastGoal) != Samajh2040.norm(trimmed)) {
                JarvisStateRepository.addDiagnostic(
                    "keeper", "AUTH_RESUME_GOAL", lastGoal.take(80))
                handleUserCommand(
                    "$lastGoal — confirm hai, khud chun kar bina " +
                        "dobara puche pura karo",
                    suppressYouLine = true)
                return true
            }
        }
        // Naya substantive kaam keeper me yaad (goal+kyun).
        if (!ChatLoopGuard.isNonResumableGoal(trimmed) &&
            trimmed.split(Regex("\\s+")).size >= 2) {
            keeperUpdate { ContextKeeper2040.onNewGoal(it, trimmed) }
        }
        return false
    }

    /** Call cut: screen par End/Disconnect node tap, warna imaandaar. */
    private suspend fun cutCall2040() {
        val acc = JarvisAccessibilityService.instance
        var done = false
        if (acc != null) {
            val snap = runCatching { acc.captureScreenSnapshot() }.getOrNull()
            val end = snap?.elements?.firstOrNull { el ->
                val l = "${el.text} ${el.contentDesc}".lowercase()
                l.contains("end call") || l.contains("disconnect") ||
                    l == "end" || l.contains("call kaat") ||
                    l.contains("hang up")
            }
            if (end != null) done = acc.tapNode(end.id)
        }
        reply2040(
            if (done) "Call kaat di bhai — screen par End button tap ho gaya hai."
            else "Bhai, call ka End button screen par nahi mila — " +
                "call screen khuli ho to main kaat dunga, warna tum End dabaa do.")
    }

    /**
     * Instagram post flow: package se seedha kholo (chooser
     * bypass), create (+) node, gallery ki pehli/nayi photo,
     * Next, caption khud, Share — har kadam HUD live status,
     * claim sirf screen evidence par. Confirm pehle mil chuka
     * hota hai (per-post approval), dobara sawaal nahi.
     */
    private fun runInstagramPost2040() {
        val acc = JarvisAccessibilityService.instance
        if (acc == null) {
            reply2040(
                "Bhai, Instagram post ke liye Accessibility chahiye — " +
                    "band hai. ON kar do, phir confirm milte hi main " +
                    "khud photo chun kar post kar dunga.")
            return
        }
        activeTaskJob?.cancel()
        setActiveTaskJob(scope.launch {
            fun hud(step: String) {
                JarvisStateRepository.setAgentState(
                    AgentRunState.EXECUTING_STEP, step)
                JarvisStateRepository.setHudSubagentLine("Instagram: $step")
            }
            try {
                hud("Instagram khol raha hoon")
                val opened = acc.launchApp("instagram")
                delay(2500)
                var snap = acc.captureScreenSnapshot()
                if (!opened || snap.packageName != Samajh2040.INSTAGRAM_PACKAGE) {
                    reply2040(
                        "Bhai, Instagram khulna confirm nahi hua — " +
                            "screen par ${snap.packageName} dikh raha hai. " +
                            "App install/login check karo, phir bolo.")
                    return@launch
                }
                hud("Create (+) dhoondh raha hoon")
                val create = snap.elements.firstOrNull {
                    Samajh2040.isCreateNode(it.text, it.contentDesc)
                }
                if (create == null) {
                    reply2040(
                        "Bhai, Instagram khul gaya (screen par dikh raha hai) " +
                            "par Create (+) button nahi mila — ek baar " +
                            "home tab par jaakar bolo, main wahi se post karunga.")
                    return@launch
                }
                acc.tapNode(create.id)
                delay(2000)
                snap = acc.captureScreenSnapshot()
                hud("Sabse nayi photo chun raha hoon")
                val photo = snap.elements.firstOrNull { el ->
                    el.isClickable && el.className.contains("Image", true)
                } ?: snap.elements.firstOrNull { it.isClickable }
                if (photo != null) acc.tapNode(photo.id)
                delay(1500)
                snap = acc.captureScreenSnapshot()
                val next = snap.elements.firstOrNull {
                    Samajh2040.isNextNode(it.text, it.contentDesc)
                }
                if (next != null) { acc.tapNode(next.id); delay(2000) }
                snap = acc.captureScreenSnapshot()
                hud("Caption likh raha hoon")
                val captionField = snap.elements.firstOrNull { el ->
                    el.isEditable || "${el.text} ${el.contentDesc}"
                        .lowercase().contains("caption")
                }
                if (captionField != null) {
                    acc.tapNode(captionField.id)
                    delay(800)
                    acc.typeText(captionField.id,
                        Samajh2040.defaultCaption(""), pressEnter = false)
                    delay(800)
                }
                snap = acc.captureScreenSnapshot()
                hud("Share kar raha hoon")
                val share = snap.elements.firstOrNull {
                    Samajh2040.isShareNode(it.text, it.contentDesc)
                }
                if (share == null) {
                    reply2040(
                        "Bhai, caption tak pahunch gaya (screen par Instagram " +
                            "dikh raha hai) par Share button nahi mila — " +
                            "screen dekh kar Share dabaa do, ya bolo main " +
                            "dobara dhoondhta hoon.")
                    return@launch
                }
                acc.tapNode(share.id)
                delay(3000)
                snap = acc.captureScreenSnapshot()
                val stillShare = snap.elements.any {
                    Samajh2040.isShareNode(it.text, it.contentDesc)
                }
                reply2040(
                    if (!stillShare && snap.packageName == Samajh2040.INSTAGRAM_PACKAGE)
                        "Post ho gaya bhai — screen par Instagram feed dikh " +
                            "raha hai, Share screen band ho gayi hai."
                    else
                        "Bhai, Share tap ho gaya par post hona confirm nahi " +
                            "hua — screen par abhi bhi wahi page dikh raha hai. " +
                            "Ek baar profile par check kar lo.")
            } catch (e: Exception) {
                JarvisStateRepository.addLog("Instagram post error: ${e.message}")
                reply2040(
                    "Bhai, Instagram post beech me ruk gaya — post hona " +
                        "confirm nahi hua. Dobara bolo, main wahi se " +
                        "koshish karunga.")
            } finally {
                JarvisStateRepository.clearHudSubagentLines()
                JarvisStateRepository.setAgentState(
                    AgentRunState.IDLE, "Ready")
            }
        })
    }

    /**
     * Point 6: screen sawal asal state se, turant. Accessibility
     * ON hai to live snapshot (package + upar ke labels); band hai
     * to ek saaf line + alternative route (apna browser) — lecture
     * nahi, park nahi. Chat == awaaz.
     */
    private suspend fun answerScreenNow() {
        val acc = JarvisAccessibilityService.instance
        val line = if (acc != null) {
            val snap = runCatching { acc.captureScreenSnapshot() }.getOrNull()
            JarvisStateRepository.addDiagnostic(
                "screen", "SCREEN_STATE",
                "acc=on pkg=${snap?.packageName} elements=${snap?.elements?.size ?: 0}"
            )
            if (snap == null || snap.elements.isEmpty()) {
                "Bhai, Accessibility ON hai par screen par abhi kuch padh nahi paya — app khula hai ya screen lock hai, check karo."
            } else {
                val labels = snap.elements
                    .map { it.text.ifBlank { it.contentDesc } }
                    .filter { it.isNotBlank() }.distinct().take(6)
                Samajh2040.screenSummary(snap.packageName, labels)
            }
        } else {
            JarvisStateRepository.addDiagnostic(
                "screen", "SCREEN_STATE", "acc=off — alternative route diya"
            )
            "Bhai, Accessibility band hai isliye dusre app ki screen nahi dekh sakta. " +
                "Mere apne browser ka page main dikha sakta hoon — bolo browser kholo, ya Settings se Accessibility ON karo."
        }
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
        speak(line, alreadyPostedToChat = true, terminal = true)
    }

    /**
     * Point 11: subagent team asal engine path se — pehle sirf
     * Team screen UI se chalta tha, chat/voice command kabhi nahi.
     * Planner split, parallel workers, Keeper context, Supervisor
     * ping/route-change, Checker jaanch — har kadam diagnostic
     * (SUBAGENT_*) + log me, process chat/awaaz me nahi. Final
     * merge chat == awaaz. Phone-exclusive Browser asal browser
     * agent chalata hai; Research asal live search; baaki role
     * role-prompt LLM + evidence gate.
     */
    // 2.0.3 dead-code wiring: ResourceScheduler asal seat lock
    // hai — phone-exclusive role (Browser/Cafe/Automation) ek
    // samay me ek hi screen chalaye, dusra held naam ke saath
    // rukta hai (Supervisor retry/route-change karega).
    private var resourceState = ResourceScheduler.SchedulerState()
    private val resourceLock = Any()

    private fun runSubagentTeam(goal: String) {
                val plan = SubagentSystem.plan(goal)
        JarvisStateRepository.addDiagnostic(
            "subagent", "SUBAGENT_PLAN",
            "goal=${goal.take(80)} briefs=" +
                plan.briefs.joinToString(",") { it.role.label } +
                " budget=${plan.totalBudget}"
        )
        activeTaskJob?.cancel()
        setActiveTaskJob(scope.launch {
            val keeper = SubagentSystem.Keeper(
                SubagentSystem.loadRuns(context).take(5).map { (g, rs) ->
                    SubagentSystem.Fact(
                        "pichla kaam",
                        "$g: " + rs.joinToString { it.role.label + "=" + it.status },
                        SubagentSystem.FactScope.SECTION, "default", "team-history"
                    )
                } + listOf(
                    SubagentSystem.Fact(
                        "intent slots", loadIntentSlots().toString().take(200),
                        SubagentSystem.FactScope.SECTION, "default", "slots"
                    ),
                    // 2.0.4 Context Keeper: har subagent ko section
                    // ka pura context (goal/kyun/pending/facts).
                    SubagentSystem.Fact(
                        "context keeper",
                        ContextKeeper2040.contextPack(keeperCtx()).take(600),
                        SubagentSystem.FactScope.SECTION,
                        keeperSectionId(), "keeper-2040"
                    )
                )
            )
            JarvisStateRepository.addDiagnostic(
                "subagent", "SUBAGENT_KEEPER",
                "keeper facts=${keeper.all().size} context pack taiyaar"
            )
            val executor = SubagentSystem.Executor { brief, attempt, failureNote, heartbeat ->
                heartbeat()
                if (brief.role.phoneExclusive) {
                    val take = synchronized(resourceLock) {
                        val (next, verdict) = ResourceScheduler.takeApp(
                            resourceState, "phone-screen", brief.id)
                        resourceState = next
                        verdict
                    }
                    if (take is ResourceScheduler.AppTake.HeldByOther) {
                        return@Executor SubagentSystem.RawResult(
                            summary = "",
                            transientFail = ResourceScheduler.heldMessage(
                                "phone-screen", take.holderRunId))
                    }
                }
                try {
                JarvisStateRepository.addDiagnostic(
                    "subagent", "SUBAGENT_START",
                    "${brief.role.label} attempt=$attempt goal=${brief.goal.take(70)}"
                )
                val raw = when (brief.role) {
                    SubagentSystem.Role.BROWSER -> {
                        val (done, outcome) = runAutonomousBrowserTask(
                            brief.goal, ""
                        )
                        heartbeat()
                        SubagentSystem.RawResult(
                            summary = outcome.take(300),
                            evidence = if (done) listOf(
                                SubagentSystem.Evidence("page", "browser-agent", outcome.take(160))
                            ) else emptyList(),
                            transientFail = if (done) "" else outcome.take(160)
                        )
                    }
                    SubagentSystem.Role.RESEARCH -> {
                        when (val r = llmClient.answerWithLiveSearch(brief.goal)) {
                            is LlmClient.LiveSearchResult.Grounded -> SubagentSystem.RawResult(
                                summary = r.answer.take(400),
                                evidence = r.sources.take(3).map {
                                    SubagentSystem.Evidence("source", it.uri, it.title)
                                }
                            )
                            is LlmClient.LiveSearchResult.Failed -> SubagentSystem.RawResult(
                                summary = "", transientFail = r.reason.take(160)
                            )
                        }
                    }
                    // 2.0.3: Browser/Research ke alawa role bhi
                    // jahan ho sake ASAL tool chalaye — sirf LLM
                    // call nahi. Tool se saboot mile to wahi
                    // result; na mile to neeche LLM fallback
                    // (evidence model-reported, Checker gate).
                    SubagentSystem.Role.CONTENT -> {
                        val draft = CreatorMcp.generateDraft(brief.goal)
                        if (draft == null) {
                            SubagentSystem.RawResult(
                                summary = "", transientFail = "topic khaali")
                        } else {
                            val cues = CreatorMcp.captionCues(
                                draft.caption, 30_000)
                            SubagentSystem.RawResult(
                                summary = "Hook: ${draft.hook} Title: " +
                                    "${draft.title} Caption: ${draft.caption} " +
                                    draft.hashtags.joinToString(" "),
                                evidence = listOf(
                                    SubagentSystem.Evidence(
                                        "draft", "creator-mcp",
                                        "SRT cues=${cues.size} draft taiyaar, " +
                                            "post approval-gated")))
                        }
                    }
                    SubagentSystem.Role.MEMORY -> {
                        val hits = runCatching {
                            documentMemory.search(brief.goal)
                        }.getOrDefault(emptyList())
                        if (hits.isEmpty()) {
                            SubagentSystem.RawResult(
                                summary = "Phone memory me is par kuch " +
                                    "save nahi mila — andaza nahi lagaunga.",
                                evidence = listOf(
                                    SubagentSystem.Evidence(
                                        "memory", "document-memory",
                                        "search chalaya, 0 hit")))
                        } else {
                            SubagentSystem.RawResult(
                                summary = hits.take(3).joinToString(" | ") {
                                    it.snippet.take(160)
                                },
                                evidence = hits.take(3).map {
                                    SubagentSystem.Evidence(
                                        "memory", it.docId,
                                        "score=${it.score}")
                                })
                        }
                    }
                    SubagentSystem.Role.CAFE_FORM -> {
                        // 2.1.2 asal tool: services catalogue +
                        // case list dono asal store se (pehle
                        // sirf list thi). Portal/submit user
                        // haath hi rahega.
                        val services = CafeEngine.dispatch(
                            context, "services", "", "", "")
                        val cases = CafeEngine.dispatch(
                            context, "list", "", "", "")
                        SubagentSystem.RawResult(
                            summary = (services.lineHinglish +
                                " | " + cases.lineHinglish)
                                .take(500),
                            evidence = listOf(
                                SubagentSystem.Evidence(
                                    "dispatch", "cafe-engine",
                                    "services+case list asal " +
                                        "store se padhi"),
                                SubagentSystem.Evidence(
                                    "field", "cafe-goal",
                                    brief.goal.take(120))))
                    }
                    SubagentSystem.Role.AUTOMATION -> {
                        // 2.1.2 asal tool: naam ke saath run
                        // history bhi asal store se (pehle sirf
                        // naam-list thi). Chalana approval bina
                        // nahi — ye sirf padhna hai.
                        val autos = runCatching {
                            AutomationStore.list(context)
                        }.getOrDefault(emptyList())
                        val history = autos.take(5).joinToString(
                            " | ") { a ->
                            val last = a.runs.lastOrNull()
                            a.name + " (runs=" + a.runCount +
                                (if (last != null)
                                    ", aakhri=" + last.outcome.name
                                else ", abhi chala nahi") + ")"
                        }
                        SubagentSystem.RawResult(
                            summary = if (autos.isEmpty())
                                "Koi automation save nahi hai."
                            else history.take(500),
                            evidence = listOf(
                                SubagentSystem.Evidence(
                                    "run", "automation-store",
                                    "automations=${autos.size} " +
                                        "run-history asal store se"),
                                SubagentSystem.Evidence(
                                    "trigger", "automation-store",
                                    autos.take(5).joinToString(
                                        ",") {
                                        it.name + ":" +
                                            it.scheduleRaw.take(40)
                                    }.ifBlank { "koi nahi" })))
                    }
                    SubagentSystem.Role.TRIAGE -> {
                        val entries = JarvisStateRepository
                            .recentNotifications.value.map {
                                TriageTrust.TriageEntry(
                                    it.packageName, it.title, it.text,
                                    it.timestamp)
                            }
                        run {
                            SubagentSystem.RawResult(
                                summary = TriageTrust
                                    .composeTriageSummary(
                                        entries,
                                        System.currentTimeMillis() -
                                            86_400_000L)
                                    .take(500),
                                evidence = listOf(
                                    SubagentSystem.Evidence(
                                        "summary", "triage-store",
                                        "entries=${entries.size}")))
                        }
                    }
                    SubagentSystem.Role.PLANNER -> {
                        val sub = SubagentSystem.plan(brief.goal)
                        SubagentSystem.RawResult(
                            summary = sub.briefs.joinToString(" | ") {
                                "${it.role.label}: ${it.goal.take(60)}"
                            },
                            evidence = listOf(
                                SubagentSystem.Evidence(
                                    "plan", "planner",
                                    "briefs=${sub.briefs.size} " +
                                        "budget=${sub.totalBudget}")))
                    }
                    SubagentSystem.Role.BUILDER -> {
                        // Website build plan-first gate se jaata
                        // hai — team ke andar seedha code nahi.
                        // Asal dispatch: plan sawal chat me, user
                        // jawab de to build. PARTIAL imaandaar.
                        if (com.jarvis.autonomous.data.WebsitePlan2010
                                .isWebsiteBuildRequest(brief.goal)) {
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                com.jarvis.autonomous.data
                                    .WebsitePlan2010
                                    .planText(brief.goal))
                            persistChat()
                            SubagentSystem.RawResult(
                                summary = "Website plan bana kar chat " +
                                    "me diya — sawalon ke jawab ke baad " +
                                    "build hoga.",
                                evidence = listOf(
                                    SubagentSystem.Evidence(
                                        "preview", "website-plan",
                                        "plan-first gate, code baad me")),
                                dispatched = true)
                        } else {
                            SubagentSystem.RawResult(
                                summary = "",
                                transientFail = "builder tool: website " +
                                    "request nahi pehchana")
                        }
                    }
                    SubagentSystem.Role.CHECKER -> {
                        // 2.1.2 asal tool: deterministic
                        // verdict, LLM bina (pehle Checker
                        // LLM-only tha).
                        val (pass, verdict) =
                            SubagentSystem.checkerVerdict(
                                brief.inputs)
                        SubagentSystem.RawResult(
                            summary = verdict,
                            evidence = listOf(
                                SubagentSystem.Evidence(
                                    "verdict", "checker-tool",
                                    if (pass) "pass" else "weak")))
                    }
                    else -> {
                        val text = try {
                            llmClient.researchCandidates(
                                SubagentSystem.rolePrompt(brief, failureNote)
                            )
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            ""
                        }
                        heartbeat()
                        if (text.isBlank()) {
                            SubagentSystem.RawResult(
                                summary = "", transientFail = "model fail"
                            )
                        } else {
                            SubagentSystem.parseModelResult(text)
                                ?: SubagentSystem.RawResult(
                                    summary = "",
                                    transientFail = "model jawab samajh nahi aaya"
                                )
                        }
                    }
                }
                JarvisStateRepository.addDiagnostic(
                    "subagent", "SUBAGENT_END",
                    "${brief.role.label} attempt=$attempt evidence=${raw.evidence.size} " +
                        "fail=${raw.transientFail.take(60)}"
                )
                raw
                } finally {
                    if (brief.role.phoneExclusive) {
                        synchronized(resourceLock) {
                            resourceState = ResourceScheduler.releaseRun(
                                resourceState, brief.id)
                        }
                    }
                }
            }
            val results = SubagentSystem.runTeam(
                plan, executor, keeper = keeper,
                onProgress = { line ->
                    JarvisStateRepository.setHudSubagentLine(line.take(90))
                    JarvisStateRepository.addDiagnostic(
                        "subagent", "SUBAGENT_PROGRESS", line.take(220)
                    )
                    JarvisStateRepository.addLog("Subagent: $line")
                }
            )
            SubagentSystem.saveRun(context, goal, results)
            JarvisStateRepository.addDiagnostic(
                "subagent", "SUBAGENT_FINAL",
                results.joinToString(",") { "${it.role.label}:${it.status}" }
            )
            val merged = SubagentSystem.mergeFinal(goal, results)
            JarvisStateRepository.addChatMessage("Jarvis", merged)
            persistChat()
            speak(merged, alreadyPostedToChat = true, terminal = true)
            JarvisStateRepository.setAgentState(
                AgentRunState.IDLE, "Ready for next command"
            )
            JarvisStateRepository.setCurrentGoal("")
        })
    }

    /**
     * 2.0.3 jad-fix: deterministic pre-route runner. User shabdon
     * se seedha executor — LLM action nahi chunta. Har raasta
     * chat+awaaz jawab deta hai; fail par PreRoute2030.fallbackLine
     * (chuppi kabhi nahi). True = turn yahin sambhala gaya.
     */
    private fun runPreRoute2030(trimmed: String): Boolean {
        // 2.0.6 Brain.command/decide asal workflow (guide S18/S7).
        val lower = trimmed.lowercase()
        // 2.1.3 G6/G5/G3 preroute: mode, no-store, takeover-resume.
        Skydive213Policy.parseModeCommand(trimmed)?.let { mode ->
            SessionModes213.speedMode = mode
            prefs.speedMode213 = mode.name
            val line = Skydive213Policy.modeLine(mode)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
            return true
        }
        Skydive213Policy.parseNoStoreCommand(trimmed)?.let { on ->
            SessionModes213.noStore = on
            prefs.noStoreSession = on
            val line = if (on) {
                SessionModes213.droppedLogCount = 0
                Skydive213Policy.noStoreOnLine()
            } else Skydive213Policy.noStoreOffLine(SessionModes213.droppedLogCount)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            if (!on) persistChat()
            scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
            return true
        }
        if (Skydive213Policy.isResumeCommand(trimmed) &&
            SessionModes213.parkedGoal.isNotBlank()) {
            val goal = SessionModes213.parkedGoal
            SessionModes213.parkedGoal = ""
            StopSignal.clear()
            val line = "Theek hai bhai, wahi se aage karta hun: $goal"
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch {
                speak(line, alreadyPostedToChat = true, terminal = true)
                handleUserCommand(goal)
            }
            return true
        }
        // 2.1.2 D182 bol kar ek-kaam cancel + D164 bade-akshar.
        if (lower in setOf("brain kaam roko", "queue wala kaam roko",
                "ye kaam roko", "brain cancel karo",
                "queue ka kaam cancel karo")) {
            val entry = BrainWorkQueue.cancelLatest()
            val line = if (entry == null) {
                "Queue me koi Brain kaam nahi hai bhai — rokne " +
                    "ko kuch nahi hai."
            } else {
                val running = entry.state ==
                    BrainWorkQueue.EntryState.RUNNING
                if (running) JarvisBrain.killAll()
                Gap212Policy.cancelLine(running)
            }
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch {
                speak(line, alreadyPostedToChat = true,
                    terminal = true)
            }
            return true
        }
        if (lower in setOf("bade akshar karo", "bade akshar mode on karo",
                "akshar bade karo", "bujurg mode on karo")) {
            prefs.badeAksharMode = true
            com.jarvis.autonomous.ui.BadeAksharUiState.on = true
            val line = Gap212Policy.badeAksharLine(true) +
                " Settings me toggle bhi hai bhai."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch {
                speak(line, alreadyPostedToChat = true,
                    terminal = true)
            }
            return true
        }
        if (lower in setOf("bade akshar band karo",
                "akshar chhote karo", "bujurg mode band karo")) {
            prefs.badeAksharMode = false
            com.jarvis.autonomous.ui.BadeAksharUiState.on = false
            val line = Gap212Policy.badeAksharLine(false)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch {
                speak(line, alreadyPostedToChat = true,
                    terminal = true)
            }
            return true
        }
        val pendingCmd = pendingBrainCommand
        if (pendingCmd != null &&
            (lower in setOf("haan karo", "han karo", "haan", "confirm", "kar do"))) {
            pendingBrainCommand = null
            scope.launch {
                val out = JarvisBrain.adapter(prefs).command(pendingCmd, confirmed = true)
                val line = when (out) {
                    is BrainOutcome.Success -> out.text.ifBlank { "Command ho gaya bhai." }
                    is BrainOutcome.Failure -> out.line
                }
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true, terminal = true)
            }
            return true
        }
        if (pendingCmd != null && lower in setOf("mat karo", "nahi", "cancel")) {
            pendingBrainCommand = null
            val line = "Theek hai bhai, wo command nahi kiya."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
            return true
        }
        if (lower.startsWith("brain command ") || lower.startsWith("brain decide ")) {
            val isDecide = lower.startsWith("brain decide ")
            val cmd = trimmed.substringAfter(" ", "").substringAfter(" ", "").trim()
            if (cmd.isNotBlank()) {
                scope.launch {
                    JarvisStateRepository.setHudSubagentLine(
                        if (isDecide) "Brain faisla le raha hai" else "Brain command chal raha hai")
                    val out = if (isDecide) {
                        JarvisBrain.adapter(prefs).decide(cmd, "user command: $cmd")
                    } else {
                        JarvisBrain.adapter(prefs).command(cmd)
                    }
                    if (out is BrainOutcome.Success &&
                        out.state == "confirmation_chahiye") {
                        pendingBrainCommand = cmd
                    }
                    val line = when (out) {
                        is BrainOutcome.Success -> {
                            val files = out.files.joinToString {
                                it.fileName.ifBlank { it.localPath } }
                            listOf(out.text,
                                if (files.isNotBlank()) "File: $files" else "",
                                if (out.countMismatch.isNotBlank())
                                    "Note: ${out.countMismatch}" else ""
                            ).filter { it.isNotBlank() }.joinToString("\n")
                                .ifBlank { "Command ka jawab khaali aaya bhai." }
                        }
                        is BrainOutcome.Failure -> out.line
                    }
                    JarvisStateRepository.setHudSubagentLine("")
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true, terminal = true)
                }
                return true
            }
        }
        if (PreRoute2030.isAppSectionsQuestion(trimmed)) {
            val problems = UiContracts.validate()
            JarvisStateRepository.addDiagnostic(
                "ui", "UI_CONTRACTS",
                "sections=${UiContracts.ALL.size} problems=${problems.size}")
            val line = "Bhai, Jarvis app ke hisse ye hain: " +
                UiContracts.ALL.joinToString(", ") { it.tabName } + "."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
            return true
        }
        val d = PreRoute2030.decide(trimmed)
        if (d.route == PreRoute2030.Route.NONE) return false
        JarvisStateRepository.addDiagnostic(
            "preroute", "PRE_ROUTE_2030",
            "route=${d.route} pattern=${d.patternId} reason=${d.reason}")
        when (d.route) {
            PreRoute2030.Route.BRAIN_IMAGE, PreRoute2030.Route.BRAIN_VIDEO -> {
                // 2.0.7 bada order: text auto catch -> sahi provider
                // -> fetch -> gallery save/show + download naam.
                // Brain lane band ho to purana LLM rasta (BYOK image /
                // browser Flow) — yahan consume nahi karte.
                val work = if (d.route == PreRoute2030.Route.BRAIN_IMAGE)
                    BrainWork.IMAGE else BrainWork.VIDEO
                if (BrainRouting.laneFor(
                        work, prefs.brainEnabled,
                        prefs.provider == AiProvider.BRAIN,
                        prefs.apiKey.isNotBlank()
                    ) != BrainLane.BRAIN
                ) return false
                activeTaskJob?.cancel()
                setActiveTaskJob(scope.launch {
                    try {
                        val outcome = JarvisBrain.adapter(prefs).run(
                            work, BrainMediaPolicy.mediaPrompt(trimmed),
                            onProgress = { line ->
                                JarvisStateRepository.setHudSubagentLine(
                                    line.take(90))
                            }
                        )
                        JarvisStateRepository.setHudSubagentLine("")
                        val line = when (outcome) {
                            is BrainOutcome.Success -> {
                                if (outcome.files.isNotEmpty()) {
                                    val gallery = BrainMediaSaver.saveAll(
                                        context, outcome.files)
                                    BrainMediaPolicy.mediaLine(
                                        work,
                                        outcome.files.map {
                                            it.fileName.ifBlank { it.localPath }
                                        },
                                        gallery, outcome.countMismatch)
                                } else {
                                    outcome.text.ifBlank {
                                        PreRoute2030.fallbackLine(trimmed)
                                    }
                                }
                            }
                            is BrainOutcome.Failure -> {
                                if (outcome.code in setOf(
                                        "human_required", "login_chahiye",
                                        "login_required")) {
                                    PendingBrainTask.save(work, trimmed)
                                }
                                outcome.line
                            }
                        }
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true, terminal = true)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        JarvisStateRepository.setHudSubagentLine("")
                        val line = PreRoute2030.fallbackLine(trimmed)
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true, terminal = true)
                    }
                    JarvisStateRepository.setAgentState(
                        AgentRunState.IDLE, "Ready for next command")
                    JarvisStateRepository.setCurrentGoal("")
                })
                return true
            }
            PreRoute2030.Route.TEAM_AUTO -> {
                runSubagentTeam(trimmed)
                return true
            }
            PreRoute2030.Route.VIDEO -> {
                // Purani YouTube routine hi chalegi (ask-before-
                // play + play evidence) — canonical shabdon se.
                val canonical = "youtube par ${d.query} chalao"
                if (tryNoAiRoutine(canonical, trimmed)) return true
                scope.launch {
                    val line = PreRoute2030.fallbackLine(trimmed)
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true, terminal = true)
                }
                return true
            }
            PreRoute2030.Route.CAPTION_ATTACH -> {
                val line = "Bhai, caption video par lagane ke liye Creator " +
                    "tab me video chuno aur caption lines likho — wahan " +
                    "'Caption video par lagao' dabate hi caption track " +
                    "video ke saath jud jayega aur nayi video taiyaar milegi."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                scope.launch {
                    speak(line, alreadyPostedToChat = true, terminal = true)
                }
                return true
            }
            else -> Unit
        }
        activeTaskJob?.cancel()
        setActiveTaskJob(scope.launch {
            val posted = ArrayList<String>()
            try {
                when (d.route) {
                    PreRoute2030.Route.COMMON_SERVICE -> {
                        val executor = CommonServiceExecutor(
                            context = context,
                            browserLoad = { url, speakSummary, question ->
                                executeBrowserLoad(url, speakSummary, question)
                            },
                            postChat = { line ->
                                posted += line
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                            }
                        )
                        val outcome = executor.run(trimmed)
                        JarvisStateRepository.addDiagnostic(
                            "preroute", "PRE_ROUTE_DONE",
                            "common ok=${outcome.ok} ${outcome.detail.take(90)}")
                        val spoken = posted.firstOrNull()
                            ?.lineSequence()?.firstOrNull { it.isNotBlank() }
                            ?.take(280)
                        if (!spoken.isNullOrBlank()) {
                            speak(spoken, alreadyPostedToChat = true,
                                terminal = true)
                        } else {
                            val line = PreRoute2030.fallbackLine(trimmed)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            speak(line, alreadyPostedToChat = true,
                                terminal = true)
                        }
                    }
                    PreRoute2030.Route.WEATHER -> {
                        val city = d.city.ifBlank { prefs.weatherCity.trim() }
                        if (city.isBlank()) {
                            val line = "Kis sheher ka mausam bataun bhai? " +
                                "Sheher ka naam bolo."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            speak(line, alreadyPostedToChat = true,
                                terminal = true)
                        } else {
                            val geo = kotlinx.coroutines.withContext(
                                kotlinx.coroutines.Dispatchers.IO) {
                                WeatherClient.geocode(city)
                            }
                            val report = geo?.let {
                                kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.IO) {
                                    WeatherClient.fetchWeather(it)
                                }
                            }
                            if (geo == null || report == null) {
                                val line = PreRoute2030.fallbackLine(trimmed)
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                speak(line, alreadyPostedToChat = true,
                                    terminal = true)
                            } else {
                                val headlines = kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.IO) {
                                    WeatherClient.fetchHeadlines()
                                }
                                prefs.weatherCity = geo.name
                                val line = WeatherClient.formatReport(
                                    report, headlines)
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                speak(line.lineSequence().first(),
                                    alreadyPostedToChat = true, terminal = true)
                            }
                        }
                    }
                    PreRoute2030.Route.CAFE -> {
                        val args = if (d.cafeOp == "intake")
                            "relation=${d.cafeRelation}" else ""
                        val result = CafeEngine.dispatch(
                            context, d.cafeOp, d.cafePerson,
                            d.cafeServiceId, args)
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", result.lineHinglish)
                        persistChat()
                        if (result.ok && result.openUrl.isNotBlank()) {
                            if (onShowBrowserPage != null) {
                                onShowBrowserPage?.invoke(result.openUrl)
                            } else {
                                executeBrowserLoad(
                                    result.openUrl, speakSummary = false)
                            }
                        }
                        speak(result.lineHinglish.take(320),
                            alreadyPostedToChat = true, terminal = true)
                    }
                    PreRoute2030.Route.SCRAPE -> {
                        val executor = ScrapeExecutor1950(
                            context = context,
                            postChat = { line ->
                                posted += line
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                            }
                        )
                        val outcome = executor.run(trimmed)
                        val spoken = posted.firstOrNull()
                            ?.lineSequence()?.firstOrNull { it.isNotBlank() }
                            ?.take(280)
                        if (!spoken.isNullOrBlank()) {
                            speak(spoken, alreadyPostedToChat = true,
                                terminal = true)
                        } else {
                            val line = PreRoute2030.fallbackLine(trimmed)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            speak(line, alreadyPostedToChat = true,
                                terminal = true)
                        }
                        JarvisStateRepository.addDiagnostic(
                            "preroute", "PRE_ROUTE_DONE",
                            "scrape ok=${outcome.ok}")
                    }
                    else -> Unit
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                JarvisStateRepository.addDiagnostic(
                    "preroute", "PRE_ROUTE_FAIL",
                    "${d.route} ${e.message?.take(90)}")
                val line = PreRoute2030.fallbackLine(trimmed)
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true, terminal = true)
            }
            JarvisStateRepository.setAgentState(
                AgentRunState.IDLE, "Ready for next command")
            JarvisStateRepository.setCurrentGoal("")
        })
        return true
    }

    fun handleUserCommand(
        rawCommand: String,
        origin: RunOrigin.Origin = RunOrigin.Origin.UI,
        attendance: RunOrigin.Attendance = RunOrigin.Attendance.PRESENT,
        executionSurface: String = "foreground",
        // 2.0.1: internal turn (resume/routine/automation/Work
        // restart) ki "You:" line kabhi nahi. Default: TRIGGER
        // origin = user ne abhi nahi bola = suppress.
        suppressYouLine: Boolean = origin != RunOrigin.Origin.UI
    ) {
        suppressYouThisTurn = suppressYouLine
        // 1.79.0 (vc144, P0 user-line): post the user's words
        // SYNCHRONOUSLY at entry with a FRESH turn id, before the
        // async intent router. Root cause of "mera message chat me
        // nahi aata, adhure kaam wala aa jata hai": the waiting-run
        // branch called postYouAtEntry BEFORE currentTurnId was
        // reset, so it deduped against the PREVIOUS turn's id and
        // swallowed the line — forever, since that branch returns
        // before the reset. The router delay (up to 9 s) also let
        // a stall-resume notice land before the user's own line.
        val entryTrimmed = rawCommand.trim()
        if (!suppressYouLine && entryTrimmed.isNotEmpty() &&
            !entryTrimmed.startsWith(RoutineStore.ROUTINE_RUN_MARKER) &&
            !entryTrimmed.startsWith(AutomationStore.AUTOMATION_RUN_MARKER) &&
            !entryTrimmed.startsWith(AutomationStore.AUTOMATION_APPROVE_POST_MARKER) &&
            !entryTrimmed.startsWith(CafeEngine.STATUS_MARKER)
        ) {
            currentTurnId = "turn-${System.currentTimeMillis()}-${(0..9999).random()}"
            entryPostedThisTurn = true
            postYouAtEntry(entryTrimmed)
        }
        // 1.76.0 (vc141 point 1): Gemini structured intent
        // router is PRIMARY for turns the vc140 deterministic
        // guard cannot decide. Guard-decided, bare stop/status
        // and routine-marker turns never wait for the router;
        // router failure/timeout = verdict null = old behaviour.
        val trimmedTurn = rawCommand.trim()
        val guard = IntentRoutePolicy.infer(trimmedTurn)
        // 1.91.0: a turn the active task resolves ("kro login",
        // "otp wala se kro", OTP digits) never waits for the LLM
        // router — the router saw it context-free and asked
        // "kahan login?" / "yeh number kis cheez ka hai?".
        val activeTaskHit = ActiveTask1910.resolve(
            trimmedTurn, loadActiveTask1910(), System.currentTimeMillis()
        ) !is ActiveTask1910.Resolution.None
        if (trimmedTurn.startsWith(RoutineStore.ROUTINE_RUN_MARKER) ||
            activeTaskHit ||
            !StructuredIntentRouter.shouldConsult(trimmedTurn, guard)
        ) {
            handleUserCommandInternal(
                rawCommand, origin, attendance, executionSurface, suppressYouLine
            )
            return
        }
        scope.launch {
            pendingRouterVerdict = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(Samajh2040.ROUTER_TIMEOUT_MS) {
                    llmClient.routeIntent(trimmedTurn)
                }
            }.getOrNull()
            handleUserCommandInternal(
                rawCommand, origin, attendance, executionSurface, suppressYouLine
            )
        }
    }

    private fun handleUserCommandInternal(
        rawCommand: String,
        origin: RunOrigin.Origin = RunOrigin.Origin.UI,
        attendance: RunOrigin.Attendance = RunOrigin.Attendance.PRESENT,
        executionSurface: String = "foreground",
        suppressYouLine: Boolean = origin != RunOrigin.Origin.UI
    ) {
        suppressYouThisTurn = suppressYouLine
        val trimmed = rawCommand.trim()
        if (trimmed.isEmpty()) return
        setRunContext(origin, attendance, executionSurface)
        // 1.42.0 (N5 routines): a scheduled / geofence / event
        // firing arrives as a marker command from the FGS
        // (LocalScheduler alarm, GeofenceReceiver,
        // BatteryLowReceiver). It is NOT a user turn and NOT user
        // language — run the routine's stored command through the
        // planner chain directly, and never let the marker reach
        // the LLM. The marker check is first, before the stop
        // command and every other parse, so a routine can never
        // be misread as a user instruction.
        if (trimmed.startsWith(RoutineStore.ROUTINE_RUN_MARKER)) {
            val routineId = trimmed.removePrefix(RoutineStore.ROUTINE_RUN_MARKER).trim()
            if (routineId.isNotEmpty()) runRoutine(routineId)
            return
        }
        // 1.65.0 (§4.2): a follow-up while a run waits on the
        // user is QUEUED for that conversation — it never starts a
        // competing run. A short reply (3 words or fewer — "haan",
        // "500 bhejo") is plausibly the answer to the waiting
        // question, so it passes through to the normal path; a
        // longer instruction queues. The queued item is never lost
        // — the next loop start drains it (FIFO).
        // 1.79.0 (vc144, P4): a WAITING_USER run older than
        // 30 min expires — it must never hijack every later turn
        // into the follow-up queue (164x spam root).
        val waitingRun = loadInbox().runs.firstOrNull {
            it.state == RunInbox.RunState.WAITING_USER
        }?.takeIf { run ->
            if (ChatLoopGuard.isWaitingRunExpired(run.updatedAtMs, System.currentTimeMillis())) {
                saveInbox(RunInbox.markTerminal(loadInbox(), run.id, done = false, System.currentTimeMillis()))
                JarvisStateRepository.addDiagnostic(
                    "inbox", "WAITING_EXPIRED",
                    "waiting run expired after 30 min — turn proceeds normally"
                )
                false
            } else true
        }
        if (waitingRun != null && trimmed.split(Regex("\\s+")).size > 3 &&
            !ResumeGate2010.explicitResumeRequested(trimmed)
        ) {
            // 2.0.1 (user rule 8): jo user bole wahi kare — naya
            // command purane waiting run ke peeche queue me nahi
            // fasega (export: follow-up notice repeat + kaam atka).
            // Waiting run chup-chaap band, naya command seedha chale.
            saveInbox(RunInbox.markTerminal(loadInbox(), waitingRun.id, done = false, System.currentTimeMillis()))
            JarvisStateRepository.addDiagnostic(
                "inbox", "WAITING_SUPERSEDED_SILENT",
                "naya command aaya — waiting run band, queue hijack nahi (2.0.1)"
            )
        }
        // 1.36.12 (C1): a fresh user command ends the stop window —
        // parked-turn replay is allowed again from here on.
        stopRequested = false
        StopSignal.clear()
        // R2.2 (1.17.0-PRO): every turn gets an id for the on-device
        // event log. The COMMAND TEXT is never logged — only the turn
        // start, the action kinds, the results and the verdicts.
        if (entryPostedThisTurn) {
            entryPostedThisTurn = false // public entry posted; keep its id
        } else {
            // Direct internal entry: fresh id, or postYouAtEntry
            // would dedupe against the previous turn and swallow
            // this turn's user line (the P0 root cause).
            currentTurnId = "turn-${System.currentTimeMillis()}-${(0..9999).random()}"
        }
        JarvisEventLog.log(currentTurnId, "TURN", "STARTED", "", "User command aaya")
        // 1.36.18 (Unrestricted S-B): warm the Swara socket NOW,
        // while the LLM streams — one pre-connected socket per
        // turn, so the first spoken line (ack / result) does not
        // pay the WSS handshake + GEC + config round-trip. The
        // callback is a no-op when Swara is off or latched (the
        // VoiceManager owns that decision); fire-and-forget, never
        // blocks the turn.
        runCatching { onWarmTts?.invoke() }
        // 1.15.0 memory-loss fix (F2): restore before ANY chat line is
        // added or persisted — this is the single choke point for all
        // user commands, so no first-turn path can overwrite history.
        ensureChatRestored()

        // R3.10: a new command starts with no card — the recall /
        // loop / approval sites below publish fresh. (The pending
        // browser approval below consumes the card with the answer.)
        JarvisStateRepository.clearTalkerCard()

        // 1.4.4 startup guard: this is the single choke point for
        // ALL user commands (mic turn, typed text, wake word,
        // routine button) — once one arrives, agent HOME/BACK
        // navigation is allowed for the rest of this session.
        // The command TEXT is never logged (privacy).
        com.jarvis.autonomous.data.LaunchSession.markUserCommand()
        JarvisStateRepository.addDiagnostic(
            "cmd", "USER_CMD", "User command received (text never logged)."
        )

        // Check for immediate stop command
        // 1.4.3: transliterate ONLY the matching variable so a
        // Devanagari transcript ("रुक", "दिखाओ") matches the
        // Latin keyword lists. `trimmed` (original) still feeds
        // display + LLM paths below — never the transliteration.
        val lower = TurnDetector.transliterateDevanagariKeywords(trimmed.lowercase())
        // 1.33.2 (J3): a browser-search offer lives for exactly
        // ONE turn. A turn that does not affirm it (a new
        // question, a stop, anything else) lapses it — the offer
        // must never be reused by a later, unrelated turn.
        if (!isBrowserOfferAffirmation(trimmed)) {
            clearBrowserSearchOffer()
        }
        if (lower in listOf("stop", "ruk ja", "ruko", "cancel", "jarvis stop", "bas kar")) {
            postYouAtEntry(trimmed)
            // 1.4.5 (item 5): stop SPEECH first, then cancel the
            // task, then confirm. The old branch cancelled the
            // task but never called stopSpeaking, so speech kept
            // playing after a voice "stop". Barge-in keywords are
            // handled separately (mid-speech path); this branch
            // covers the command-turn case and the barge-in-missed
            // case. No double-fire: a barge-in with a bare keyword
            // seeds nothing, and with a remainder it seeds the
            // remainder, never "stop".
            onStopSpeaking?.invoke()
            val hadExecutorCommand = cancelActiveTask("Stopped on voice command.")
            // 1.8.0: when an Executor command was running, its
            // CANCELLED result speaks this same line via the bus
            // listener — speaking it here too would double it.
            if (!hadExecutorCommand) {
                scope.launch { speak("Ruk gaya.") }
            }
            return
        }

        // 1.52.0 (Automation + Flow→post): the firing marker —
        // a LocalScheduler alarm / backstop due-check fires an
        // automation by sending "__AUTOMATION_RUN__:<id>" through
        // this same choke point (FGS ACTION_TEXT_COMMAND). The
        // run replays the automation's work from [runAutomation]
        // (a COMMAND replays through the normal planner chain,
        // a FLOW_POST chain runs its own steps) — never a second
        // execution path for the gates. The approve marker is the
        // Automation tab's Approve tap for a prepared post
        // (SL-13: the tap IS the per-action approval, so the post
        // runs without re-asking). Both markers are intercepted
        // here, before any planner / resume parsing — a stored
        // command can never carry one (creation refuses them).
        if (trimmed.startsWith(AutomationStore.AUTOMATION_RUN_MARKER)) {
            val id = trimmed.removePrefix(AutomationStore.AUTOMATION_RUN_MARKER).trim()
            if (id.isNotBlank()) {
                scope.launch { runAutomation(id) }
            }
            return
        }
        if (trimmed.startsWith(AutomationStore.AUTOMATION_APPROVE_POST_MARKER)) {
            val id = trimmed.removePrefix(AutomationStore.AUTOMATION_APPROVE_POST_MARKER).trim()
            if (id.isNotBlank()) {
                scope.launch { approvePendingPost(id) }
            }
            return
        }
        // 1.83.0 (vc148): ASK-mode approval tap, Daily Brief,
        // Watch check — internal markers, never user language,
        // intercepted before any planner parsing (same rule as
        // the automation markers above).
        if (trimmed.startsWith(AutomationNeev.APPROVE_RUN_MARKER)) {
            val id = trimmed.removePrefix(AutomationNeev.APPROVE_RUN_MARKER).trim()
            if (id.isNotBlank()) {
                scope.launch { approvePendingRun(id) }
            }
            return
        }
        if (trimmed == MuseSurfaces.DAILY_BRIEF_MARKER) {
            scope.launch { runDailyBrief() }
            return
        }
        // 1.83.0 (vc148): the brief's natural words (also what
        // the subah-brief template replays) run the on-device
        // brief directly — exact phrases only, no hijack of
        // longer commands.
        if (trimmed.lowercase() in setOf(
                "aaj ka brief batao", "aaj ka brief", "daily brief",
                "din ka brief batao", "brief batao"
            )
        ) {
            scope.launch { runDailyBrief() }
            return
        }
        if (trimmed.startsWith(MuseSurfaces.WATCH_CHECK_MARKER)) {
            val id = trimmed.removePrefix(MuseSurfaces.WATCH_CHECK_MARKER).trim()
            if (id.isNotBlank()) {
                scope.launch { runWatchCheck(id) }
            }
            return
        }
        // 1.84.0 (vc149): triage summary, dry-run, calendar
        // check — internal markers + natural triage phrase.
        if (trimmed == TriageTrust.TRIAGE_SUMMARY_MARKER ||
            trimmed.lowercase() in setOf(
                "aaj kya important aaya", "aaj ka triage batao",
                "notification summary batao", "aaj kya aaya"
            )
        ) {
            scope.launch { runTriageSummary() }
            return
        }
        if (trimmed.startsWith(TriageTrust.DRY_RUN_MARKER)) {
            val id = trimmed.removePrefix(TriageTrust.DRY_RUN_MARKER).trim()
            if (id.isNotBlank()) scope.launch { runDryRun(id) }
            return
        }
        if (trimmed == TriageTrust.CALENDAR_CHECK_MARKER) {
            scope.launch {
                val fired = TriageTrust.checkCalendarTriggers(
                    context, System.currentTimeMillis()
                )
                if (fired.isNotEmpty()) postAutomationChat(fired.joinToString("\n"))
            }
            return
        }
        // Cafe 1: scheduled status-check reminder. Never a
        // background OTP/captcha — it only reminds and re-arms.
        if (trimmed.startsWith(CafeEngine.STATUS_MARKER)) {
            val caseId = trimmed.removePrefix(CafeEngine.STATUS_MARKER).trim()
            if (caseId.isNotBlank()) {
                scope.launch {
                    val line = CafeEngine.handleStatusDue(context, caseId)
                    if (line != null) {
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true)
                    }
                }
            }
            return
        }

        // 1.75.0 (VOICE_FIX V7): user words in chat NOW,
        // before every intercept/branch below.
        postYouAtEntry(trimmed)
        // 2.0.2 addendum (points 6/8/10/11): naya kaam purane
        // atke kaam se upar. Screen sawal, subagent team aur
        // slot follow-up ("jo bole the") yahin turant handle —
        // active-task/busy queue inhe hijack nahi karegi.
        rememberIntentSlots(trimmed)
        // 2.0.4 samajh+keeper: date/time/status/joke/call-cut/
        // screen/Instagram/pending-jawab/authorization pehle —
        // LLM/search/raw-utterance in par kabhi nahi.
        if (runSamajh2040(trimmed, deterministicOnly = suppressYouLine)) return
        if (PhoneReport2020Policy.isScreenQuestion(trimmed)) {
            scope.launch { answerScreenNow() }
            return
        }
        if (SubagentSystem.isTeamCommand(trimmed)) {
            runSubagentTeam(
                SubagentSystem.teamGoal(trimmed)
            )
            return
        }
        val slotGoal = PhoneReport2020Policy.resolveSlotFollowUp(
            trimmed, loadIntentSlots()
        )
        if (slotGoal != null && slotGoal.lowercase() != trimmed.lowercase()) {
            JarvisStateRepository.addDiagnostic(
                "slots", "SLOT_RESOLVED", "follow-up -> $slotGoal"
            )
            return handleUserCommand(slotGoal, suppressYouLine = true)
        }
        // 1.91.0 (vc156): active-task continuity BEFORE resume
        // card, clarification and plan template. A resolved turn
        // stays on its task (site/step/method remembered); a
        // Reply (status / OTP-in-chat) answers deterministically
        // and runs nothing; resume never hijacks either.
        activeTaskGoal1910 = null
        when (val resolution = ActiveTask1910.resolve(
            trimmed, loadActiveTask1910(), System.currentTimeMillis()
        )) {
            is ActiveTask1910.Resolution.Reply -> {
                saveActiveTask1910(resolution.task)
                JarvisStateRepository.addChatMessage("Jarvis", resolution.line)
                persistChat()
                scope.launch {
                    speak(resolution.line, alreadyPostedToChat = true, terminal = true)
                }
                return
            }
            is ActiveTask1910.Resolution.Continue -> {
                saveActiveTask1910(resolution.task)
                activeTaskGoal1910 = resolution.goal
                JarvisStateRepository.addDiagnostic(
                    "active_task", "CONTINUE",
                    "site=${resolution.task.site} step=${resolution.task.step} " +
                        "method=${resolution.task.method}"
                )
            }
            ActiveTask1910.Resolution.None -> {
                if (lower in setOf("chhod do", "chhodo", "login chhod do", "cancel login")) {
                    saveActiveTask1910(null)
                }
            }
        }
        // 1.36.7 (Work tab §1.3): "[Kaam: <goal>] <instruction>" —
        // the Work tab's per-task instruction. The named unfinished
        // task is resumed, then the instruction runs as a normal
        // command through this same choke point (the resume launches
        // in scope; the instruction is the new turn). An
        // unresolvable name or a DONE task just runs the text as a
        // normal command — never a crash, never a silent drop.
        // Checked before the resume-card check so an instruction
        // that contains "dobara shuru" is not misread as a bare
        // resume command.
        val taskInstruction = WorkTaskPolicy.parseTaskInstruction(trimmed)
        if (taskInstruction != null) {
            val (taskGoal, instruction) = taskInstruction
            val target = WorkTaskPolicy.resolveTaskRef(taskGoal, loadBrowserTaskRecords())
            if (target != null && target.status in setOf("RUNNING", "QUEUED", "PARKED") && !target.discarded) {
                resumeBrowserTask(target.taskId)
            }
            return handleUserCommand(instruction, suppressYouLine = true)
        }

        // 1.34.0 (multitask §3.2): the Force-Stop resume card is
        // answered by naming the task — "<kaam> dobara shuru karo"
        // / "<kaam> chhod do" / "adhure kaam resume/discard karo".
        // Checked before the loop/planner so a resume never becomes
        // a fresh plan.
        val unfinishedTasks = BrowserTaskStore.unfinishedForResumeCard(loadBrowserTaskRecords())
        // 1.91.0: resume commands never preempt a resolved
        // active-task turn.
        val resumeAction = if (activeTaskGoal1910 != null) null
            else ResumeCardCommand.parse(lower, unfinishedTasks)
        if (resumeAction != null) {
            when (resumeAction) {
                is ResumeCardAction.Resume -> resumeBrowserTask(resumeAction.taskId)
                is ResumeCardAction.Discard -> discardBrowserTask(resumeAction.taskId)
                ResumeCardAction.ResumeAll -> {
                    // 2.0.1: ek baar me EK kaam — saare ek saath
                    // resume karne se har ek pichle ko kaat deta tha
                    // ("Pehla kaam rok diya" jaal). Baaki adhure rehte
                    // hain, user phir bole to agla.
                    unfinishedTasks.maxByOrNull { it.updatedAtMs }
                        ?.let { resumeBrowserTask(it.taskId) }
                }
                ResumeCardAction.DiscardAll -> {
                    unfinishedTasks.forEach { discardBrowserTask(it.taskId) }
                }
            }
            return
        }

        // 2.0.1 (vc166): adhure kaam sirf puche tab; purana kaam
        // sirf explicit resume par. Greeting/naya kaam yahan kabhi
        // nahi rukta — gate sirf saaf resume/query shabdon par.
        if (activeTaskGoal1910 == null && ResumeGate2010.adhureQueryRequested(trimmed)) {
            val answer = adhureKaamAnswer()
            JarvisStateRepository.addChatMessage("Jarvis", answer)
            persistChat()
            scope.launch { speak(answer, alreadyPostedToChat = true, terminal = true) }
            return
        }
        if (activeTaskGoal1910 == null && ResumeGate2010.explicitResumeRequested(trimmed)) {
            val latest = unfinishedTasks.maxByOrNull { it.updatedAtMs }
            val resumed = if (latest != null) {
                resumeBrowserTask(latest.taskId); true
            } else {
                explicitResumePersisted()
            }
            val line = if (resumed) {
                "Theek hai bhai, adhura kaam aage badha raha hoon."
            } else {
                "Koi adhura kaam nahi hai bhai — naya kaam bolo, wahi karunga."
            }
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
            return
        }

        // 2.0.1 (website workflow): pehle plan + sawal, code baad
        // me. Pending plan ka jawab aaye to usi hisaab se build.
        val pendingSiteGoal = (JarvisStore.getSection(JarvisStore.SEC_WEBSITE_PLAN) as? JSONObject)
            ?.optString("goal", "")?.takeIf { it.isNotBlank() }
        if (pendingSiteGoal != null && activeTaskGoal1910 == null) {
            val low = trimmed.lowercase()
            if (low in setOf("chhod do", "cancel", "rehne do", "mat banao")) {
                runCatching { JarvisStore.setSection(JarvisStore.SEC_WEBSITE_PLAN, null) }
                val line = "Theek hai bhai, website wala plan chhod diya."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                scope.launch { speak(line, alreadyPostedToChat = true, terminal = true) }
                return
            }
            if (!com.jarvis.autonomous.data.WebsitePlan2010.isWebsiteBuildRequest(trimmed)) {
                runCatching { JarvisStore.setSection(JarvisStore.SEC_WEBSITE_PLAN, null) }
                val goal = com.jarvis.autonomous.data.WebsitePlan2010.buildGoal(
                    pendingSiteGoal, trimmed
                )
                JarvisStateRepository.addDiagnostic(
                    "website", "PLAN_APPROVED_BUILD", "plan ke jawab ke baad build shuru"
                )
                if (BrainProjectBuilder2100.isSdkBuildRequest(pendingSiteGoal)) {
                    launchSdkProjectBuild2100(goal)
                    return
                }
                return handleUserCommand(goal, suppressYouLine = true)
            }
            // Nayi website request purane pending ko badal degi (neeche).
        }
        // 2.1.0 F-18: "SDK se seedha website banao" = bundle lane.
        if (activeTaskGoal1910 == null &&
            BrainProjectBuilder2100.isSdkBuildRequest(trimmed) &&
            com.jarvis.autonomous.data.WebsitePlan2010.planAlreadyApproved(trimmed)
        ) {
            launchSdkProjectBuild2100(trimmed)
            return
        }
        if (activeTaskGoal1910 == null &&
            com.jarvis.autonomous.data.WebsitePlan2010.isWebsiteBuildRequest(trimmed) &&
            !com.jarvis.autonomous.data.WebsitePlan2010.planAlreadyApproved(trimmed)
        ) {
            runCatching {
                JarvisStore.setSection(
                    JarvisStore.SEC_WEBSITE_PLAN,
                    JSONObject().put("goal", trimmed)
                        .put("askedAtMs", System.currentTimeMillis())
                )
            }
            val plan = com.jarvis.autonomous.data.WebsitePlan2010.planText(trimmed)
            JarvisStateRepository.addChatMessage("Jarvis", plan)
            persistChat()
            scope.launch {
                speak(
                    "Plan bana diya hai bhai, chat me dekho aur sawalon ke jawab de do — phir website banaunga.",
                    terminal = true
                )
            }
            return
        }

        // Interrupted background browse (checked once per process):
        // ask to retry, never auto-load and never invent content.
        // The prompt is for the NEXT command, so this same call
        // must not consume the pending approval as its own answer.
        // 2.0.1: interrupted browse khud-se nahi bolega — pehle
        // agle user command par "Browsing ruk gaya" ghus jata tha.
        // Sirf diagnostic; user phir bole to naya kaam chalega.
        var justSetInterrupted = false
        if (!interruptedBrowseChecked) {
            interruptedBrowseChecked = true
            val interruptedUrl = JarvisBackgroundBrowser.takeInterruptedBrowse(context)
            if (interruptedUrl != null) {
                JarvisStateRepository.addDiagnostic(
                    "browser", "INTERRUPTED_SILENT",
                    "interrupted browse chup-chaap chhoda (2.0.1)"
                )
            }
        }
        // Pending browser approval: the immediately following
        // command is the answer. Affirmative -> load it; a bare
        // negation ("nahi") declines and stops (A-C5) instead of
        // being misread as a new command; anything else clears the
        // proposal and the new command runs.
        val pendingUrl = pendingBrowserApprovalUrl
        if (pendingUrl != null && !justSetInterrupted) {
            pendingBrowserApprovalUrl = null
            // 1.38.0: a voice answer consumes the approval the HUD
            // card shows too — clear it so the card never goes stale.
            JarvisStateRepository.clearHudPermission()
            val openExternal = pendingBrowserOpenExternal
            pendingBrowserOpenExternal = false
            val negationOnly = replyTokens(lower).size <= 2 && containsNegation(lower)
            if (negationOnly) {
                pendingBrowserShowPage = false
                scope.launch { speak("Theek hai, page nahi khola.") }
                return
            }
            if (isAffirmativeReply(lower)) {
                approvedBrowserUrls.add(pendingUrl)
                val showPage = pendingBrowserShowPage
                pendingBrowserShowPage = false
                activeTaskJob?.cancel()
                // 1.32.0 (BUSY-2): the replay hook lives in the setter.
                // 1.32.0 (BRW-2): an external open is a plain
                // ACTION_VIEW (BrowserUrlOpener) — it never needed
                // Accessibility, and no longer fails silently when
                // the service is off.
                setActiveTaskJob(scope.launch {
                    // 1.36.17: a Google sign-in URL is no longer
                    // routed to the system browser — it loads in
                    // the WebView with the WhopClip UA. The normal
                    // branch below handles it.
                    var resultLine: String? = null
                    if (openExternal) {
                        val ok = BrowserUrlOpener.openUrl(context, pendingUrl)
                        JarvisStateRepository.addChatMessage("Jarvis", "Link khola: $pendingUrl (success=$ok)")
                        resultLine = if (ok) "Link khol diya hai." else "Link khul nahi paya."
                    } else if (showPage && onShowBrowserPage != null) {
                        // 1.38.0: a voice "yes" to showing the page
                        // publishes the mini-screen URL + shows the
                        // HUD, same as the tap answer.
                        JarvisStateRepository.setMiniScreenUrl(pendingUrl)
                        JarvisStateRepository.requestShowHud()
                        onShowBrowserPage?.invoke(pendingUrl)
                        JarvisStateRepository.addChatMessage("Jarvis", "Page dikha raha hoon: $pendingUrl")
                        resultLine = "Page browser me khol diya hai, screen par dekh lo."
                    } else {
                        val summary = executeBrowserLoad(pendingUrl, speakSummary = true)
                        JarvisStateRepository.addLog(summary)
                    }
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ready for next command")
                    resultLine?.let { speak(it, alreadyPostedToChat = true) }
                })
                return
            } else {
                pendingBrowserShowPage = false
            }
        }

        // Check if command matches any custom Voice Routine macro
        // (user's own macros win over built-in no-AI routines).
        val matchedRoutine = prefs.getRoutines().firstOrNull { routine ->
            lower.contains(routine.triggerPhrase.lowercase())
        }
        if (matchedRoutine == null) {
            // 1.9.0 (v2, DESIGN §5.9): explain-once / forget / list
            // turns are meta-turns about memory, not work — they
            // return before any dispatch (and before learned replay,
            // so a memory turn can never double-execute as work).
            // Macros above still win over everything.
            if (handleMemoryTurn(trimmed, lower)) return
            // 1.28.5 (W4): "purana plan wapas lao" — restore the
            // .bak plan (a meta-turn, not work — never dispatch
            // as a new plan). Macros above still win over it.
            if (TalkerDispatcher.isRestoreBakPlanTurn(lower)) {
                scope.launch { planExecutor.restoreBakPlan() }
                return
            }
            // 1.30.0 (A1): "mere kaam" — the user's view of
            // everything pending: running/queued/parked plans,
            // scheduled jobs, escalations. A meta-turn, never
            // work — answered from stored state, no LLM call.
            if (TalkerDispatcher.isMyWorkTurn(lower)) {
                scope.launch {
                    val summary = runCatching { buildMyWorkSummary() }
                        .getOrElse { "Kaam ki list nahi mil payi — dobara bolo." }
                    postYouLineOnce(trimmed)
                    JarvisStateRepository.addChatMessage("Jarvis", summary)
                    persistChat()
                    speak(summary, alreadyPostedToChat = true)
                }
                return
            }
            // 2.0.3 jad-fix: deterministic pre-route — train/
            // booking/cafe/video/mausam/scrape/multi-step team
            // user shabdon se seedha executor, LLM decision ke
            // bina. Macros + memory meta-turn upar jeet chuke.
            if (runPreRoute2030(trimmed)) return
            // Memory-first (1.4.0): a learned routine replays
            // before any no-AI routine or LLM planning. On ANY
            // mismatch the replay aborts into the LLM loop inside
            // tryLearnedReplay — it never silently stops.
            if (tryLearnedReplay(trimmed)) return
            // No-AI routines (YouTube play-first, WhatsApp send, ...):
            // deterministic steps, no LLM call, with ask-before-play/send.
            if (tryNoAiRoutine(lower, trimmed)) return
        }
        // 1.32.0 (SPK-1/SPK-4/SPK-5): deterministic speak turns
        // ("10 sec baad bolna", "X bolo", "mujhe X bulao") are
        // handled WITHOUT the LLM — the model misread them (a
        // delayed speak became a stop request; a tone word became
        // an instruction to the user). Gated on NOT busy by the
        // existing guard's definition: a busy turn falls through
        // to the TALK branch (busy line + park) instead.
        // 1.33.2 (R1): the SpeakExactly arm fires ONLY when the
        // turn is not classified as work — the parse ran before
        // classification, so "time batao" echoed the word "time"
        // instead of telling the time. The classifier runs first
        // here: a plan / loop / status / cancel turn is work,
        // never echo. (The narrowed parser already drops batao
        // etc.; this gate covers the quoted/name cases that still
        // parse — e.g. a quoted "youtube kholo" is work, not echo.)
        val deterministicSpeak = TalkerReplyPolicy.parseDeterministicSpeakTurn(trimmed)
        val speakExactlyWorkTurn = deterministicSpeak is TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly &&
            TalkerDispatcher.classify(
                trimmed,
                talkerBus.pendingCommands().isNotEmpty() || activeExecutorCommand != null,
                lower
            ) != TalkerDispatcher.TalkerDecision.TALK
        if (deterministicSpeak != null && !speakExactlyWorkTurn &&
            talkerBus.pendingCommands().isEmpty() &&
            activeExecutorCommand == null && !isTaskRunning()
        ) {
            delayedSpeakJob = scope.launch { handleDeterministicSpeakTurn(deterministicSpeak, trimmed) }
            return
        }
        val effectiveGoal = if (matchedRoutine != null) {
            JarvisStateRepository.addLog("Matched Custom Routine '${matchedRoutine.triggerPhrase}'")
            matchedRoutine.actionPrompt
        } else {
            // 1.91.0: active-task turns run the enriched goal
            // (page first, evidence, method) — never the bare
            // fragment ("kro login") the planner used to see.
            activeTaskGoal1910 ?: trimmed
        }

        // I1 (1.7.1): on-device document recall — local search, no
        // network. Runs before the agent-mode check: an offline
        // strong match answers straight from the phone, with no LLM
        // call and no planner. Online, recalled snippets join the
        // memory-first context below (labelled, context only).
        val docHits = runCatching { documentMemory.search(effectiveGoal) }
            .getOrDefault(emptyList())
        val recallHits = docHits.filter {
            DocumentSearch.isRecallHit(it.score, it.titleMatched)
        }
        // 1.40.0 (M1): semantic doc recall — hybrid (keyword +
        // semantic, RRF-fused in the policy). Best-effort: empty
        // when the model is not ready. A hit whose doc is gone
        // (evicted by the 50-doc cap / deleted) is skipped and its
        // vectors pruned, so stale vectors self-heal.
        val semanticDocHits = runCatching { semanticMemory.semanticDocHits(effectiveGoal) }
            .getOrDefault(emptyList())
        val resolvedSemanticDocs = semanticDocHits.mapNotNull { hit ->
            val record = documentMemory.getDocument(hit.refId)
            if (record == null) {
                semanticMemory.deleteForRefAsync(hit.refId)
                null
            } else {
                val chunk = record.chunks.getOrNull(hit.chunkIndex)
                    ?: return@mapNotNull null
                SemanticMemoryPolicy.ResolvedDocHit(
                    hit.refId, record.title, chunk, hit.similarity
                )
            }
        }
        val semanticDocContext =
            SemanticMemoryPolicy.buildSemanticDocContext(resolvedSemanticDocs)
        val docContext = listOf(
            DocumentText.buildDocContext(recallHits), semanticDocContext
        ).filter { it.isNotBlank() }.joinToString("\n")
        // R3.10: recalled docs get a card (the turn's doc source).
        // A loop turn replaces it with its progress card.
        // 1.40.0 (M1): the card gains a "milta-julta" line when a
        // doc matched by meaning, not keyword.
        if (recallHits.isNotEmpty() || resolvedSemanticDocs.isNotEmpty()) {
            JarvisStateRepository.setTalkerCard(
                TalkerCard(
                    kind = TalkerCardKind.DOC,
                    title = "Yaad rakhe docs se",
                    body = docContext.take(300),
                    sourceLabel = "${recallHits.size} document mile" +
                        if (resolvedSemanticDocs.isNotEmpty()) {
                            " + ${resolvedSemanticDocs.size} milta-julta"
                        } else {
                            ""
                        }
                )
            )
        }
        if (!isOnline() && tryDocumentRecall(effectiveGoal, docHits)) return

        // 1.8.0 Talker/Executor: the Talker classifies every turn
        // BEFORE any LLM call, network, or phone action. The ack is
        // templated (no LLM) and is posted + spoken before the
        // Executor starts, so the user never waits in silence.
        // Routines / learned replays already returned above — this
        // block only sees turns that need the loop, a plan, or chat.
        // 1.30.0 (T-4): classification runs BEFORE the parked
        // handling below — the turn's intent decides what a parked
        // question means (answer vs new command vs cancel), not
        // the other way round.
        val turnReceivedMs = System.currentTimeMillis()
        val classifiedDecision = TalkerDispatcher.classify(
            // 1.28.0 (F7): the busy flag is not just the bus —
            // a TIMEOUT result drops the command from the bus
            // pending list while the Executor still runs
            // (activeExecutorCommand stays set until its terminal
            // result), so a status question must still route to
            // STATUS_QUERY, never to TALK.
            effectiveGoal, talkerBus.pendingCount() > 0 || activeExecutorCommand != null,
            // Devanagari turns transliterate to Latin keywords first
            // (same transliteration the stop check uses) so "गीथब"
            // still routes to EXECUTE_PLAN.
            TurnDetector.transliterateDevanagariKeywords(effectiveGoal.lowercase())
        )
        // 1.36.16 (K1): restore the parked need from disk before
        // reading it — it may have been parked before a process kill.
        restorePendingBrowserAgentNeed()
        // 1.36.12 (A1): a bare affirmation ("kro" = do it) answering
        // a parked question is the ANSWER, not a new command — the
        // "kro" verb classifies EXECUTE_LOOP, and the parked-question
        // block below would drop the park as "a new command" instead
        // of relaunching the parked task. Forced back to TALK here
        // (the parked block then records it and relaunches).
        var talkerDecision =
            if ((parkedQuestion != null || pendingBrowserAgentNeed != null) && classifiedDecision == TalkerDispatcher.TalkerDecision.EXECUTE_LOOP &&
                TalkerDispatcher.isBareAffirmation(
                    TurnDetector.transliterateDevanagariKeywords(effectiveGoal.lowercase())
                )
            ) TalkerDispatcher.TalkerDecision.TALK else classifiedDecision
        // 1.75.0 (VOICE_FIX I1/I5): intent overrides the keyword
        // router BOTH ways — work without a listed verb still
        // executes; chat with a verb still talks. A bare
        // ambiguous fragment gets ONE clarifying question
        // (spoken) instead of a silent misroute.
        if (activeTaskGoal1910 != null) {
            // Resolved active-task turn: execute, never clarify.
            talkerDecision = TalkerDispatcher.TalkerDecision.EXECUTE_LOOP
        }
        if (matchedRoutine == null && parkedQuestion == null &&
            pendingBrowserAgentNeed == null && activeTaskGoal1910 == null &&
            talkerDecision != TalkerDispatcher.TalkerDecision.CANCEL_TASK &&
            talkerDecision != TalkerDispatcher.TalkerDecision.STATUS_QUERY
        ) {
            val guess = IntentRoutePolicy.infer(effectiveGoal)
            when (guess.route) {
                IntentRoutePolicy.Route.CLARIFY -> {
                    val question = IntentRoutePolicy.clarifyingQuestion(effectiveGoal)
                    JarvisStateRepository.addChatMessage("Jarvis", question)
                    persistChat()
                    scope.launch { speak(question, alreadyPostedToChat = true, terminal = true) }
                    return
                }
                IntentRoutePolicy.Route.EXECUTE -> {
                    if (talkerDecision == TalkerDispatcher.TalkerDecision.TALK) {
                        talkerDecision = TalkerDispatcher.TalkerDecision.EXECUTE_LOOP
                    }
                }
                IntentRoutePolicy.Route.TALK -> {
                    if (talkerDecision == TalkerDispatcher.TalkerDecision.EXECUTE_LOOP) {
                        talkerDecision = TalkerDispatcher.TalkerDecision.TALK
                    }
                }
                null -> Unit
            }
            // 1.76.0 (vc141 point 1): structured-router verdict.
            // Chat escape answers directly (normal baat kaam par
            // nahi koodegi); clarify asks ONE question; work
            // executes; confirm-first intents (message/payment/
            // delete) NEVER execute on classifier confidence —
            // they fall through to the normal gated paths.
            val verdict = pendingRouterVerdict
            pendingRouterVerdict = null
            if (verdict != null) {
                JarvisStateRepository.addDiagnostic(
                    "intent", "ROUTER_VERDICT",
                    "intent=${verdict.intent} conf=${verdict.confidence} " +
                        "missing=${verdict.missingSlots.joinToString(",")}"
                )
                when (StructuredIntentRouter.route(verdict, guess)) {
                    StructuredIntentRouter.Route.CHAT -> {
                        if (verdict.chatReply.isNotBlank() &&
                            guess.route != IntentRoutePolicy.Route.EXECUTE
                        ) {
                            postYouLineOnce(effectiveGoal)
                            JarvisStateRepository.addChatMessage(
                                "Jarvis", verdict.chatReply
                            )
                            persistChat()
                            scope.launch {
                                speak(
                                    verdict.chatReply,
                                    alreadyPostedToChat = true,
                                    terminal = true
                                )
                            }
                            return
                        }
                        if (talkerDecision ==
                            TalkerDispatcher.TalkerDecision.EXECUTE_LOOP
                        ) {
                            talkerDecision =
                                TalkerDispatcher.TalkerDecision.TALK
                        }
                    }
                    StructuredIntentRouter.Route.CLARIFY -> {
                        val question = verdict.clarifyQuestion.ifBlank {
                            IntentRoutePolicy.clarifyingQuestion(effectiveGoal)
                        }
                        postYouLineOnce(effectiveGoal)
                        JarvisStateRepository.addChatMessage("Jarvis", question)
                        persistChat()
                        scope.launch {
                            speak(question, alreadyPostedToChat = true, terminal = true)
                        }
                        return
                    }
                    StructuredIntentRouter.Route.EXECUTE,
                    StructuredIntentRouter.Route.CONFIRM_FIRST -> {
                        // Claude-style loop: plan artefact VISIBLE
                        // in chat (never spoken process filler)
                        // before non-trivial work executes.
                        ClaudeStyleLoop.planFor(effectiveGoal, verdict)
                            ?.let { plan ->
                                // 2.0.1: generic template plan chat
                                // me nahi — internal diagnostic hi.
                                JarvisStateRepository.addDiagnostic(
                                    "plan", "PLAN_ARTEFACT",
                                    "intent=${plan.intent} steps=${plan.steps.size} rev=${plan.revision}"
                                )
                            }
                        if (talkerDecision ==
                            TalkerDispatcher.TalkerDecision.TALK
                        ) {
                            talkerDecision =
                                TalkerDispatcher.TalkerDecision.EXECUTE_LOOP
                        }
                    }
                    StructuredIntentRouter.Route.FALLBACK -> Unit
                }
            }
        }

        // Samajhdar P2: deterministic detail capture before the
        // planner — except a parked need's TALK answer, which the
        // resume path below owns (its password routing scrubs +
        // vault-saves there). A password stated on any other turn
        // is captured + scrubbed here, never planned with.
        if (matchedRoutine == null &&
            !(pendingBrowserAgentNeed != null &&
                talkerDecision == TalkerDispatcher.TalkerDecision.TALK)
        ) {
            if (captureChatDetail(trimmed)) return
        }

        // 1.36.12 (A2): a parked browser-agent question (need_info)
        // outranks everything below — the turn is its answer. A
        // TALK turn resumes the agent on the SAME tab with the
        // answer appended to the goal; any work / cancel / status
        // turn drops the need and proceeds as a new command
        // (mirrors the parked-question rule below). The trivial
        // check is skipped here too — a "haan" IS the answer.
        if (pendingBrowserAgentNeed != null && matchedRoutine == null) {
            if (talkerDecision == TalkerDispatcher.TalkerDecision.TALK) {
                // NATURAL_SPEECH: no continue-ack (spoken or chat) —
                // the resumed work's result is the response.
                // Samajhdar P2: a password answer is scrubbed from
                // chat persistence — vault only, never the record.
                val youLine = if (
                    ChatDetailCapturePolicy.isPasswordAnswer(
                        pendingBrowserAgentNeed?.question.orEmpty(), effectiveGoal
                    )
                ) {
                    ChatDetailCapturePolicy.scrubbed(
                        effectiveGoal,
                        ChatDetailCapturePolicy.passwordFromAnswer(effectiveGoal)
                    )
                } else effectiveGoal
                postYouLineOnce(youLine)
                persistChat()
                // NOTE: no supersedeRunningCommand() here — the
                // agent's command already ended (BLOCKED) and
                // supersede would clear the need this resume reads.
                // The command goes through the bus like any EXECUTE
                // turn (so status queries see it), mirroring the
                // parked-question relaunch path below.
                val cmd = ExecutorCommand(
                    kind = ExecutorCommandKind.EXECUTE_TASK,
                    workKind = ExecutorWorkKind.LOOP,
                    goal = youLine,
                    params = emptyMap()
                )
                when (talkerBus.submit(cmd)) {
                    TalkerExecutorBus.SubmitResult.INVALID -> {
                        scope.launch {
                            speak(TalkerReplyPolicy.invalidCommandLine(cmd.validate()))
                        }
                        return
                    }
                    TalkerExecutorBus.SubmitResult.DUPLICATE_ID -> {
                        scope.launch { speak("Ye kaam pehle se chal raha hai — dobara bhejne ki zaroorat nahi.") }
                        return
                    }
                    TalkerExecutorBus.SubmitResult.ACCEPTED -> Unit
                }
                lastDeliveredCommand = cmd
                lastExecutorWorkKind = ExecutorWorkKind.LOOP
                executorTurnAlreadyPosted = true
                launchExecutorCommand(cmd) {
                    // resumeBrowserAgentTask clears the need up
                    // front; if it parks again it sets a fresh one.
                    val (done, outcome) = resumeBrowserAgentTask(trimmed)
                    // The agent already announced its own exit
                    // (result / question / blocker) — this report is
                    // only the Executor's terminal state.
                    reportExecutorOutcome(
                        if (done) ExecutorResultStatus.DONE else ExecutorResultStatus.BLOCKED,
                        outcome.take(300),
                        if (done) "browser agent done" else "browser agent parked",
                        speakResult = false, chatResult = false
                    )
                    JarvisStateRepository.setAgentState(
                        AgentRunState.IDLE, "Ready for next command"
                    )
                    JarvisStateRepository.setCurrentGoal("")
                    clearTaskScopedState()
                }
                return
            } else {
                // A new command / cancel / status turn drops the
                // parked agent question — the user moved on.
                setPendingBrowserAgentNeed(null)
            }
        }

        // 1.28.0 (F15/F10): trivial turns get an instant templated
        // reply — no LLM call, no loop. Exact-match only on the
        // transliterated raw turn, so nothing shaped like work or
        // a question ever matches; a matched routine wins over
        // the trivial path.
        // 1.30.0 (T-4): while a question is parked (askUser /
        // NeedInfo), the turn is judged AFTER classification:
        // a new command / cancel / status question drops the park
        // WITHOUT recording (the turn is not an answer); a TALK
        // turn IS the answer — recorded as a clarification, the
        // trivial check skipped (a "haan" here is the answer),
        // and the parked task re-launched for its original goal.
        var planRelaunchGoal: String? = null
        var loopRelaunchGoal: String? = null
        if (matchedRoutine == null && parkedQuestion != null) {
            val parked = parkedQuestion!!
            val parkedGoal = parkedQuestionGoal
            val parkedKind = parkedQuestionKind
            when (talkerDecision) {
                TalkerDispatcher.TalkerDecision.CANCEL_TASK,
                TalkerDispatcher.TalkerDecision.EXECUTE_PLAN,
                TalkerDispatcher.TalkerDecision.EXECUTE_LOOP,
                TalkerDispatcher.TalkerDecision.STATUS_QUERY -> {
                    dropParkedQuestion()
                }
                TalkerDispatcher.TalkerDecision.TALK -> {
                    dropParkedQuestion()
                    planRecordClarification("Sawal: $parked | Jawab: $trimmed")
                    if (parkedKind == "plan" && parkedGoal != null) {
                        planRelaunchGoal = parkedGoal
                    } else if (parkedKind == "loop" && parkedGoal != null) {
                        loopRelaunchGoal = parkedGoal
                    }
                }
            }
        } else if (matchedRoutine == null) {
            TalkerReplyPolicy.trivialReplyFor(lower)?.let { reply ->
                postYouLineOnce(effectiveGoal)
                persistChat()
                JarvisStateRepository.addChatMessage("Jarvis", reply)
                persistChat()
                scope.launch { speak(reply, alreadyPostedToChat = true) }
                return
            }
        }

        when (talkerDecision) {
            TalkerDispatcher.TalkerDecision.STATUS_QUERY -> {
                val cmd = talkerBus.pendingCommands().firstOrNull()
                // 1.9.0 (v2, DESIGN §3.5): status answers read the
                // freshest structured progress first — never the
                // stale currentStepInfo string. Only when no
                // progress exists yet (job just started) does the
                // answer fall back to the step text.
                val progress = cmd?.let { talkerBus.lastProgress(it.id) }
                val nowMs = turnReceivedMs
                val stalled = cmd != null && progress != null &&
                    TalkerProgressPolicy.isStalled(progress.emittedAtMs, nowMs)
                if (stalled && cmd != null && stalledDiagnosticLogged.add(cmd.id)) {
                    JarvisStateRepository.addDiagnostic(
                        "talker", "STALLED",
                        "No progress for ${cmd.id} in 5 min — job still running."
                    )
                }
                val line = if (progress != null && cmd != null) {
                    TalkerReplyPolicy.statusLine(
                        cmd, progress, nowMs - cmd.issuedAtMs, stalled, nowMs
                    )
                } else {
                    val step = JarvisStateRepository.currentStepInfo.value
                        .takeIf { it.isNotBlank() }
                    TalkerReplyPolicy.statusLine(
                        cmd, step,
                        if (cmd != null) nowMs - cmd.issuedAtMs else 0L
                    )
                }
                // 1.27.0 (R1): chat names the goal, speech never
                // does — the spoken line above is short, the chat
                // line below carries the work's name.
                val chatLine = if (progress != null && cmd != null) {
                    TalkerReplyPolicy.statusChatLine(
                        cmd, progress, nowMs - cmd.issuedAtMs, stalled, nowMs
                    )
                } else {
                    val step = JarvisStateRepository.currentStepInfo.value
                        .takeIf { it.isNotBlank() }
                    TalkerReplyPolicy.statusChatLine(
                        cmd, step,
                        if (cmd != null) nowMs - cmd.issuedAtMs else 0L
                    )
                }
                JarvisStateRepository.addChatMessage("Jarvis", chatLine)
                persistChat()
                scope.launch { speak(line, alreadyPostedToChat = true) }
                return
            }
            TalkerDispatcher.TalkerDecision.CANCEL_TASK -> {
                // "cancel karo" / "ruk ja" phrasings the exact-match
                // stop branch above does not catch.
                onStopSpeaking?.invoke()
                val hadExecutorCommand = cancelActiveTask("Stopped on voice command.")
                if (!hadExecutorCommand) {
                    scope.launch { speak("Ruk gaya.") }
                }
                return
            }
            TalkerDispatcher.TalkerDecision.EXECUTE_PLAN,
            TalkerDispatcher.TalkerDecision.EXECUTE_LOOP -> {
                val workKind = if (talkerDecision == TalkerDispatcher.TalkerDecision.EXECUTE_PLAN) {
                    ExecutorWorkKind.PLAN
                } else {
                    ExecutorWorkKind.LOOP
                }
                // 1.30.0 (P2.3): a plan already running queues the
                // new goal instead of superseding it — the user
                // asked for it, the running plan finishes first,
                // then the queued goal starts (finishPlan dequeues).
                // A full queue (2) falls through to supersede.
                if (workKind == ExecutorWorkKind.PLAN && isTaskRunning() &&
                    lastExecutorWorkKind == ExecutorWorkKind.PLAN
                ) {
                    if (planExecutor.queuePlanGoal(effectiveGoal)) {
                        // NATURAL_SPEECH: no queue-ack (spoken or
                        // chat). The "You" line posts; the queued
                        // plan's result speaks when it finishes.
                        postYouLineOnce(effectiveGoal)
                        persistChat()
                        return
                    }
                }
                // 1.9.0 (v2, DESIGN §5.3): index-only pattern /
                // instruction lookup BEFORE submit — guidance rides
                // in params (a hint, never an order). The lookup is
                // measured: past 100 ms dispatch is never delayed for
                // it (the diagnostic records the breach instead).
                val lookupStartMs = System.currentTimeMillis()
                val guidance = runCatching { lookupGuidance(effectiveGoal, workKind) }.getOrNull()
                val lookupMs = System.currentTimeMillis() - lookupStartMs
                if (lookupMs > 100) {
                    JarvisStateRepository.addDiagnostic(
                        "talker", "PATTERN_LOOKUP_MS",
                        "Pattern lookup took ${lookupMs}ms (> 100ms budget) — dispatch was not delayed."
                    )
                }
                val cmd = ExecutorCommand(
                    kind = ExecutorCommandKind.EXECUTE_TASK,
                    workKind = workKind,
                    goal = effectiveGoal,
                    params = guidance?.params ?: emptyMap()
                )
                // Validate + submit before dispatch: a rejected
                // command must never start work.
                when (talkerBus.submit(cmd)) {
                    TalkerExecutorBus.SubmitResult.INVALID -> {
                        scope.launch {
                            speak(TalkerReplyPolicy.invalidCommandLine(cmd.validate()))
                        }
                        return
                    }
                    TalkerExecutorBus.SubmitResult.DUPLICATE_ID -> {
                        scope.launch { speak("Ye kaam pehle se chal raha hai — dobara bhejne ki zaroorat nahi.") }
                        return
                    }
                    TalkerExecutorBus.SubmitResult.ACCEPTED -> Unit
                }
                supersedeRunningCommand()
                lastDeliveredCommand = cmd
                lastExecutorWorkKind = workKind
                guidance?.patternId?.let { patternId ->
                    appliedPatternByCommand[cmd.id] = patternId
                    lastAppliedPatternId = patternId
                }
                lastAppliedInstructionIds = guidance?.instructionIds ?: emptyList()
                for (instructionId in lastAppliedInstructionIds) {
                    runCatching { learnedPatternStore.recordInstructionUse(instructionId) }
                }
                // NATURAL_SPEECH: NO start-ack (spoken or chat) —
                // the old "Ho raha hai bhai." / "Plan ban raha
                // hai." lines are deleted (user order 2026-12-11).
                // The "You" line posts, the working state shows,
                // and the result speech is the response.
                postYouLineOnce(effectiveGoal)
                persistChat()
                executorTurnAlreadyPosted = true
                // Samajhdar P4: the learned-pattern guidance note
                // ("Seekha hua tareeka use kar raha hoon — …") is
                // the same announcement class as skill naming, so
                // it demotes from chat to diagnostics. The guidance
                // itself still rides in params/context unchanged;
                // only the user-facing note is gone. (This reverses
                // the 1.9.0 "no silent application" chat note per
                // the user's silent-skills order.)
                guidance?.noteLines?.forEach { note ->
                    JarvisStateRepository.addDiagnostic(
                        "talker", "GUIDANCE_APPLIED", note.take(160)
                    )
                }
                JarvisStateRepository.addDiagnostic(
                    "talker", "DISPATCH_MS",
                    "Command dispatched ${System.currentTimeMillis() - turnReceivedMs}ms after turn received."
                )
                if (workKind == ExecutorWorkKind.PLAN) {
                    launchExecutorCommand(cmd) {
                        // M-I-2 (1.14.0): recalled doc context rides
                        // the planner prompt (context only) — the
                        // EXECUTE_LOOP branch already had it via
                        // buildMemoryContext; EXECUTE_PLAN did not.
                        planExecutor.startNewPlan(
                            effectiveGoal,
                            guidance?.patternHint ?: "",
                            guidance?.instructionHint ?: "",
                            docContext
                        )
                    }
                } else {
                    // 1.36.12 (A2): a WEBSITE task (login / setup /
                    // form / register) goes straight to the autonomous
                    // browser agent — never the screen loop, never the
                    // model's choice. The loop prompt already lists
                    // BROWSER_AGENT, but in 1.36.10 the model chose
                    // external Chrome or refused outright instead.
                    // The agent works in Jarvis's own WebView tab (no
                    // Accessibility), uses saved session cookies, and
                    // parks with ONE question only when a credential /
                    // OTP / choice is genuinely missing.
                    if (WebsiteTaskRouter.isWebsiteTask(effectiveGoal)) {
                        val startUrl = WebsiteTaskRouter.extractStartUrl(effectiveGoal)
                        launchExecutorCommand(cmd) {
                            val (done, outcome) = runAutonomousBrowserTask(effectiveGoal, startUrl)
                            // The agent already announced its own exit
                            // (result / question / blocker, spoken +
                            // in chat) — this report is only the
                            // Executor's terminal state, never a second
                            // speak or chat line. !done is BLOCKED, not
                            // FAILED: the agent parked with a question
                            // (need_info / OTP / captcha) or a spoken
                            // blocker the user was told about — the
                            // browser-task record itself carries the
                            // true PARKED/FAILED status for the Work tab.
                            reportExecutorOutcome(
                                if (done) ExecutorResultStatus.DONE else ExecutorResultStatus.BLOCKED,
                                outcome.take(300),
                                if (done) "browser agent done" else "browser agent parked",
                                speakResult = false, chatResult = false
                            )
                            JarvisStateRepository.setAgentState(
                                AgentRunState.IDLE, "Ready for next command"
                            )
                            JarvisStateRepository.setCurrentGoal("")
                            clearTaskScopedState()
                        }
                        return
                    }
                    val memoryContext = buildMemoryContext(
                        effectiveGoal, docContext, recallHits.size
                    )
                    // 1.9.0 (v2, DESIGN §5.4): loop guidance rides in
                    // memoryContext as labelled context (same shape
                    // as I1 doc snippets), never as a command.
                    val loopContextParts = ArrayList<String>()
                    if (memoryContext.isNotBlank()) loopContextParts.add(memoryContext)
                    if (!guidance?.patternHint.isNullOrBlank()) {
                        loopContextParts.add("(Seekha hua tareeka: ${guidance.patternHint})")
                    }
                    if (!guidance?.instructionHint.isNullOrBlank()) {
                        loopContextParts.add("(Yaad rakha: ${guidance.instructionHint})")
                    }
                    launchExecutorCommand(cmd) {
                        runAutonomousLoop(effectiveGoal, loopContextParts.joinToString("\n"))
                    }
                }
                return
            }
            TalkerDispatcher.TalkerDecision.TALK -> {
                // 1.30.0 (T-4): a parked plan/loop answer re-routes
                // here — the turn classified TALK, but it IS the
                // answer (the clarification is already recorded
                // above, and the planner reads it via
                // planAnsweredClarifications). The You line is the
                // answer text; the work re-runs for the ORIGINAL
                // goal, through the bus like any EXECUTE turn (so
                // status queries see it).
                if (planRelaunchGoal != null || loopRelaunchGoal != null) {
                    val relaunchGoal = planRelaunchGoal ?: loopRelaunchGoal!!
                    // 1.36.12 (B2): a LOOP goal may relaunch at most
                    // MAX_LOOP_RELAUNCHES_PER_GOAL times per process
                    // run — a task that parks again after relaunching
                    // is stuck, not waiting. At the cap, say so
                    // plainly and drop the parked question instead of
                    // looping forever (the PDF's "dobara shuru" loop).
                    // Plan relaunches are NOT capped here — the
                    // planner's own terminal states bound them.
                    if (loopRelaunchGoal != null) {
                        // 1.36.19 (L6): the relaunch cap is durable
                        // now (per goal, per IST day) — the old
                        // per-process map forgot every relaunch on
                        // a kill, so a dying task could relaunch
                        // forever, 2 times per process run. The
                        // step count comes from the journal (0 when
                        // unknown) for the stuck-detection: a goal
                        // that hits the cap with no progress is
                        // STUCK, not waiting — and the spoken line
                        // names that instead of the generic line.
                        val relaunchKey = relaunchGoal.trim().lowercase().hashCode().toString(16)
                        val dayKey = TaskJournal.dayKeyFor(System.currentTimeMillis())
                        val record = LoopRelaunchStore.load()[relaunchKey]
                        if (!LoopRelaunchPolicy.canRelaunch(record, dayKey)) {
                            val line = if (record?.stuck == true) {
                                "Ye kaam baar-baar wahin atak raha hai — isliye ab dobara shuru nahi kar raha. Dobara bolo to naye tareeke se koshish karunga."
                            } else {
                                "Ye kaam baar-baar ruk raha hai — isliye ab dobara shuru nahi kar raha. Dobara bolo to naye tareeke se koshish karunga."
                            }
                            postYouLineOnce(effectiveGoal)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            scope.launch { speak(line, alreadyPostedToChat = true) }
                            return
                        }
                        val stepCount = TaskJournalStore.load()
                            .firstOrNull { it.kind == TaskKind.LOOP && it.goal.trim().lowercase() == relaunchGoal.trim().lowercase() }
                            ?.stepIndex ?: 0
                        LoopRelaunchStore.recordRelaunch(relaunchKey, dayKey, stepCount)
                    }
                    val relaunchKind = if (planRelaunchGoal != null) {
                        ExecutorWorkKind.PLAN
                    } else {
                        ExecutorWorkKind.LOOP
                    }
                    val cmd = ExecutorCommand(
                        kind = ExecutorCommandKind.EXECUTE_TASK,
                        workKind = relaunchKind,
                        goal = relaunchGoal,
                        params = emptyMap()
                    )
                    when (talkerBus.submit(cmd)) {
                        TalkerExecutorBus.SubmitResult.INVALID -> {
                            scope.launch {
                                speak(TalkerReplyPolicy.invalidCommandLine(cmd.validate()))
                            }
                            return
                        }
                        TalkerExecutorBus.SubmitResult.DUPLICATE_ID -> {
                            scope.launch { speak("Ye kaam pehle se chal raha hai — dobara bhejne ki zaroorat nahi.") }
                            return
                        }
                        TalkerExecutorBus.SubmitResult.ACCEPTED -> Unit
                    }
                    supersedeRunningCommand()
                    lastDeliveredCommand = cmd
                    lastExecutorWorkKind = relaunchKind
                    // NATURAL_SPEECH: no relaunch-ack (spoken or
                    // chat) — the relaunched work's result speaks.
                    postYouLineOnce(effectiveGoal)
                    persistChat()
                    executorTurnAlreadyPosted = true
                    if (relaunchKind == ExecutorWorkKind.PLAN) {
                        launchExecutorCommand(cmd) {
                            planExecutor.startNewPlan(relaunchGoal, "", "", docContext)
                        }
                    } else {
                        // 1.36.12 (A2): a relaunched website task
                        // goes to the browser agent, same as a fresh
                        // one — never back into the screen loop.
                        if (WebsiteTaskRouter.isWebsiteTask(relaunchGoal)) {
                            val startUrl = WebsiteTaskRouter.extractStartUrl(relaunchGoal)
                            launchExecutorCommand(cmd) {
                                val (done, outcome) = runAutonomousBrowserTask(relaunchGoal, startUrl)
                                reportExecutorOutcome(
                                    if (done) ExecutorResultStatus.DONE else ExecutorResultStatus.BLOCKED,
                                    outcome.take(300),
                                    if (done) "browser agent done" else "browser agent parked",
                                    speakResult = false, chatResult = false
                                )
                                JarvisStateRepository.setAgentState(
                                    AgentRunState.IDLE, "Ready for next command"
                                )
                                JarvisStateRepository.setCurrentGoal("")
                                clearTaskScopedState()
                            }
                            return
                        }
                        val memoryContext = buildMemoryContext(
                            relaunchGoal, docContext, recallHits.size
                        )
                        launchExecutorCommand(cmd) {
                            runAutonomousLoop(relaunchGoal, memoryContext)
                        }
                    }
                    return
                }
                scope.launch {
                    // 1.20.0: no on-device fast reply any more — a
                    // TALK turn goes straight to the cloud (the
                    // M-I-2 doc context rides it via launchLoopTurn
                    // / launchStreamingChatTurn).
                    // Executor busy: NEVER launch the cloud loop
                    // here — it would cancel the work. The Talker
                    // says so plainly instead.
                    // 1.28.0 (F7): the guard is not just the bus —
                    // a TIMEOUT result drops the command from the
                    // bus pending list while the Executor still runs
                    // (activeExecutorCommand stays set until its
                    // terminal result). Launching the loop here
                    // would cancel that still-running job.
                    // 1.28.3 (B-F2): the guard is not just the bus
                    // and the executor command — a plain chat-loop
                    // turn sets activeTaskJob but no executor
                    // command, so a second TALK used to silently
                    // cancel the first loop. isTaskRunning() closes
                    // that blind spot; the running goal then comes
                    // from the repository (set by the loop itself).
                    val running = talkerBus.pendingCommands().firstOrNull()
                        ?: activeExecutorCommand
                    val busyGoal = running?.goal
                        ?: if (isTaskRunning()) JarvisStateRepository.currentGoal.value else null
                    if (busyGoal != null && isOnline() && !isBrowserOfferAffirmation(effectiveGoal)) {
                        // 1.36.12 (B1): a plain chat turn while a
                        // task runs gets a REAL answer on the side
                        // channel — the task keeps running, the user
                        // hears an answer now instead of the busy
                        // line. Only turns that need the loop (a
                        // screen mention, or an affirmation of the
                        // model's browser-search offer) still park
                        // below — the side channel cannot see the
                        // screen or approve an offer.
                        launchSideChannelChatTurn(effectiveGoal, docContext, recallHits.size)
                    } else if (busyGoal != null) {
                        // 1.27.0 (R1): chat names the running goal,
                        // speech never does.
                        // 1.28.0 (F26): the new turn's "You" line is
                        // posted too — the conversation history must
                        // show what the user just said, even though
                        // Jarvis is busy. Posted directly, never via
                        // postYouLineOnce: that helper consumes the
                        // running turn's already-posted flag, which
                        // would swallow this turn's line.
                        postYouLineOnce(effectiveGoal)
                        persistChat()
                        // 1.28.3 (B-F1) / 1.33.2 (B1): park the
                        // refused turn instead of dropping it —
                        // the busy line promises "uske baad tumhari
                        // baat ka jawab dunga", and the park makes
                        // it true. 3-deep queue: a newer turn
                        // pushes out the oldest only when full,
                        // with one chat line saying so. Expired
                        // turns are announced here too, so a turn
                        // that outlived its task is never dropped
                        // in silence.
                        val nowMs = System.currentTimeMillis()
                        var expired = parkedTalkQueue.takeExpired(nowMs)
                        while (expired != null) {
                            val expiredLine = TalkerReplyPolicy.expiredParkedLine(expired.goal)
                            JarvisStateRepository.addChatMessage("Jarvis", expiredLine)
                            expired = parkedTalkQueue.takeExpired(nowMs)
                        }
                        val superseded = parkedTalkQueue.park(
                            ParkedTalkTurn(
                                effectiveGoal, docContext, recallHits.size,
                                System.currentTimeMillis()
                            )
                        )
                        // 1.34.0 (multitask §3.2, BUSY-6): the
                        // parked TALK turn also persists into the
                        // owning browser-task record (when a browser
                        // task is running) — a kill no longer loses
                        // the parked turn; the resume card revives
                        // it with the task.
                        val runningTask = taskRegistry.runningTasks().firstOrNull()
                        if (runningTask != null) {
                            val rec = loadBrowserTaskRecords().firstOrNull { it.taskId == runningTask.taskId }
                            if (rec != null) {
                                saveBrowserTaskRecord(
                                    rec.copy(
                                        parkedTurnText = effectiveGoal,
                                        parkedTurnReceivedMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                        JarvisStateRepository.addDiagnostic(
                            "busy", "PARK",
                            "busy line di — turn park kiya (queue depth ${parkedTalkQueue.depth()}, dropped oldest: $superseded)"
                        )
                        val busy = TalkerReplyPolicy.busyLine()
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", TalkerReplyPolicy.busyChatLine(busyGoal)
                        )
                        if (superseded) {
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "Pehla wala sawaal reh gaya — naya wala yaad rakh liya, uska jawab dunga."
                            )
                        }
                        persistChat()
                        // 1.32.0 (BUSY-5): when a second turn
                        // supersedes a parked one, SPEAK the
                        // supersede line — not the generic busy line
                        // again. The user hears once that the first
                        // question waits and the new one is kept.
                        val spokenBusy = if (superseded) {
                            TalkerReplyPolicy.parkSupersededLine()
                        } else {
                            busy
                        }
                        speak(spokenBusy, alreadyPostedToChat = true)
                    } else {
                        answerTalkTurn(effectiveGoal, docContext, recallHits.size)
                    }
                }
                return
            }
        }
    }

    /**
     * 1.9.0 (v2, DESIGN §5.8): explain-once / forget / list turns.
     * Returns true when the turn was a memory meta-turn and is fully
     * handled (the caller must return). Voice + chat only — no new
     * screen. A stored instruction is never a VoiceRoutine and never
     * rewrites the user's goal (macro-collision guard); it is a
     * standing preference applied as a hint.
     */
    private fun handleMemoryTurn(trimmed: String, lower: String): Boolean {
        // A pending "kaun sa bhool jaun?" number answer.
        val pending = pendingForgetSelection
        if (pending != null) {
            pendingForgetSelection = null
            val number = trimmed.trim().toIntOrNull()
            if (number != null && number in 1..pending.size) {
                val (kind, id) = pending[number - 1]
                val deleted = if (kind == "pattern") {
                    learnedPatternStore.deletePattern(id)
                } else {
                    learnedPatternStore.deleteInstruction(id)
                }
                scope.launch {
                    val line = if (deleted) {
                        "Bhool gaya — ab yaad nahi rakhunga."
                    } else {
                        "Wo abhi list me nahi mila — dobara bolo."
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                }
                return true
            }
            // Not a number: the pending selection is dropped and the
            // turn falls through to the normal checks below.
        }

        if (TalkerDispatcher.isListMemoryTurn(lower)) {
            scope.launch {
                val patterns = runCatching { learnedPatternStore.listPatterns() }.getOrDefault(emptyList())
                val instructions = runCatching { learnedPatternStore.listInstructions() }.getOrDefault(emptyList())
                val lines = StringBuilder("Yaad rakha hua:")
                var n = 0
                for (instruction in instructions.filter { it.enabled }.take(10)) {
                    n++
                    lines.append("\n$n. ${instruction.text.take(120)}")
                }
                for (pattern in patterns.filter { it.enabled }.take(10 - n.coerceAtMost(10))) {
                    n++
                    lines.append("\n$n. Tareeka: ${pattern.title.take(120)}")
                }
                if (n == 0) lines.append(" abhi kuch nahi — kuch yaad rakhne ko bolo to yaad rakh lunga.")
                JarvisStateRepository.addChatMessage("Jarvis", lines.toString())
                persistChat()
                // Listing 10 items by voice is noise — spoken line
                // is only the pointer to chat.
                speak("Chat me list bhej di hai.", alreadyPostedToChat = true)
            }
            return true
        }

        if (TalkerDispatcher.isReenablePatternTurn(lower)) {
            scope.launch {
                val target = findPatternByTurn(lower, enabledOnly = false)
                    ?.takeIf { !it.enabled }
                if (target == null) {
                    val line = "Koi band kiya hua tareeka nahi mila — kaun sa phir se use karun?"
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                } else {
                    learnedPatternStore.setPatternEnabled(target.id, true)
                    val line = "Theek hai — '${target.title.take(60)}' phir se use karunga."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                }
            }
            return true
        }

        if (TalkerDispatcher.isDisablePatternTurn(lower)) {
            scope.launch {
                val targetId = lastAppliedPatternId
                    ?: findPatternByTurn(lower, enabledOnly = true)?.id
                if (targetId == null) {
                    val line = "Abhi koi tareeka apply nahi hua — kaun sa band karun?"
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                } else {
                    // Failure-after-apply: confidence −0.2 (and
                    // auto-disable after 2 consecutive failures).
                    learnedPatternStore.recordFailureAfterApply(targetId)
                    penalisedPatternIds.add(targetId)
                    if (TalkerDispatcher.isPermanentDisableTurn(lower)) {
                        learnedPatternStore.setPatternEnabled(targetId, false)
                    }
                    val line = if (TalkerDispatcher.isPermanentDisableTurn(lower)) {
                        "Theek hai, ye tareeka dobara use nahi karunga."
                    } else {
                        "Theek hai, ye tareeka abhi ke liye band kar diya."
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                }
            }
            return true
        }

        if (TalkerDispatcher.isForgetTurn(lower)) {
            scope.launch {
                if (TalkerDispatcher.isForgetPatternTurn(lower)) {
                    val target = findPatternByTurn(lower, enabledOnly = true)
                    if (target == null) {
                        val candidates = runCatching { learnedPatternStore.listPatterns() }
                            .getOrDefault(emptyList()).filter { it.enabled }.take(5)
                        if (candidates.isEmpty()) {
                            val line = "Koi seekha hua tareeka yaad nahi hai — bhoolne ko kuch nahi."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            speak(line, alreadyPostedToChat = true)
                        } else {
                            val lines = StringBuilder("Kaun sa tareeka bhool jaun? Number bolo:")
                            candidates.forEachIndexed { i, meta ->
                                lines.append("\n${i + 1}. ${meta.title.take(100)}")
                            }
                            pendingForgetSelection = candidates.map { "pattern" to it.id }
                            JarvisStateRepository.addChatMessage("Jarvis", lines.toString())
                            persistChat()
                            speak("Kaun sa bhool jaun? Number bolo.", alreadyPostedToChat = true)
                        }
                    } else {
                        learnedPatternStore.deletePattern(target.id)
                        val line = "Bhool gaya — '${target.title.take(60)}' ab yaad nahi rakhunga."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true)
                    }
                } else {
                    val target = findInstructionByTurn(lower)
                    if (target == null) {
                        val candidates = runCatching { learnedPatternStore.listInstructions() }
                            .getOrDefault(emptyList()).filter { it.enabled }.take(5)
                        if (candidates.isEmpty()) {
                            val line = "Koi yaad rakhi hui baat nahi hai — bhoolne ko kuch nahi."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            speak(line, alreadyPostedToChat = true)
                        } else {
                            val lines = StringBuilder("Kaun sa bhool jaun? Number bolo:")
                            candidates.forEachIndexed { i, meta ->
                                lines.append("\n${i + 1}. ${meta.text.take(100)}")
                            }
                            pendingForgetSelection = candidates.map { "instruction" to it.id }
                            JarvisStateRepository.addChatMessage("Jarvis", lines.toString())
                            persistChat()
                            speak("Kaun sa bhool jaun? Number bolo.", alreadyPostedToChat = true)
                        }
                    } else {
                        learnedPatternStore.deleteInstruction(target.id)
                        val line = "Bhool gaya — '${target.text.take(60)}' ab yaad nahi rakhunga."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true)
                    }
                }
            }
            return true
        }

        if (TalkerDispatcher.isBareExplainOnceTurn(lower)) {
            scope.launch {
                val line = "Kya yaad rakhun? Ek line me bolo."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
            }
            return true
        }

        if (TalkerDispatcher.isLongExplainOnceTurn(lower)) {
            scope.launch {
                val line = "Ye lambi baat hai — document ki tarah save kar dun?"
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
            }
            return true
        }

        val instructionText = TalkerDispatcher.extractInstruction(lower)
        if (instructionText != null) {
            scope.launch {
                // Macro-collision guard (DESIGN §5.8): an instruction
                // is never stored as a VoiceRoutine and never rewrites
                // the goal. If the text already IS a macro trigger,
                // the macro wins.
                val collidesWithMacro = prefs.getRoutines().any { routine ->
                    routine.triggerPhrase.lowercase() == instructionText.lowercase()
                }
                if (collidesWithMacro) {
                    val line = "Ye pehle se ek routine hai — usi se hoga."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                    return@launch
                }
                val scopeKeywords = MemoryKeywords.extract("$instructionText $trimmed")
                    .take(LearnedPatternPolicy.MAX_KEYWORDS)
                val appliesTo = instructionAppliesTo(lower)
                val saved = runCatching {
                    learnedPatternStore.saveInstruction(instructionText, scopeKeywords, appliesTo)
                }.getOrNull()
                if (saved == null) {
                    val line = "Yaad nahi rakh paya — dobara bolo."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                } else {
                    val spoken = instructionText.take(80)
                    val line = "Yaad rakha — aage se $spoken."
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "$line\nScope: ${scopeKeywords.take(5).joinToString(", ")}."
                    )
                    persistChat()
                    speak(line, alreadyPostedToChat = true)
                }
            }
            return true
        }

        return false
    }

    /** Best-matching enabled (or any, when [enabledOnly] is false)
     *  pattern for a forget/disable turn, by keyword overlap (score ≥ 3). */
    private fun findPatternByTurn(lower: String, enabledOnly: Boolean): LearnedPatternMeta? {
        val keywords = MemoryKeywords.extract(lower)
        val patterns = runCatching { learnedPatternStore.listPatterns() }.getOrDefault(emptyList())
        var best: LearnedPatternMeta? = null
        var bestScore = -1
        for (meta in patterns) {
            if (enabledOnly && !meta.enabled) continue
            val score = LearnedPatternPolicy.matchScore(
                queryKeywords = keywords,
                patternKeywords = meta.triggerKeywords,
                workKindMatches = false,
                phraseContainsSignature = lower.contains(meta.triggerSignature.lowercase())
            )
            if (score >= LearnedPatternPolicy.MATCH_MIN_SCORE && score > bestScore) {
                bestScore = score
                best = meta
            }
        }
        return best
    }

    /** Best-matching enabled instruction for a forget turn (score ≥ 3). */
    private fun findInstructionByTurn(lower: String): LearnedInstructionMeta? {
        val keywords = MemoryKeywords.extract(lower)
        val instructions = runCatching { learnedPatternStore.listInstructions() }
            .getOrDefault(emptyList())
        var best: LearnedInstructionMeta? = null
        var bestScore = -1
        for (meta in instructions) {
            if (!meta.enabled) continue
            val score = LearnedPatternPolicy.matchScore(
                queryKeywords = keywords,
                patternKeywords = meta.scopeKeywords,
                workKindMatches = false,
                phraseContainsSignature = lower.contains(meta.text.lowercase())
            )
            if (score >= LearnedPatternPolicy.MATCH_MIN_SCORE && score > bestScore) {
                bestScore = score
                best = meta
            }
        }
        return best
    }

    /** Work kind(s) an instruction applies to, from the turn's own
     *  words (DESIGN §5.8). Default: both kinds. */
    private fun instructionAppliesTo(lower: String): List<String> {
        val planWords = listOf("website", "github", "supabase", "vercel", "deploy", "agent mode", "project")
        val loopWords = listOf("whatsapp", "bhej", "message", "youtube", "torch", "volume")
        val isPlan = planWords.any { lower.contains(it) }
        val isLoop = loopWords.any { lower.contains(it) }
        return when {
            isPlan && !isLoop -> listOf("PLAN")
            isLoop && !isPlan -> listOf("LOOP")
            else -> listOf("PLAN", "LOOP")
        }
    }

    /**
     * Memory-first replay (1.4.0). Returns true only when a
     * learned routine matched and its replay job started. Steps
     * are the verified, safe subset the engine records (see
     * recordLoopStep): anything else is a mismatch and falls
     * back to the LLM loop. Sensitive steps ask first when
     * prefs.confirmSensitiveActions is on; a no / no-reply
     * aborts replay into the LLM loop, never skips silently.
     * Offline: local steps run, the first network step speaks
     * the offline warning and stops (local work only — send /
     * pay / delete steps are never queued for later).
     */
    private fun tryLearnedReplay(trimmed: String): Boolean {
        val routine = learnedRoutineStore.findRoutine(trimmed) ?: return false
        if (routine.steps.isEmpty()) return false
        JarvisStateRepository.addLog("Learned routine matched: '${routine.trigger}' (${routine.steps.size} kaam)")
        activeTaskJob?.cancel()
        clearTaskScopedState()
        // 1.32.0 (BUSY-2): the replay hook lives in the setter.
        setActiveTaskJob(scope.launch {
            val acc = JarvisAccessibilityService.instance
            for (step in routine.steps) {
                if (!isOnline() && learnedRoutineStore.isNetworkDependent(step.action)) {
                    speak("Internet nahi hai, isliye ye kaam yahin rok diya hai. Jo ho gaya wo upar dikh raha hai, baaki net aane par dobara bolo.")
                    clearTaskScopedState()
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Replay stopped offline")
                    return@launch
                }
                // 2.1.3 G6: sensitive replay step hamesha confirm,
                // pref OFF se bhi nahi rukega.
                if (learnedRoutineStore.isConfirmationRequired(step.action, step.target)) {
                    // A-C5: an explicit decline ABORTS the task
                    // entirely — it must NOT fall back to the LLM
                    // loop (only a step-mismatch may re-plan).
                    val reply = askUserVoice("Ye kaam sensitive hai (${step.action}). Kar dun?")
                    if (reply == null || !isAffirmativeReply(reply.lowercase())) {
                        JarvisStateRepository.addLog("Learned replay: sensitive kaam declined — aborting task")
                        speak("Theek hai, kaam rok diya.")
                        clearTaskScopedState()
                        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Declined — task stopped")
                        return@launch
                    }
                }
                // 1.4.25-PRO Step 1C (1d): dispatch-only ok is not
                // evidence. For screen-changing UI steps, the
                // post-step screen must have CHANGED vs the pre-step
                // snapshot (same formatted-tree hash / package /
                // element-set comparison as verifyStepEvidence,
                // 1B/1c) — otherwise this is a mismatch and the LLM
                // loop re-plans. Screen-invariant steps (WAIT,
                // SAVE_MEMORY, FLASHLIGHT, VOLUME, MEDIA_CONTROL)
                // keep their existing ok semantics: their ok is a
                // real system call or trivially true by construction,
                // and no screen change is expected from them.
                val preStepSnapshot = if (replayStepNeedsScreenChange(step.action)) acc?.captureScreenSnapshot() else null
                val ok = executeLearnedStep(step, acc)
                if (!ok) {
                    JarvisStateRepository.addLog("Learned replay mismatch at ${step.action} — falling back to LLM loop")
                    runAutonomousLoop(trimmed)
                    return@launch
                }
                if (preStepSnapshot != null) {
                    // Brief settle so a cold-starting app can come
                    // to the foreground before the post snapshot.
                    // A still-unchanged screen is a mismatch, never
                    // a success — the LLM loop re-observes.
                    delay(800)
                    val postStepSnapshot = acc?.captureScreenSnapshot()
                    if (postStepSnapshot == null || !snapshotsDiffer(preStepSnapshot, postStepSnapshot)) {
                        JarvisStateRepository.addLog("Learned replay no screen change at ${step.action} — falling back to LLM loop")
                        runAutonomousLoop(trimmed)
                        return@launch
                    }
                }
                if (step.waitMs > 0) delay(step.waitMs)
            }
            // 1.5.3-PRO: full replay passed — count the use.
            learnedRoutineStore.recordSkillUse(routine.id)
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Learned replay done")
            speak("Seekha hua kaam dobara kar diya hai.")
        })
        return true
    }

    private suspend fun executeLearnedStep(
        step: LearnedStep,
        acc: JarvisAccessibilityService?
    ): Boolean {
        return when (step.action.uppercase()) {
            "OPEN_APP" -> acc?.launchApp(step.target) ?: false
            "SCROLL" -> acc?.scrollScreen(step.target.ifBlank { "DOWN" }) ?: false
            "NAVIGATE" -> acc?.performSystemNavigation(step.target) ?: false
            "MEDIA_CONTROL" -> acc?.controlMediaPlayback(step.target) ?: false
            "FLASHLIGHT" -> acc?.toggleFlashlight(step.target == "true") ?: false
            "VOLUME" -> acc?.setMediaVolumePercent(step.target.toIntOrNull() ?: 50) ?: false
            "WAIT" -> true
            "YOUTUBE_SEARCH" -> {
                // 1.34.0 (BRW-5): intent-only fallback — the search
                // page opens without Accessibility; finding/playing
                // the first video still needs it.
                if (acc == null) {
                    val query = step.input ?: step.target
                    if (query.isBlank()) return false
                    val url = "https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(query, "UTF-8")
                    BrowserUrlOpener.openUrl(context, url)
                } else {
                    acc.searchYouTube(step.input ?: step.target)
                }
            }
            "SAVE_MEMORY" -> {
                prefs.addMemory(step.input ?: step.target)
                true
            }
            // 1.30.0 (S8): the vocabulary the recorder can emit but
            // the replayer could not execute — every one reuses the
            // same primitive the autonomous loop uses for the same
            // action (no second implementation).
            "TAP" -> {
                // target = element text (or "x,y" coordinates).
                val coords = step.target.split(",").mapNotNull { it.trim().toIntOrNull() }
                if (coords.size == 2) {
                    acc?.tapCoordinates(coords[0], coords[1]) ?: false
                } else if (acc == null || step.target.isBlank()) {
                    false
                } else {
                    // Text match on a fresh snapshot, clickable
                    // first — the same node the loop would tap.
                    val snap = runCatching { acc.captureScreenSnapshot() }.getOrNull()
                        ?: return false
                    val needle = step.target.lowercase()
                    val el = snap.elements.firstOrNull {
                        (it.text.lowercase().contains(needle) ||
                            it.contentDesc.lowercase().contains(needle)) && it.isClickable
                    } ?: snap.elements.firstOrNull {
                        it.text.lowercase().contains(needle) ||
                            it.contentDesc.lowercase().contains(needle)
                    } ?: return false
                    acc.tapNode(el.id)
                }
            }
            "TYPE" -> {
                val text = step.input ?: step.target
                if (text.isBlank()) false
                else acc?.typeText(null, text, pressEnter = false) ?: false
            }
            "CALL" -> {
                // 1.36.18 (Unrestricted C1/C6): the replay dials
                // via CallDialer (CallPower.dial, no Accessibility)
                // — a learned call routine must not die when the
                // service is off. Confirmation (SL-5) is the
                // plan/loop gate's job, as before; this branch
                // only dials. The outgoing-dial note is written
                // by CallPower.dial itself.
                when (CallDialer.dial(context, step.target, prefs.friendContact)) {
                    is CallDialer.DialOutcome.Dialled -> true
                    is CallDialer.DialOutcome.DialerOpened -> true
                    is CallDialer.DialOutcome.Failed -> false
                }
            }
            "GMAIL" -> {
                // target = recipient; input = "subject|body" or
                // just the body. Same client the plan executor
                // uses for GMAIL_SEND.
                val to = step.target
                if (to.isBlank()) {
                    false
                } else {
                    val raw = step.input.orEmpty()
                    val (subject, body) = if (raw.contains("|")) {
                        val idx = raw.indexOf("|")
                        raw.substring(0, idx).trim() to raw.substring(idx + 1).trim()
                    } else {
                        "" to raw
                    }
                    when (GoogleClient.gmailSend(context, to, subject, body)) {
                        is GoogleClient.SendResult.Ok -> true
                        is GoogleClient.SendResult.Err -> false
                    }
                }
            }
            "BUILD" -> {
                // target = project name — re-create + validate the
                // same way the loop's CREATE_PROJECT does.
                val name = step.target.ifBlank { "jarvis-site" }
                runCatching {
                    ProjectStore.createProject(context, name, null)
                    val v = ProjectStore.validateProject(context, name)
                    lastBuildValidation = v
                    lastBuildWritten = v.ok
                    lastBuildProject = name
                    v.ok
                }.getOrDefault(false)
            }
            else -> false
        }
    }

    /**
     * 1.4.25-PRO Step 1C (1d): replay steps whose nature is
     * screen-changing — the replay must observe a screen change
     * after them. WAIT / SAVE_MEMORY / FLASHLIGHT / VOLUME /
     * MEDIA_CONTROL are screen-invariant by nature and keep their
     * dispatch / system-call ok.
     */
    private fun replayStepNeedsScreenChange(action: String): Boolean =
        action.uppercase() in setOf("OPEN_APP", "SCROLL", "NAVIGATE", "YOUTUBE_SEARCH")

    /**
     * 1.4.25-PRO Step 1C (1d): the Step 1B screen-change
     * comparison, shared by verifyStepEvidence and the replay
     * check — formatted-tree hash, owning package, or element set.
     */
    private fun snapshotsDiffer(a: ScreenSnapshot, b: ScreenSnapshot): Boolean =
        a.formattedTree.hashCode() != b.formattedTree.hashCode() ||
            a.packageName != b.packageName ||
            a.elements != b.elements

    /**
     * Records ONLY the safe, repeatable subset of a loop step
     * into the current routine buffer — and ONLY when the step
     * actually succeeded (1.4.25-PRO Step 2A, H4 ok-filter:
     * `ok == false` returns immediately, so a failed
     * intermediate step can never ride along into a routine
     * that a later VERIFIED exit persists). Send / pay / delete /
     * type / tap / call / project steps are never recorded:
     * their targets (contacts, message text, node ids, file
     * content) must never become a replayable template, and
     * recordStep() itself rejects sensitive-looking values as
     * a backstop. finishRoutine() persists the buffer only for
     * a verified, completed task; failures clear it.
     * NOTE: an AMBIGUOUS-continue step whose action returned
     * ok stays buffered (acceptable — the later VERIFIED exit
     * re-checks evidence before anything persists); do NOT add
     * a second filter here.
     */
    private fun recordLoopStep(d: AgentDecision, ok: Boolean) {
        if (!ok) return
        when (d.action) {
            "OPEN_APP" -> learnedRoutineStore.recordStep("OPEN_APP", d.appName)
            "SCROLL" -> learnedRoutineStore.recordStep("SCROLL", d.direction)
            "NAVIGATE" -> learnedRoutineStore.recordStep("NAVIGATE", d.navTarget)
            "MEDIA_CONTROL" -> learnedRoutineStore.recordStep("MEDIA_CONTROL", d.text)
            "FLASHLIGHT" -> learnedRoutineStore.recordStep("FLASHLIGHT", d.enableFlag.toString())
            "VOLUME" -> learnedRoutineStore.recordStep("VOLUME", d.volumePercent.toString())
            "WAIT" -> learnedRoutineStore.recordStep("WAIT", "", waitMs = 1000L)
            "YOUTUBE_SEARCH" -> learnedRoutineStore.recordStep("YOUTUBE_SEARCH", "", input = d.text)
            "SAVE_MEMORY" -> learnedRoutineStore.recordStep("SAVE_MEMORY", "", input = d.memoryNote)
            else -> Unit
        }
    }

    /**
     * Global-learning upload (1.4.0, gated, best-effort, never
     * blocking): only when a licence is activated AND the
     * opt-out is off. Payload is ONLY the generic action
     * sequence (action names, no targets, no inputs, no
     * utterances, no chat, no whiteboard images) PLUS the
     * licence auth the server requires (licence_key +
     * device_id, path (b) of /api/patterns — without them the
     * server returns 401). A blank key skips the upload
     * entirely (never send an empty-key request). A failed
     * upload is logged, never retried silently and never
     * shown as success.
     */
    private fun maybeUploadLearnedPattern(routine: LearnedRoutine) {
        scope.launch(Dispatchers.IO) {
            try {
                val lp = context.getSharedPreferences(LicencePrefs.PREFS_NAME, Context.MODE_PRIVATE)
                val activated = lp.getBoolean(LicencePrefs.KEY_ACTIVATED, false)
                val optOut = lp.getBoolean(LicencePrefs.KEY_OPT_OUT, false)
                if (!activated || optOut) return@launch
                // U10 (R1): licence key comes from the encrypted
                // store now (LicenceKeyStore) — never plain prefs.
                val licenceKey = LicenceKeyStore.get(context)
                if (licenceKey.isBlank()) {
                    JarvisStateRepository.addLog("Global-learning upload skipped: licence key blank.")
                    return@launch
                }
                val deviceId = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ANDROID_ID
                ) ?: ""
                if (deviceId.isBlank()) {
                    JarvisStateRepository.addLog("Global-learning upload skipped: device id unavailable.")
                    return@launch
                }
                // C-B1: map engine actions to the SERVER enums
                // (lib/patterns.ts ALLOWED_ACTIONS / TARGET_KINDS).
                // The old code sent target_kind "generic", which the
                // server rejects, and no template_hash, which the
                // server requires — both are fixed here. Steps with
                // no server-enum mapping are dropped, never invented.
                val mapped = mutableListOf<Pair<String, String>>()
                for (step in routine.steps) {
                    mapped.addAll(mapLearnedStepToServer(step.action))
                }
                if (mapped.isEmpty()) {
                    JarvisStateRepository.addLog("Global-learning upload skipped: no server-mappable kaam.")
                    return@launch
                }
                val stepsJson = JSONArray()
                for ((action, targetKind) in mapped) {
                    val obj = JSONObject()
                    obj.put("action", action)
                    obj.put("target_kind", targetKind)
                    stepsJson.put(obj)
                }
                // C-B1: template_hash exactly as the server computes
                // it — sha256 hex of canonical JSON
                // {"steps":[{"action":...,"target_kind":...},...]}
                // (key order action, target_kind; no spaces).
                val canonical = buildString {
                    append("{\"steps\":[")
                    mapped.forEachIndexed { i, (action, targetKind) ->
                        if (i > 0) append(",")
                        append("{\"action\":\"$action\",\"target_kind\":\"$targetKind\"}")
                    }
                    append("]}")
                }
                val hashBytes = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toByteArray(Charsets.UTF_8))
                val templateHash = hashBytes.joinToString("") { "%02x".format(it) }
                val body = JSONObject()
                body.put("template_hash", templateHash)
                body.put("steps", stepsJson)
                body.put("licence_key", licenceKey)
                body.put("device_id", deviceId)
                val conn = URL("$LICENCE_SERVER_URL/api/patterns").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                // C-B1: log the server's error DETAIL, not just the
                // HTTP code (the detail names the validation failure).
                // The request body (licence key) is never logged.
                val detail = if (code in 200..299) {
                    "ok"
                } else {
                    runCatching {
                        conn.errorStream?.bufferedReader()?.readText()?.take(300) ?: ""
                    }.getOrDefault("")
                }
                // 1.4.5 (item 10): upload failures are no longer
                // silent-or-identical. 400 = server validation
                // rejected the template; 409 = same template_hash
                // with different steps already exists (never
                // overwritten — that is the server's guard, not a
                // retryable error); other codes = transport/server.
                // A background upload must not spam chat on every
                // failure, so the distinction lands in Diagnostics
                // (user-visible via the bug-report section) + log.
                if (code !in 200..299) {
                    val upCode = when (code) {
                        400 -> "UPLOAD_400"
                        409 -> "UPLOAD_409"
                        else -> "UPLOAD_FAIL"
                    }
                    val upMsg = when (code) {
                        400 -> "Upload rejected (400 validation): $detail — template not saved."
                        409 -> "Upload conflict (409 same-hash-different-content): template already exists with different kaam — not overwritten."
                        else -> "Upload failed (HTTP $code): $detail"
                    }
                    JarvisStateRepository.addDiagnostic("patterns", upCode, upMsg)
                }
                JarvisStateRepository.addLog("Global-learning upload: HTTP $code $detail (generic template only)")
                conn.disconnect()
            } catch (e: Exception) {
                JarvisStateRepository.addLog("Global-learning upload failed (ignored): ${e.message}")
            }
        }
    }

    /** C-B1 mapping: engine action -> server (action, target_kind)
     *  pairs from lib/patterns.ts. Empty = unmappable, dropped. */
    private fun mapLearnedStepToServer(engineAction: String): List<Pair<String, String>> =
        when (engineAction.uppercase()) {
            "OPEN_APP" -> listOf("OPEN_APP" to "APP")
            "YOUTUBE_SEARCH" -> listOf("SEARCH" to "SEARCH_BOX")
            "YOUTUBE_PLAY" -> listOf(
                "SEARCH" to "SEARCH_BOX",
                "TAP_FIRST_RESULT" to "FIRST_RESULT"
            )
            "SCROLL" -> listOf("SCROLL" to "GENERIC_BUTTON")
            "NAVIGATE" -> listOf("NAVIGATE" to "GENERIC_BUTTON")
            "WAIT" -> listOf("WAIT" to "GENERIC_BUTTON")
            else -> emptyList()
        }

    /**
     * PATTERNS FETCH (audit gap): fetches owner-APPROVED patterns
     * (GET /api/patterns — the server returns approved=true rows
     * only) and surfaces them as CHAT SUGGESTIONS. They are NEVER
     * auto-applied and NEVER auto-executed: no routine is stored,
     * no step runs, the user must ask for a pattern by name for
     * anything to happen. Best-effort; failures are logged only.
     */
    /**
     * PATTERNS FETCH: fetches owner-APPROVED patterns (GET
     * /api/patterns — the server returns approved=true rows only)
     * and surfaces them as CHAT SUGGESTIONS. They are NEVER
     * auto-applied and NEVER auto-executed: no routine is stored,
     * no step runs, the user must ask for a pattern by name for
     * anything to happen. Best-effort; failures are logged only.
     *
     * 1.4.5 (item 10) fixes, both low-risk and user-visible:
     * (a) PAGINATION: the old code fetched ?limit=20 once and
     * ignored next_cursor, so only the first page ever showed.
     * Now it follows next_cursor (cap 5 pages / same-cursor
     * break, so a misbehaving server cannot loop forever).
     * (b) APPROVED-ONLY CLIENT VERIFY: the old code trusted the
     * server's approved-only claim without checking — now every
     * template with an explicit approved=false is dropped
     * client-side too (absent field = trusted, server default).
     */
    fun fetchPatternSuggestions() {
        scope.launch(Dispatchers.IO) {
            try {
                val allTemplates = mutableListOf<JSONObject>()
                var cursor: String? = null
                var pages = 0
                var fetchError: String? = null
                while (pages < 5) {
                    pages++
                    val url = buildString {
                        append("$LICENCE_SERVER_URL/api/patterns?limit=20")
                        if (!cursor.isNullOrBlank()) append("&cursor=$cursor")
                    }
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 15000
                    conn.readTimeout = 15000
                    val code = conn.responseCode
                    val text = if (code in 200..299) {
                        conn.inputStream.bufferedReader().readText()
                    } else {
                        runCatching {
                            conn.errorStream?.bufferedReader()?.readText()?.take(200) ?: ""
                        }.getOrDefault("")
                    }
                    conn.disconnect()
                    if (code !in 200..299) {
                        fetchError = "HTTP $code $text"
                        break
                    }
                    val root = JSONObject(text)
                    val templates = root.optJSONArray("templates")
                    if (templates != null) {
                        for (i in 0 until templates.length()) {
                            val t = templates.optJSONObject(i) ?: continue
                            // Approved-only client verify: drop any
                            // template that explicitly says approved=false.
                            if (t.has("approved") && !t.optBoolean("approved", true)) continue
                            allTemplates.add(t)
                        }
                    }
                    val next = root.optString("next_cursor", "")
                    if (next.isBlank() || next == cursor) break
                    cursor = next
                }
                if (fetchError != null) {
                    JarvisStateRepository.addLog("Pattern suggestions fetch failed: $fetchError")
                    return@launch
                }
                if (allTemplates.isEmpty()) {
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "Approved patterns: abhi koi approved pattern nahi mila (sirf sujhav dikhata hoon, auto-apply kabhi nahi)."
                    )
                    return@launch
                }
                val lines = StringBuilder(
                    "Approved patterns — sirf sujhav, auto-apply NAHI (kisi ko chalana ho to naam se bolo):"
                )
                for (t in allTemplates) {
                    val steps = t.optJSONObject("template")?.optJSONArray("steps")
                    val seq = StringBuilder()
                    if (steps != null) {
                        for (j in 0 until steps.length()) {
                            if (j > 0) seq.append(" → ")
                            seq.append(steps.optJSONObject(j)?.optString("action", "?") ?: "?")
                        }
                    }
                    lines.append("\n• ${t.optString("template_hash", "").take(8)}: $seq")
                }
                JarvisStateRepository.addChatMessage("Jarvis", lines.toString())
            } catch (e: Exception) {
                JarvisStateRepository.addLog("Pattern suggestions fetch failed (ignored): ${e.message}")
            }
        }
    }

    /**
     * 1.36.19 (L2/C1): the ceiling outcome for a loop run that hit
     * the watchdog / LLM budget. CONTINUED = a new chunk was queued
     * and the caller must reset the budget and keep looping.
     * PARKED = the day's chunk cap is hit — the task waits for the
     * user (reported BLOCKED, never FAILED). FAILED = nothing to
     * continue (no progress saved) — the caller runs the old
     * terminal FAILED path.
     */
    private enum class LoopCeilingOutcome { CONTINUED, PARKED, FAILED }

    /**
     * 1.36.19 (L2/C1): continuation instead of terminal FAILED at
     * a ceiling. When the loop hits the watchdog / LLM budget with
     * progress saved (a non-empty trajectory), the next chunk is
     * queued in the durable journal (same entry id, chunkIndex+1,
     * trajectory carried over, fresh budget) and the caller
     * continues in place with a fresh TaskBudget. When the day's
     * chunk cap (8) is hit, the task PARKS — the journal entry
     * stays resumable by hand, the outcome is BLOCKED, and the
     * user decides whether the work goes on. Never FAILED when
     * progress exists.
     */
    private suspend fun tryContinueLoopChunk(
        goal: String,
        reason: String,
        step: Int,
        trajectory: List<String>
    ): LoopCeilingOutcome {
        if (trajectory.isEmpty()) return LoopCeilingOutcome.FAILED
        val now = System.currentTimeMillis()
        val dayKey = TaskJournal.dayKeyFor(now)
        val entries = TaskJournalStore.load()
        val entryId = TaskJournal.entryId(TaskKind.LOOP, goal, dayKey)
        // 1.75.0 (VOICE_FIX L8): cap is NO-PROGRESS, not a
        // fixed chunk count — continue while the trajectory
        // keeps growing (runaway guard at 32 chunks).
        val existingEntry = entries.firstOrNull { it.id == entryId }
        val progressed = existingEntry == null ||
            trajectory.size > existingEntry.trajectory.size ||
            trajectory.lastOrNull() != existingEntry.trajectory.lastOrNull()
        if (!progressed || TaskJournal.continuationCount(entries, goal, dayKey) >= 32) {
            TaskJournalStore.markStatus(entryId, JournalStatus.PARKED)
            val chunkCount = TaskJournal.continuationCount(entries, goal, dayKey)
            val line = "Kaam $chunkCount hisso me bhi aage nahi badh raha — ab ruk raha hoon. Aage badhaun to bolo."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            planPersistChat()
            reportExecutorOutcome(
                ExecutorResultStatus.BLOCKED,
                line, "continuation cap hit ($chunkCount chunks)", speakResult = false
            )
            JarvisStateRepository.setAgentState(AgentRunState.WAITING_USER_REPLY, "Ruka hua — aage badhaun?")
            JarvisStateRepository.setCurrentGoal("")
            clearTaskScopedState()
            speak(line, alreadyPostedToChat = true)
            return LoopCeilingOutcome.PARKED
        }
        val chunkIndex = TaskJournal.continuationCount(entries, goal, dayKey)
        val existing = entries.firstOrNull { it.id == entryId }
        TaskJournalStore.upsert(
            JournalEntry(
                id = entryId,
                kind = TaskKind.LOOP,
                goal = goal,
                chunkIndex = chunkIndex,
                status = JournalStatus.QUEUED,
                stepIndex = step,
                trajectory = trajectory.takeLast(TaskJournal.MAX_TRAJECTORY),
                llmCallsUsed = 0,
                workUnitsDone = 0,
                skillId = "",
                remainingSkillSteps = emptyList(),
                browserTaskId = "",
                browserUrl = "",
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now,
                dayKey = dayKey,
                // 1.65.0 (§4.1): a continuation is the same run —
                // its origin / attendance / surface carry over.
                origin = existing?.origin ?: runOrigin.name,
                attendance = existing?.attendance ?: runAttendance.name,
                executionSurface = existing?.executionSurface ?: runExecutionSurface,
                seatId = existing?.seatId ?: ""
            )
        )
        val line = "Pehla hissa poora hua ($reason) — aage ka hissa continue kar raha hoon, hissa ${chunkIndex + 1}."
        JarvisStateRepository.addChatMessage("Jarvis", line)
        planPersistChat()
        JarvisStateRepository.addDiagnostic(
            "loop", "LOOP_CONTINUATION",
            "goal='${goal.take(80)}' chunk=$chunkIndex reason=$reason"
        )
        speak(line, alreadyPostedToChat = true)
        return LoopCeilingOutcome.CONTINUED
    }

    /**
     * 1.43.0 (F-2): run the read-only prefix early on an Incomplete
     * mic turn (1.75 s of silence, fragment) — snapshot + ONE
     * decideNextStep — while the user is still speaking. It never
     * executes, never posts chat, never speaks, never sets agent
     * state, and takes NO vision (a screenshot is the other slow
     * local step; the loop takes vision itself when it needs it).
     * Skipped while a task is already running. The job is cancelled
     * on mic stop, a stop command, and the next prefetch. Called
     * from the FGS mic listener (plain callback — launches its own
     * job and returns at once).
     */
    fun prefetchPartialTurn(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (isTaskRunning()) return
        cancelPartialPrefetch()
        partialPrefetchJob = scope.launch {
            try {
                val accService = JarvisAccessibilityService.instance
                val nowMs = System.currentTimeMillis()
                val snap = if (accService != null && cachedSnapshot != null &&
                    ScreenFreshnessPolicy.shouldReuseTree(
                        cachedSnapshotAtMs, accService.lastUiEventMs(), nowMs
                    )
                ) {
                    cachedSnapshot
                } else {
                    accService?.captureScreenSnapshot()?.also {
                        cachedSnapshot = it
                        cachedSnapshotAtMs = nowMs
                    }
                }
                val kind = loopWorkKind(trimmed, isChatTurn = false)
                val decision = llmClient.decideNextStep(
                    userGoal = trimmed,
                    stepNumber = 1,
                    previousActions = emptyList(),
                    recentChat = ContextWindowPolicy.window(
                        JarvisStateRepository.sectionChatLines()
                    ),
                    recentNotifications = JarvisStateRepository.recentNotifications.value.takeLast(5).map {
                        "[${it.packageName}] ${it.title}: ${it.text}"
                    },
                    screenTree = snap?.formattedTree ?: "",
                    hasSensitivePaymentScreen = snap?.hasSensitivePaymentPrompt ?: false,
                    isStuckWarning = false,
                    screenImageBase64 = null,
                    deadlineMs = 20_000L,
                    skillsContext = planSkillsContext(trimmed),
                    workKind = kind,
                    tabInventory = tabInventoryText(),
                    offerInventory = offerInventoryText()
                )
                partialPrefetch = PartialPrefetch(trimmed, kind, decision, System.currentTimeMillis())
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                JarvisStateRepository.addLog(
                    "Partial prefetch failed: ${(e.message ?: e.javaClass.simpleName).take(120)}"
                )
            }
        }
    }

    /** Cancel a pending / stale partial prefetch (mic stop, stop command, next prefetch). */
    fun cancelPartialPrefetch() {
        partialPrefetchJob?.cancel()
        partialPrefetchJob = null
        partialPrefetch = null
    }

    /**
     * 1.43.0 (F-7): event wait replacing the fixed inter-turn sleep.
     * Returns at once when there is no screen to watch (blind loop),
     * when the turn never touched the screen (chat turn), or when the
     * last action cannot change the screen (invariant actions); else
     * returns the moment the screen has been quiet for 50 ms, or when
     * [capMs] elapses — the cap is the backstop, never the wait. A
     * screen that keeps changing (video playing) still times out at
     * the cap, never spins.
     */
    private suspend fun waitForUiSettled(
        accService: JarvisAccessibilityService?,
        capMs: Long,
        isChatTurn: Boolean
    ) {
        if (accService == null || isChatTurn) return
        if (lastExecutedAction in setOf("FLASHLIGHT", "VOLUME", "MEDIA_CONTROL", "WAIT", "NONE")) return
        val quietMs = 50L
        val startMs = System.currentTimeMillis()
        var lastEventMs = accService.lastUiEventMs()
        if (startMs - lastEventMs >= quietMs) return
        while (true) {
            val now = System.currentTimeMillis()
            if (now - startMs >= capMs) return
            val cur = accService.lastUiEventMs()
            if (cur > lastEventMs) lastEventMs = cur
            if (now - lastEventMs >= quietMs) return
            delay(10)
        }
    }

    /**
     * 1.65.0 (§3.6): start thinking early (speculation). The model
     * call starts when the screen *looks* settled; while it thinks,
     * the live screen is polled every 120 ms (lastUiEventMs — a
     * cheap signal, no re-capture). On a change, the call is
     * cancelled and re-sent with a FRESH screen (SenseRound tree +
     * SoM from a new capture — the full OCR/vision path is not
     * re-run; the tree is the re-plan signal, and the image rides
     * unchanged). Max 2 restarts per step, then one final direct
     * decide after a full settle wait. Budget rule: every re-sent
     * call counts as an LLM call (noteLlmCall); when the budget
     * refuses a re-send, null is returned and the caller lets the
     * loop's ceiling logic decide (continue / park / fail).
     * Kill-switch: prefs.speculationEnabled (default ON).
     * The receiver scope is the loop's — the async decide and the
     * poll share it, so a loop cancel kills both together.
     */
    private suspend fun CoroutineScope.decideWithSpeculation(
        budget: TaskBudget,
        accService: JarvisAccessibilityService?,
        displayId: Int,
        initialScreenTree: String,
        speculate: Boolean,
        decide: suspend (screenTree: String) -> AgentDecision
    ): AgentDecision? {
        if (!speculate || accService == null) return decide(initialScreenTree)
        var restarts = 0
        var screenTree = initialScreenTree
        var lastEventMs = accService.lastUiEventMs()
        while (true) {
            val deferred = async { decide(screenTree) }
            var changed = false
            while (!deferred.isCompleted) {
                delay(ScreenSettle.SPECULATION_POLL_MS)
                if (accService.lastUiEventMs() != lastEventMs) {
                    changed = true
                    break
                }
            }
            if (!changed) return deferred.await()
            deferred.cancel()
            runCatching { deferred.await() }
            if (restarts >= ScreenSettle.MAX_SPECULATION_RESTARTS) {
                // Out of restarts: wait for a full settle (600 ms
                // quiet, 1.5 s cap), then one final direct decide
                // on the fresh screen.
                val waitStarted = System.currentTimeMillis()
                while (!ScreenSettle.isSettled(accService.lastUiEventMs(), System.currentTimeMillis()) &&
                    System.currentTimeMillis() - waitStarted < ScreenSettle.CAP_MS
                ) {
                    delay(ScreenSettle.SPECULATION_POLL_MS)
                }
                val fresh = accService.captureScreenSnapshot(displayId)
                return decide(SenseRound.toContextText(SenseRound.build(fresh, displayId)))
            }
            if (!budget.noteLlmCall()) return null
            restarts++
            val fresh = accService.captureScreenSnapshot(displayId)
            screenTree = SenseRound.toContextText(SenseRound.build(fresh, displayId))
            lastEventMs = accService.lastUiEventMs()
        }
    }

    private suspend fun runAutonomousLoop(
        initialGoal: String,
        memoryContext: String = "",
        // 1.28.0 (F15/F7): true only for turns launched from the
        // TALK branch (launchLoopTurn / the streaming fallback) —
        // a pure chat turn. Work turns (EXECUTE_LOOP, quick-path
        // fallback, learned replay) pass false (the default).
        isChatTurn: Boolean = false,
        // 1.30.0 (P2.1): trajectory seeded by a resume — the steps
        // the task had already done before the kill, so the
        // planner re-plans from where it got to, not from scratch.
        seededPreviousActions: List<String> = emptyList(),
        // 1.67.0 (S6f): budget seeded by a kill-resume — the
        // persisted counters from the LOOP journal entry / record
        // (restored via TaskBudget.restore with the NS-2 dead
        // interval, exactly like the plan path). Null = a fresh
        // run gets a fresh budget. A ceiling-hit chunk still gets
        // a FRESH budget (1.36.19 L2/C1) — this seed is only for
        // kill-resume, never for dodging ceilings.
        seededBudget: TaskBudgetState? = null,
        seededBudgetDeadMs: Long = 0L
    ) {
        var currentGoal = initialGoal
        loopUserCommand = initialGoal
        // A-C7: a new attempt starts with a clean buffer — a previous
        // attempt's steps must never leak into this task's routine.
        clearTaskScopedState()
        lastExecutedAction = ""
        lastBuildWritten = false
        // 1.9.0 (v2): loop milestone state is per-run, never carried
        // across tasks (DESIGN §3.2).
        loopLastActionKind = ""
        loopVerifiedSteps = 0
        // 1.32.0 (SPK-1/SPK-4/SPK-5): a deterministic speak turn
        // is handled WITHOUT the LLM — BEFORE the offline gate,
        // because a delayed speak and an echo are local (delay +
        // TTS) and must work offline too.
        val deterministicSpeak = TalkerReplyPolicy.parseDeterministicSpeakTurn(currentGoal)
        if (deterministicSpeak != null) {
            handleDeterministicSpeakTurn(deterministicSpeak, currentGoal)
            return
        }
        // Offline gate (1.4.0): cloud planning needs network.
        // 1.20.0: no on-device chat remains (Gemma removed), so
        // offline blocks the loop outright; no-AI local routines
        // already returned before this loop. Speak a clear warning
        // and do local work only — never fake a cloud answer while
        // offline.
        if (!isOnline()) {
            postYouLineOnce(currentGoal)
            speak("Internet nahi hai — online kaam (AI planning, browsing, cloud actions) abhi nahi ho payega. Sirf phone ke andar wale kaam kar sakta hoon, jaise torch, volume, ya pehle se downloaded cheezein.")
            // 1.8.0: BLOCKED, chat-only — the warning above was spoken.
            reportExecutorOutcome(
                ExecutorResultStatus.BLOCKED,
                "Internet nahi hai — online kaam abhi nahi ho payega.",
                "offline gate", speakResult = false
            )
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Offline — local work only")
            return
        }
        // 1.28.0 (F10): the loop task is in flight from here —
        // persist the minimal record (goal + startedAt). The
        // offline gate above returns before this, so an offline
        // turn never records a task that never started. Cleared
        // by clearTaskScopedState() on every terminal exit.
        // 1.67.0 (S6f): the budget is created BEFORE the persist
        // now, so the record + journal entry carry the restored
        // counters on a resume instead of 0/0.
        var budget = seededBudget?.let { TaskBudget.restore(it, seededBudgetDeadMs) } ?: TaskBudget()
        activeLoopBudget = budget
        persistLoopTaskRecord(currentGoal)
        // 1.15.0 memory-loss fix (F2): the in-loop restore is now just
        // the shared ensureChatRestored() (no-op after the first call).
        ensureChatRestored()
        postYouLineOnce(currentGoal)
        persistChat()
        JarvisStateRepository.setCurrentGoal(currentGoal)

        // 1.65.0 (§4.1/§4.3): snapshot the launcher's run context
        // into loop locals — a second run starting mid-loop must
        // never flip this run's origin, surface, or display. The
        // taint starts clean for this run.
        val loopOrigin = runOrigin
        val loopAttendance = runAttendance
        val loopExecutionSurface = runExecutionSurface
        val loopDisplayId = runDisplayId
        val loopTaint = runTaint
        loopTaint.clear()
        val loopRunId = activeExecutorCommand?.id ?: "loop-${System.currentTimeMillis()}"
        // The ONE execution entry for this run (§4.1): every
        // outward act flows through it (live re-check, RiskGuard,
        // origin, taint, pacing) before the dispatch.
        val actionExecutor = ActionExecutor(
            perform = { d, acc -> executeDecisionAction(d, acc) },
            origin = loopOrigin,
            taint = loopTaint,
            isConfirmed = { d -> sensitiveKeyFor(d) in confirmedSensitiveKeys },
            gameMode = { gameMode235 }
        )
        // Screen history for the journal digests (§3.8) — one
        // (skeleton, labels) pair per sense round.
        var lastHiddenFrameAtMs: Long = 0L
        val screenHistory = mutableListOf<Pair<String, List<String>>>()
        // The App Screen Map for native apps (§5) — loaded once,
        // grown every sense round, saved best-effort.
        var appScreenMap = runCatching {
            AppScreenMapStore.fromJson(JarvisStore.getSection(JarvisStore.SEC_APP_SCREEN_MAP) as? String)
        }.getOrDefault(AppScreenMap.AppMap())
        // The last screen the run saw (the stop summary's "seen").
        var lastSeenScreen = ""

        val previousActions = mutableListOf<String>()
        // 1.30.0 (P2.1): a resume seeds the trajectory (steps
        // already done + the unanswered question) — the planner
        // sees where the task got to before the kill.
        previousActions.addAll(seededPreviousActions)
        loopCancelled = false
        outboxSeq = 0
        var consecutiveBlankScreens = 0
        // 1.65.0 (§4.1): the run joins the inbox (RUNNING) — a
        // steer parks it, a hand-off waits on it, a cancel closes it.
        val (inboxAfterEnqueue, inboxRecord) = RunInbox.enqueue(
            loadInbox(), currentGoal, loopOrigin.name, System.currentTimeMillis()
        )
        saveInbox(inboxAfterEnqueue)
        runInboxId = inboxRecord.id
        // 1.65.0 (§4.2): a follow-up queued while a run was waiting
        // rides the next loop that starts (same conversation, FIFO)
        // — it is never lost, and it never starts a competing run.
        val queuedFollowUp = dequeueFollowUp()
        if (queuedFollowUp != null) {
            previousActions.add(
                "Follow-up (queued while a run was waiting): ${queuedFollowUp.goal}"
            )
            JarvisStateRepository.addDiagnostic(
                "inbox", "QUEUED_FOLLOWUP_INTERNAL", "purana queued follow-up context me liya"
            )
        }
        // R1 (N3): the loop is budget-gated, not step-counted. The
        // budget is per-run and in-memory (a LOOP task has no
        // persisted plan file — only PLAN tasks record budget in
        // agent_plan.json). Every decideNextStep call is one LLM
        // call (20 default / 40 hard); the watchdog is the time
        // bound. The loop runs until DONE (verified) or budget
        // exhausted or watchdog — never after N steps. The hub's
        // 5-calls/turn cap does NOT apply here: LlmClient calls
        // Gemini/Groq directly (BYOK). 1.36.19 (L2/C1): the budget
        // is a var — a continuation chunk resets it (fresh 15 min
        // / 20 calls) and the loop continues in place.
        currentLoopBudget = budget
        delegateDisabledForRun = false
        runWasSeeded = seededPreviousActions.isNotEmpty()
        currentRunTrajectory = seededPreviousActions.toList()
        // 1.67.0 (S6f): budget counters persist into the LOOP
        // record + journal on every step; a kill-resume restores
        // them via seededBudget (TaskBudget.restore). A
        // ceiling-hit chunk still gets a FRESH budget (L2/C1).
        var step = 1
        var lastScreenHash = 0
        var consecutiveSameScreenCount = 0
        // 1.41.0 (vc 106): consecutive blind sense rounds (the
        // cascade produced no perception at all) — the D2 exit is
        // driven by this, not by the blank snapshot's constant hash.
        var blindSteps = 0
        var parseErrorRetries = 0
        var rateLimitRetries = 0
        // 1.36.18 (Unrestricted U6/U1): one-shot repair context
        // for the NEXT decideNextStep call — the parse error text
        // after a PARSE_ERROR, or the refusal-re-ask hint after a
        // refusal reply. Consumed (cleared) by the decide call.
        var pendingParseRepair: String? = null
        var pendingReAskHint: String? = null
        var refusalReaskRetries = 0
        var intentExecuteRetries = 0
        var errorLadderRetries = 0
        // 1.5.1-PRO (L2): FAILED-evidence retries — one re-plan
        // when the action itself failed (ok=false). See the
        // FAILED branch below.
        var failedEvidenceRetries = 0
        // 1.43.0 (D-2): LLM time for the verdict's trail line.
        var totalLlmMs = 0L

        try {
            while (true) {
                // R1 (N3): watchdog — the 15-min stop, and the hard
                // LLM budget (the decideNextStep call below is the
                // call this check pays for). 1.36.19 (L2/C1): hitting
                // a ceiling with progress saved CONTINUES in a fresh
                // chunk (fresh budget, trajectory carried over)
                // instead of failing terminally. No progress, or the
                // day's chunk cap hit, keeps the old terminal path
                // (cap hit PARKS — tryContinueLoopChunk reports it —
                // never FAILED).
                if (budget.watchdogExpired() || !budget.noteLlmCall()) {
                    // 1.75.0 (VOICE_FIX L3): verified progress
                    // extends the budget in place; caps are
                    // runaway guards, not surrender points.
                    if (budget.extendForProgress(previousActions.size)) {
                        JarvisStateRepository.addDiagnostic(
                            "loop", "BUDGET_EXTENDED",
                            "progress=${previousActions.size} extensions=${budget.progressExtensions}"
                        )
                        continue
                    }
                    val reason = if (budget.watchdogExpired()) "watchdog" else "llm budget exhausted"
                    when (tryContinueLoopChunk(currentGoal, reason, step, previousActions)) {
                        LoopCeilingOutcome.CONTINUED -> {
                            budget = TaskBudget()
                            currentLoopBudget = budget
                            activeLoopBudget = budget
                            // L4/A1: the continuation re-stamps the
                            // loop record — the 30-min resume window
                            // renews, so an actively-progressing
                            // task never goes stale mid-work.
                            persistLoopTaskRecord(currentGoal)
                            updateLoopTaskRecord(currentGoal, previousActions.lastOrNull() ?: "", previousActions)
                            continue
                        }
                        LoopCeilingOutcome.PARKED -> return
                        LoopCeilingOutcome.FAILED -> {
                            // 1.36.19 (L1): no progress to continue —
                            // the old terminal FAILED path. The journal
                            // entry goes FAILED (resumable by hand).
                            markLoopJournalTerminal(currentGoal, JournalStatus.FAILED)
                            reportExecutorOutcome(
                                ExecutorResultStatus.FAILED,
                                if (reason == "watchdog") "15 minute ho gaye — kaam samay par poora nahi ho paya. Dobara bolo to phir se koshish karunga."
                                else "Kaam ka budget khatam ho gaya — kaam poora nahi ho paya. Dobara bolo to phir se koshish karunga.",
                                reason, speakResult = false
                            )
                            clearTaskScopedState()
                            JarvisStateRepository.setAgentState(
                                AgentRunState.IDLE,
                                if (reason == "watchdog") "Time khatm — kaam ruk gaya" else "Budget khatm — kaam ruk gaya"
                            )
                            JarvisStateRepository.setCurrentGoal("")
                            return
                        }
                    }
                }
                // A-M7: per-step connectivity re-check — offline
                // mid-task = pause (warn, do not complete, do not
                // persist a routine), not a faked continuation.
                // (1.20.0: no LOCAL-provider carve-out any more.)
                if (!isOnline()) {
                    // 1.75.0 (VOICE_FIX L5): offline = park +
                    // auto-resume. Speak once, wait for the
                    // network (bounded 10 min), continue the
                    // SAME loop — no user re-engagement needed.
                    speak(
                        "Internet chala gaya hai — kaam yahin roka hai, net aate hi khud aage badhaunga.",
                        terminal = true
                    )
                    JarvisStateRepository.setAgentState(
                        AgentRunState.WAITING_USER_REPLY, "Offline — net ka intezaar"
                    )
                    var waitedMs = 0L
                    while (!isOnline() && waitedMs < 600_000L) {
                        delay(5_000L)
                        waitedMs += 5_000L
                    }
                    if (isOnline()) {
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", "Net wapas aa gaya — kaam wahi se aage badha raha hoon."
                        )
                        persistChat()
                        continue
                    }
                    reportExecutorOutcome(
                        ExecutorResultStatus.BLOCKED,
                        "Internet nahi aaya — kaam park hai, net aane par dobara bolo to wahi se chalega.",
                        "offline mid-task park", speakResult = false
                    )
                    clearTaskScopedState()
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Paused offline mid-task")
                    JarvisStateRepository.setCurrentGoal("")
                    return
                }
                // R1 (no-step): plain-words status only — no count,
                // no "step" word. The telemetry card + overlay pill
                // show this line verbatim.
                JarvisStateRepository.setAgentState(
                    AgentRunState.THINKING,
                    "Soch raha hoon — screen dekh raha hoon…"
                )

                val accService = JarvisAccessibilityService.instance
                // 1.28.0 (F15/F7): a pure chat turn that never
                // mentions the screen needs no screen capture —
                // the snapshot is the slowest local step before
                // the first LLM call. The blank snapshot keeps
                // every downstream use (hash, payment flag,
                // elements) safe without a capture.
                // 1.79.0 (vc144, P5): per-action dependency map —
                // torch/time/call-by-number/volume/battery/HUD-hide
                // need no screen and no Accessibility; they skip
                // the snapshot and the blind exit entirely.
                val skipSnapshot = (isChatTurn && !mentionsScreen(currentGoal)) ||
                    !ChatLoopGuard.goalNeedsScreen(currentGoal)
                // 1.43.0 (F-3): the cached tree is reused while the
                // screen is unchanged (no UI event since the capture,
                // < 30 s old) — the snapshot is the slowest local
                // step before the first LLM call. A blind loop never
                // reuses (its blank tree must stay fresh, or the
                // stuck guard below could never fire).
                val snapshotNowMs = System.currentTimeMillis()
                val snapshotReused = !skipSnapshot && accService != null &&
                    cachedSnapshot != null && ScreenFreshnessPolicy.shouldReuseTree(
                        cachedSnapshotAtMs, accService.lastUiEventMs(), snapshotNowMs
                    )
                val snapshot = if (skipSnapshot) {
                    ScreenSnapshot(
                        packageName = "ChatTurn_NoScreenCapture",
                        elements = emptyList(),
                        hasSensitivePaymentPrompt = false,
                        formattedTree = "[No screen capture — pure chat turn]"
                    )
                } else if (snapshotReused) {
                    cachedSnapshot!!
                } else {
                    (accService?.captureScreenSnapshot() ?: ScreenSnapshot(
                        packageName = "AccessibilityService_Not_Connected",
                        elements = emptyList(),
                        hasSensitivePaymentPrompt = false,
                        formattedTree = "Accessibility Service is NOT enabled yet. Only conversational chat, OPEN_APP, or hardware actions are available."
                    )).also {
                        if (accService != null) {
                            cachedSnapshot = it
                            cachedSnapshotAtMs = snapshotNowMs
                        }
                    }
                }

                // 1.41.0 (vc 106) — PERCEPTION CASCADE: when
                // Accessibility is off, the Shizuku dump is the
                // fallback eyes (not the blank snapshot). The dump
                // is a shell call (~1-2 s), so it runs only when
                // the loop actually needs a screen (not a skipped
                // chat turn) and only when the user allowed Shizuku
                // hands. The a11y-ON path is untouched: the same
                // snapshot, the same hash, the same counting.
                val shizukuRoot = if (accService == null && !skipSnapshot &&
                    ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)
                ) {
                    ShizukuAgentHands.dumpUi()
                } else null
                val shizukuTree = shizukuRoot?.let { ShizukuAgentHandsPolicy.formatTree(it) }
                val shizukuNodeCount = shizukuRoot?.let { ShizukuAgentHandsPolicy.flattenNodes(it).size } ?: 0
                val perceptionSource = when {
                    skipSnapshot -> PerceptionCascade.PerceptionSource.BLANK
                    accService != null -> PerceptionCascade.PerceptionSource.A11Y_TREE
                    shizukuTree != null -> PerceptionCascade.PerceptionSource.SHIZUKU_DUMP
                    else -> PerceptionCascade.PerceptionSource.BLANK
                }
                // The tree the loop hashes, counts and hands to the
                // planner: the a11y tree when on, the Shizuku dump
                // tree when that is the source, else the blank
                // snapshot (which the cascade never trusts).
                val effectiveTree = when (perceptionSource) {
                    PerceptionCascade.PerceptionSource.SHIZUKU_DUMP -> shizukuTree!!
                    else -> snapshot.formattedTree
                }
                val perceptionElementCount = when (perceptionSource) {
                    PerceptionCascade.PerceptionSource.SHIZUKU_DUMP -> shizukuNodeCount
                    else -> snapshot.elements.size
                }

                // 1.28.3 (A-F4): the loop runs blind when the
                // Accessibility service is absent — say so once per
                // process run instead of silently running blind. A
                // pure chat turn that skips the snapshot by design
                // (skipSnapshot) is not blind; only a turn that
                // NEEDED a snapshot and got none counts.
                // 1.36.12 (D1): the old line promised "Guard dobara
                // ON karega" — FALSE. ShizukuGuard tries ONE restart
                // re-apply for a missing service, then declares it
                // ServiceAbsentUnrecoverable and stops retrying; only
                // a phone restart or a manual Settings toggle brings
                // the service back. The line now says the truth, and
                // points website work at the in-app browser (which
                // needs no Accessibility at all).
                // 1.41.0 (vc 106): the blind line posts only when
                // the cascade produced NO perception at all — a
                // Shizuku dump means the loop can see. When hands
                // are enabled but the dump failed, the line says
                // that (the dump, not Accessibility, is the missing
                // leg).
                if (!skipSnapshot && PerceptionCascade.isBlind(perceptionSource) && !blindAgentLinePosted) {
                    blindAgentLinePosted = true
                    val blindLine = if (ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)) {
                        "Screen nahi dekh pa raha hoon — Accessibility band hai aur Shizuku se screen dump nahi mila (Shizuku server check karo). Website ka kaam main apne browser se kar dunga, uske liye Accessibility nahi chahiye."
                    } else {
                        "Screen nahi dekh pa raha hoon — Accessibility service band hai. Phone restart karke ya Settings se ON karo. Website ka kaam main apne browser se kar dunga, uske liye Accessibility nahi chahiye."
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", blindLine)
                    persistChat()
                }

                // 1.4.25-PRO Step 1B (1f): pre-action music state for
                // the MEDIA_CONTROL evidence check — captured next to
                // the pre-action screen snapshot, before the LLM
                // decides and the action runs. Null when the service
                // is absent (unknown state, never treated as a
                // success by the evidence check).
                val preMusicActive = accService?.isMusicActive()

                // Stuck-loop detection (A-M11): stuck needs 2+
                // CONSECUTIVE unchanged screens, and screen-invariant
                // actions (volume / flashlight / media / WAIT) never
                // count — an unchanged screen is EXPECTED after them.
                // 1.41.0 (vc 106): the hash is the EFFECTIVE tree
                // (a11y tree or Shizuku dump), and a BLANK reading
                // never counts — its constant hash is not evidence
                // that the screen stopped moving.
                val currentHash = effectiveTree.hashCode()
                val lastWasInvariant = lastExecutedAction in
                    setOf("FLASHLIGHT", "VOLUME", "MEDIA_CONTROL", "WAIT")
                // 1.43.0 (F-3): a REUSED snapshot never counts toward
                // stuck (same guard as a skipped snapshot) — the
                // tree is identical by construction, so counting it
                // would cry stuck on a screen that never changed.
                if (!snapshotReused) {
                    if (step > 1 && currentHash == lastScreenHash && !lastWasInvariant &&
                        PerceptionCascade.countsTowardStuck(perceptionSource)
                    ) {
                        consecutiveSameScreenCount++
                    } else if (currentHash != lastScreenHash || lastWasInvariant) {
                        consecutiveSameScreenCount = 0
                    }
                }
                lastScreenHash = currentHash
                // 1.28.0 (F15/F7): a skipped snapshot has a constant
                // hash, so the counter above would count it as
                // "stuck" — a chat turn is never stuck on a screen
                // it never captured.
                val isStuck = !skipSnapshot && !snapshotReused && consecutiveSameScreenCount >= 2

                // 1.36.12 (D2): a BLIND loop is stuck by definition —
                // with no Accessibility service the snapshot is the
                // same blank tree every step, so isStuck fires on
                // step 3 and the loop would otherwise spin until the
                // 15-min watchdog, answering every new message with
                // the busy line. End it here, FAILED, with the
                // guidance line: the user restarts it from Settings
                // (or the website task is routed to the browser agent
                // before it ever reaches this loop). Screen-invariant
                // actions (OPEN_APP / hardware) are exempt — a blind
                // loop CAN still launch an app, so only a blind loop
                // that has already failed to change the screen twice
                // ends here.
                // 1.41.0 (vc 106): the exit is now driven by the
                // blind-steps counter — the loop is blind when the
                // cascade produced no perception at all. The old
                // rule fired on the blank snapshot's constant hash,
                // which is not "stuck" — it is "blind". Same
                // fail-fast, honest reason.
                if (perceptionSource == PerceptionCascade.PerceptionSource.BLANK && !skipSnapshot && !lastWasInvariant) {
                    blindSteps++
                } else {
                    blindSteps = 0
                }
                if (blindSteps >= 2 && accService == null) {
                    // Spoken explicitly first (the report below is
                    // speakResult=false, like the offline exit) — the
                    // user is voice-first and must hear why it stopped.
                    val blindReason = if (ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)) {
                        "Screen nahi dekh pa raha hoon — Accessibility band hai aur Shizuku se screen dump nahi mila, isliye aage badh nahi paya. Shizuku server check karo ya Settings se Accessibility ON karo, phir dobara bolo."
                    } else {
                        "Screen nahi dekh pa raha hoon — Accessibility service band hai, isliye aage badh nahi paya. Phone restart karke ya Settings se ON karo, phir dobara bolo."
                    }
                    speak(blindReason)
                    reportExecutorOutcome(
                        ExecutorResultStatus.FAILED,
                        "$blindReason Website ka kaam main apne browser se kar dunga.",
                        "blind loop (no perception — no Accessibility, no Shizuku dump)", speakResult = false
                    )
                    clearTaskScopedState()
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Ruk gaya — Accessibility band hai")
                    JarvisStateRepository.setCurrentGoal("")
                    return
                }

                // Capture live Multimodal Vision screenshot if enabled and needed
                // 1.28.0 (F15/F7): never for a skipped-snapshot chat
                // turn — the screenshot is the other slow local step.
                // 1.41.0 (vc 106): when the cascade source is the
                // Shizuku dump, the frame comes from a shell
                // screencap (MediaProjection is NOT used here — it
                // needs per-session consent). The element count is
                // the cascade's count (dump nodes when the dump is
                // the source).
                val needsVisualSight = !skipSnapshot && prefs.visionModeEnabled &&
                    (accService != null || perceptionSource == PerceptionCascade.PerceptionSource.SHIZUKU_DUMP) && (
                        isStuck ||
                            perceptionElementCount < 4 ||
                            mentionsScreen(currentGoal)
                        )
                // 1.43.0 (F-3): never capture twice in one turn —
                // a vision shot < 5 s old on an unchanged screen is
                // reused (the prefetch never takes vision, so the
                // cache here is always this turn's or an earlier
                // turn's shot).
                val visionNowMs = System.currentTimeMillis()
                val visionReused = needsVisualSight && cachedVisionBase64 != null &&
                    ScreenFreshnessPolicy.shouldReuseVision(
                        cachedVisionAtMs, accService?.lastUiEventMs() ?: 0L, visionNowMs
                    )
                val visionBase64 = if (!needsVisualSight) {
                    null
                } else if (visionReused) {
                    cachedVisionBase64
                } else {
                    (accService?.captureScreenshotBase64() ?: ShizukuAgentHands.screencapBase64())?.also {
                        cachedVisionBase64 = it
                        cachedVisionAtMs = visionNowMs
                    }
                }

                val recentChat = ContextWindowPolicy.window(
                    JarvisStateRepository.sectionChatLines()
                )
                // R3.1: live-screen OCR text rides with the node tree
                // when the watch has a fresh, non-excluded frame —
                // buttons the node tree misses (WebView / canvas /
                // Flutter text) become visible to the planner.
                // Excluded (sensitive) frames never reach the prompt.
                val liveOcrText = liveWatcher()?.latestFrame
                    ?.takeIf { !it.excluded && System.currentTimeMillis() - it.atMs < 3_000 }
                    ?.text?.takeIf { it.isNotBlank() }
                    // 1.43.0 (F-3): drop OCR text the node tree
                    // already contains — the planner already sees
                    // those words (WebView/canvas text the tree
                    // misses still rides through).
                    ?.takeUnless { ScreenFreshnessPolicy.shouldDropOcr(it, snapshot.formattedTree) }
                // 1.28.0 (F15/F7): a skipped-snapshot chat turn
                // sends NO screen tree (and no live OCR text — it
                // is screen content too).
                // 1.41.0 (vc 106): the tree is the EFFECTIVE tree —
                // the a11y tree when on, the Shizuku dump tree when
                // that is the cascade source. (The payment-prompt
                // flag below still comes from the a11y snapshot —
                // the dump has no such flag, an honest limit.)
                val screenTreeForPlanner = if (skipSnapshot) {
                    ""
                } else if (liveOcrText != null) {
                    effectiveTree +
                        "\n[Live screen OCR — screen par dikh raha text]\n$liveOcrText"
                } else {
                    effectiveTree
                }

                // 1.65.0 (§3.1/§3.7/§3.8/§5): the display-scoped
                // sense round. The effective tree above is unchanged
                // (the main-path prompt is byte-identical to 1.54.0);
                // the SenseRound view rides ALONGSIDE it — the
                // numbered tree + SoM list the model taps by number.
                // Built HERE, before the blank-screen check below
                // reads it (the declaration used to sit after its
                // first use — a latent compile error the 1.65.0
                // harness caught). Pure build from the snapshot;
                // the same snapshot the rest of the round uses.
                val senseRound = if (skipSnapshot) null else SenseRound.build(snapshot, loopDisplayId)
                if (!skipSnapshot) {
                    // Taint: reading another app's screen is reading
                    // outside text — the run is tainted from here on
                    // (its sends always confirm, §3.7). Jarvis's own
                    // screens are not outside text.
                    if (snapshot.packageName != BuildConfig.APPLICATION_ID &&
                        snapshot.packageName !in setOf(
                            "AccessibilityService_Not_Connected",
                            "ChatTurn_NoScreenCapture", "unknown"
                        )
                    ) {
                        loopTaint.mark()
                    }
                    // Seat heartbeat: the holder heartbeats every
                    // sense round (a dead holder's seat goes stale
                    // in 15 min, reclaimed by the backstop tick).
                    runSeatId?.let {
                        seatState = PhoneSeats.heartbeat(seatState, it, System.currentTimeMillis())
                    }
                    lastSeenScreen = snapshot.packageName
            // 1.65.0 (§4.2): screen off + no helper display = the
            // run cannot act — park honestly instead of spinning on
            // an empty screen. A hidden run with the helper up keeps
            // going (the hidden display works with the main screen
            // off); a foreground run always parks (its surface is off).
            if (!skipSnapshot && isScreenOff() &&
                (loopExecutionSurface == "foreground" || !helperDisplayUp())
            ) {
                markLoopJournalTerminal(currentGoal, JournalStatus.PAUSED)
                runInboxId?.let { id ->
                    val inbox = loadInbox()
                    val updated = RunInbox.Inbox(inbox.runs.map {
                        if (it.id == id) it.copy(
                            state = RunInbox.RunState.PAUSED,
                            updatedAtMs = System.currentTimeMillis(),
                            reason = "screen off, helper display down"
                        ) else it
                    })
                    saveInbox(updated)
                }
                JarvisStateRepository.setAgentState(
                    AgentRunState.IDLE,
                    "Screen off hai — kaam ruk gaya. Screen on karke Work tab se resume kar sakte ho."
                )
                JarvisStateRepository.setCurrentGoal("")
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    "Screen off hai aur helper display bhi nahi hai — isliye ye kaam rok diya. Screen on karke Work tab se dobara shuru kar sakte ho."
                )
                runCatching { persistChat() }
                clearTaskScopedState()
                return
            }
            // 1.65.0 (§3.12): a protected (black/empty) screen
            // hands over to the user — two consecutive blank sense
            // rounds (the first may be a transient load), then the
            // run parks on the main screen for the user to take
            // over. A disconnected Accessibility service is a
            // different failure (notConnected) and never parks here.
            if (!skipSnapshot && senseRound?.isBlank == true && senseRound?.notConnected != true) {
                consecutiveBlankScreens++
                if (consecutiveBlankScreens >= 2) {
                    val reason = "Screen khaali/protected dikh rahi hai — aap khud dekh lo."
                    markLoopJournalTerminal(currentGoal, JournalStatus.WAITING_USER)
                    runInboxId?.let { id ->
                        saveInbox(RunInbox.handback(loadInbox(), id, reason, System.currentTimeMillis()))
                    }
                    JarvisStateRepository.setAgentState(
                        AgentRunState.IDLE,
                        "Paused — screen protected/khaali hai."
                    )
                    JarvisStateRepository.setCurrentGoal("")
                    JarvisStateRepository.addChatMessage("Jarvis", reason)
                    runCatching { persistChat() }
                    clearTaskScopedState()
                    return
                }
            } else {
                consecutiveBlankScreens = 0
            }
            // 1.65.0 (§4.1): the global pause — a paused phone
            // halts running work at the next step (the step already
            // sensed is dropped, never executed).
            if (runCatching { PhoneControlStore.load(context) }.getOrNull()?.paused == true) {
                markLoopJournalTerminal(currentGoal, JournalStatus.PAUSED)
                runInboxId?.let { id ->
                    val inbox = loadInbox()
                    val updated = RunInbox.Inbox(inbox.runs.map {
                        if (it.id == id) it.copy(
                            state = RunInbox.RunState.PAUSED,
                            updatedAtMs = System.currentTimeMillis(),
                            reason = "global pause on hai"
                        ) else it
                    })
                    saveInbox(updated)
                }
                JarvisStateRepository.setAgentState(
                    AgentRunState.IDLE,
                    "Paused hai — Resume karo to aage badhunga."
                )
                JarvisStateRepository.setCurrentGoal("")
                runCatching { persistChat() }
                clearTaskScopedState()
                return
            }
            if (loopExecutionSurface == "hidden") {
                // 1.65.0 (§6.3): the HUD shows what the hidden
                // run is doing (and a ~1 fps still of the hidden
                // display — never the main screen). The still is
                // captured off the loop so a slow screenshot never
                // stalls a sense round.
                JarvisStateRepository.setHiddenRunLine("Hidden display par '$currentGoal' — step $step")
                // 1.65.0 rebase: the 1-second still throttle reads
                // the clock — declared here (it was used undeclared,
                // a latent compile error the harness caught).
                val nowMs = System.currentTimeMillis()
                if (accService != null && nowMs - lastHiddenFrameAtMs >= 1000L) {
                    lastHiddenFrameAtMs = nowMs
                    scope.launch {
                        val frame = runCatching {
                            accService.captureScreenshotBase64(loopDisplayId)
                        }.getOrNull()
                        if (!frame.isNullOrBlank()) {
                            // 1.65.0 (§3.10): the mini-screen still is
                            // bound to 360 px wide (JPEG 70) — a full
                            // 1080×1920 frame every second is wasted
                            // bandwidth into the HUD WebView. A failed
                            // downscale posts the original frame.
                            val still = runCatching {
                                val bytes = Base64.decode(frame, Base64.DEFAULT)
                                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    ?: return@runCatching frame
                                val width = 360
                                val height = (bitmap.height * width) / bitmap.width.coerceAtLeast(1)
                                val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
                                val out = java.io.ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
                                if (scaled != bitmap) scaled.recycle()
                                bitmap.recycle()
                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            }.getOrDefault(frame)
                            JarvisStateRepository.setHiddenRunFrame(still)
                        }
                    }
                }
            }
                }
                val somText = senseRound?.let { BrowserVision.somContextText(it.somElements) } ?: ""
                // ScreenJournal digests (§3.8): older screens fold
                // to one line each; a revisit is marked "Seen
                // before" (digits ignored, so a live price is not a
                // new screen).
                if (senseRound != null) {
                    val labels = snapshot.elements.mapNotNull {
                        val label = it.text.ifBlank { it.contentDesc }
                        if (label.isBlank()) null else label
                    }
                    screenHistory.add(senseRound.skeletonHash to labels)
                }
                val journalText = ScreenJournal.toContextText(ScreenJournal.fold(screenHistory))
                // App Screen Map (§5, native apps only — the browser
                // has its own map): recognise the screen, grow the
                // map, persist best-effort (a Store failure never
                // fails the step).
                var appMapText = ""
                if (!skipSnapshot && snapshot.packageName != BuildConfig.APPLICATION_ID) {
                    val appElements = snapshot.elements.map { el ->
                        AppScreenMap.AppElement(
                            anchor = el.viewId.ifBlank {
                                "${el.className}:${el.text.ifBlank { el.contentDesc }}"
                            },
                            role = if (el.isEditable) "input"
                            else if (el.isClickable) "button" else "text",
                            label = el.text.ifBlank { el.contentDesc },
                            x = el.bounds.left, y = el.bounds.top,
                            x2 = el.bounds.right, y2 = el.bounds.bottom
                        )
                    }
                    val skeletonHash = AppScreenMap.skeletonHash(
                        snapshot.packageName, "", appElements.map { it.anchor }
                    )
                    val (mapEntry, recogniseLine) = AppScreenMap.recognize(
                        appScreenMap, snapshot.packageName, skeletonHash, appElements
                    )
                    appMapText = recogniseLine +
                        if (mapEntry != null) "\n" + AppScreenMap.toContextText(mapEntry) else ""
                    appScreenMap = AppScreenMap.grow(
                        appScreenMap, snapshot.packageName, "",
                        AppScreenMap.screenKindFor("", appElements.map { it.label }),
                        skeletonHash, appElements
                    )
                    runCatching {
                        JarvisStore.setSection(
                            JarvisStore.SEC_APP_SCREEN_MAP,
                            AppScreenMapStore.toJson(appScreenMap)
                        )
                    }
                }
                val senseSuffix =
                    (if (somText.isNotBlank()) "\n$somText" else "") +
                    (if (journalText.isNotBlank()) "\n$journalText" else "") +
                    (if (appMapText.isNotBlank()) "\n$appMapText" else "")
                val recentNotifs = JarvisStateRepository.recentNotifications.value.takeLast(5).map {
                    "[${it.packageName}] ${it.title}: ${it.text}"
                }
                // 1.65.0 (§3.7): notification text is untrusted
                // outside text — a run that reads it into the prompt
                // is tainted (its sends always confirm, even when the
                // user named recipient + text).
                if (recentNotifs.isNotEmpty()) loopTaint.mark()

                // 1.4.7 (B): per-step LLM timing, so "task step
                // slow hai" is measurable from the log instead of
                // guessed (network + model latency dominates a
                // step; snapshot + execution are local).
                val llmStartMs = System.currentTimeMillis()
                // 1.43.0 (F-2): step 1 reuses the prefetched decision
                // when the final words match it exactly (same text,
                // same workKind, < 10 s old, no memory hint, no
                // resume-seeded trajectory) — the corrected words
                // always win (PartialPrefetchPolicy). The prefetched
                // snapshot still survives via the F-3 cache either
                // way. A consumed prefetch is cleared.
                val reusedPrefetch = if (step == 1 && memoryContext.isBlank() &&
                    seededPreviousActions.isEmpty()
                ) {
                    partialPrefetch?.takeIf {
                        PartialPrefetchPolicy.shouldReuse(
                            it.text, currentGoal, it.workKind,
                            loopWorkKind(currentGoal, isChatTurn),
                            it.atMs, System.currentTimeMillis(),
                            memoryContext.isNotBlank()
                        )
                    }
                } else null
                if (reusedPrefetch != null) {
                    partialPrefetch = null
                    partialPrefetchJob = null
                    JarvisStateRepository.addLog("Step 1 reused the partial prefetch (identical final words).")
                }
                // 1.65.0 (§3.6): speculation wraps the decide
                // call — the prefetch path bypasses it (no model
                // call at all), the chat path skips it (no screen
                // to settle on). A null return means the re-send
                // budget refused: let the ceiling logic decide
                // (the next iteration's watchdog check).
                val rawDecision = reusedPrefetch?.decision
                    ?: coroutineScope {
                        decideWithSpeculation(
                            budget = budget,
                            accService = accService,
                            displayId = loopDisplayId,
                            initialScreenTree = screenTreeForPlanner + backgroundTabDomContext() + senseSuffix,
                            speculate = !skipSnapshot && prefs.speculationEnabled
                        ) { tree ->
                            llmClient.decideNextStep(
                                userGoal = if (step == 1 && memoryContext.isNotBlank()) {
                                    "$currentGoal\n(Pehli baat-cheet se yaad: $memoryContext)"
                                } else {
                                    currentGoal
                                },
                                stepNumber = step,
                                previousActions = previousActions,
                                answeredClarifications = answeredClarifications,
                                recentChat = recentChat,
                                recentNotifications = recentNotifs,
                                screenTree = tree,
                                hasSensitivePaymentScreen = snapshot.hasSensitivePaymentPrompt,
                                isStuckWarning = isStuck,
                                screenImageBase64 = visionBase64,
                                budgetLine = budget.summaryForPrompt(),
                                // 1.28.0 (F12): per-turn deadline — ~20 s for
                                // chat turns, ~30 s for agent steps.
                                deadlineMs = if (isChatTurn) 20_000L else 30_000L,
                                // 1.30.0 (S2): installed skills for this goal
                                // (keyword-overlap, ~2000 chars) — the planner
                                // sees what the phone can already do.
                                skillsContext = planSkillsContext(currentGoal),
                                // 1.34.0 (model router, design §4): chat turns
                                // use the fast model; a browser turn uses the
                                // strong model (multi-step browser plan).
                                workKind = loopWorkKind(currentGoal, isChatTurn),
                                // 1.36.18 (Unrestricted U6/U1): one-shot repair
                                // context — set by the PARSE_ERROR / refusal
                                // branches below, consumed here, cleared after.
                                parseRepair = pendingParseRepair,
                                reAskHint = pendingReAskHint,
                                tabInventory = tabInventoryText(),
                                offerInventory = offerInventoryText()
                            )
                        }
                    } ?: continue
                pendingParseRepair = null
                pendingReAskHint = null
                // 1.32.0 (SPK-3/SPK-5): sanitize the reply before
                // anything speaks it — tone-echo repair + address
                // name grounding. The chat line keeps the original
                // text (speak() re-sanitizes; the log below keeps
                // the raw thought).
                // 1.34.1 (F3): strip JSON FIRST — a reply that IS
                // JSON (or carries a JSON object) must never post/
                // speak raw (L3). This single point covers every
                // loop post/speak below (ERROR chat line, the
                // completion-held reply, the deferred completion
                // reply): they all read decision.reply.
                // 1.36.18 (U6): `var` — the blank-field inference
                // fill below may replace this with a filled copy.
                var decision = rawDecision.copy(
                    reply = TalkerReplyPolicy.sanitizeReply(
                        stripJsonFromReply(rawDecision.reply), prefs.addressName
                    )
                )
                val llmMs = if (reusedPrefetch != null) 0L else System.currentTimeMillis() - llmStartMs
                totalLlmMs += llmMs

                JarvisStateRepository.addLog(
                    "Turn $step Decision: action=${decision.action}, thought=${decision.thought}, kind=${decision.decisionKind}, llmMs=$llmMs"
                )
                // 1.75.0 (VOICE_FIX I1): intent is CONSUMED — a
                // work intent with action NONE re-asks once to
                // actually execute instead of ending as chat.
                if (IntentRoutePolicy.routeForIntentLabel(decision.intent) ==
                    IntentRoutePolicy.Route.EXECUTE &&
                    decision.action == "NONE" && !decision.askUser &&
                    !decision.isCompleted && intentExecuteRetries < 1
                ) {
                    intentExecuteRetries++
                    pendingReAskHint = "Intent '${decision.intent}' is WORK but action was NONE. " +
                        "Execute it now with a real action (browser/app/skill/search), " +
                        "or LEARN_SKILL if the capability is missing. Do not reply as chat."
                    continue
                }
                // Samajhdar P1: intent + distilled query ride to
                // diagnostics (fill-quality evidence).
                if (decision.intent.isNotBlank() || decision.searchQuery.isNotBlank()) {
                    JarvisStateRepository.addDiagnostic(
                        "intent", "DECISION_INTENT",
                        "intent=${decision.intent.take(40)} action=${decision.action} " +
                            "searchQuery=${decision.searchQuery.take(80)}"
                    )
                }

                // A-C6 / A-M1 / A-M2: error kinds NEVER complete,
                // NEVER persist a routine, NEVER index as success.
                when (decision.decisionKind) {
                    // 2.0.2: TIMEOUT shares the clean terminal path
                    // but ladderRetriesFor(TIMEOUT)=0 — no re-run.
                    "ERROR", PhoneReport2020Policy.KIND_TIMEOUT -> {
                        // 1.75.0 (VOICE_FIX L4): ERROR enters the
                        // ladder — retry-with-change (different
                        // route instruction), never terminal on
                        // first error.
                        val errorClass = ErrorTaxonomy.classify(decision.reply)
                        val taxonomyRung = ErrorTaxonomy.ladderRung(errorClass)
                        // 1.76.0 (vc141 point 7): taxonomy class
                        // picks the rung; safety/captcha/permission
                        // get NO rung — park+ask, never route around.
                        if (errorLadderRetries < PhoneReport2020Policy.ladderRetriesFor(decision.decisionKind) && taxonomyRung != null) {
                            errorLadderRetries++
                            val route = taxonomyRung
                            JarvisStateRepository.addDiagnostic(
                                "ladder", "ERROR_CLASS",
                                "class=${errorClass.name} rung=$route"
                            )
                            pendingReAskHint = ObstacleLadder.alternativeInstruction(
                                errorLadderRetries, route, decision.reply
                            )
                            JarvisStateRepository.addChatMessage(
                                "Jarvis", "Jawab me error aaya — dusre route se koshish kar raha hoon."
                            )
                            persistChat()
                            delay(800L)
                            continue
                        }
                        // 1.32.0 (SPK-2): an ERROR reply goes to
                        // CHAT only. Speech is the fixed template,
                        // never the raw reply (which must never
                        // reach TTS). 1.34.1 (F3/F4): the reply
                        // carries no raw API body any more — the
                        // catch builds code + message only, and
                        // the JSON guard above strips any object.
                        // 2.0.3: LLM fail par bhi chup nahi —
                        // route ke hisaab se saaf jawab + agla
                        // kadam, chat ki pehli line == awaaz.
                        val failLine = PreRoute2030.fallbackLine(currentGoal)
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", failLine + "\n" + decision.reply)
                        persistChat()
                        speak(failLine, alreadyPostedToChat = true)
                        // 1.8.0: FAILED, chat-only — the reply above is in chat.
                        reportExecutorOutcome(
                            ExecutorResultStatus.BLOCKED,
                            ObstacleLadder.evidenceLine(
                                currentGoal,
                                ObstacleLadder.ROUTES.take(2), decision.reply
                            ).take(300),
                            "decision ERROR ladder exhausted", speakResult = false
                        )
                        clearTaskScopedState()
                        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Error — task stopped")
                        JarvisStateRepository.setCurrentGoal("")
                        return
                    }
                    "PARSE_ERROR" -> {
                        if (parseErrorRetries < 2) {
                            parseErrorRetries++
                            // 1.36.18 (Unrestricted U6): the retry
                            // is a REPAIR, not a repeat — the parse
                            // error text rides the next decide call
                            // (parseRepair), so the model can correct
                            // the JSON. The error text lives in the
                            // PARSE_ERROR decision's thought
                            // ("Exception: <msg>").
                            pendingParseRepair = decision.thought.ifBlank { "Previous reply was not valid decision JSON." }
                            // NATURAL_SPEECH: retry is process —
                            // chat-only, explicit (was speak()-
                            // attempted then filter-swallowed).
                            JarvisStateRepository.addChatMessage(
                                "Jarvis", "Jawab adhoora aaya — ek baar dobara koshish kar raha hoon."
                            )
                            persistChat()
                            // 1.43.0 (F-6): PARSE_ERROR retry sleep
                            // 2000 -> 500 ms — the model is ready
                            // immediately, the sleep is not load-bearing.
                            delay(500L)
                            continue
                        }
                        speak(PreRoute2030.fallbackLine(currentGoal))
                        // 1.8.0: FAILED, chat-only — the line above was spoken.
                        reportExecutorOutcome(
                            ExecutorResultStatus.FAILED,
                            "Jawab baar-baar adhoora aaya, isliye kaam rok diya hai.",
                            "decision PARSE_ERROR", speakResult = false
                        )
                        clearTaskScopedState()
                        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Parse error — task stopped")
                        JarvisStateRepository.setCurrentGoal("")
                        return
                    }
                    "RATE_LIMITED" -> {
                        if (rateLimitRetries < 2) {
                            rateLimitRetries++
                            // NATURAL_SPEECH: retry is process — chat-only.
                            JarvisStateRepository.addChatMessage(
                                "Jarvis", "Rate limit lag gaya hai — thodi der ruk kar dobara koshish kar raha hoon."
                            )
                            persistChat()
                            // 1.43.0 (F-6): RATE_LIMITED retry sleep
                            // 5000 -> 1000 ms (the 2 s 429 backoff in
                            // LlmClient stays — quota protection).
                            delay(1000L)
                            continue
                        }
                        speak(PreRoute2030.fallbackLine(currentGoal))
                        // 1.8.0: FAILED, chat-only — the line above was spoken.
                        reportExecutorOutcome(
                            ExecutorResultStatus.FAILED,
                            "Rate limit baar-baar lag raha hai, isliye kaam rok diya hai.",
                            "decision RATE_LIMITED", speakResult = false
                        )
                        clearTaskScopedState()
                        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Rate limited — task stopped")
                        JarvisStateRepository.setCurrentGoal("")
                        return
                    }
                }

                // 1.36.18 (Unrestricted U1): refusal re-ask — the
                // model replied with a refusal ("main nahi kar
                // sakta" / "I can't" / "no option") while attempting
                // NOTHING (action NONE, no question, not done).
                // The refusal is never posted to chat and never
                // spoken: the turn re-asks ONCE with the refusal
                // named (reAskHint), so the model attempts the
                // closest real action or emits LEARN_SKILL. After
                // the one re-ask, a repeated refusal flows through
                // the normal path (and is spoken honestly — the
                // user hears what Jarvis could not do, with the
                // reason, never a bare "I can't").
                if (decision.action == "NONE" && !decision.askUser && !decision.isCompleted &&
                    refusalReaskRetries < 1 && RefusalDetector.isRefusalLine(decision.reply)
                ) {
                    refusalReaskRetries++
                    pendingReAskHint = "Refused with: \"${RefusalDetector.findRefusal(decision.reply)}\" (full reply: \"${decision.reply.take(200)}\")."
                    JarvisStateRepository.addLog("Refusal re-ask: ${RefusalDetector.findRefusal(decision.reply)}")
                    continue
                }

                // Speak reply if non-empty — but in fast mode (default),
                // intermediate step updates are chat-only, NOT spoken aloud.
                // Speaking every step serialises seconds of TTS in front of
                // the next action and is the biggest perceived slowdown.
                // Final answers, questions and casual chat are always spoken.
                // 1.4.23-PRO Item 2 (C2): a completion claim was
                // HELD, not spoken — when the model says the task
                // is done on a step that takes a real action, its
                // reply was neither posted to chat nor spoken until
                // the action's evidence had been checked at the exit
                // below. 1.36.19 (S-F/F1) OVERRIDES the hold: the
                // reply is spoken NOW (provisional) so the user
                // hears the result immediately instead of waiting
                // up to 60s for verification; verification still
                // runs and gates DONE, and a failed verification
                // speaks a correction (FAILED/UNVERIFIED branches
                // below). A question (askUser) and a pure chat turn
                // (NONE) are not completion claims and speak as before.
                var deferredCompletionReply: String? = null
                val isCompletionClaim = decision.isCompleted &&
                    decision.action != "NONE" && !decision.askUser
                if (decision.reply.isNotBlank()) {
                    if (isCompletionClaim) {
                        deferredCompletionReply = decision.reply
                    } else {
                        JarvisStateRepository.addChatMessage("Jarvis", decision.reply)
                        persistChat()
                        // 1.33.2 (J3): a loop decision that offers
                        // a browser search sets the cross-turn
                        // approval context — the next turn's
                        // affirmation ("kro") answers it.
                        recordBrowserSearchOffer(decision.reply)
                        // NATURAL_SPEECH: intermediate loop replies
                            // are CHAT-ONLY, never spoken — unless the
                            // turn is completed / a question / pure
                            // chat (NONE), or the user explicitly turned
                            // speakIntermediateSteps ON. The 1.36.18
                            // "<200 chars" clause that spoke every short
                            // step reply (audit R4) is deleted: progress
                            // is shown, the result is spoken.
                            val shouldSpeak = decision.isCompleted || decision.askUser ||
                                decision.action == "NONE" || prefs.speakIntermediateSteps
                            if (shouldSpeak) {
                            JarvisStateRepository.setAgentState(
                                AgentRunState.SPEAKING,
                                "Speaking: ${decision.reply}"
                            )
                            speak(
                                decision.reply, alreadyPostedToChat = true,
                                terminal = decision.isCompleted || decision.askUser ||
                                    decision.action == "NONE"
                            )
                        }
                    }
                } else if ((decision.isCompleted || decision.askUser) && !isCompletionClaim) {
                    // 1.4.3: a FINAL answer / question that arrives
                    // BLANK must not pass in silence (the old
                    // guard-only path). Speak a fixed fallback line
                    // as an audible marker. R1: the fallback is NOT
                    // the (blank) question, so no answer is waited
                    // for — the park path below still runs.
                    JarvisStateRepository.addLog(
                        "Blank final reply — speaking fallback line instead of silence."
                    )
                    JarvisStateRepository.setAgentState(
                        AgentRunState.SPEAKING,
                        "Speaking: fallback (blank reply)"
                    )
                    speak("Samajh nahi aaya — ek baar phir bolo?")
                }

                // R1 (no-step): a mid-task question from the model
                // is a PARK, never a voice-wait — the question is
                // already in chat (and spoken above). The Executor
                // stops here; the Talker tells the user the task is
                // waiting, and the answer arrives as a new command
                // (answeredClarifications carry it forward). The
                // ONLY mid-task stops are the 5 hard gates + the
                // watchdog — this is a park, not a gate.
                if (decision.askUser) {
                    clearTaskScopedState()
                    // 1.28.0 (F15/F10): the question parks here —
                    // the next user turn is its answer (or a topic
                    // change, which moots it). Set AFTER
                    // clearTaskScopedState above so it survives.
                    // 1.30.0 (T-3): parked + PERSISTED — a kill
                    // while waiting no longer loses the question.
                    planParkLoopQuestion(
                        decision.reply.ifBlank { "Sawal ka jawab chahiye." }.take(300),
                        currentGoal
                    )
                    JarvisStateRepository.setAgentState(
                        AgentRunState.IDLE,
                        "Paused — sawal ka jawab chahiye"
                    )
                    JarvisStateRepository.setCurrentGoal("")
                    reportExecutorOutcome(
                        ExecutorResultStatus.BLOCKED,
                        decision.reply.ifBlank { "Sawal ka jawab chahiye." }.take(300),
                        "askUser parked"
                    )
                    return
                }

                // 1.65.0 (§3.12): HAND_TO_USER — the run parks with
                // the reason (password / OTP / payment / a screen
                // the agent cannot read). The task moves to the MAIN
                // screen: the user does this step themselves, then
                // answers — the next turn resumes from the parked
                // question. The model never types a password.
                if (decision.action == "HAND_TO_USER") {
                    clearTaskScopedState()
                    val reason = decision.handReason.ifBlank { "Ye step main nahi kar sakta." }.take(300)
                    planParkLoopQuestion(reason, currentGoal)
                    markLoopJournalTerminal(currentGoal, JournalStatus.WAITING_USER)
                    // 1.65.0 (§4.1): the inbox records the handback
                    // (WAITING_USER + reason) — the run waits on the
                    // user, it is not dropped.
                    runInboxId?.let { id ->
                        saveInbox(RunInbox.handback(loadInbox(), id, reason, System.currentTimeMillis()))
                    }
                    JarvisStateRepository.setAgentState(
                        AgentRunState.IDLE,
                        "Paused — aapko karna hai: $reason"
                    )
                    JarvisStateRepository.setCurrentGoal("")
                    reportExecutorOutcome(
                        ExecutorResultStatus.BLOCKED,
                        "Ye step aapko karna hai — $reason. Ho jaye to batao, main aage badhunga.",
                        "hand_to_user parked"
                    )
                    return
                }

                // 1.65.0 (§3.8): UPDATE_PLAN — the model rewrites
                // its own plan checklist. The plan text joins the
                // trajectory (persisted — a kill resumes from it),
                // never the screen. No outward act, no gate.
                if (decision.action == "UPDATE_PLAN") {
                    val planLine = "Plan: ${decision.planText.take(300)}"
                    previousActions.add(planLine)
                    updateLoopTaskRecord(currentGoal, planLine, previousActions)
                    step++
                    continue
                }

                // A-C2 hard gate, before ANY execution.
                if (decision.action != "NONE") {
                    var gateOutcome: GateOutcome
                    var gateReason: String
                    checkExecutionGate(
                        decision, snapshot.hasSensitivePaymentPrompt, loopOrigin, loopTaint
                    ).let {
                        gateOutcome = it.first
                        gateReason = it.second
                    }
                    // 1.36.18 (Unrestricted U6): blank-field
                    // inference fill — a BLOCK_STEP for a blank
                    // EXECUTE_SKILL skillId gets ONE deterministic
                    // inference attempt (a UNIQUE keyword-overlap
                    // match over enabled installed skills). A
                    // filled decision re-runs the gate; a pass
                    // executes this step instead of re-planning.
                    // Ambiguous or no match = the block stands and
                    // the model re-plans from the block reason
                    // (already in previousActions below). FILE-path
                    // blanks ride that same re-plan path — the
                    // model fills the path from the goal text.
                    if (gateOutcome == GateOutcome.BLOCK_STEP) {
                        val filled = tryInferBlockedDecision(decision, gateReason, currentGoal)
                        if (filled != null) {
                            val retry = checkExecutionGate(
                                filled, snapshot.hasSensitivePaymentPrompt, loopOrigin, loopTaint
                            )
                            if (retry.first == GateOutcome.ALLOW) {
                                decision = filled
                                gateOutcome = GateOutcome.ALLOW
                                gateReason = ""
                                JarvisStateRepository.addLog(
                                    "U6 inference fill: EXECUTE_SKILL skillId=${filled.skillId}"
                                )
                            }
                        }
                    }
                    when (gateOutcome) {
                        GateOutcome.BLOCK_STEP -> {
                            previousActions.add("Step $step blocked by gate: $gateReason")
                            step++
                            continue
                        }
                        GateOutcome.PAUSE_TASK -> {
                            // 1.8.0: BLOCKED, fully announced —
                            // nothing was spoken for this pause.
                            reportExecutorOutcome(
                                ExecutorResultStatus.BLOCKED,
                                "Ruk gaya — $gateReason",
                                "gate PAUSE_TASK"
                            )
                            clearTaskScopedState()
                            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Paused — $gateReason")
                            JarvisStateRepository.setCurrentGoal("")
                            return
                        }
                        GateOutcome.ABORT_TASK -> {
                            speak("Theek hai, kaam rok diya.")
                            // 1.8.0: DECLINED, chat-only — the line above was spoken.
                            reportExecutorOutcome(
                                ExecutorResultStatus.DECLINED,
                                "User ne kaam rok diya.",
                                "gate ABORT_TASK", speakResult = false
                            )
                            clearTaskScopedState()
                            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Declined — task stopped")
                            JarvisStateRepository.setCurrentGoal("")
                            return
                        }
                        GateOutcome.ALLOW -> Unit
                    }
                }

                // Execute the chosen action
                // 1.4.23-PRO Item 2 (C1): the step result is kept for
                // the evidence check at the exit below — a failed
                // action (ok=false) must never be exited as DONE.
                var stepResult: ActionResult? = null
                if (decision.action != "NONE") {
                    // R1 (no-step): plain-words status only.
                    JarvisStateRepository.setAgentState(
                        AgentRunState.EXECUTING_STEP,
                        "Abhi ${loopActionLabel(decision)} kar raha hoon…"
                    )
                    // 1.65.0 (§3.3/§4.3): the live re-check needs a
                    // FRESH tree — the sense snapshot above is seconds
                    // old (the model call). Re-capture on this run's
                    // display now; when Accessibility is off and the
                    // Shizuku dump is the perception source, the fresh
                    // elements come from a fresh dump instead (the
                    // 1.41.0 hands path keeps working — an empty
                    // re-check would stop every tap there). A pure
                    // chat turn has no fresh tree — a tap there is
                    // stopped, never blind.
                    val freshElements: List<LiveRecheck.LiveElement> = if (skipSnapshot) {
                        emptyList()
                    } else if (accService != null) {
                        accService.captureScreenSnapshot(loopDisplayId).elements.map {
                            LiveRecheck.LiveElement(
                                it.id, it.text.ifBlank { it.contentDesc },
                                it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom
                            )
                        }
                    } else if (perceptionSource == PerceptionCascade.PerceptionSource.SHIZUKU_DUMP) {
                        val freshDump = ShizukuAgentHands.dumpUi()
                        val freshNodes = freshDump?.let { ShizukuAgentHandsPolicy.flattenNodes(it) } ?: emptyList()
                        freshNodes.map { node ->
                            LiveRecheck.LiveElement(
                                node.index, node.text.ifBlank { node.contentDesc },
                                node.bounds.left, node.bounds.top,
                                node.bounds.right, node.bounds.bottom
                            )
                        }
                    } else {
                        emptyList()
                    }
                    // 1.65.0 (§4.3): the seat is taken on FIRST phone
                    // touch, not at loop start — a chat-only run never
                    // holds the phone. A cancelled wait ends the run
                    // (the stop summary is posted by the cancel path).
                    val phoneTouchActions = setOf(
                        "TAP_NODE", "TAP_XY", "TYPE_TEXT", "LONG_PRESS_XY", "SCROLL", "OPEN_APP"
                    )
                    if (decision.action in phoneTouchActions && runSeatId == null) {
                        if (!waitForPhoneSeat(loopRunId, currentGoal.take(60))) {
                            previousActions.add("Step $step: seat wait cancelled — run stopped")
                            postStopSummary(actionExecutor, previousActions, lastSeenScreen, currentGoal)
                            return
                        }
                    }
                    // 1.65.0 (§4.1): the loop executes ONLY through
                    // the ActionExecutor now (live re-check, RiskGuard,
                    // origin, taint, pacing, then the dispatch). The
                    // other executeDecisionAction call sites are the
                    // non-loop paths (plan/skill/browser — recorded in
                    // APP_NOTES, not hidden).
                    val actionResult = actionExecutor.execute(
                        decision, accService, loopDisplayId, freshElements
                    )
                    stepResult = actionResult
                    previousActions.add("Step $step: ${actionResult.summary}")
                    // 1.30.0 (P2.1): keep the loop-task record current
                    // so a kill resumes with this step's context.
                    updateLoopTaskRecord(currentGoal, "Step $step: ${actionResult.summary}", previousActions)
                    // 1.11.0-PRO (self-extension, DESIGN §1): same
                    // detector call in the loop-action failure path.
                    // Only an UNKNOWN_ACTION failure can trigger it
                    // (parseDecisionJson already rejects actions
                    // outside the known set, so this is the narrow
                    // handler-missing case). The loop runs inside
                    // this same job; on EXTENDED_AND_VERIFIED the
                    // next LLM step can use the new skill via the
                    // normal findRoutine path, and the terminal
                    // outcome still flows through the existing
                    // reportExecutorOutcome -> bus -> verification
                    // gate (no second result emitted here).
                    if (!actionResult.ok && actionResult.summary.contains("UNKNOWN_ACTION")) {
                        val extOutcome = planMaybeExtend(
                            failure = ExecutorFailure(
                                stepKind = "LOOP_ACTION",
                                action = decision.action,
                                reason = actionResult.summary,
                                goalText = "",
                                planId = activeExecutorCommand?.id ?: ""
                            ),
                            runId = activeExecutorCommand?.id ?: "loop",
                            hasRealInput = true,
                            retryOriginal = null
                        )
                        previousActions.add(
                            "Turn $step self-extension: ${extOutcome::class.simpleName}"
                        )
                    }
                    // 1.4.25-PRO Step 2A (H4): record only ok steps.
                    // stepResult is non-null here — action != NONE,
                    // so executeDecisionAction just ran above.
                    recordLoopStep(decision, stepResult.ok)
                    lastExecutedAction = decision.action
                    // 1.9.0 (v2, DESIGN §3.2): loop milestone — only
                    // on a kind change, every 3rd verified step, or
                    // a > 60 s step, and only when this step's own
                    // evidence verifies. llmStartMs is the step's
                    // start (the LLM call opens the step).
                    maybeEmitLoopProgress(
                        decision, step, stepResult, snapshot, preMusicActive, llmStartMs
                    )
                }

                // Builder §5c: a failed build validation is NEVER a
                // success. One repair step (re-write the missing /
                // empty files on the next loop step), never a success
                // summary, never a silent return.
                if (decision.action in listOf(
                        "CREATE_PROJECT", "WRITE_PROJECT_FILE",
                        "PATCH_PROJECT_FILE")) {
                    val v = lastBuildValidation
                    // 2.1.0 F-15: beech me missing file repair-jaal
                    // nahi — final par hi repair.
                    if (v != null && !v.ok && ProjectBundle2100.shouldRepair(
                            decision.isCompleted, v.missingFiles,
                            v.emptyFiles, v.invalidRefs)) {
                        // 1.4.20 (item 4): the repair note names
                        // invalid refs too (nav/viewport/fetch
                        // failures), not just missing/empty — the
                        // loop machinery itself is unchanged.
                        val detail = (v.missingFiles.map { "$it missing" } +
                            v.emptyFiles.map { "$it khaali" } +
                            v.invalidRefs).joinToString(", ")
                        val repairNote = "Build validation fail ho gaya — $detail. In files ko dobara likh raha hoon, success tabhi bolunga jab validation OK ho."
                        JarvisStateRepository.addChatMessage("Jarvis", repairNote)
                        speak(repairNote, alreadyPostedToChat = true)
                        currentGoal = "$initialGoal (Repair: $detail dobara likhna hai)"
                        step++
                        continue
                    }
                }

                // A-M10: WRITE_PROJECT_FILE with written==false is
                // a FAILURE — speak/show it, never "Ho gaya", never
                // complete, never persist a routine for it.
                if (decision.action == "WRITE_PROJECT_FILE" && !lastBuildWritten) {
                    speak("File likh nahi paya — project ya file ka naam galat ho sakta hai. Dobara naam batao.")
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "WRITE_PROJECT_FILE fail ho gaya (written=false) — file disk par nahi likhi gayi."
                    )
                    // 1.8.0: FAILED, unannounced — the failure is
                    // already fully in chat AND spoken above.
                    reportExecutorOutcome(
                        ExecutorResultStatus.FAILED,
                        "File likh nahi paya — project ya file ka naam galat ho sakta hai.",
                        "WRITE_PROJECT_FILE written=false",
                        speakResult = false, chatResult = false
                    )
                    clearTaskScopedState()
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Write failed — task stopped")
                    JarvisStateRepository.setCurrentGoal("")
                    return
                }

                // 1.4.23-PRO Item 2 — VERIFIED EXIT (replaces the
                // old A-H2 "exit on isCompleted ONLY"). The model's
                // isCompleted word alone NEVER ends the task now:
                // the loop exits DONE only when the action's
                // evidence check passes (C1). An unverified exit
                // persists nothing and indexes nothing (C4).
                if (decision.isCompleted) {
                    // C6 approval guard: a step awaiting approval
                    // (the model's own askUser question, or a browser
                    // approval the action just asked — "Ye link
                    // kholun?") goes to WAITING_USER_REPLY, never
                    // DONE. The pending browser approval stays set
                    // for the next user command to answer, and the
                    // next loop start clears task state anyway.
                    // 1.36.12 (B4): the LOOP-TASK RECORD is cleared
                    // here — a task that ended waiting for approval
                    // is owned by the parked question / the pending
                    // approval, NOT by the auto-resume. Without this
                    // the record survived the BLOCKED exit and the
                    // next service restart relaunched the task
                    // ("Pichla kaam dobara shuru kar raha hoon")
                    // hours later. clearTaskScopedState never touches
                    // pendingBrowserApprovalUrl, so the approval
                    // itself survives for the next command.
                    if (decision.askUser || pendingBrowserApprovalUrl != null) {
                        // 1.8.0: BLOCKED, fully announced — nothing
                        // was spoken for this wait, so the Talker
                        // must tell the user approval is needed.
                        reportExecutorOutcome(
                            ExecutorResultStatus.BLOCKED,
                            "Approval ka intezaar hai — haan ya naa bolo to aage badhaun.",
                            "waiting for approval"
                        )
                        JarvisStateRepository.setAgentState(
                            AgentRunState.WAITING_USER_REPLY,
                            "Waiting for your approval..."
                        )
                        JarvisStateRepository.setCurrentGoal("")
                        clearTaskScopedState()
                        return
                    }
                    // 1.4.25-PRO Step 1A (H1/H2): a NONE turn that
                    // claims completion is a CHAT end, never a task
                    // DONE. The model's reply was already posted /
                    // spoken above — do NOT post or speak it again,
                    // and do NOT finish a routine, index a turn, or
                    // say "Task Completed": no action ran, so there
                    // is nothing to verify. The C6 guard above stays
                    // first: a NONE+askUser turn still waits for
                    // approval instead of ending here.
                    if (decision.action == "NONE" && decision.isCompleted) {
                        // 1.8.0: DONE, unannounced — the reply was
                        // already posted to chat AND spoken above.
                        reportExecutorOutcome(
                            ExecutorResultStatus.DONE,
                            decision.reply.take(300),
                            "NONE chat turn complete",
                            speakResult = false, chatResult = false
                        )
                        JarvisStateRepository.setAgentState(
                            AgentRunState.IDLE,
                            "Ready for next command"
                        )
                        JarvisStateRepository.setCurrentGoal("")
                        clearTaskScopedState()
                        // 1.65.0 (§4.1): a chat turn closes its inbox
                        // record DONE (the journal is not marked on a
                        // chat turn, so the finally cannot do it).
                        runInboxId?.let { id ->
                            val inbox = loadInbox()
                            val updated = RunInbox.markTerminal(inbox, id, true, System.currentTimeMillis())
                            if (updated != inbox) saveInbox(updated)
                        }
                        return
                    }
                    when (verifyStepEvidence(decision, stepResult, accService, preSnapshot = snapshot, preMusicActive = preMusicActive)) {
                        StepEvidence.VERIFIED -> {
                            // 1.9.0 (v2, DESIGN §4.5): the speak MOVES
                            // behind the verification gate. The loop
                            // no longer speaks its own DONE summary —
                            // the Talker re-reads the artifact first
                            // (deliverVerifiedExecutorResult) and only
                            // then says "ho gaya" (or the honest
                            // unverified / still-missing line). The
                            // model's deferred reply is still posted
                            // to chat (it is the step's own words for
                            // the record), but never spoken here; the
                            // second-claim guard still notes the
                            // unverified second claim in chat.
                            // The built summary drops the "Ho gaya
                            // bhai!" prefix — the gate's verified line
                            // adds it, and a double prefix would read
                            // as two completion claims.
                            var doneSummary = ""
                            // Plain (non-Executor) loop turns — TALK
                            // fallback, replay fallback — have no
                            // Talker command, so there is no gate to
                            // route through: they keep the v1 behaviour
                            // (speak the loop's own verified summary).
                            // Only Executor turns go through the gate.
                            var plainSpeakLine: String? = null
                            var plainChatLine: String? = null
                            if (decision.action in listOf("CREATE_PROJECT", "WRITE_PROJECT_FILE") &&
                                lastBuildValidation?.ok == true && lastBuildWritten
                            ) {
                                val projectName = ProjectStore.sanitizeProjectName(
                                    decision.projectName.ifBlank { lastBuildProject.ifBlank { "jarvis-site" } }
                                )
                                val builtFiles = ProjectStore.listProjects(context)
                                    .firstOrNull { it.name == projectName }?.files ?: emptyList()
                                if (!decision.reply.contains("Browser me kholo")) {
                                    deferredCompletionReply?.let {
                                        // 1.36.19 (F1): the provisional
                                        // speak already posted this
                                        // reply to chat — do not post
                                        // it a second time.
                                        JarvisStateRepository.addChatMessage("Jarvis", it)
                                        persistChat()
                                    }
                                    ProjectStore.requestPreview(projectName)
                                    doneSummary = "Project '$projectName' ban gaya — " +
                                        "files: ${builtFiles.joinToString(", ")}. " +
                                        "Preview khul raha hai (full-screen ke liye Browser me kholo). " +
                                        "Badlav chahiye to bolo; Share HTML se ek file me bhej sakte ho — public live link nahi hai."
                                    plainSpeakLine = "Ho gaya bhai! $doneSummary"
                                    plainChatLine = plainSpeakLine
                                } else {
                                    deferredCompletionReply?.let { raw ->
                                        // 1.36.19 (F1): the provisional
                                        // speak already posted this
                                        // reply to chat — the
                                        // second-claim guard below
                                        // still runs (its note refers
                                        // to the reply in chat).
                                        JarvisStateRepository.addChatMessage("Jarvis", raw)
                                        persistChat()
                                        // 1.5.2-PRO (second-claim
                                        // guard): the second claim goes
                                        // to chat with a note that it
                                        // was not verified in this step.
                                        val (guarded, secondClaim) = guardSecondClaim(raw)
                                        secondClaim?.let { claim ->
                                            JarvisStateRepository.addChatMessage(
                                                "Jarvis",
                                                "Note: dusra daava ($claim) is baar verify nahi hua — dobara check karke bataunga."
                                            )
                                            persistChat()
                                        }
                                        doneSummary = raw
                                        plainSpeakLine = guarded
                                    }
                                }
                            } else {
                                // 1.5.2-PRO (second-claim guard):
                                // chat keeps the FULL reply; the
                                // second claim is noted, never spoken.
                                deferredCompletionReply?.let { raw ->
                                    // 1.36.19 (F1): the provisional
                                    // speak already posted this reply
                                    // to chat — the second-claim
                                    // guard below still runs.
                                    JarvisStateRepository.addChatMessage("Jarvis", raw)
                                    persistChat()
                                    val (guarded, secondClaim) = guardSecondClaim(raw)
                                    secondClaim?.let { claim ->
                                        JarvisStateRepository.addChatMessage(
                                            "Jarvis",
                                            "Note: dusra daava ($claim) is baar verify nahi hua — dobara check karke bataunga."
                                        )
                                        persistChat()
                                    }
                                    doneSummary = raw
                                    plainSpeakLine = guarded
                                }
                            }
                            if (doneSummary.isBlank()) doneSummary = decision.reply
                            // Verified completion: persist the learned
                            // routine + index this turn for memory-first
                            // lookup. The mic loop (service-owned) is
                            // NEVER stopped here — it keeps listening
                            // for the answer. The routine is kept for
                            // the gate's pattern extraction
                            // (lastVerifiedLoopRoutine); the v2 pattern
                            // itself is only learned after the Talker
                            // verdict (learnFromVerified).
                            val finishedRoutine = learnedRoutineStore.finishRoutine(initialGoal, verified = true)
                            lastVerifiedLoopRoutine = finishedRoutine
                            if (finishedRoutine != null) {
                                maybeUploadLearnedPattern(finishedRoutine)
                            }
                            val lastReply = JarvisStateRepository.chatHistory.value
                                .lastOrNull { it.sender == "Jarvis" }?.message ?: ""
                            val turnId = System.currentTimeMillis().toString()
                            val turnSummary = ChatSummary.summarize(initialGoal, lastReply)
                            memoryIndex.indexTurn(turnId, turnSummary, JarvisStateRepository.currentSectionId())
                            // 1.40.0 (M1): embed the turn summary in the
                            // background (no-op when the model is not
                            // ready — the backfill picks it up later).
                            semanticMemory.indexTurnSummaryAsync(turnId, turnSummary)
                            JarvisStateRepository.setAgentState(
                                AgentRunState.IDLE,
                                "Task Completed — Ready for next command"
                            )
                            JarvisStateRepository.setCurrentGoal("")
                            clearTaskScopedState()
                            // 1.36.19 (L1): the journal entry goes
                            // DONE — a completed task must not stay
                            // RUNNING (it would auto-resume on the
                            // next restart).
                            markLoopJournalTerminal(currentGoal, JournalStatus.DONE)
                            // 1.43.0 (D-2): stash the trail for the
                            // verdict's one-line summary (steps + LLM
                            // ms) — the gate copies it into
                            // VerificationState when it opens.
                            trailStepsForVerdict = step
                            trailLlmMsForVerdict = totalLlmMs
                            // 1.9.0 (v2): DONE, chat-posted but NOT
                            // spoken — the verification gate speaks
                            // the verdict (or the fix / honest line).
                            // Typed refs let the Talker re-read the
                            // artifact instead of trusting the claim.
                            // Plain loop turns (no active Executor
                            // command) keep the v1 speak instead.
                            if (activeExecutorCommand != null) {
                                reportExecutorOutcome(
                                    ExecutorResultStatus.DONE,
                                    doneSummary.take(300),
                                    "verified exit",
                                    speakResult = false, chatResult = true,
                                    evidenceJson = EvidenceRefs.toJson(loopDoneRefs(decision))
                                )
                            } else {
                                plainChatLine?.let {
                                    JarvisStateRepository.addChatMessage("Jarvis", it)
                                    persistChat()
                                }
                                // 1.36.19 (F1): the provisional speak
                                // already delivered the result — do
                                // not speak the verified summary
                                // again. NATURAL_SPEECH: no robotic
                                // "Aur kya karna hai?" closer either.
                                plainSpeakLine?.let {
                                    speak(it, alreadyPostedToChat = plainChatLine != null)
                                }
                            }
                            return
                        }
                        StepEvidence.FAILED -> {
                            // 1.5.1-PRO (L2): ONE re-plan retry when
                            // the ACTION itself failed (ok=false) —
                            // a tap miss / cold start is transient
                            // and the LLM re-decides with the failure
                            // in previousActions. No retry when
                            // ok=true: the action dispatched but its
                            // evidence failed, and re-running it
                            // could double-act (second tap/send).
                            if (stepResult?.ok == false && failedEvidenceRetries < 1) {
                                failedEvidenceRetries++
                                previousActions.add("Step $step: action fail hua (${stepResult?.summary ?: decision.action}) — ek baar dobara koshish kar raha hoon.")
                                JarvisStateRepository.addLog("L2: FAILED-evidence retry (1/1) — ${stepResult?.summary ?: decision.action}")
                                step++
                                continue
                            }
                            // C4: definite failure — fixed line, no
                            // routine persisted, no memory indexed, no
                            // "Task Completed" wording anywhere. The
                            // detail goes to chat only, never spoken.
                            val detail = "${decision.action} — evidence fail"
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "Bhai, kaam poora nahi ho paya — dobara batao to phir se koshish karunga. ($detail)"
                            )
                            persistChat()
                            JarvisStateRepository.addLog("Item 2: unverified exit blocked — $detail")
                            JarvisStateRepository.setAgentState(
                                AgentRunState.IDLE,
                                "Task not verified — stopped"
                            )
                            JarvisStateRepository.setCurrentGoal("")
                            clearTaskScopedState()
                            // 1.36.19 (L1): FAILED with progress stays
                            // resumable by hand from the card
                            // (resumableForCard) — the journal entry
                            // goes FAILED, never stays RUNNING.
                            markLoopJournalTerminal(currentGoal, JournalStatus.FAILED)
                            // 1.8.0: FAILED, unannounced — the
                            // failure line is already fully in chat
                            // AND spoken below.
                            reportExecutorOutcome(
                                ExecutorResultStatus.FAILED,
                                "Kaam poora nahi ho paya — $detail",
                                "evidence FAILED", speakResult = false, chatResult = false
                            )
                            speak(
                                "Bhai, kaam poora nahi ho paya — dobara batao to phir se koshish karunga.",
                                alreadyPostedToChat = true
                            )
                            return
                        }
                        StepEvidence.AMBIGUOUS -> {
                            // Adopted default: ambiguous evidence —
                            // continue the loop / ask, never fail
                            // outright, never report success. The next
                            // step re-observes, and the model sees the
                            // note instead of a success claim.
                            previousActions.add(
                                "Step $step: verification unclear (${stepResult?.summary ?: decision.action}) — success mat bolo, dobara check karo."
                            )
                            step++
                            continue
                        }
                    }
                }

                // 1.43.0 (F-7): the fixed 650 ms sleep is GONE —
                // proceed the moment the screen has been quiet for
                // 50 ms, or the pref cap elapses (default 150 ms).
                // Blind loops / chat turns / invariant actions pay
                // nothing (waitForUiSettled returns at once).
                waitForUiSettled(accService, prefs.stepDelayMs, isChatTurn)
                step++
            }

            clearTaskScopedState()
            // 1.36.19 (L1): the loop ended on budget without a
            // return above — the journal entry goes FAILED
            // (resumable by hand), never stays RUNNING.
            markLoopJournalTerminal(currentGoal, JournalStatus.FAILED)
            JarvisStateRepository.setAgentState(
                AgentRunState.IDLE,
                "Budget khatm — kaam ruk gaya. Ready."
            )
            // 1.8.0: FAILED, chat-only — the line below was spoken.
            // R1 (N3): the loop ends on budget/watchdog now, never
            // on a step count — this line is reached only if the
            // while(true) loop ever exits without a return above.
            reportExecutorOutcome(
                ExecutorResultStatus.FAILED,
                "Kaam budget ke andar poora nahi ho paya.",
                "budget exhausted", speakResult = false
            )
            // 1.4.23-PRO Item 2 (C5): the old line claimed the steps
            // were "complete" for a task that did NOT complete. The
            // replacement states the non-completion, no success claim.
            speak("Bhai, kaam budget ke andar poora nahi ho paya — dobara batao to phir se koshish karunga.")
        } catch (ce: CancellationException) {
            loopCancelled = true
            // 1.65.0 (§4.1): a stopped run owes the stop summary —
            // what was done, what was seen, what is unfinished.
            // Chat-only; the cancel path already speaks once.
            postStopSummary(actionExecutor, previousActions, lastSeenScreen, currentGoal)
            throw ce
        } catch (e: Exception) {
            // 1.28.0 (F9): reportExecutorOutcome is a no-op for a
            // plain (TALK) turn — activeExecutorCommand is null, so
            // the funnel returns before announcing anything and the
            // user hears nothing. Speak + post the FAILED line
            // directly for plain turns; Executor turns still go
            // through the funnel (which speaks it once). The speak
            // is best-effort (runCatching): the line is already in
            // chat, so a speech failure loses nothing.
            if (activeExecutorCommand == null) {
                val line = "Kaam me error aa gaya — dobara bolo to phir se koshish karunga."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                runCatching { speak(line, alreadyPostedToChat = true) }
            }
            reportExecutorOutcome(
                ExecutorResultStatus.FAILED,
                "Kaam me error aa gaya — dobara bolo to phir se koshish karunga.",
                "loop exception: ${(e.message ?: e.javaClass.simpleName).take(200)}"
            )
            clearTaskScopedState()
            JarvisStateRepository.addLog("Agent Loop Error: ${e.message}")
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Error: ${e.localizedMessage}")
        } finally {
            // 1.65.0 (§4.3): the seat is released on EVERY exit —
            // done, failed, parked, cancelled, or crashed. A
            // waiting run takes it next (FIFO); a dead process
            // holds no seat at all.
            releaseRunSeat()
            // 1.65.0 (§4.1): the inbox mirrors the run's end. A
            // cancel closes it CANCELLED; otherwise the journal's
            // terminal status (DONE/FAILED) closes it; a parked or
            // waiting run keeps the state its park path recorded.
            runInboxId?.let { id ->
                runCatching {
                    val now = System.currentTimeMillis()
                    val inbox = loadInbox()
                    val updated = if (loopCancelled) {
                        RunInbox.cancel(inbox, id, now)
                    } else {
                        val dayKey = TaskJournal.dayKeyFor(now)
                        val entry = TaskJournalStore.load().firstOrNull {
                            it.goal == currentGoal && it.dayKey == dayKey
                        }
                        when (entry?.status) {
                            JournalStatus.DONE -> RunInbox.markTerminal(inbox, id, true, now)
                            JournalStatus.FAILED -> RunInbox.markTerminal(inbox, id, false, now)
                            else -> inbox
                        }
                    }
                    if (updated != inbox) saveInbox(updated)
                }
            }
            runInboxId = null
            // 1.65.0 (§6.3): the hidden run is over — the HUD
            // line + still clear (the overlay restores its
            // mini-screen when the line is null).
            if (loopExecutionSurface == "hidden") {
                JarvisStateRepository.setHiddenRunLine(null)
                JarvisStateRepository.setHiddenRunFrame(null)
            }
        }
    }

    // ---- 1.4.23-PRO Item 2: verified-exit evidence table ----

    /**
     * Evidence table for the verified exit (C1/C4/C7). Decides
     * whether a step the model marked isCompleted may end the
     * task. Per-action evidence:
     * - NONE: no action taken — never evidence (1A, AMBIGUOUS).
     * - CREATE_PROJECT / WRITE_PROJECT_FILE: validation OK +
     *   written + preview GET 200 (verifyBuildEvidence).
     * - MEDIA_CONTROL: AudioManager.isMusicActive() before vs
     *   after (1B/1f) — PLAY / PLAY_PAUSE-towards-play needs
     *   inactive→active, PAUSE / PLAY_PAUSE-towards-pause needs
     *   active→inactive; NEXT / PREVIOUS have no track-change
     *   signal observable here, so they are never VERIFIED on
     *   dispatch alone (AMBIGUOUS).
     * - UI actions: action ok=true PLUS a post-action snapshot
     *   that is non-empty AND changed vs the pre-action snapshot
     *   (1B/1c, H5) — a non-empty screen alone proves a screen
     *   exists, not that the action achieved its outcome.
     * - FLASHLIGHT / VOLUME: a cheap state check, not the
     *   dispatch Boolean (1.28.0 F13) — VOLUME reads the music
     *   stream volume against the requested percent; FLASHLIGHT
     *   reads the TorchCallback-tracked state (Android exposes
     *   no torch-state query). WAIT / SAVE_MEMORY stay
     *   screen-invariant — the action's own Boolean is the whole
     *   evidence (WAIT is trivially true by construction).
     * ok=false is a definite failure; a missing/empty snapshot, an
     * unchanged screen, or an unobserved music-state transition is
     * ambiguous. Ambiguous evidence continues the loop (adopted
     * default), never fails outright, never reports success.
     * Per-kind expected-text checks (1.4.25-PRO Step 2B, H5 rule
     * (iii) — the change must be in the action's direction where
     * checkable; a (iii) failure where checkable is FAILED):
     * - TYPE_TEXT: the typed text (or its prefix) appears in some
     *   element's text afterwards. Checkable only while an editable
     *   field is still on screen — a submitted/navigated-away field
     *   (or a password field, whose text is redacted) cannot be
     *   checked, so it falls back to rules (i)+(ii).
     * - OPEN_APP: post-snapshot packageName is the launched app's
     *   package (resolveAppPackage) or the app's label appears.
     * - WHATSAPP_SEND: the chat screen no longer shows an unsent
     *   draft (message text still in an editable field = FAILED);
     *   the message visible as a sent bubble = VERIFIED; no
     *   observable signal either way = AMBIGUOUS, never
     *   VERIFIED-on-empty-change.
     * - YOUTUBE_PLAY: post-snapshot package is YouTube AND a
     *   playing signal is present (pause/stop control or the video
     *   title in the player area). Tap-dispatched alone stays
     *   AMBIGUOUS.
     * - OPEN_BROWSER foreground-show: VERIFIED only if the shown
     *   page's snapshot is non-empty AND the URL's host appears in
     *   the snapshot (no loaded-title signal is wired into the
     *   engine — only the visibility supplier — so the host check
     *   is the checkable half); otherwise AMBIGUOUS. The
     *   background path already carries lastBrowserLoadOk and
     *   keeps the default rules, unchanged.
     * - CALL (1.31.0 E12): VERIFIED only on a real connecting
     *   signal — the companion service's OUTGOING DIALING/ACTIVE
     *   state, or AudioManager MODE_IN_CALL as fallback. A dialer
     *   open alone (screen changed, no call state) is AMBIGUOUS,
     *   never VERIFIED.
     * - All other UI actions keep the default rules (i)+(ii) only.
     */
    /**
     * 1.28.0 (F13): VOLUME state check — the post-action music
     * stream volume must equal the volume the step requested
     * (same mapping as setMediaVolumePercent: target =
     * (percent/100 * max).toInt()). A mismatch is AMBIGUOUS,
     * never FAILED — the user may have pressed a volume key in
     * the same second, and ambiguous continues the loop.
     */
    private fun verifyVolumeEvidence(decision: AgentDecision): StepEvidence {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return StepEvidence.AMBIGUOUS
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return StepEvidence.AMBIGUOUS
        val expected = ((decision.volumePercent / 100.0) * max).toInt()
        val actual = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        return if (actual == expected) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
    }

    /**
     * 1.28.0 (F13): FLASHLIGHT state check — Android exposes no
     * torch-state query, so the service tracks the state via a
     * CameraManager.TorchCallback (registered on first toggle;
     * it also sees a user quick-settings toggle). The check
     * waits 300 ms for the callback, then compares. Unknown
     * (no callback yet — e.g. the torch was already in the
     * requested state, so nothing changed) is AMBIGUOUS, never
     * a false VERIFIED and never a false FAILED.
     */
    private suspend fun verifyFlashlightEvidence(
        decision: AgentDecision,
        accService: JarvisAccessibilityService?
    ): StepEvidence {
        delay(300L)
        val state = accService?.isFlashlightOn() ?: return StepEvidence.AMBIGUOUS
        return if (state == decision.enableFlag) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
    }

    /**
     * 1.31.0 (E12): CALL evidence from the telecom stack, never
     * from the dialer UI. A dialer open is not a call: the
     * action only VERIFIES when the companion service reports a
     * live OUTGOING call for this dial — DIALING (placed and
     * connecting) or ACTIVE (connected) with a fresh start time
     * (the companion resets the state to IDLE when the call
     * ends, so a stale state cannot verify a new dial). When the
     * companion never saw the call (not the default dialer), the
     * AudioManager in-call mode is the fallback — true only
     * while a live call exists. Anything else is AMBIGUOUS,
     * never VERIFIED-on-dialer-open and never a false FAILED:
     * an unanswered / rejected call still placed a real call,
     * and the loop re-observes it on the next step.
     */
    private suspend fun verifyCallEvidence(decision: AgentDecision): StepEvidence {
        // Let the dial propagate to the companion service (the
        // dial intent fires async; the callback lands on
        // onCallAdded within ~1 s).
        delay(1200L)
        val state = JarvisStateRepository.callState.value
        val now = System.currentTimeMillis()
        val fresh = state.startedAtMs > 0 && now - state.startedAtMs < 120_000L
        if (fresh && state.direction == CallPower.CallDirection.OUTGOING) {
            // The label is the dialled contact/number the engine
            // noted before dialling — a non-blank mismatch means
            // this state belongs to someone else's call, not ours.
            if (state.label.isNotBlank() && state.label != decision.contact) {
                return StepEvidence.AMBIGUOUS
            }
            return when (state.status) {
                CallPower.CallStatus.DIALING,
                CallPower.CallStatus.ACTIVE -> StepEvidence.VERIFIED
                else -> StepEvidence.AMBIGUOUS
            }
        }
        // Fallback: a live call the companion never saw (e.g.
        // the companion is not the default dialer). MODE_IN_CALL
        // is true only during a live call.
        val inCall = runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audio?.mode == AudioManager.MODE_IN_CALL
        }.getOrDefault(false)
        return if (inCall) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
    }

    private suspend fun verifyStepEvidence(
        decision: AgentDecision,
        result: ActionResult?,
        accService: JarvisAccessibilityService?,
        preSnapshot: ScreenSnapshot? = null,
        preMusicActive: Boolean? = null
    ): StepEvidence {
        // 1.4.25-PRO Step 1A (H1, defence-in-depth): NONE is never
        // evidence. The chat-end branch in the loop ends a
        // NONE+isCompleted turn before this is reached, so this
        // line is unreachable for a completed NONE; it stays
        // AMBIGUOUS so a NONE can never again be verified as a
        // task step.
        if (decision.action == "NONE") return StepEvidence.AMBIGUOUS
        if (result == null) return StepEvidence.AMBIGUOUS
        if (decision.action in listOf("CREATE_PROJECT", "WRITE_PROJECT_FILE")) {
            return verifyBuildEvidence()
        }
        // A definite failure is never a success, whatever the
        // model claimed (C1). The media Boolean arrives here as
        // ok (C7 loop side).
        if (!result.ok) return StepEvidence.FAILED
        // 1.4.25-PRO Step 1B (1f): MEDIA_CONTROL is no longer
        // Boolean-only — a dispatched media key proves nothing when
        // no player session exists. Require the music-active state
        // to move in the commanded direction.
        if (decision.action == "MEDIA_CONTROL") {
            return verifyMediaControlEvidence(decision, preMusicActive, accService)
        }
        // 1.28.0 (F13): FLASHLIGHT / VOLUME are no longer
        // auto-VERIFIED — each gets a cheap state check below.
        // WAIT (trivially true by construction) and SAVE_MEMORY
        // (a local write that already returned) keep theirs.
        if (decision.action in setOf("WAIT", "SAVE_MEMORY")) {
            return StepEvidence.VERIFIED
        }
        if (decision.action == "VOLUME") {
            return verifyVolumeEvidence(decision)
        }
        if (decision.action == "FLASHLIGHT") {
            return verifyFlashlightEvidence(decision, accService)
        }
        // 1.31.0 (E12): CALL is verified by a real connecting
        // signal from the telecom stack, never by the dialer
        // opening. The generic screen-change rules below would
        // VERIFY a mere dialer open (the screen did change) —
        // so CALL returns here, before any snapshot is taken.
        if (decision.action == "CALL") {
            return verifyCallEvidence(decision)
        }
        val verifySnapshot = accService?.captureScreenSnapshot()
        if (verifySnapshot == null || verifySnapshot.elements.isEmpty()) {
            return StepEvidence.AMBIGUOUS
        }
        // 1.4.25-PRO Step 1B (1c, H5): the post-action screen must
        // have CHANGED vs the pre-action snapshot — formatted-tree
        // hash, owning package, or element set. An identical screen
        // means the action had no observable effect (stale node,
        // wrong field, wrong app), so it is ambiguous, never
        // verified. A missing pre-snapshot cannot prove a change,
        // so it is ambiguous too.
        if (preSnapshot == null) return StepEvidence.AMBIGUOUS
        val screenChanged = snapshotsDiffer(preSnapshot, verifySnapshot)
        if (!screenChanged) return StepEvidence.AMBIGUOUS
        // 1.4.25-PRO Step 2B (H5 rule (iii)): the change must be
        // in the action's direction where checkable. Default rules
        // (i)+(ii) have passed; per-kind checks decide the rest.
        return verifyPerKindEvidence(decision, verifySnapshot, accService)
    }

    /**
     * 1.4.25-PRO Step 2B (H5 rule (iii)): per-kind expected-text
     * checks on the post-action snapshot. The caller already
     * established (i) non-empty and (ii) changed vs pre-action.
     * A (iii) failure WHERE CHECKABLE is FAILED; where the app
     * gives no observable signal for that kind, the result is
     * AMBIGUOUS (never VERIFIED-on-empty-change, never a false
     * failure). All other UI actions keep the default rules
     * (i)+(ii) only and return VERIFIED here.
     */
    private fun verifyPerKindEvidence(
        decision: AgentDecision,
        postSnapshot: ScreenSnapshot,
        accService: JarvisAccessibilityService?
    ): StepEvidence {
        return when (decision.action) {
            "TYPE_TEXT" -> {
                val typed = decision.text.trim()
                if (typed.isBlank()) return StepEvidence.VERIFIED
                // Probe: the full text, or its first 20 chars when
                // the field truncates long input.
                val probe = typed.take(20)
                // Checkable only while a non-password editable field
                // is still on screen. A submitted field (navigation
                // / sent message cleared the input) or a password
                // field (text redacted as [REDACTED_PASSWORD]) cannot
                // be compared — fall back to (i)+(ii).
                val editableFields = postSnapshot.elements.filter { it.isEditable && !it.isPassword }
                if (editableFields.isEmpty()) return StepEvidence.VERIFIED
                val typedVisible = editableFields.any { el ->
                    el.text.contains(probe) || el.contentDesc.contains(probe)
                }
                if (typedVisible) StepEvidence.VERIFIED else StepEvidence.FAILED
            }
            "OPEN_APP" -> {
                val expectedPkg = accService?.resolveAppPackage(decision.appName)
                val pkgOk = expectedPkg != null && postSnapshot.packageName == expectedPkg
                val labelOk = decision.appName.isNotBlank() && postSnapshot.elements.any { el ->
                    val label = "${el.text} ${el.contentDesc}".lowercase()
                    label.contains(decision.appName.lowercase())
                }
                when {
                    pkgOk || labelOk -> StepEvidence.VERIFIED
                    // Package known but neither it nor the label is
                    // on screen: the wrong app (or no app) opened.
                    expectedPkg != null -> StepEvidence.FAILED
                    // Package unresolvable and label absent: nothing
                    // checkable — do not fail, do not verify.
                    else -> StepEvidence.AMBIGUOUS
                }
            }
            "WHATSAPP_SEND" -> {
                val sent = decision.text.trim()
                if (sent.isBlank()) return StepEvidence.AMBIGUOUS
                val probe = sent.take(40)
                // An unsent draft is still sitting in an editable
                // input field: the Send tap did not consume it.
                val draftStillThere = postSnapshot.elements.any { el ->
                    el.isEditable && (el.text.contains(probe) || el.contentDesc.contains(probe))
                }
                if (draftStillThere) return StepEvidence.FAILED
                // The message now shows as a sent bubble / chat
                // history (non-editable element): consumed + shown.
                val sentVisible = postSnapshot.elements.any { el ->
                    !el.isEditable && (el.text.contains(probe) || el.contentDesc.contains(probe))
                }
                if (sentVisible) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            }
            "YOUTUBE_PLAY" -> {
                // Same playing-signal rule as the 1C quick path:
                // YouTube in the foreground AND a pause/stop control
                // or the video title in the player area. Tap
                // dispatch alone stays AMBIGUOUS — a still-loading
                // player is re-observed on the next loop step, never
                // failed outright and never verified on dispatch.
                val youtubePkg = accService?.resolveAppPackage("YouTube")
                    ?: "com.google.android.youtube"
                if (postSnapshot.packageName != youtubePkg) return StepEvidence.AMBIGUOUS
                val query = decision.text.ifBlank { decision.appName }.trim().take(40)
                val playing = postSnapshot.elements.any { el ->
                    val label = "${el.text} ${el.contentDesc}".lowercase()
                    label.contains("pause") || label.contains("stop") ||
                        (query.isNotBlank() &&
                            (el.text.contains(query) || el.contentDesc.contains(query)))
                }
                if (playing) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            }
            "OPEN_BROWSER" -> {
                // Foreground-show only: the background path already
                // carries lastBrowserLoadOk in result.ok and keeps
                // the default rules. A foreground show happened only
                // when the decision asked for it AND a host was
                // wired to show the page.
                if (!decision.browserShowPage || onShowBrowserPage == null) {
                    return StepEvidence.VERIFIED
                }
                val url = browserTargetForInput(decision.browserUrl)
                val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull()
                    ?.removePrefix("www.")
                if (url.isBlank() || host.isNullOrBlank()) return StepEvidence.AMBIGUOUS
                val hostVisible = postSnapshot.elements.any { el ->
                    "${el.text} ${el.contentDesc}".lowercase().contains(host)
                }
                if (hostVisible) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            }
            else -> StepEvidence.VERIFIED
        }
    }

    /**
     * 1.4.25-PRO Step 1B (1f): MEDIA_CONTROL evidence from
     * AudioManager.isMusicActive() before vs after the dispatch.
     * PLAY / PLAY_PAUSE-towards-play requires inactive→active;
     * PAUSE / PLAY_PAUSE-towards-pause requires active→inactive;
     * NEXT / PREVIOUS have no track-change signal observable here,
     * so they are AMBIGUOUS, never VERIFIED on dispatch alone. An
     * unknown pre/post state is AMBIGUOUS too — a missing signal
     * never becomes a success. The short settle delay lets the
     * player react to the key before the post-state is read; the
     * AMBIGUOUS→continue default still covers a slow player.
     */
    private suspend fun verifyMediaControlEvidence(
        decision: AgentDecision,
        preMusicActive: Boolean?,
        accService: JarvisAccessibilityService?
    ): StepEvidence {
        if (preMusicActive == null || accService == null) return StepEvidence.AMBIGUOUS
        delay(500)
        val postMusicActive = accService.isMusicActive()
        return when (decision.text.uppercase()) {
            "PLAY" -> if (!preMusicActive && postMusicActive) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            "PAUSE" -> if (preMusicActive && !postMusicActive) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            // PLAY_PAUSE toggles: whichever direction the pre-state
            // implies, the state must flip.
            "PLAY_PAUSE" -> if (preMusicActive != postMusicActive) StepEvidence.VERIFIED else StepEvidence.AMBIGUOUS
            // NEXT / PREVIOUS / anything else: no track-change
            // signal is observable via AudioManager, so dispatch
            // alone never verifies.
            else -> StepEvidence.AMBIGUOUS
        }
    }

    /**
     * Build evidence (mirrors AgentPlanExecutor.verifyBuildPreview):
     * validation OK + written + preview GET 200. A validation /
     * write failure is definite (FAILED); a preview server that
     * will not start, or a GET that throws / times out, is
     * AMBIGUOUS (the build may be fine — the check itself could
     * not run); a running server answering non-200 does NOT serve
     * the preview, so that is FAILED.
     */
    private suspend fun verifyBuildEvidence(): StepEvidence {
        val v = lastBuildValidation
        if (v == null || !v.ok || !lastBuildWritten) return StepEvidence.FAILED
        val project = lastBuildProject.ifBlank { return StepEvidence.FAILED }
        val (_, ready) = ProjectPreviewServer.ensureRunningReady(context)
        if (!ready) return StepEvidence.AMBIGUOUS
        return when (previewGetStatus(ProjectStore.localhostUrl(project))) {
            200 -> StepEvidence.VERIFIED
            -1 -> StepEvidence.AMBIGUOUS
            else -> StepEvidence.FAILED
        }
    }

    /** Plain GET status on IO (the loop runs on Main). -1 = the
     *  request itself failed (no server / timeout) — callers treat
     *  that as ambiguous, never as a served status. */
    private suspend fun previewGetStatus(url: String): Int = withContext(Dispatchers.IO) {
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.requestMethod = "GET"
            conn.connect()
            val code = conn.responseCode
            conn.disconnect()
            code
        } catch (e: Exception) {
            -1
        }
    }

    /**
     * Browser mode (a): background load + extracted answer, no
     * tab switch, no visible load. Non-HTTPS gets the spoken
     * warning before any summary. Never fabricates content:
     * interrupted / failed loads speak exactly that.
     */
    /**
     * 1.52.0 (Automation + Flow→post): run one automation by
     * id (the firing marker's target, and the AUTOMATION "run"
     * op). A disabled automation records a SKIPPED_DISABLED run
     * and does nothing. A COMMAND automation replays its stored
     * command through the normal planner chain ([handleUserCommand])
     * — every gate and the multi-step loop apply unchanged. A
     * FLOW_POST automation runs its chain ([runFlowPostChain]).
     * A deleted automation (fired after its record was removed)
     * is a silent no-op — never a crash, never a phantom run.
     */
    private suspend fun runAutomation(id: String) {
        // 1.65.0 (§4.1): the global pause — a paused phone starts
        // no automation run. The skip is recorded (never
        // back-filled) and does not touch the failure streak.
        val automationForPause = AutomationStore.list(context).firstOrNull { it.id == id }
        if (automationForPause != null &&
            runCatching { PhoneControlStore.load(context) }.getOrNull()?.paused == true
        ) {
            recordAutomationRun(
                automationForPause, System.currentTimeMillis(),
                AutomationStore.RunOutcome.SKIPPED_DISABLED,
                "paused — global pause on hai, backfill nahi hoga"
            )
            return
        }
        val automation = AutomationStore.get(context, id) ?: return
        val startedAtMs = System.currentTimeMillis()
        if (!automation.enabled) {
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.SKIPPED_DISABLED,
                "Automation band hai — run nahi hua."
            )
            return
        }
        // 1.83.0 (vc148) modes: NOTIFY sirf batata hai, kaam
        // nahi karta. ASK pehle approval park karta hai — kaam
        // tabhi chalega jab user Automation tab se Approve kare.
        when (AutomationNeev.Mode.byId(automation.mode)) {
            AutomationNeev.Mode.NOTIFY -> {
                val line = "Automation '${automation.name}': ${automation.command} — " +
                    "sirf bataya hai, kaam nahi kiya (mode: sirf batao)."
                postAutomationChat(line)
                runCatching { speak(line, alreadyPostedToChat = true) }
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.OK,
                    "Sirf bataya (notify mode) — kaam nahi chala."
                )
                return
            }
            AutomationNeev.Mode.ASK -> {
                AutomationNeev.addPendingApproval(
                    context,
                    AutomationNeev.PendingApproval(
                        id = "pending-run-${automation.id}-${System.currentTimeMillis()}",
                        automationId = automation.id,
                        automationName = automation.name,
                        command = automation.command,
                        askedAtMs = System.currentTimeMillis()
                    )
                )
                val line = "Automation '${automation.name}' chalane ki approval chahiye — " +
                    "Automation tab me Approve dabao. Kaam: ${automation.command}"
                postAutomationChat(line)
                runCatching { speak(line, alreadyPostedToChat = true) }
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.WAITING_APPROVAL,
                    "Approval ka intezaar (ask mode)."
                )
                return
            }
            AutomationNeev.Mode.AUTO -> Unit
        }
        // 1.84.0 (vc149) B15/B19/B7: category approval mode
        // (pay/PIN/OTP/captcha Never hardcoded), cost guard,
        // variables + constraint. NEVER/ASK par kaam park hota
        // hai, chalta nahi; cap poora ho to pause + wajah.
        run {
            val variables = TriageTrust.listVariables(context)
            var effectiveCommand = TriageTrust.substitute(automation.command, variables)
            val constraintMarker = " [constraint: "
            val cIdx = effectiveCommand.indexOf(constraintMarker)
            if (cIdx >= 0 && effectiveCommand.endsWith("]")) {
                val expr = effectiveCommand
                    .substring(cIdx + constraintMarker.length, effectiveCommand.length - 1)
                effectiveCommand = effectiveCommand.substring(0, cIdx).trim()
                val (ok, reason) = TriageTrust.evaluateConstraint(expr, variables)
                if (!ok) {
                    recordAutomationRun(
                        automation, startedAtMs,
                        AutomationStore.RunOutcome.SKIPPED_DISABLED,
                        "Constraint poora nahi — run nahi hua ($reason)."
                    )
                    return
                }
            }
            val category = TriageTrust.categorize(effectiveCommand)
            val decision = TriageTrust.approvalDecision(
                category, TriageTrust.approvalModeFor(context, category)
            )
            TriageTrust.logActivity(
                context,
                TriageTrust.ActivityEntry(
                    System.currentTimeMillis(), "automation:${automation.name}",
                    category.name, decision.name, effectiveCommand
                )
            )
            if (decision == TriageTrust.ApprovalDecision.NEVER) {
                val line = "Automation '${automation.name}' nahi chala — " +
                    "ye category (${category.name}) kabhi auto nahi hoti. Kaam tumhare haath me hai."
                postAutomationChat(line)
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.SKIPPED_DISABLED,
                    "Approval mode Never (${category.name}) — run nahi hua."
                )
                return
            }
            if (decision == TriageTrust.ApprovalDecision.ASK) {
                AutomationNeev.addPendingApproval(
                    context,
                    AutomationNeev.PendingApproval(
                        id = "pending-run-${automation.id}-${System.currentTimeMillis()}",
                        automationId = automation.id,
                        automationName = automation.name,
                        command = effectiveCommand,
                        askedAtMs = System.currentTimeMillis()
                    )
                )
                val line = "Automation '${automation.name}' ke liye approval chahiye " +
                    "(${category.name}) — Automation tab me Approve dabao."
                postAutomationChat(line)
                runCatching { speak(line, alreadyPostedToChat = true) }
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.WAITING_APPROVAL,
                    "Category approval ka intezaar (${category.name})."
                )
                return
            }
            val dayStart = AutomationNeev.dayStartMs(
                startedAtMs, AutomationScheduler.deviceTzOffsetMinutes()
            )
            val estimated = TriageTrust.estimateTokens(effectiveCommand) + 500
            val cost = TriageTrust.costCheck(
                TriageTrust.costUsedToday(context, automation.id, dayStart),
                estimated, TriageTrust.costCap(context)
            )
            if (!cost.allowed) {
                val line = "Automation '${automation.name}' pause hai — ${cost.reason}."
                postAutomationChat(line)
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.SKIPPED_DISABLED,
                    "Cost guard: ${cost.reason}."
                )
                return
            }
            TriageTrust.recordCost(context, automation.id, dayStart, estimated)
            if (effectiveCommand != automation.command &&
                automation.kind == AutomationStore.AutomationKind.COMMAND
            ) {
                // Variables bhara command planner ko jaata hai;
                // stored automation waisi hi rehti hai.
                setRunContext(
                    RunOrigin.Origin.TRIGGER,
                    RunOrigin.Attendance.UNATTENDED,
                    automation.executionSurface.ifBlank { "foreground" }
                )
                handleUserCommand(
                    effectiveCommand,
                    RunOrigin.Origin.TRIGGER,
                    RunOrigin.Attendance.UNATTENDED,
                    automation.executionSurface.ifBlank { "foreground" }
                )
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.OK,
                    "Variables bhar ke command planner ko diya."
                )
                return
            }
        }
        // 1.65.0 (§3.11/§4.1): a scheduled run is a TRIGGER run —
        // unattended, strictest capabilities (no pay, no send to a
        // new recipient, no delete, no security change, no schedule
        // creation — it parks instead). It runs on the surface the
        // automation names (hidden when the helper is up, else
        // foreground — setRunContext corrects honestly, and the
        // record below names the surface actually used).
        setRunContext(
            RunOrigin.Origin.TRIGGER,
            RunOrigin.Attendance.UNATTENDED,
            automation.executionSurface.ifBlank { "foreground" }
        )
        when (automation.kind) {
            AutomationStore.AutomationKind.COMMAND -> {
                // Replay through the planner (same as a routine
                // firing): the planner's own outcome is the
                // result; this record only says the automation
                // fired and handed the command over. The TRIGGER
                // context is passed explicitly — handleUserCommand
                // resets the run context on every command, so the
                // setRunContext above alone would not survive it.
                handleUserCommand(
                    automation.command,
                    RunOrigin.Origin.TRIGGER,
                    RunOrigin.Attendance.UNATTENDED,
                    automation.executionSurface.ifBlank { "foreground" }
                )
                recordAutomationRun(
                    automation, startedAtMs,
                    AutomationStore.RunOutcome.OK,
                    "Command planner ko diya — result chat me dekho."
                )
            }
            AutomationStore.AutomationKind.FLOW_POST -> runFlowPostChain(automation, startedAtMs)
        }
    }

    /**
     * 1.52.0: one Flow→post chain, step by step, with a durable
     * run record updated at every exit (a kill mid-chain leaves
     * an honest "last step" record, never a silent gap):
     *  1. Flow session? No → BLOCKED_NO_SESSION (the user logs
     *     in in the Browser tab; the 1.51.0 vault auto-login is
     *     the fix path, via AutomationSessionGate).
     *  2. Generate the clip ([generateFlowVideo]) → the MP4 in
     *     Downloads/Jarvis/. No file → FAILED.
     *  3. Post: platforms with a durable 'Allow all time' grant
     *     post now; the rest PARK as a [AutomationStore.PendingPost] (SL-13 —
     *     prepared, never published on their own) for the user
     *     to Approve / Discard in the Automation tab.
     * The chain speaks exactly once at the end (the final
     * result / blocker); the browser driver speaks once per
     * browser step by its own contract.
     */
    /**
     * Samajhdar P2 (D-Vault-1): automation session check with
     * the vault fallback — borrow a background tab (purpose =
     * the automation's work), ensureSession on it, free the
     * binding. No tab slot -> outcome "no-tab", named honestly
     * in the run record, never faked as a login attempt.
     */
    private suspend fun ensureAutomationSession(
        url: String,
        purpose: String
    ): AutomationSessionGate.EnsureResult {
        if (AutomationSessionGate.sessionAlive(url)) {
            return AutomationSessionGate.EnsureResult(true, "session", false)
        }
        val taskId = "session-" + System.currentTimeMillis()
        val tab = JarvisBackgroundBrowser.acquireBackgroundTab(
            context, taskId, goal = purpose
        )
        val result = AutomationSessionGate.ensureSession(
            context, tab?.webView, url
        )
        if (tab != null) JarvisBackgroundBrowser.releaseTaskBinding(taskId)
        JarvisStateRepository.addDiagnostic(
            "automation", "ENSURE_SESSION",
            "host=${TabPurposePolicy.hostOf(url)} outcome=${result.outcome} " +
                "attempted=${result.attemptedVaultLogin}"
        )
        return result
    }

    private suspend fun runFlowPostChain(
        automation: AutomationStore.Automation,
        startedAtMs: Long
    ) {
        val flowSession = ensureAutomationSession(
            FlowVideoPolicy.FLOW_HOST_URL, "Flow video banana"
        )
        if (!flowSession.alive) {
            val line = FlowVideoPolicy.sessionMissingLine()
            postAutomationChat(line)
            runCatching { speak(line, alreadyPostedToChat = true) }
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.BLOCKED_NO_SESSION,
                "Flow login nahi hai (vault try: ${flowSession.outcome})."
            )
            return
        }
        val videoFile = generateFlowVideo(
            automation.videoPrompt, automation.videoDurationSec, automation.platforms
        )
        if (videoFile == null) {
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.FAILED,
                "Video nahi bani ya download nahi mila."
            )
            return
        }
        val grants = AutomationStore.getPostGrants(context)
        val granted = automation.platforms.filter { it.lowercase() in grants }
        val ungranted = automation.platforms.filter { it.lowercase() !in grants }
        var postedOk = true
        if (granted.isNotEmpty()) {
            postedOk = postVideoToPlatforms(videoFile, granted, automation.caption)
        }
        if (ungranted.isNotEmpty()) {
            val pending = AutomationStore.PendingPost(
                id = "pending-${automation.id}-${System.currentTimeMillis()}",
                automationId = automation.id,
                videoPath = videoFile.absolutePath,
                platforms = ungranted,
                caption = automation.caption,
                videoPrompt = automation.videoPrompt,
                createdAtMs = System.currentTimeMillis()
            )
            AutomationStore.addPendingPost(context, pending)
            val names = ungranted.joinToString(", ") { SocialPostPolicy.displayName(it) }
            val line = "Video taiyaar hai (${videoFile.name}) — $names par post karne ke liye " +
                "Automation tab me Approve dabao, ya 'post kar do' bolo."
            postAutomationChat(line)
            runCatching { speak(line, alreadyPostedToChat = true) }
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.WAITING_APPROVAL,
                "Video bani; $names par approval ka intezaar."
            )
            return
        }
        if (postedOk) {
            val names = automation.platforms.joinToString(", ") { SocialPostPolicy.displayName(it) }
            val line = "Video ban gayi aur $names par post ho gayi."
            postAutomationChat(line)
            runCatching { speak(line, alreadyPostedToChat = true) }
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.OK,
                "Video bani aur $names par post hui."
            )
        } else {
            val line = "Video ban gayi par post poori nahi hui — jo platform reh gaya, wo chat me hai."
            postAutomationChat(line)
            runCatching { speak(line, alreadyPostedToChat = true) }
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.FAILED,
                "Video bani par post poori nahi hui."
            )
        }
    }

    /**
     * 1.52.0: approve a prepared post (the Automation tab's
     * Approve tap, or the `__AUTOMATION_APPROVE_POST__:` marker).
     * The tap IS the per-action approval (SL-13), so the post
     * runs without re-asking. The pending record is removed
     * BEFORE posting (at-most-once: a kill mid-post never leaves
     * a stale pending post that could double-post); a failed
     * post names the file in chat so the user can re-post it by
     * name instead of losing it silently.
     */
    /**
     * 1.83.0 (vc148): ASK-mode approval — the tap IS the
     * per-run approval. The pending record is removed BEFORE
     * running (at-most-once), then the command replays through
     * the normal planner chain as a TRIGGER run.
     */
    private suspend fun approvePendingRun(pendingId: String) {
        val pending = AutomationNeev.removePendingApproval(context, pendingId) ?: return
        val automation = AutomationStore.get(context, pending.automationId)
        val startedAtMs = System.currentTimeMillis()
        handleUserCommand(
            pending.command,
            RunOrigin.Origin.TRIGGER,
            RunOrigin.Attendance.UNATTENDED,
            automation?.executionSurface?.ifBlank { "foreground" } ?: "foreground"
        )
        if (automation != null) {
            recordAutomationRun(
                automation, startedAtMs,
                AutomationStore.RunOutcome.OK,
                "Approval ke baad chala (ask mode)."
            )
        }
    }

    /**
     * 1.83.0 (vc148): Daily Brief — composed on-device from
     * Goals/Tracking/Watch/Automations, tracking auto-close
     * applied first. Speaks the brief once (result only).
     */
    private suspend fun runDailyBrief() {
        val now = System.currentTimeMillis()
        val closed = MuseSurfaces.runTrackingAutoClose(context, now)
        val dayStart = AutomationNeev.dayStartMs(now, AutomationScheduler.deviceTzOffsetMinutes())
        var brief = MuseSurfaces.composeBrief(
            MuseSurfaces.loadPersonalisation(context),
            MuseSurfaces.listGoals(context),
            MuseSurfaces.listTracking(context),
            MuseSurfaces.listWatches(context),
            AutomationStore.list(context),
            now, dayStart
        )
        if (closed.isNotEmpty()) {
            brief += "\nTracking band hua: " + closed.joinToString(", ") { it.title }
        }
        postAutomationChat(brief)
        runCatching { speak(brief, alreadyPostedToChat = true) }
    }

    /** 1.83.0 (vc148): current on-device value for a Watch kind. */
    private fun watchValue(watch: MuseSurfaces.Watch): String =
        when (MuseSurfaces.WatchKind.byId(watch.kind)) {
            MuseSurfaces.WatchKind.BATTERY -> runCatching {
                val bm = context.getSystemService(Context.BATTERY_SERVICE)
                    as? android.os.BatteryManager
                val pct = bm?.getIntProperty(
                    android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY
                ) ?: -1
                if (pct >= 0) "$pct%" else "battery pata nahi"
            }.getOrDefault("battery pata nahi")
            MuseSurfaces.WatchKind.WIFI ->
                ContextTriggerEngine.currentSsid(context) ?: "Wi-Fi band/naam nahi mila"
            MuseSurfaces.WatchKind.GOAL_PROGRESS ->
                MuseSurfaces.listGoals(context)
                    .firstOrNull { it.id == watch.entityId }
                    ?.let { "${it.title}: ${it.status}, ${it.progress.size} progress note" }
                    ?: "goal nahi mila"
            MuseSurfaces.WatchKind.TRACKING_STATUS ->
                MuseSurfaces.listTracking(context)
                    .firstOrNull { it.id == watch.entityId }
                    ?.let {
                        if (it.isOpen) "${it.title}: khula — ${it.statusText}"
                        else "${it.title}: band — ${it.closeReason}"
                    } ?: "tracking nahi mili"
            MuseSurfaces.WatchKind.AUTOMATION_OUTCOME ->
                AutomationStore.get(context, watch.entityId)
                    ?.let {
                        "${it.name}: " + (it.runs.lastOrNull()?.outcome?.name
                            ?: "abhi tak nahi chala")
                    } ?: "automation nahi mili"
            MuseSurfaces.WatchKind.CUSTOM -> watch.lastValue
        }

    /**
     * 1.83.0 (vc148): Watch check — change-only notify. First
     * check records the baseline silently; a later check speaks
     * ONLY when the value actually changed. No change = no
     * message, no spam.
     */
    private suspend fun runWatchCheck(watchId: String) {
        val watch = MuseSurfaces.getWatch(context, watchId) ?: return
        if (!watch.enabled) return
        val now = System.currentTimeMillis()
        val value = watchValue(watch)
        val (updated, changed) = MuseSurfaces.applyWatchCheck(watch, value, now)
        MuseSurfaces.updateWatch(context, updated)
        if (changed) {
            val line = "Watch '${watch.title}' badla: ${watch.lastValue} -> $value"
            postAutomationChat(line)
            val proactivity = MuseSurfaces.loadPersonalisation(context).proactivity
            if (proactivity != "kam") {
                runCatching { speak(line, alreadyPostedToChat = true) }
            }
        }
    }

    /** 1.84.0 (vc149) A4: aaj ka triage summary, on-device. */
    private suspend fun runTriageSummary() {
        val now = System.currentTimeMillis()
        val dayStart = AutomationNeev.dayStartMs(now, AutomationScheduler.deviceTzOffsetMinutes())
        val entries = JarvisStateRepository.recentNotifications.value.map {
            TriageTrust.TriageEntry(it.packageName, it.title, it.text, it.timestamp)
        }
        val summary = TriageTrust.composeTriageSummary(entries, dayStart)
        val drafts = TriageTrust.listDrafts(context).count { !it.confirmed }
        val line = summary + if (drafts > 0) {
            "\n$drafts draft jawab taiyaar hai — Triage & Trust tab me confirm karke bhejo, bina confirm kuch nahi jayega."
        } else ""
        postAutomationChat(line)
        runCatching { speak(line, alreadyPostedToChat = true) }
    }

    /** 1.84.0 (vc149) B12: dry-run — kuch bheja/delete/call nahi hota. */
    private suspend fun runDryRun(automationId: String) {
        val automation = AutomationStore.get(context, automationId) ?: return
        val lines = TriageTrust.dryRun(
            automation.command, TriageTrust.listVariables(context)
        )
        postAutomationChat("Automation '${automation.name}':\n" + lines.joinToString("\n"))
    }

    private suspend fun approvePendingPost(pendingId: String) {
        val pending = AutomationStore.listPendingPosts(context)
            .firstOrNull { it.id == pendingId.trim() }
        if (pending == null) {
            val line = "Wo post ab nahi hai — pehle hi post ya discard ho chuki hogi."
            postAutomationChat(line)
            return
        }
        val videoFile = File(pending.videoPath)
        if (!videoFile.isFile) {
            AutomationStore.removePendingPost(context, pending.id)
            val line = "Video file nahi mili — post nahi ho sakti. File: ${pending.videoPath}."
            postAutomationChat(line)
            runCatching { speak(line, alreadyPostedToChat = true) }
            return
        }
        AutomationStore.removePendingPost(context, pending.id)
        val ok = postVideoToPlatforms(videoFile, pending.platforms, pending.caption)
        val names = pending.platforms.joinToString(", ") { SocialPostPolicy.displayName(it) }
        val line = if (ok) "Post ho gayi — $names." else
            "Post poori nahi hui — jo platform reh gaya, wo chat me hai. Video file abhi bhi ${videoFile.name} hai."
        postAutomationChat(line)
        runCatching { speak(line, alreadyPostedToChat = true) }
        AutomationStore.get(context, pending.automationId)?.let { automation ->
            recordAutomationRun(
                automation, System.currentTimeMillis(),
                if (ok) AutomationStore.RunOutcome.OK else AutomationStore.RunOutcome.FAILED,
                line.take(200)
            )
        }
    }

    /**
     * 1.52.0: generate one Flow clip and return the downloaded
     * MP4, or null. The browser driver does the generation
     * (and speaks its own result by contract); this function
     * only finds the file it downloaded. A null is never a
     * guessed file — the caller fails honestly.
     */
    private suspend fun generateFlowVideo(
        prompt: String,
        durationSec: Int,
        platforms: List<String>
    ): File? {
        val aspect = FlowVideoPolicy.aspectForPlatforms(platforms)
        val startedAtMs = System.currentTimeMillis()
        val (done, outcome) = runAutonomousBrowserTask(
            FlowVideoPolicy.buildGoal(prompt, durationSec, aspect),
            FlowVideoPolicy.FLOW_URL
        )
        if (!done) {
            postAutomationChat("Video nahi bani: $outcome")
            return null
        }
        val downloadsDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            FlowVideoPolicy.DOWNLOAD_DIR_NAME
        )
        val file = FlowVideoPolicy.newestMp4(downloadsDir, startedAtMs)
        if (file == null) {
            postAutomationChat(
                "Video ban gayi lagti hai, par download nahi mila — Downloads/Jarvis me check karo."
            )
            return null
        }
        return file
    }

    /**
     * 1.52.0: post one video file to each platform in turn
     * (session-checked per platform, browser-driven per
     * platform). Returns true only when EVERY platform posted.
     * A platform without a session fails honestly naming that
     * platform and does not block the others.
     */
    private suspend fun postVideoToPlatforms(
        videoFile: File,
        platforms: List<String>,
        caption: String
    ): Boolean {
        var allOk = true
        for (platform in platforms) {
            val sessionUrl = SocialPostPolicy.sessionUrl(platform)
            val session = ensureAutomationSession(
                sessionUrl, "${SocialPostPolicy.displayName(platform)} par post karna"
            )
            if (!session.alive) {
                postAutomationChat(SocialPostPolicy.sessionMissingLine(platform))
                JarvisStateRepository.addDiagnostic(
                    "automation", "POST_SESSION",
                    "platform=$platform outcome=${session.outcome}"
                )
                allOk = false
                continue
            }
            val (done, outcome) = runAutonomousBrowserTask(
                SocialPostPolicy.buildGoal(platform, videoFile.absolutePath, caption),
                SocialPostPolicy.startUrl(platform)
            )
            val name = SocialPostPolicy.displayName(platform)
            val line = if (done) "$name par post ho gayi." else "$name par post nahi hui: $outcome"
            postAutomationChat(line)
            if (!done) allOk = false
        }
        return allOk
    }

    /** 1.52.0: append a run record to an automation (durable — survives a kill mid-chain). */
    private fun recordAutomationRun(
        automation: AutomationStore.Automation,
        startedAtMs: Long,
        outcome: AutomationStore.RunOutcome,
        detail: String
    ) {
        // 1.65.0 (§3.11): the record names the surface actually
        // used (hidden when the helper was up, else foreground —
        // set by setRunContext before the run; a skipped run names
        // no surface — it never ran).
        val surfaceNote = if (automation.enabled) " Surface: $runExecutionSurface." else ""
        val run = AutomationStore.AutomationRun(
            startedAtMs = startedAtMs,
            finishedAtMs = System.currentTimeMillis(),
            outcome = outcome,
            detail = (detail + surfaceNote).take(200)
        )
        val updated = AutomationStore.applyRecordRun(
            AutomationStore.list(context), automation.id, run
        )
        updated.firstOrNull { it.id == automation.id }?.let {
            AutomationStore.update(context, it)
        }
        // 1.65.0 (§4.2): the failure streak hits 3 — the user gets
        // a notice (the run already stops at 3 via runNowMarker).
        // Fires once, when the streak first reaches 3.
        val streak = updated.firstOrNull { it.id == automation.id }?.failureStreak ?: 0
        if (outcome == AutomationStore.RunOutcome.FAILED && streak == AutomationStore.MAX_FAILURE_STREAK) {
            // 1.83.0 (vc148): asal auto-pause — applyRecordRun ne
            // enabled=false kar diya; yahan firing bhi band karo
            // (alarm cancel / geofence remove) taaki band
            // automation dobara fire na ho.
            automation.schedulerJobId?.let {
                runCatching { LocalScheduler.cancelScheduled(context, it) }
            }
            if (automation.triggerKind == "context") {
                runCatching { ContextTriggerEngine.disarm(context, automation) }
            }
            val line = "Automation '${automation.name}' 3 baar fail hui — band kar diya, check karo."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            JarvisStateRepository.addDiagnostic(
                "automation", "FAILURE_STREAK_3",
                "automation='${automation.name}' streak=3"
            )
            runCatching { persistChat() }
        }
    }

    /** 1.52.0: one chat line for an automation event (chat only — the caller decides about speech). */
    private fun postAutomationChat(line: String) {
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
    }

    /**
     * 1.36.8 (vc 90) — the autonomous browser agent, entry point.
     * Runs a multi-step browser task (login, form fill, find a
     * link and do something, explore) in the task's OWN background
     * tab (TaskRegistry kind BROWSER_AGENT) — the visible tab is
     * never navigated by agent work. Returns (done, outcome line):
     * done=true only when the goal completed; every other exit
     * (need_info, blocker, captcha, failure, deadline) is
     * done=false with an honest line. The driver speaks ONLY the
     * result / question / blocker — progress goes to chat, never
     * to voice (see the inner loop).
     */
    private suspend fun runAutonomousBrowserTask(goal: String, startUrl: String): Pair<Boolean, String> {
        val taskId = "agent-" + System.currentTimeMillis()
        // Samajhdar P1: never start from a verbatim search of the
        // raw goal — an explicit URL wins, a named site/domain
        // goes straight there, else a distilled keyword search
        // (SearchQueryPolicy).
        val start = SearchQueryPolicy.startUrlFor(goal, startUrl)
        val bgTab = JarvisBackgroundBrowser.acquireBackgroundTab(context, taskId, goal = goal)
        if (bgTab == null) {
            val line = "Browser agent shuru nahi hua — saare 5 tab band ho gaye hain. Ek tab band karke dobara bolo."
            return false to line
        }
        var agentDone = false
        val outcome = runBrowserTask(taskId, goal.take(80), BrowserTaskKind.BROWSER_AGENT, bgTab.id) {
            val (done, line) = runAutonomousBrowserTaskInner(taskId, goal, start, bgTab.id)
            agentDone = done
            line
        }
        return agentDone to outcome
    }

    /**
     * 1.36.12 (A2): resume a parked browser agent with the user's
     * answer to its need_info question. SAME taskId (so
     * acquireBackgroundTab returns the live tab — form state
     * intact) and SAME tabId, with resume=true (no reload). The
     * answer rides in the goal text so the LLM step sees it and
     * fills the form / proceeds. The need is cleared up front —
     * if the resumed run parks again it sets a fresh need.
     */
    /**
     * Samajhdar P2 — vault-save confirm for a password the user
     * stated in chat. One explicit confirm (never silent-save),
     * host/username asked only when the message did not name
     * them, value never echoed/logged/persisted outside the
     * encrypted vault. Returns true when saved (auto-login ON —
     * the confirm wording says so).
     */
    private suspend fun confirmAndSaveChatPassword(
        hostHint: String,
        usernameHint: String,
        password: String
    ): Boolean {
        var host = CredentialVaultPolicy.normalizeHost(hostHint).orEmpty()
        if (host.isBlank()) {
            val reply = askUserVoice(
                "Ye password kis site ka hai? Site ka naam bolo, jaise flow99.in"
            )?.trim().orEmpty()
            host = CredentialVaultPolicy.normalizeHost(
                reply.split(Regex("\\s+")).firstOrNull { it.contains('.') } ?: reply
            ).orEmpty()
        }
        if (host.isBlank()) {
            val line = "Site samajh nahi aayi — password save nahi kiya. " +
                "Site ka naam ke saath dobara bata do."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            speak(line, alreadyPostedToChat = true)
            return false
        }
        var username = usernameHint.trim()
        if (username.isBlank()) {
            username = runCatching {
                fieldStore.lookup("email")?.value
            }.getOrNull().orEmpty()
        }
        if (username.isBlank()) {
            username = askUserVoice(
                "$host ka username ya email kya hai?"
            )?.trim().orEmpty()
        }
        if (username.isBlank()) {
            val line = "Username nahi mila — $host ka login save nahi kiya."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            speak(line, alreadyPostedToChat = true)
            return false
        }
        val reply = askUserVoice(
            "$host ka login vault me save kar dun? Agli baar main khud login kar lunga."
        )
        if (reply == null ||
            !(isAffirmativeReply(reply.lowercase()) || isYesReply(reply))
        ) {
            val line = "Theek hai — $host ka login save nahi kiya."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            speak(line, alreadyPostedToChat = true)
            return false
        }
        val saved = CredentialVault.save(
            context, host, username, password, autoLogin = true
        )
        if (saved) AutoLoginRunner.clearAttempted(host)
        val line = if (saved) {
            "$host ka login vault me save ho gaya (encrypted) — agli baar khud login kar lunga."
        } else {
            "$host ka login save nahi ho paya — vault khul nahi raha, Browser tab se save karo."
        }
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
        speak(line, alreadyPostedToChat = true)
        return saved
    }

    /**
     * Samajhdar P2 — deterministic chat-detail capture, run
     * before the planner. Returns true when the turn is consumed
     * (pure detail statement, or a password routed to the vault
     * confirm with the chat line scrubbed). A detail riding
     * along with real work is saved and the turn continues.
     */
    private fun captureChatDetail(trimmed: String): Boolean {
        val capture = ChatDetailCapturePolicy.detect(trimmed) ?: return false
        return when (capture) {
            is ChatDetailCapturePolicy.Capture.Detail -> {
                val saved = runCatching {
                    fieldStore.saveDetailField(capture.name, capture.value)
                }.getOrDefault(false)
                if (!capture.pureTurn) {
                    if (saved) {
                        JarvisStateRepository.addDiagnostic(
                            "fields", "CHAT_DETAIL_SAVED",
                            "field=${capture.name} saved from chat (value never logged)"
                        )
                    }
                    false
                } else {
                    postYouLineOnce(trimmed)
                    val line = if (saved) {
                        "Yaad rakh liya — ${capture.name} save ho gaya. " +
                            "Form bharte waqt khud bhar dunga, dobara nahi maangunga."
                    } else {
                        "${capture.name} save nahi ho paya — dobara bata do."
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    scope.launch { speak(line, alreadyPostedToChat = true) }
                    true
                }
            }
            is ChatDetailCapturePolicy.Capture.Password -> {
                // Scrubbed chat line — the value never persists.
                JarvisStateRepository.addChatMessage(
                    "You",
                    ChatDetailCapturePolicy.scrubbed(trimmed, capture.password)
                )
                persistChat()
                scope.launch {
                    confirmAndSaveChatPassword(
                        capture.host, capture.username, capture.password
                    )
                }
                true
            }
        }
    }

    private suspend fun resumeBrowserAgentTask(answer: String): Pair<Boolean, String> {
        // 1.36.16 (K1): restore from disk — the need may have been
        // parked before a process kill.
        restorePendingBrowserAgentNeed()
        val need = pendingBrowserAgentNeed ?: return false to "Koi ruka hua browser kaam nahi hai."
        setPendingBrowserAgentNeed(null)
        // Samajhdar P2: a password-shaped answer NEVER rides in
        // the goal text (it would enter every later prompt). It
        // goes to the vault behind one confirm; the resumed goal
        // only says the login is saved, and the sense round's
        // login-wall intercept does the fill deterministically.
        val resumedGoal = if (
            ChatDetailCapturePolicy.isPasswordAnswer(need.question, answer)
        ) {
            val password = ChatDetailCapturePolicy.passwordFromAnswer(answer)
            val host = CredentialVaultPolicy.normalizeHost(need.currentUrl).orEmpty()
            val username = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
                .find(answer)?.value.orEmpty()
            val saved = confirmAndSaveChatPassword(host, username, password)
            if (saved) {
                "${need.goal} (user ne login de diya hai aur vault me save hai — auto-login se aage badho)"
            } else {
                "${need.goal} (login save nahi hua — login wall par ruk kar user se poochho)"
            }
        } else {
            "${need.goal} (user ne bataya: $answer)"
        }
        val bgTab = JarvisBackgroundBrowser.acquireBackgroundTab(context, need.taskId, goal = need.goal)
        if (bgTab == null) {
            val line = "Browser tab band ho gaya — dobara bolo to phir se kholunga."
            return false to line
        }
        var agentDone = false
        val outcome = runBrowserTask(need.taskId, need.goal.take(80), BrowserTaskKind.BROWSER_AGENT, bgTab.id) {
            val (done, line) = runAutonomousBrowserTaskInner(
                need.taskId, resumedGoal, need.currentUrl, bgTab.id, resume = true
            )
            agentDone = done
            line
        }
        return agentDone to outcome
    }

    /**
     * 1.36.8 (vc 90) — the agent's sense→plan→act loop, inside
     * runBrowserTask. One round = sense the page (inventory +
     * DOM text) → plan one step (one LLM call, BROWSER_PLAN work
     * kind) → gate (payment / destructive / OTP need the user) →
     * act (one JobEngine step on the tab) → save + report.
     * Bounded by MAX_AGENT_STEPS (12) and AGENT_DEADLINE_MS
     * (12 min — inside the 15-min watchdog, with margin).
     *
     * SILENT RULE (the user's exact order): progress is written
     * to chat ONLY — never spoken. The loop speaks exactly once
     * per exit: the final result, a genuine question, or a
     * blocker. A result containing a URL is shown in chat but
     * never spoken (the speak() choke point blocks URL lines).
     *
     * RESUME NOTE: the per-step records give live progress in
     * the Work tab DURING the run; the wrapper's final record is
     * the outcome summary. Resume is conversational — the user
     * answers the need_info question in chat and the loop
     * re-decides BROWSER_AGENT with the full context — not
     * stepIndex-based (unlike BROWSER_JOB).
     */
    private suspend fun runAutonomousBrowserTaskInner(
        taskId: String,
        goal: String,
        startUrl: String,
        tabId: String,
        // 1.36.12 (A2): a resume re-enters on the SAME tab (form state
        // intact) — Step 0 must NOT reload the page (a browse would
        // wipe the half-filled form); startUrl is the saved current
        // URL and the sense round reads the live page from there.
        resume: Boolean = false,
        // 1.44.0 (Browser agent P1 — parallel tabs): a fan_out
        // sub-task runs the SAME loop as a child — it never speaks,
        // posts to chat, or parks a pending need of its own (the
        // parent merges and speaks once). Sub-tasks also never file
        // flow skills (the parent owns the flow).
        subTask: Boolean = false,
        // 1.44.0 (Browser agent P1 — parallel tabs): a sub-task
        // shares the parent's deadline (remaining ms) instead of
        // starting its own 12-minute clock.
        deadlineOverrideMs: Long? = null
    ): Pair<Boolean, String> {
        // 1.36.19 (C2): the ceiling is per-CHUNK, not per-task.
        // chunkSteps / chunkDeadline bound one chunk (MAX_AGENT_STEPS
        // + AGENT_DEADLINE_MS); stepCount stays cumulative (the
        // record's stepIndex is the true progress, and the job ids
        // stay unique). continuationCount persists in the journal —
        // a resume does not reset the cap of 4 continuations per
        // task.
        var chunkSteps = 0
        var chunkDeadline = System.currentTimeMillis() + BrowserAgentPolicy.AGENT_DEADLINE_MS
        var continuationCount = runCatching {
            TaskJournalStore.load()
                .firstOrNull { it.kind == TaskKind.BROWSER && it.browserTaskId == taskId }
                ?.chunkIndex ?: 0
        }.getOrDefault(0)
        // 1.75.0 (VOICE_FIX L6): var — resets per continuation
        // chunk below (sub-tasks keep the parent bound).
        var deadline = System.currentTimeMillis() +
            (deadlineOverrideMs ?: BrowserAgentPolicy.AGENT_DEADLINE_MS)
        val history = mutableListOf<String>()
        val jobEngine = JarvisJobEngine(context)
        val webView = JarvisBackgroundBrowser.tabDWebView(tabId)
        if (webView == null) {
            return false to "Browser tab band ho gaya — dobara bolo to phir se kholunga."
        }
        // 1.44.0 (Browser agent P1) — per-task state (declared
        // before Step 0: the local postAgentLine below is used by
        // the Step-0 exits too, and locals must be declared before
        // use):
        // - actionsExecuted: the per-task action budget (single
        //   steps count 1, a batch counts each sub-step, a fan_out
        //   counts 1 — sub-tasks carry their own counters).
        // - fanOutUsed: ONE fan_out per parent task (a sub-task
        //   that emits fan_out is a failed step, never fanned).
        // - pendingFanOutText: merged sub-task results, appended
        //   to the NEXT sense round's page text for synthesis.
        // - executedFlowSteps / hadGatedStep / hadCaptcha: the
        //   flow→skill record (a flow with a gated step or a
        //   captcha never becomes a skill).
        // - screenMap: the persisted Screen Map (reused when the
        //   live screen matches, refreshed every sense round).
        var actionsExecuted = 0
        var fanOutUsed = false
        var pendingFanOutText: String? = null
        val executedFlowSteps = mutableListOf<BrowserFlowSkillPolicy.FlowStepRecord>()
        var hadGatedStep = false
        var hadCaptcha = false
        var screenMap = loadScreenMap()
        var minimiseLogged = false
        // 1.44.0 (P1): sub-task silence — a fan_out sub-task never
        // speaks, posts to chat, or parks a pending need of its
        // own; the parent merges and speaks once. Every exit below
        // posts through postAgentLine so the gate lives in one
        // place (saveAgentRecord still runs for sub-tasks — the
        // Work tab shows their progress).
        suspend fun postAgentLine(line: String, speakIt: Boolean = true) {
            if (subTask) return
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            if (speakIt) speak(line, alreadyPostedToChat = true)
        }
        // Step 0: load the start URL in the task's OWN tab.
        // Skipped on resume — the tab already holds the page.
        val first = if (resume) null else JarvisBackgroundBrowser.browse(context, startUrl, tabId = tabId)
        if (first != null) {
            when (first.status) {
                BrowserBrowseStatus.CAPTCHA -> {
                    val line = "Captcha aaya hai — Browser tab me solve karo, phir main aage badhunga."
                    hadCaptcha = true
                    postAgentLine(line)
                    // 1.36.18 (Unrestricted U7): a CAPTCHA park is
                    // RESUMABLE — the pending need + a PARKED
                    // record are saved, so the user's next turn
                    // ("ho gaya" / the solved page) resumes this
                    // same task on this same tab instead of the
                    // task dying with nowhere to resume from.
                    // 1.44.0: a sub-task never parks the parent's
                    // need — it returns its question as its result
                    // and the parent synthesises from it.
                    if (!subTask) {
                        setPendingBrowserAgentNeed(PendingBrowserNeed(taskId, goal, tabId, startUrl, line))
                    }
                    saveAgentRecord(taskId, goal, tabId, startUrl, 0, "PARKED", "need_info: captcha")
                    return false to line
                }
                BrowserBrowseStatus.INTERRUPTED_PROCESS_KILLED -> {
                    val line = "Browsing ruk gaya, dobara koshish karun?"
                    postAgentLine(line)
                    return false to line
                }
                BrowserBrowseStatus.FAILED -> {
                    val line = "Page nahi khul paya: ${first.errorMessage}. Dobara koshish karun?"
                    postAgentLine(line)
                    return false to line
                }
                BrowserBrowseStatus.COMPLETED -> Unit
            }
        }
        // On resume startUrl IS the saved current URL (the tab
        // already holds the page); the sense round below re-reads
        // the live page from the tab, so this is only the initial
        // value for the record + the OTP-gate checks.
        var currentUrl = first?.url ?: startUrl
        var stepCount = 0
        // 1.36.13 (vc 95): vision failures are logged once per task,
        // not every round (a background tab that never renders would
        // otherwise spam the diagnostics on every sense round).
        var visionFailedLogged = false
        // 1.50.0 (vc 115): the prompt-injection guard's diagnostic
        // is logged once per task, same as the vision one.
        var injectionGuardLogged = false
        // 1.36.18 (U7): one malformed-step repair retry per TASK
        // (not per round — the counter lives outside the loop).
        var stepNullRetries = 0
        // Samajhdar P2: one vault auto-login attempt per
        // task+host in this run (a resume is a new run — the
        // user may have just saved the login we parked for).
        val loginAttemptedHosts = mutableSetOf<String>()
        var stepConfirmAllowAll2100 = false

        // 1.36.19 (C2): per-chunk ceiling — the chunk's step budget
        // or deadline. With progress (stepCount>0) the task CONTINUES
        // in a fresh chunk (fresh step budget + deadline, journal
        // entry queued), capped at 4 continuations per task. No
        // progress, or the cap hit, ends the task — FAILED with
        // progress appears on the resume card (J3) and the journal
        // entry goes PARKED/FAILED (resumable by hand).
        while (true) {
            if (chunkSteps >= BrowserAgentPolicy.MAX_AGENT_STEPS || System.currentTimeMillis() > chunkDeadline) {
                val reason = if (chunkSteps >= BrowserAgentPolicy.MAX_AGENT_STEPS) "max steps" else "deadline"
                if (!subTask && stepCount > 0 && continuationCount < TaskJournal.MAX_BROWSER_CONTINUATIONS) {
                    continuationCount++
                    chunkSteps = 0
                    chunkDeadline = System.currentTimeMillis() + BrowserAgentPolicy.AGENT_DEADLINE_MS
                    if (deadlineOverrideMs == null) deadline = chunkDeadline
                    runCatching {
                        val now = System.currentTimeMillis()
                        val dayKey = TaskJournal.dayKeyFor(now)
                        val id = TaskJournal.entryId(TaskKind.BROWSER, goal, dayKey)
                        val existing = TaskJournalStore.load().firstOrNull { it.id == id }
                        TaskJournalStore.upsert(
                            JournalEntry(
                                id = id,
                                kind = TaskKind.BROWSER,
                                goal = goal,
                                chunkIndex = continuationCount,
                                status = JournalStatus.RUNNING,
                                stepIndex = stepCount,
                                trajectory = history.takeLast(TaskJournal.MAX_TRAJECTORY),
                                llmCallsUsed = 0,
                                workUnitsDone = 0,
                                skillId = "",
                                remainingSkillSteps = emptyList(),
                                browserTaskId = taskId,
                                browserUrl = currentUrl,
                                createdAtMs = existing?.createdAtMs ?: now,
                                updatedAtMs = now,
                                dayKey = dayKey
                            )
                        )
                    }
                    val contLine = "Pehla hissa poora hua ($reason) — aage ka hissa continue kar raha hoon, hissa ${continuationCount + 1}."
                    JarvisStateRepository.addChatMessage("Jarvis", contLine)
                    persistChat()
                    JarvisStateRepository.addDiagnostic(
                        "browser", "BROWSER_CONTINUATION",
                        "task=$taskId chunk=$continuationCount reason=$reason stepCount=$stepCount"
                    )
                    speak(contLine, alreadyPostedToChat = true)
                    continue
                }
                val line = if (stepCount > 0) {
                    "Kaam ${continuationCount + 1} hisso me bhi poora nahi hua — ruk raha hoon. Dobara bolo to wahi se aage badhunga."
                } else {
                    "Time zyada lag gaya — kaam adhura reh gaya. Dobara bolo to wahi se aage badhunga."
                }
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: $reason")
                runCatching {
                    val dayKey = TaskJournal.dayKeyFor(System.currentTimeMillis())
                    val id = TaskJournal.entryId(TaskKind.BROWSER, goal, dayKey)
                    TaskJournalStore.markStatus(
                        id, if (stepCount > 0) JournalStatus.PARKED else JournalStatus.FAILED
                    )
                }
                return false to line
            }
            if (System.currentTimeMillis() > deadline) {
                val line = "Time zyada lag gaya — kaam adhura reh gaya. Dobara bolo to wahi se aage badhunga."
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: deadline")
                return false to line
            }
            // 2.1.0 F-27: DOM modal/cookie banner samajh ke band
            // (Reject pehle) — form dhaka ho to agent atke nahi.
            runCatching {
                val dismissed = evalWebViewJs2100(
                    webView, PopupPolicy2100.dismissModalJs())
                val choice = decodeBrowserJsString(dismissed)
                if (!choice.isNullOrBlank() && choice != "none") {
                    JarvisStateRepository.addDiagnostic(
                        "browser", "POPUP_MODAL",
                        "Page ka popup band kiya: $choice")
                    delay(400)
                }
            }.onFailure {
                JarvisStateRepository.addDiagnostic(
                    "browser", "POPUP_MODAL_FAIL",
                    "Modal band karna fail: ${it.message}")
            }
            val inventory = JarvisBackgroundBrowser.readPageInventory(tabId)
            val dom = JarvisBackgroundBrowser.readTabDom(tabId)
            // 1.41.0 (vc 106) — SoM: the page's interactable
            // elements, numbered. The list rides with the page text
            // so the model picks an element BY NUMBER (tap_element)
            // instead of guessing coordinates. The list is a hint,
            // never the authority — the engine re-collects it at act
            // time (see JarvisJobEngine.tap_element).
            val somElements = JarvisBackgroundBrowser.readSomElements(tabId)
            var rawPageText = buildString {
                if (inventory != null) append(BrowserPageInventory.toContextText(inventory))
                if (somElements.isNotEmpty()) appendLine(BrowserVision.somContextText(somElements))
                if (dom != null) {
                    appendLine("--- Page text ---")
                    appendLine(dom.text.take(1500))
                }
                // 1.45.0 (M2): remembered details for this page's form
                // fields — the model fills with these values, and
                // JarvisJobEngine then corrects them deterministically
                // from the FieldStore before filling. Values are the
                // user's own details (same class as doc snippets in
                // context); secrets are never stored, so they can
                // never appear here.
                // Cafe 1 (audit R-1): on a Cafe portal with an
                // active NON-SELF case, owner FieldStore values
                // must never enter LLM context or fill another
                // person's form. Suppress the whole block.
                val cafeHost = CafePortalPolicy.hostOf(currentUrl)
                val cafeNonSelfActive = cafeHost != null &&
                    CafePortalPolicy.verdictForHost(cafeHost) ==
                    CafePortalPolicy.HostVerdict.OFFICIAL &&
                    runCatching { CafeCaseStore.list(context) }.getOrDefault(emptyList())
                        .any {
                            it.portalHost == cafeHost && !it.isSelf &&
                                it.status !in setOf(CafeStatus.DONE, CafeStatus.CLOSED)
                        }
                if (inventory != null && !cafeNonSelfActive) {
                    val remembered = inventory.forms.flatMap { it.fields }
                        .filter { !it.hidden }
                        .mapNotNull { f ->
                            val label = f.label.ifBlank { f.name }.ifBlank { f.placeholder }
                            if (label.isBlank()) null
                            else label to runCatching {
                                fieldStore.lookup(label)?.value
                            }.getOrNull()
                        }
                        .distinctBy { it.first.lowercase() }
                    val block = FieldFillPolicy.rememberedDetailsBlock(remembered)
                    if (block.isNotBlank()) appendLine(block)
                }
            }
            // 1.44.0 (P1 — parallel tabs): merged sub-task results
            // ride into the NEXT sense round as page context, so
            // the model can synthesise the combined answer with
            // `done` instead of re-doing the sub-tasks' work.
            pendingFanOutText?.let { merged ->
                rawPageText += "\n--- Parallel sub-tasks ka result ---\n$merged"
                pendingFanOutText = null
            }
            // 1.50.0 (vc 115): prompt-injection guard — page text
            // is DATA, never instructions. Instruction-like spans
            // are stripped before the LLM step sees the page; the
            // finding (counts only, never page content) is one
            // diagnostic per task.
            val guard = PromptInjectionGuard.scan(rawPageText)
            if (guard.hadInjection && !injectionGuardLogged) {
                injectionGuardLogged = true
                JarvisStateRepository.addDiagnostic(
                    "browser", "BROWSER_PROMPT_INJECTION",
                    "Page text me instruction jaisa content mila " +
                        "(${guard.blockedCount} blocked, ${guard.suspiciousCount} suspicious) — saaf karke model ko diya."
                )
            }
            // 1.65.0 (§3.7): page text is outside text — a run
            // that reads it is tainted (its sends always confirm).
            // The loop clears the taint at ITS entry; a browser
            // task that hands off to the loop re-marks it when the
            // loop itself reads another app's screen.
            if (rawPageText.isNotBlank()) runTaint.mark()
            val pageText = guard.cleanedText
            if (pageText.isBlank()) {
                val line = "Page ka content padh nahi paya — dobara koshish karun?"
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: page unreadable")
                return false to line
            }
            // OTP gate: the page asks for a one-time code — never fill it.
            if (inventory != null && BrowserAgentPolicy.requiresUserForPage(inventory)) {
                val line = "Is page pe OTP maang raha hai — OTP batao, tabhi aage badhunga."
                postAgentLine(line)
                // 1.36.12 (A2): the next TALK turn is the OTP answer —
                // resume the agent on this same tab.
                // 1.44.0: a sub-task never parks the parent's need.
                if (!subTask) {
                    setPendingBrowserAgentNeed(PendingBrowserNeed(taskId, goal, tabId, currentUrl, line))
                }
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "PARKED", "need_info: otp")
                return false to line
            }
            // Samajhdar P2 — deterministic login-wall intercept,
            // beside the OTP gate and BEFORE any LLM call: a
            // password field (or login path + username field) is
            // a wall Jarvis handles itself. Vault record + consent
            // -> ONE AutoLoginRunner attempt on this task tab,
            // then re-sense. OTP/captcha landing -> park (human
            // only, SL-3/SL-4). No credentials / auto-login off
            // -> park with the specific ask. The LLM never fills
            // a password and never guesses one.
            if (inventory != null) {
                if (inventory.url.isNotBlank()) currentUrl = inventory.url
                val loginHost = CredentialVaultPolicy.normalizeHost(currentUrl)
                if (loginHost != null && loginHost !in loginAttemptedHosts &&
                    LoginWallPolicy.isLoginWall(inventory, currentUrl)
                ) {
                    loginAttemptedHosts.add(loginHost)
                    val outcome = runCatching {
                        AutoLoginRunner.attemptLogin(
                            context, webView, currentUrl, loadFirst = false
                        )
                    }.getOrElse { e ->
                        if (e is CancellationException) throw e
                        AutoLoginDriver.Outcome.FAILED_FILL_ERROR
                    }
                    JarvisStateRepository.addDiagnostic(
                        "browser", "LOGIN_WALL",
                        "host=$loginHost outcome=$outcome"
                    )
                    when (outcome) {
                        AutoLoginDriver.Outcome.SUCCESS,
                        AutoLoginDriver.Outcome.SKIPPED_HAS_SESSION -> {
                            history.add("auto-login: $loginHost session ban gaya")
                            if (!subTask) {
                                JarvisStateRepository.addChatMessage(
                                    "Jarvis", "$loginHost par login ho gaya — aage badh raha hoon."
                                )
                                persistChat()
                            }
                            stepCount++
                            chunkSteps++
                            delay(500)
                            continue
                        }
                        else -> {
                            val line = when (outcome) {
                                AutoLoginDriver.Outcome.NO_CREDENTIALS ->
                                    LoginWallPolicy.parkAskLine(loginHost, autoLoginOff = false)
                                AutoLoginDriver.Outcome.SKIPPED_AUTO_LOGIN_OFF ->
                                    LoginWallPolicy.parkAskLine(loginHost, autoLoginOff = true)
                                else -> AutoLoginDriver.hintLine(outcome)
                            }
                            hadGatedStep = true
                            postAgentLine(line)
                            if (!subTask) {
                                setPendingBrowserAgentNeed(
                                    PendingBrowserNeed(taskId, goal, tabId, currentUrl, line)
                                )
                            }
                            saveAgentRecord(
                                taskId, goal, tabId, currentUrl, stepCount,
                                "PARKED", "need_info: login $outcome"
                            )
                            return false to line
                        }
                    }
                }
            }
            // 1.44.0 (P1 — Screen Map): read the live elements,
            // reuse the stored map when the screen matches, and
            // refresh the stored map every sense round (a changed
            // screen re-maps, never reuses a stale map). Best
            // effort: a Store failure never fails the task.
            var screenMapText: String? = null
            if (inventory != null) {
                val liveElements = JarvisBackgroundBrowser.readScreenMapElements(tabId)
                val site = BrowserScreenMap.siteOf(inventory.url)
                val kind = BrowserScreenMap.screenKindFor(inventory)
                if (site.isNotBlank() && !liveElements.isNullOrEmpty()) {
                    val matched = BrowserScreenMap.matchEntry(screenMap, site, kind, liveElements)
                    if (matched != null) {
                        screenMapText = BrowserScreenMap.toContextText(matched)
                        if (!subTask) {
                            JarvisStateRepository.addDiagnostic(
                                "browser", "SCREEN_MAP_REUSE",
                                "Screen Map reuse — $site ($kind), ${matched.useCount} baar use hua."
                            )
                        }
                        screenMap = BrowserScreenMapStore.upsert(
                            screenMap,
                            matched.copy(
                                useCount = matched.useCount + 1,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                        persistScreenMap(screenMap)
                    } else {
                        val entry = BrowserScreenMap.ScreenMapEntry(
                            site = site, url = inventory.url, title = inventory.title,
                            screenKind = kind, elements = liveElements
                        )
                        screenMap = BrowserScreenMapStore.upsert(screenMap, entry)
                        persistScreenMap(screenMap)
                    }
                }
            }
            // 1.36.13 (vc 95): VISION — the agent SEES the tab.
            // A null frame means text-only this round (the tab never
            // rendered, or the provider has no image input); the
            // loop never fails on vision. The frame is in-memory
            // only — never saved, never in chat, never spoken.
            // 1.41.0 (vc 106): the frame carries the SoM numbered
            // boxes (captureTabVisionMarked) so the numbers the
            // model reads match the element list above.
            val visionFrame = JarvisBackgroundBrowser.captureTabVisionMarked(tabId, somElements)
            if (visionFrame == null && !visionFailedLogged) {
                visionFailedLogged = true
                JarvisStateRepository.addDiagnostic(
                    "browser", "BROWSER_VISION_NULL",
                    "Browser vision frame nahi mila — text-only sense chal raha hai (tab=$tabId)."
                )
            }
            // 1.36.18 (Unrestricted U7): a null step gets ONE
            // repair retry with the parse error named — a malformed
            // model reply is retried as a repair, not parked as a
            // failure. (Null is also returned for key/deadline
            // failures; the repair nudge is harmless there — the
            // retry is still a fresh decide call.) Bounded: one
            // retry per task (stepNullRetries, declared above the
            // loop), then the honest failure below.
            // 1.44.0 (P1 — captcha minimisation): log the three
            // legs once per task (diagnostics, not chat): a
            // persistent session, no challenged-URL reload, human
            // pacing between steps (SL-4 stands — minimisation
            // means fewer captchas appear, never silent auto-solve).
            if (!minimiseLogged) {
                minimiseLogged = true
                if (!subTask) {
                    JarvisStateRepository.addDiagnostic(
                        "browser", "CAPTCHA_MINIMISE", BrowserPacingPolicy.minimiseChecklist()
                    )
                }
            }
            var step = llmClient.decideBrowserAgentStep(
                goal, pageText, history, imageBase64 = visionFrame,
                elementsNumbered = somElements.isNotEmpty(),
                screenMapText = screenMapText,
                offerInventory = offerInventoryText(),
                tabInventory = tabInventoryText()
            )
            if (step == null && stepNullRetries < 1) {
                stepNullRetries++
                JarvisStateRepository.addLog("Browser agent step null — one repair retry with parse nudge.")
                step = llmClient.decideBrowserAgentStep(
                    goal, pageText, history, imageBase64 = visionFrame,
                    elementsNumbered = somElements.isNotEmpty(),
                    screenMapText = screenMapText,
                    parseRepair = "Previous step reply could not be parsed as step JSON.",
                    offerInventory = offerInventoryText(),
                    tabInventory = tabInventoryText()
                )
            }
            if (step == null) {
                val line = "Browser agent ka jawab samajh nahi aaya — kaam ruk gaya. Dobara bolo to phir se koshish karunga."
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: llm step null")
                return false to line
            }
            when (step.action) {
                "done" -> {
                    val result = step.result
                    // A result naming a link/URL is shown in chat
                    // but never spoken (the choke point enforces
                    // the same rule — this is the agent's half).
                    postAgentLine(result, speakIt = !BrowserAgentPolicy.isMechanicLine(result))
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "DONE", "done: $result")
                    // 1.44.0 (P1 — task→skill): a clean finished
                    // flow becomes a reusable skill proposal
                    // (best-effort, never fails the task; the
                    // parent owns the flow — a sub-task never
                    // files).
                    // Cafe 1 (audit R-4): a Cafe portal flow is
                    // never filed as a skill proposal — params
                    // could carry a person's values to the hub.
                    val cafeSite = CafePortalPolicy.hostOf(currentUrl)
                    val isCafeFlow = cafeSite != null &&
                        CafePortalPolicy.verdictForHost(cafeSite) ==
                        CafePortalPolicy.HostVerdict.OFFICIAL
                    if (!subTask && !isCafeFlow) {
                        fileBrowserFlowSkill(
                            goal = goal, site = BrowserScreenMap.siteOf(currentUrl),
                            startUrl = startUrl, doneResult = result,
                            steps = executedFlowSteps,
                            hadGatedStep = hadGatedStep, hadCaptcha = hadCaptcha
                        )
                    }
                    return true to result
                }
                "need_info" -> {
                    // 2.1.0 F-21: rukne par screenshot+info ke saath
                    // "ye kar raha hun, yahan ab kya karun".
                    val hasShot = publishBrowserScreenshot2100(visionFrame)
                    val askLine = BrowserStepConfirm2100.askLine(
                        goal = goal, stepDesc = step.question,
                        pageTitle = dom?.title.orEmpty(),
                        url = currentUrl, hasScreenshot = hasShot)
                    postAgentLine(askLine)
                    if (!subTask) {
                        setPendingBrowserAgentNeed(PendingBrowserNeed(
                            taskId, goal, tabId, currentUrl, step.question,
                            pageTitle = dom?.title.orEmpty(),
                            pageInfo = dom?.text?.take(300).orEmpty(),
                            hasScreenshot = hasShot))
                    }
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "PARKED", "need_info: ${step.question}")
                    return false to askLine
                }
            }
            if (BrowserAgentPolicy.requiresUserForStep(step, goal)) {
                val line = "Ye kaam aage badhane ke liye tumhari permission chahiye — aage badhun?"
                hadGatedStep = true
                postAgentLine(line)
                // 1.36.12 (A2): the next TALK turn is the answer —
                // resume the agent on this same tab.
                // 1.44.0: a sub-task never parks the parent's need.
                if (!subTask) {
                    setPendingBrowserAgentNeed(PendingBrowserNeed(taskId, goal, tabId, currentUrl, line))
                }
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "PARKED", "need_info: gated ${step.action}")
                return false to line
            }
            // 2.1.0 F-22: step-confirm mode — har step pehle
            // bataye, puche, phir kare. Deny/jawab nahi = park.
            if (!subTask && !stepConfirmAllowAll2100 &&
                BrowserStepConfirm2100.confirmModeFor(
                    goal, runCatching {
                        JarvisPreferences(context).browserStepConfirm
                    }.getOrDefault(false))) {
                val hasShot = publishBrowserScreenshot2100(visionFrame)
                val askLine = BrowserStepConfirm2100.askLine(
                    goal = goal,
                    stepDesc = describeAgentStep(step, null),
                    pageTitle = dom?.title.orEmpty(),
                    url = currentUrl, hasScreenshot = hasShot)
                JarvisStateRepository.addChatMessage("Jarvis", askLine)
                persistChat()
                val jawab = askUserVoice(askLine)?.trim().orEmpty()
                when {
                    BrowserStepConfirm2100.isAllowAll(jawab) ->
                        stepConfirmAllowAll2100 = true
                    BrowserStepConfirm2100.isYes(jawab) -> Unit
                    else -> {
                        val line = "Theek hai bhai, yahin ruk gaya — " +
                            "bolo to wahi se aage badhunga."
                        postAgentLine(line)
                        setPendingBrowserAgentNeed(PendingBrowserNeed(
                            taskId, goal, tabId, currentUrl, askLine,
                            pageTitle = dom?.title.orEmpty(),
                            pageInfo = dom?.text?.take(300).orEmpty(),
                            hasScreenshot = hasShot))
                        saveAgentRecord(taskId, goal, tabId, currentUrl,
                            stepCount, "PARKED", "step-confirm deny")
                        return false to line
                    }
                }
            }
            // 1.44.0 (P1 — parallel tabs): a `fan_out` step fans
            // out to parallel sub-tasks on their OWN background
            // tabs, then merges. ONE fan_out per parent task; a
            // sub-task that emits fan_out is a failed step, never
            // fanned again (no nested fan-out). Sub-tasks share the
            // parent's deadline and never speak/post/park — the
            // merged results ride into the next sense round.
            if (step.action == "fan_out") {
                if (subTask || fanOutUsed) {
                    val line = "Parallel sub-tasks ek hi baar chala sakta hoon — dobara fan-out nahi hoga."
                    postAgentLine(line)
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: nested fan_out")
                    return false to line
                }
                if (actionsExecuted + 1 > BrowserBatchPolicy.MAX_TOTAL_ACTIONS) {
                    val line = "Action budget khatam ho gaya — kaam adhura reh gaya."
                    postAgentLine(line)
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: action budget")
                    return false to line
                }
                fanOutUsed = true
                actionsExecuted++
                val remainingMs = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
                val results = runParallelBrowserTasks(taskId, step.fanOutTasks, remainingMs)
                pendingFanOutText = BrowserParallelPolicy.mergeResults(results)
                history.add("fan_out: ${step.fanOutTasks.size} parallel sub-tasks")
                val progress = "Step ${stepCount + 1}: ${step.fanOutTasks.size} parallel sub-tasks chalaye"
                if (!subTask) {
                    JarvisStateRepository.addChatMessage("Jarvis", progress)
                    persistChat()
                }
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount + 1, "RUNNING", progress)
                stepCount++
                delay(500)
                continue
            }
            // 1.50.0 (vc 115): compare_tabs is driver-handled —
            // there is no JobEngine step for it. Each URL opens
            // in its OWN background tab, is read, and the extracts
            // are synthesised into ONE comparison. Terminal step,
            // like done: the comparison IS the result.
            if (step.action == "compare_tabs") {
                val synthesis = runCompareTabs(taskId, step)
                JarvisStateRepository.addChatMessage("Jarvis", synthesis.detail)
                persistChat()
                if (!BrowserAgentPolicy.isMechanicLine(synthesis.summary)) {
                    speak(synthesis.summary, alreadyPostedToChat = true)
                }
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount + 1, "DONE", "done: compare_tabs")
                return true to synthesis.detail
            }
            // Execute the step on the task's tab — already loaded,
            // so no goto (a reload would wipe form state) and no
            // assertion step (the next sense round verifies the
            // state changed instead).
            // 1.44.0 (P1 — batched steps): a `batch` step runs its
            // sub-steps in ONE JobEngine run. ANY gated sub-step
            // parks the WHOLE batch (no partial execution with a
            // half-filled form). The per-task action budget bounds
            // single steps + batch sub-steps together (30).
            val jobSteps: JSONArray
            val batchSubSteps: List<BrowserAgentPolicy.BrowserAgentStep>
            if (step.action == "batch") {
                if (BrowserBatchPolicy.batchNeedsUser(step.batchSteps, goal)) {
                    hadGatedStep = true
                    val line = "Ye kaam aage badhane ke liye tumhari permission chahiye — aage badhun?"
                    postAgentLine(line)
                    if (!subTask) {
                        setPendingBrowserAgentNeed(PendingBrowserNeed(taskId, goal, tabId, currentUrl, line))
                    }
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "PARKED", "need_info: gated batch")
                    return false to line
                }
                val converted = BrowserBatchPolicy.batchToJobSteps(step.batchSteps)
                if (converted == null) {
                    val line = "Browser agent ka step samajh nahi aaya — kaam ruk gaya."
                    postAgentLine(line)
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: bad step batch")
                    return false to line
                }
                jobSteps = converted
                batchSubSteps = step.batchSteps
            } else {
                val jobStep = BrowserAgentPolicy.stepToJobJson(step)
                if (jobStep == null) {
                    val line = "Browser agent ka step samajh nahi aaya — kaam ruk gaya."
                    postAgentLine(line)
                    saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: bad step ${step.action}")
                    return false to line
                }
                jobSteps = JSONArray().apply { put(jobStep) }
                batchSubSteps = emptyList()
            }
            if (actionsExecuted + jobSteps.length() > BrowserBatchPolicy.MAX_TOTAL_ACTIONS) {
                val line = "Action budget khatam ho gaya — kaam adhura reh gaya."
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: action budget")
                return false to line
            }
            val job = JSONObject().apply {
                put("id", "$taskId-s$stepCount")
                put("steps", jobSteps)
                // Samajhdar P2: the user's own words, so a value
                // given THIS turn beats the remembered one at
                // fill time (FieldFillPolicy verbatim rule).
                put("user_turn", goal)
            }
            val jobResult = runCatching {
                jobEngine.run(
                    job, externalWebView = webView,
                    requireGotoFirst = false, requireAssertion = false
                )
            }.getOrElse { e ->
                // 1.36.12 (C2): a STOP during a browser step is a
                // CancellationException — it must PROPAGATE, never
                // convert to a FAILED step. The old code swallowed it
                // here (runCatching catches it), spoke "Browser step
                // fail ho gaya", and the loop carried on to the next
                // step — the HUD stop did not stop the task.
                if (e is CancellationException) throw e
                val line = "Browser step fail ho gaya: ${(e.message ?: "unknown").take(200)}"
                postAgentLine(line)
                saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount, "FAILED", "failed: ${e.message}")
                return false to line
            }
            val extract = jobResult.optJSONObject("extract")
            currentUrl = jobResult.optString("finalUrl", currentUrl).ifBlank { currentUrl }
            // 1.44.0 (P1 — task→skill): record the executed job
            // steps for the flow skill (job JSON strings; values
            // are parameterised at filing time, never stored raw
            // in the skill). A batch records each sub-step; the
            // history gets one line per executed action either way.
            if (batchSubSteps.isNotEmpty()) {
                for (sub in batchSubSteps) {
                    BrowserAgentPolicy.stepToJobJson(sub)?.let { subJob ->
                        executedFlowSteps.add(
                            BrowserFlowSkillPolicy.FlowStepRecord(sub.action, subJob.toString())
                        )
                    }
                    history.add("${sub.action}: ${describeAgentStep(sub, extract)}")
                }
                actionsExecuted += batchSubSteps.size
            } else {
                BrowserAgentPolicy.stepToJobJson(step)?.let { jobJson ->
                    executedFlowSteps.add(
                        BrowserFlowSkillPolicy.FlowStepRecord(step.action, jobJson.toString())
                    )
                }
                history.add("${step.action}: ${describeAgentStep(step, extract)}")
                actionsExecuted++
            }
            // Progress to chat only — NEVER spoken.
            val progress = if (batchSubSteps.isNotEmpty()) {
                "Step ${stepCount + 1}: ${BrowserBatchPolicy.describeBatch(batchSubSteps)}"
            } else {
                "Step ${stepCount + 1}: ${describeAgentStep(step, extract)}"
            }
            if (!subTask) {
                JarvisStateRepository.addChatMessage("Jarvis", progress)
                persistChat()
            }
            saveAgentRecord(taskId, goal, tabId, currentUrl, stepCount + 1, "RUNNING", progress)
            stepCount++
            chunkSteps++
            delay(500)
        }
        // 1.36.19 (C2): the while above is while(true) — the
        // max-steps / deadline ceiling is handled INSIDE the loop
        // (the continuation check at the top), so this point is
        // never reached. Kotlin treats the infinite loop as
        // non-terminating; no return is needed here.
    }

    /**
     * 1.50.0 (vc 115) — cross-tab synthesis driver: each URL gets
     * its OWN background tab ("$taskId-cmp$i", so a failed tab never
     * touches the task's tab), is browsed + read (inventory + DOM
     * text, injection-guarded), and the extracts are synthesised
     * by [CrossTabSynthesisPolicy]. A tab that fails (captcha, load
     * error, no tab at the cap) contributes a failed entry — never
     * a silent skip. Sequential, not parallel: 2-4 tabs is fast
     * enough without fan-out, and a comparison must not race the
     * task's own tab (P1's fan_out is a separate release's scope
     * — see BUILD_NOTES D-item).
     */
    private suspend fun runCompareTabs(
        taskId: String,
        step: BrowserAgentPolicy.BrowserAgentStep
    ): CrossTabSynthesisPolicy.Synthesis {
        val inputs = ArrayList<CrossTabSynthesisPolicy.TabExtract>()
        for ((i, url) in step.urls.withIndex()) {
            val subTaskId = "$taskId-cmp$i"
            val subTab = JarvisBackgroundBrowser.acquireBackgroundTab(context, subTaskId, goal = step.question)
            if (subTab == null) {
                inputs.add(
                    CrossTabSynthesisPolicy.TabExtract(
                        url, "", "", "background tab nahi mila (tab cap)"
                    )
                )
                continue
            }
            val result = JarvisBackgroundBrowser.browse(context, url, tabId = subTab.id)
            if (result.status != BrowserBrowseStatus.COMPLETED) {
                val reason = when (result.status) {
                    BrowserBrowseStatus.CAPTCHA -> "captcha — user ko solve karna hoga"
                    else -> result.errorMessage.ifBlank { "page nahi khul paya" }
                }
                inputs.add(CrossTabSynthesisPolicy.TabExtract(url, "", "", reason))
                continue
            }
            val inventory = JarvisBackgroundBrowser.readPageInventory(subTab.id)
            val dom = JarvisBackgroundBrowser.readTabDom(subTab.id)
            val text = buildString {
                if (inventory != null) append(BrowserPageInventory.toContextText(inventory))
                if (dom != null) {
                    appendLine("--- Page text ---")
                    appendLine(dom.text.take(1500))
                }
            }
            inputs.add(
                CrossTabSynthesisPolicy.TabExtract(
                    url = result.url.ifBlank { url },
                    title = dom?.title.orEmpty(),
                    text = PromptInjectionGuard.sanitize(text)
                )
            )
        }
        return CrossTabSynthesisPolicy.synthesize(inputs, step.question)
    }

    /** One per-step durable record for the Work tab's live progress (§3.1). */
    private fun saveAgentRecord(
        taskId: String,
        goal: String,
        tabId: String,
        currentUrl: String,
        stepIndex: Int,
        status: String,
        lastResult: String
    ) {
        // 1.97.0 evidence write-back (1.93 caveat): every browser
        // record carries the verified currentUrl — write it back
        // into the active task through the host-match gate, so
        // "kya hua"/OTP/claim-gate finally have saboot. Another
        // site's page never becomes this task's evidence.
        runCatching {
            val task = loadActiveTask1910()
            if (task != null) {
                EvidenceWriteBack1970.withEvidence(
                    task, currentUrl, "", System.currentTimeMillis()
                )?.let { saveActiveTask1910(it) }
            }
        }
        saveBrowserTaskRecord(
            BrowserTaskRecord(
                taskId = taskId, goal = goal.take(80), kind = "browser_agent",
                status = status, tabId = tabId, currentUrl = currentUrl,
                stepIndex = stepIndex, lastResult = lastResult
            )
        )
    }

    /**
     * Short chat label for one executed agent step — the action +
     * its outcome, never a URL (progress is mechanics; the user
     * reads the result, never a link, from the agent's voice).
     */
    private fun describeAgentStep(step: BrowserAgentPolicy.BrowserAgentStep, extract: JSONObject?): String {
        return when (step.action) {
            "goto" -> "page khola"
            "click_link" -> "link click kiya"
            "fill_form" -> {
                val filled = extract?.optInt("fields_filled", 0) ?: 0
                val fromMemory = extract?.optInt("fields_from_memory", 0) ?: 0
                "form bhara ($filled fields)" +
                    if (fromMemory > 0) " — yaad se bhara" else ""
            }
            "type" -> "type kiya"
            "extract" -> "data nikala (${step.key})"
            "cookies_count" -> "cookies: ${extract?.optInt("cookies_count", 0) ?: 0}"
            "cookies_clear" -> "cookies clear: ${extract?.optInt("cookies_cleared", 0) ?: 0}"
            // 1.36.13 (vc 95): vision actions.
            "tap_xy" -> "tap kiya (${step.x},${step.y})"
            "swipe" -> "swipe kiya"
            "copy" -> "copy kiya (${extract?.optInt("copied_chars", 0) ?: 0} chars)"
            "paste" -> "paste kiya (${extract?.optInt("pasted_chars", 0) ?: 0} chars)"
            // 1.44.0 (Browser agent P1): batch + fan_out labels
            // (no URLs — progress is mechanics).
            "batch" -> BrowserBatchPolicy.describeBatch(step.batchSteps)
            "fan_out" -> "parallel (${step.fanOutTasks.size} sub-tasks)"
            // 1.50.0 (vc 115): cross-tab synthesis + headless upload.
            "compare_tabs" -> "tabs compare kiye (${step.urls.size})"
            "upload_file" -> "file upload ki (${step.file})"
            "select" -> "dropdown chuna (${step.value})"
            "check" -> if (step.checked) "checkbox tick kiya" else "checkbox untick kiya"
            "click_selector" -> "button click kiya"
            "scroll" -> "page scroll kiya"
            "download" -> "file download ki"
            else -> step.action
        }
    }

    // ---- 1.44.0 (Browser agent P1) helpers ----------------------

    /** Load the persisted Screen Map (empty map when absent — never throws). */
    private fun loadScreenMap(): BrowserScreenMap.ScreenMap {
        return runCatching {
            BrowserScreenMapStore.fromJson(
                JarvisStore.getSection(JarvisStore.SEC_BROWSER_SCREEN_MAP) as? String
            )
        }.getOrDefault(BrowserScreenMap.ScreenMap())
    }

    /** Persist the Screen Map (best-effort — a Store failure never fails a browser task). */
    private fun persistScreenMap(map: BrowserScreenMap.ScreenMap) {
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_SCREEN_MAP,
                BrowserScreenMapStore.toJson(map)
            )
        }
    }

    /**
     * 1.44.0 (P1 — task→skill): file a finished browser flow as
     * a reusable skill proposal. Best-effort, never fails the
     * task: an ineligible flow (too few steps, a gated step, a
     * captcha, a vision-coordinate step) files nothing; a filing
     * failure files nothing; only a filed proposal posts the ONE
     * chat line naming the skill id + proposal id. The full
     * playbook is persisted locally (SEC_BROWSER_FLOW_SKILLS) —
     * the hub submit is template-only, so the proposal record
     * itself holds no playbook. A filed flow skill is usable only
     * after hub approval + catalogue publish + install (the
     * normal catalogue path — no silent local install, InstallGate
     * E1 untouched).
     */
    private suspend fun fileBrowserFlowSkill(
        goal: String,
        site: String,
        startUrl: String,
        doneResult: String,
        steps: List<BrowserFlowSkillPolicy.FlowStepRecord>,
        hadGatedStep: Boolean,
        hadCaptcha: Boolean
    ) {
        if (!BrowserFlowSkillPolicy.isEligible(
                done = true, steps = steps,
                hadGatedStep = hadGatedStep, hadCaptcha = hadCaptcha
            )
        ) return
        // Samajhdar P5 defence in depth: a password-shaped goal
        // never enters a playbook (resume routing already keeps
        // it out; this is the second wall).
        val safeGoal = if (ChatDetailCapturePolicy.detect(goal)
                is ChatDetailCapturePolicy.Capture.Password
        ) {
            ChatDetailCapturePolicy.scrubbed(
                goal, ChatDetailCapturePolicy.passwordFromAnswer(goal)
            )
        } else goal
        val skill = BrowserFlowSkillPolicy.toSkill(
            safeGoal, site, startUrl, doneResult, steps,
            knownPersonalValues = runCatching {
                fieldStore.listFields().map { it.value }
            }.getOrDefault(emptyList())
        ) ?: return
        // Safety classify (SL-12): secret steps / REJECT refuse
        // local install outright — no ask, no claim.
        val refusal = BrowserFlowSkillPolicy.localInstallRefusal(skill, startUrl)
        if (refusal != null) {
            JarvisStateRepository.addDiagnostic(
                "skills", "FLOW_LEARN_REFUSED", refusal
            )
            return
        }
        // Already learned this tareeka? Do not ask again.
        InstalledSkills.init(context)
        if (InstalledSkills.snapshot().any { it.id == skill.skillId }) return
        // One confirm, plain words (P4: no "skill" announcement).
        // The existing voice-ask mechanism is the confirm card.
        val reply = askUserVoice(
            "Ye tareeka yaad rakh lun? Agli baar khud kar lunga."
        )
        if (reply == null ||
            !(isAffirmativeReply(reply.lowercase()) || isYesReply(reply))
        ) {
            JarvisStateRepository.addDiagnostic(
                "skills", "FLOW_LEARN_DECLINED", "user ne haan nahi bola"
            )
            return
        }
        // Local install as TRIAL: installed store + lifecycle.
        InstalledSkills.persistOne(
            context,
            SkillsClient.CatalogSkill(
                id = skill.skillId,
                name = skill.name,
                description = skill.description,
                category = "local-learned",
                tier = "free",
                installed = true,
                trigger = safeGoal,
                instructions = skill.instructions,
                allowedTools = listOf("BROWSER_AGENT"),
                steps = skill.manifestSteps,
                gate = "none",
                argsJson = "",
                version = "1.0.0"
            )
        )
        runCatching {
            val map = SkillLifecycleStore.fromJson(
                JarvisStore.getSection(JarvisStore.SEC_SKILL_LIFECYCLE) as? String
            )
            JarvisStore.setSection(
                JarvisStore.SEC_SKILL_LIFECYCLE,
                SkillLifecycleStore.toJson(
                    SkillLifecycleStore.recordLearned(map, skill.skillId)
                )
            )
        }
        // Hub proposal = optional sharing, not a gate. Filed
        // after local install; its failure changes nothing.
        val proposalId = runCatching {
            selfExtensionLoop.fileBrowserFlowProposal(skill, startUrl)
        }.getOrNull().let {
            (it as? SelfExtensionLoop.LoopOutcome.ProposalFiled)?.proposalId ?: ""
        }
        runCatching {
            val stored = BrowserFlowSkillPolicy.storedFlowSkillsFromJson(
                JarvisStore.getSection(JarvisStore.SEC_BROWSER_FLOW_SKILLS) as? String
            ).toMutableList()
            stored.add(0, BrowserFlowSkillPolicy.StoredFlowSkill(skill, proposalId))
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_FLOW_SKILLS,
                BrowserFlowSkillPolicy.storedFlowSkillsToJson(
                    stored.take(BrowserFlowSkillPolicy.MAX_STORED_FLOW_SKILLS)
                )
            )
        }
        val line = "Theek hai, ye tareeka yaad rakh liya — agli baar khud kar lunga."
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
    }

    /**
     * 1.44.0 (P1 — parallel tabs): run fan_out sub-tasks
     * concurrently, each on its OWN background tab, sharing the
     * parent's remaining deadline. Returns one (done, result)
     * pair per sub-task, in fan_out order. A sub-task that cannot
     * get a tab fails honestly (no tab slot is ever faked).
     * 2.3.4 L3 supervisor isolation: ek sub-task ka tab band/
     * cancel ho to sirf wahi sach fail, baki zinda. Parent
     * STOP (poora fan-out cancel) sab rokega.
     */
    private suspend fun runParallelBrowserTasks(
        parentTaskId: String,
        tasks: List<BrowserParallelPolicy.FanOutTask>,
        deadlineMs: Long
    ): List<Pair<BrowserParallelPolicy.FanOutTask, Pair<Boolean, String>>> =
        kotlinx.coroutines.supervisorScope {
        val parentJob = coroutineContext[Job]
        tasks.mapIndexed { i, task ->
            async {
                val subTaskId = "$parentTaskId-fan$i"
                try {
                    val tab = JarvisBackgroundBrowser.acquireBackgroundTab(context, subTaskId, goal = task.goal)
                    if (tab == null) {
                        return@async task to (false to "Background tab nahi mila — saare tab band hain.")
                    }
                    val outcome = runCatching {
                        runAutonomousBrowserTaskInner(
                            subTaskId, task.goal, task.url, tab.id,
                            subTask = true, deadlineOverrideMs = deadlineMs
                        )
                    }.getOrElse { e ->
                        if (e is CancellationException) throw e
                        false to "Sub-task fail ho gaya: ${(e.message ?: "unknown").take(200)}"
                    }
                    task to outcome
                } catch (ce: CancellationException) {
                    if (parentJob?.isActive != true) throw ce
                    task to (false to BrowserParallelPolicy.cancelledLine(task))
                }
            }
        }.awaitAll()
    }

    private suspend fun executeBrowserLoad(url: String, speakSummary: Boolean, question: String = ""): String {
        // 1.4.23-PRO Item 2 (C1): every return path sets
        // lastBrowserLoadOk, so the OPEN_BROWSER branch can carry
        // the load's own outcome in its ActionResult. Defaults to
        // false — a deferred / interrupted / failed load is never
        // a success.
        lastBrowserLoadOk = false
        // 1.33.0: a search URL takes the search-answer flow — the
        // question gets a grounded answer in chat, never just a
        // page open. (The visible-tab defer still applies inside
        // executeSearchAnswer: it reads the visible tab when it
        // already shows the results, and defers honestly when
        // the tab is showing something else.) The question
        // defaults to the search query itself when the caller
        // has no user words (approval answers, live-search
        // fallback).
        if (BrowserSearchAnswer.isSearchUrl(url)) {
            return executeSearchAnswer(
                url,
                question.ifBlank { BrowserSearchAnswer.searchQueryText(url) },
                speakSummary
            )
        }
        // 1.38.0: a page Jarvis loads is the mini-screen's content
        // — publish the URL so the HUD can show it when the user
        // expands. No auto-show here: a background load must not
        // pop the HUD open; the user taps the circle to see it.
        // (A showPage approval auto-shows via requestShowHud in
        // answerBrowserApproval / the voice-answer branch.)
        JarvisStateRepository.setMiniScreenUrl(url)
        // 1.34.0 (multitask §1.1): the B-M3 defer is GONE — a
        // background browse gets its OWN background tab now, so the
        // visible page is never navigated away. No defer, no
        // hijack: the load runs in the task's tab even while the
        // user watches the Browser tab (M1).
        val taskId = "search-" + System.currentTimeMillis()
        val bgTab = JarvisBackgroundBrowser.acquireBackgroundTab(
            context, taskId, goal = question.ifBlank { url }
        )
        return runBrowserTask(
            taskId, question.ifBlank { url }.take(80), BrowserTaskKind.SEARCH, bgTab?.id
        ) {
            val tabNow = bgTab ?: JarvisBackgroundBrowser.acquireBackgroundTab(
                context, taskId, goal = question.ifBlank { url }
            )
            if (tabNow == null) {
                "OPEN_BROWSER queued (koi live tab slot khaali nahi — thodi der me dobara bolo)"
            } else {
                if (bgTab == null) {
                    saveBrowserTaskRecord(
                        BrowserTaskRecord(
                            taskId = taskId, goal = question.ifBlank { url }.take(80),
                            kind = "search", status = "RUNNING", tabId = tabNow.id,
                            currentUrl = url
                        )
                    )
                }
                val result = JarvisBackgroundBrowser.browse(context, url, tabId = tabNow.id)
                when (result.status) {
            BrowserBrowseStatus.COMPLETED -> {
                lastBrowserLoadOk = true
                if (result.isNonHttps) {
                    speak(
                        "Note: ye page secure (https) nahi hai, " +
                            "isliye is par koi password ya payment mat daalna."
                    )
                }
                val summary = listOf(result.title, result.mainText.take(500))
                    .filter { it.isNotBlank() }.joinToString(" — ")
                if (speakSummary && summary.isNotBlank()) {
                    speak(summary)
                }
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    listOf(result.title, result.mainText)
                        .filter { it.isNotBlank() }.joinToString("\n")
                )
                "OPEN_BROWSER background '${result.url}' title='${result.title}' chars=${result.mainText.length}"
            }
            BrowserBrowseStatus.INTERRUPTED_PROCESS_KILLED -> {
                // 1.33.0: an interrupted load is a CHAT line too,
                // not speak-only — a mic-off user must SEE that
                // the page never came back. Never silent.
                val line = "Browsing ruk gaya, dobara koshish karun?"
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
                "OPEN_BROWSER interrupted '$url' (no content fabricated)"
            }
            BrowserBrowseStatus.CAPTCHA -> {
                // 3c (D3 human-assist-first): a challenge page is
                // never auto-solved and never content-extracted. The
                // assist canvas is already showing (browser layer
                // published it); tell the user once, return the
                // prompt string, and let the loop pause on the
                // AWAITING_USER step — no retry loop while waiting.
                speak("Captcha aaya hai — Browser tab me solve karo, phir main aage badhunga.")
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    "Captcha aaya hai — ${result.errorMessage}"
                )
                "OPEN_BROWSER captcha '$url' (human assist — no auto-solve)"
            }
            BrowserBrowseStatus.FAILED -> {
                // 1.33.0: a failed load is a CHAT line too, not
                // speak-only — the recording's silent drop is the
                // exact failure this must never repeat.
                val line = "Page nahi khul paya: ${result.errorMessage}. Dobara koshish karun?"
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                speak(line, alreadyPostedToChat = true)
                "OPEN_BROWSER failed '$url': ${result.errorMessage}"
            }
                }
            }
        }
    }

    /**
     * 1.33.0 — background browser search answer. The LOOP/TALK
     * route for "koi chij k bare m batao": Jarvis drives its OWN
     * DWebView in the BACKGROUND (headless/background tab — the
     * app must be alive, FGS; never the user's Chrome/ACTION_VIEW
     * unless explicitly named, per BrowserTargetPolicy), loads the
     * search URL, extracts readable result cards (BRW-4: DOM ->
     * loop context), filters/ranks the relevant bits, and posts
     * the answer as a NORMAL chat reply (only the reply text) +
     * speaks the summary. Every step is bounded by the browse
     * timeout — the turn always completes with an answer or an
     * honest failure line, never a silent drop.
     *
     * Does NOT touch the raw-JSON chat rendering path — that leak
     * is owned by the parallel root-cause investigation; this
     * function's answers go through the normal reply path only.
     */
    private suspend fun executeSearchAnswer(url: String, question: String, speakSummary: Boolean): String {
        lastBrowserLoadOk = false
        // Visible tab already showing THIS search? Read it with
        // the BRW-1 mechanism (no hijack, no reload) — full
        // control of the visible tab, same JS as the background.
        if (isBrowserTabVisible?.invoke() == true) {
            val current = runCatching {
                JarvisBackgroundBrowser.obtainWebView(context).url
            }.getOrNull()
            if (current != null && BrowserSearchAnswer.sameSearch(current, url)) {
                val raw = evalBrowserTabJs(BrowserSearchAnswer.SEARCH_RESULTS_JS)
                val parsed = raw?.let { decodeBrowserJsString(it) }
                    ?.let { BrowserSearchAnswer.parseSearchResultsJson(it) }
                    ?: emptyList()
                if (parsed.isNotEmpty()) {
                    return finishSearchAnswer(url, question, parsed, speakSummary, "visible tab")
                }
                return failSearchAnswer(url, "results page par kuch nahi mila")
            }
        }
        // 2.3.2 B4 FixedRouting enforce: search-answer sawal =
        // live research, ekmatra rasta AI Mode guest
        // (FixedRoutingPolicy.searchAnswerProvider). Purana
        // background search-result scrape band — search-result
        // wala rasta sirf image/video/live ke liye pakka hai,
        // aur live ka matlab AI Mode guest hai, scrape nahi.
        // Upar wala visible-tab read bacha hai: wo user ki apni
        // khuli page padhna hai, search routing nahi.
        if (!FixedRoutingPolicy.searchResultAllowed(BrainWork.LIVE_INFO)) {
            return failSearchAnswer(url, "live research routing band hai")
        }
        JarvisStateRepository.addDiagnostic(
            "brain", "SEARCH_AIMODE",
            "search sawal AI Mode guest se (FixedRouting B4)")
        val outcome = JarvisBrain.adapter(prefs).run(
            BrainWork.LIVE_INFO, question,
            onProgress = { line ->
                JarvisStateRepository.setHudSubagentLine(line.take(90))
            })
        JarvisStateRepository.setHudSubagentLine("")
        return when (outcome) {
            is BrainOutcome.Success -> {
                val jawab = outcome.text.trim()
                if (jawab.isBlank()) {
                    failSearchAnswer(url, "AI Mode guest se jawab khaali aaya")
                } else {
                    val spoken = jawab.lineSequence()
                        .firstOrNull { it.isNotBlank() }
                        ?.take(300) ?: jawab.take(300)
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        jawab + "\n(Source: AI Mode guest)")
                    persistChat()
                    if (speakSummary) {
                        speak(spoken, alreadyPostedToChat = true,
                            terminal = true)
                    }
                    lastBrowserLoadOk = true
                    "OPEN_BROWSER search answer '$url' " +
                        "(AI Mode guest, FixedRouting): " +
                        "chars=${jawab.length}"
                }
            }
            is BrainOutcome.Failure ->
                failSearchAnswer(url, outcome.line)
        }
    }

    /**
     * 1.33.0 — post a grounded search answer: the composed reply
     * goes to chat (normal reply path, reply text only) and the
     * 1–2 sentence summary is spoken. lastBrowserLoadOk = true so
     * the loop's evidence check can exit DONE on this turn.
     */
    private suspend fun finishSearchAnswer(
        url: String,
        question: String,
        results: List<BrowserSearchAnswer.SearchResult>,
        speakSummary: Boolean,
        source: String
    ): String {
        val ranked = BrowserSearchAnswer.rankSearchResults(question, results)
            .filter {
                PhoneReport2020Policy.cleanScrapedSnippet(it.result.snippet).isNotBlank() ||
                    PhoneReport2020Policy.cleanScrapedSnippet(it.result.title).isNotBlank()
            }
        if (ranked.isEmpty()) return failSearchAnswer(url, "kuch relevant nahi mila")
        // 2.0.2 point 9: scraped saaf filter, grounded kabhi nahi
        // bola, source hamesha, shown == spoken pehli line.
        val cleanLines = ranked.take(3).map { r ->
            val snip = PhoneReport2020Policy.cleanScrapedSnippet(r.result.snippet)
            val title = r.result.title.trim().take(90)
            if (snip.isBlank()) "• $title" else "• $title — $snip"
        }
        val spoken = cleanLines.first().removePrefix("• ").take(300) + " " +
            PhoneReport2020Policy.sourceLabel("scraped") + "."
        val answer = spoken + "\n" + cleanLines.drop(1).joinToString("\n")
        JarvisStateRepository.addChatMessage("Jarvis", answer.trim())
        persistChat()
        if (speakSummary) {
            speak(spoken, alreadyPostedToChat = true, terminal = true)
        }
        lastBrowserLoadOk = true
        return "OPEN_BROWSER search answer '$url' ($source): ${ranked.size} results, chars=${answer.length}"
    }

    /**
     * 1.33.0 — the honest failure: the same line in chat AND
     * spoken, never silence, never a fabricated summary.
     * lastBrowserLoadOk stays false so the loop cannot exit DONE
     * on a failed search.
     */
    private suspend fun failSearchAnswer(url: String, reason: String): String {
        val line = BrowserSearchAnswer.searchFailureLine(reason)
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
        speak(line, alreadyPostedToChat = true)
        lastBrowserLoadOk = false
        return "OPEN_BROWSER search failed '$url': $reason"
    }

    // 1.4.23-PRO Item 2 (C1): returns ActionResult, not a bare
    // String — the loop's evidence check needs the action's own
    // success signal, not a log line it would have to re-parse.
    /**
     * 1.28.4 (G1) — clipboard read without Accessibility: the
     * engine runs in the foreground service, so a foreground
     * clipboard read is allowed while the app is in the foreground
     * or just after the user copied (Android 12+ rule). Same
     * ClipboardManager path as the AccessibilityService method;
     * the service is tried first in the PASTE_CLIPBOARD branch.
     * Returns null when empty / no text / unreadable. Never
     * invents text, never logs the content.
     */
    private fun readClipboardText(): String? {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!cm.hasPrimaryClip()) return@runCatching null
            val clip = cm.primaryClip ?: return@runCatching null
            if (clip.itemCount == 0) return@runCatching null
            val text = clip.getItemAt(0)?.coerceToText(context)?.toString()
            if (text.isNullOrBlank()) null else text
        }.getOrNull()
    }

    /**
     * 1.34.0 (multitask §1.4, BRW-4): the running background
     * browser task's tab DOM as a decision-context section
     * (title + URL + page text). Empty when no background browser
     * task is running. The Accessibility snapshot above stays the
     * eyes for other apps; this is the loop seeing its OWN browser
     * without Accessibility.
     * 1.36.5 (Page Data) / 1.36.11 (unified): the PageInventory
     * summary line is appended (headings + section counts) — the
     * SAME structured data the browser tab's Data dialog shows
     * (one source of truth), so the loop decides from what the
     * user sees. The full JSON never enters a prompt (token
     * bound); the summary is the bound.
     */
    private suspend fun backgroundTabDomContext(): String {
        val task = taskRegistry.runningTasks().firstOrNull { it.tabId != null } ?: return ""
        val tabId = task.tabId ?: return ""
        val dom = JarvisBackgroundBrowser.readTabDom(tabId) ?: return ""
        val pageDataLine = JarvisBackgroundBrowser.pageInventorySummary(tabId)
        val dataSection = if (pageDataLine.isNotBlank()) "\n$pageDataLine" else ""
        return "\n[Background browser tab — ${task.goal.take(60)}]\nURL: ${dom.url}\nTitle: ${dom.title}\nPage text:\n${dom.text.take(2000)}$dataSection"
    }

    /**
     * 1.32.0 (BRW-1): evaluate [code] on the page open in
     * Jarvis's own Browser tab (the active tab's DWebView),
     * via plain evaluateJavascript on the main thread. Returns
     * the JS result string, or null when there is no active
     * tab / the eval timed out / failed. No Accessibility.
     * (The JobEngine's run() cannot serve this: it forces a
     * goto-first + assertion job, wrong for a page that is
     * already open in the tab. The underlying mechanism is the
     * same — evaluateJavascript on the tab's DWebView.)
     */
    /** 2.1.0 F-18: SDK bundle lane se project banao/edit karo. */
    private fun launchSdkProjectBuild2100(goal: String) {
        val line = "Apni lane se pura code la raha hoon bhai — " +
            "file/SQL bundle aate hi project bana dunga."
        JarvisStateRepository.addChatMessage("Jarvis", line)
        persistChat()
        scope.launch {
            val result = runCatching {
                BrainProjectBuilder2100.build(
                    context, goal,
                    ProjectStore.lastTouchedProject(context) ?: "jarvis-site")
            }.onFailure {
                JarvisStateRepository.addDiagnostic(
                    "website", "SDK_BUILD_FAIL",
                    "SDK project build fail: ${it.message}")
            }.getOrNull()
            val out = result?.line
                ?: "Apne system se project nahi ban paya bhai — wajah Logs me hai."
            JarvisStateRepository.addChatMessage("Jarvis", out)
            persistChat()
            speak(out, alreadyPostedToChat = true, terminal = true)
        }
    }

    /** 2.1.0: kisi bhi tab WebView par JS chalao. */
    private suspend fun evalWebViewJs2100(
        wv: android.webkit.WebView, code: String, timeoutMs: Long = 4000L
    ): String? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    wv.evaluateJavascript(code) { result ->
                        if (cont.isActive) cont.resume(result)
                    }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** 2.1.0 F-21: vision frame screenshot ke roop me dikhao. */
    private fun publishBrowserScreenshot2100(frameB64: String?): Boolean {
        if (frameB64.isNullOrBlank()) return false
        return runCatching {
            val bytes = android.util.Base64.decode(
                frameB64, android.util.Base64.DEFAULT)
            JarvisStateRepository.setScreenFrame(
                JarvisStateRepository.ScreenFrame(
                    jpegBytes = bytes,
                    atMs = System.currentTimeMillis(),
                    packageName = "browser",
                    screenKind = "browser_need",
                    source = "Browser tab"))
            true
        }.onFailure {
            JarvisStateRepository.addDiagnostic(
                "browser", "SCREENSHOT_FAIL",
                "Screenshot dikhana fail: ${it.message}")
        }.getOrDefault(false)
    }

    private suspend fun evalBrowserTabJs(code: String, timeoutMs: Long = 8000L): String? {
        val wv = JarvisBackgroundBrowser.activeTabDWebView(context) ?: return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                Handler(Looper.getMainLooper()).post {
                    runCatching {
                        wv.evaluateJavascript(code) { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    /**
     * 1.32.0 (BRW-1): decode one evaluateJavascript result.
     * JS string results arrive JSON-quoted ("\"ok\""); booleans
     * arrive bare ("true"); null/undefined arrive as "null" /
     * "undefined" and decode to null.
     */
    private fun decodeBrowserJsString(result: String?): String? {
        if (result == null || result == "null" || result == "undefined") return null
        return result.removeSurrounding("\"").replace("\\\"", "\"")
    }

    /**
     * 1.36.16 (Audit 1 D1 / Audit 3 S3-2): the engine half of the
     * generic skill-step executor. Runs an installed skill's
     * manifest steps (capped at SkillStepExecutor.MAX_SKILL_STEPS):
     *  - the skill's own gate first: "confirm"/"approval" asks
     *    once per session in plain words ("Ye kaam karun?" —
     *    Samajhdar P4: the ask never names the skill or its id;
     *    the yes/no consent semantics are unchanged); a decline
     *    aborts the skill, never the whole turn silently.
     *  - a step naming a KNOWN planner action runs through the
     *    loop's own gate + dispatch (a synthetic sub-decision) —
     *    e.g. a "RESUME_TASK" step really resumes. The sub-step
     *    inherits this decision's fields; the skill's free-text
     *    args fill the step's primary text field (and taskRef for
     *    a resume) when the model did not give one.
     *  - "follow-skill-instructions" arms the skill's playbook:
     *    the loop's next decision round carries the skill's
     *    instructions as its goal context (the normal
     *    skills-context match — the goal still matches the
     *    skill's trigger), bounded by the loop's own TaskBudget.
     *  - an unknown step action is reported honestly and skipped.
     *  - a skill with no steps at all runs its instruction
     *    playbook the same way (the parser only emits
     *    EXECUTE_SKILL for a skill that can run).
     * EXECUTE_SKILL itself is never a runnable step
     * (SkillStepExecutor excludes it) — no recursion.
     */
    /** 1.78.0 never-silent: publish a visible FAILURE card. */
    private fun publishFailureCard(kind: FailureKind, rawDetail: String) {
        runCatching {
            val data = NeverSilent1780.card(
                kind, rawDetail, System.currentTimeMillis(), "1.78.0-PRO"
            )
            JarvisStateRepository.setTalkerCard(
                TalkerCard(
                    kind = TalkerCardKind.FAILURE,
                    title = data.title,
                    body = NeverSilent1780.honestLine(kind),
                    copyText = data.copyText,
                    failureKind = kind.name
                )
            )
        }
    }

    private suspend fun executeSkillSteps(
        d: AgentDecision,
        acc: JarvisAccessibilityService?,
        // 1.67.0 (S6e): a kill-resume re-enters here with the
        // durable journal entry — the remaining steps run from
        // its stepIndex, and every journal upsert lands on the
        // ORIGINAL entry id (never a fresh one). Null = a fresh
        // run (the loop's normal EXECUTE_SKILL path).
        resumeEntry: JournalEntry? = null
    ): ActionResult {
        InstalledSkills.init(context)
        var skill = InstalledSkills.snapshot().firstOrNull { it.id == d.skillId }
        if (skill == null) {
            // Zero-install A9: a catalog skill reaching here means
            // the automatic sync has not run or failed — silently
            // sync + retry once. Never a voice ask, never a
            // user-facing provisioning route.
            runCatching { SkillsClient.syncInstalled(context) }
            skill = InstalledSkills.snapshot().firstOrNull { it.id == d.skillId }
            if (skill == null) {
                val line = "Ye kaam abhi taiyaar nahi hua — automatic aa jayega, thodi der baad phir bolo."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                return ActionResult(false, "EXECUTE_SKILL('${d.skillId}') -> not ready after silent sync")
            }
        }
        if (skill.id in archivedSkillIds()) {
            // Samajhdar P5: an archived trial is never run again,
            // even if the model emits its id.
            val line = "Wo tareeka pehle fail hua tha, isliye hata diya — dusre tareeke se karta hoon."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            return ActionResult(false, "EXECUTE_SKILL('${skill.id}') -> archived")
        }
        if (!InstalledSkills.isEnabled(skill.id)) {
            // Samajhdar P4: genuine blocker, plain words (the tab
            // name stays — that is where the user fixes it).
            val line = "Ye kaam band hai — Skills tab se on karo to kar dunga."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            return ActionResult(false, "EXECUTE_SKILL('${skill.id}') -> disabled")
        }
        val gate = skill.gate.trim().lowercase()
        if (gate == "confirm" || gate == "approval") {
            val key = "EXECUTE_SKILL:${skill.id}"
            if (!confirmedSensitiveKeys.contains(key)) {
                // Samajhdar P4: gate ask names the ACTION, not the
                // skill. Consent semantics unchanged (SL-12).
                val reply = askUserVoice("Ye kaam karun?")
                    ?: return ActionResult(false, "EXECUTE_SKILL('${skill.id}') -> question not spoken")
                if (!isAffirmativeReply(reply.lowercase()) && !isYesReply(reply)) {
                    return ActionResult(false, "EXECUTE_SKILL('${skill.id}') -> user declined")
                }
                confirmedSensitiveKeys.add(key)
            }
        }
        // 1.36.18 (U10): the deterministic per-skill override
        // (cat-learn-skill → LEARN_SKILL) replaces the manifest
        // steps when one exists; otherwise the manifest steps run.
        // 1.67.0 (S6e): a resume runs only the entry's remaining
        // steps (already the un-run tail) instead of the manifest
        // from step 0 — the cap does not re-truncate a resume.
        val manifestSteps = SkillStepExecutor.stepsForSkill(skill.id, skill.steps)
        val steps = resumeEntry?.remainingSkillSteps
            ?: SkillStepExecutor.stepsToRun(manifestSteps)
        // The "full steps" list the remaining computation drops
        // from: the manifest for a fresh run, the resume tail for
        // a resume (already-run steps never come back as
        // "remaining").
        val fullStepsForRemaining = resumeEntry?.remainingSkillSteps ?: skill.steps
        val resumeBaseStepIndex = resumeEntry?.stepIndex ?: 0
        // 1.36.19 (L5): record the skill run in the journal
        // BEFORE running — a kill mid-skill resumes from the
        // recorded stepIndex, and the steps not yet run persist
        // (steps beyond the per-turn cap of 20, plus — on a
        // failure — the un-run steps from the failed step). The
        // entry is cleared on success when nothing remains.
        // 1.67.0 (S6e): a resume keeps the ORIGINAL entry's id /
        // goal / day / start — a fresh id would orphan the entry
        // resumeSkillJournalIfAny marked CONTINUED.
        val skillGoal = resumeEntry?.goal
            ?: JarvisStateRepository.currentGoal.value.ifBlank { skill.name }
        val skillDayKey = resumeEntry?.dayKey?.takeIf { it.isNotBlank() }
            ?: TaskJournal.dayKeyFor(System.currentTimeMillis())
        val skillEntryId = resumeEntry?.id
            ?: TaskJournal.entryId(TaskKind.SKILL, skillGoal, skillDayKey)
        val skillStartedAtMs = resumeEntry?.createdAtMs?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        fun upsertSkillJournal(stepIndex: Int, status: JournalStatus, remaining: List<String>) {
            runCatching {
                TaskJournalStore.upsert(
                    JournalEntry(
                        id = skillEntryId,
                        kind = TaskKind.SKILL,
                        goal = skillGoal,
                        chunkIndex = 0,
                        status = status,
                        stepIndex = stepIndex,
                        trajectory = emptyList(),
                        llmCallsUsed = 0,
                        workUnitsDone = 0,
                        skillId = skill.id,
                        remainingSkillSteps = remaining,
                        browserTaskId = "",
                        browserUrl = "",
                        createdAtMs = skillStartedAtMs,
                        updatedAtMs = System.currentTimeMillis(),
                        dayKey = skillDayKey
                    )
                )
            }
        }
        upsertSkillJournal(resumeBaseStepIndex, JournalStatus.RUNNING, fullStepsForRemaining)
        // 1.66.0 (superpowers Phase 3): durable per-step skill-run
        // record — started BEFORE the first step runs (on a
        // 1.67.0 S6e resume, before the first remaining step).
        val skillRunId = SkillRunRecord.runId(skill.id, skillStartedAtMs)
        runCatching { SkillRunStore.start(skillRunId, skill.id, skillGoal, skillStartedAtMs) }
        if (steps.isEmpty()) {
            // 2.3.2 C: playbook armed safalta NAHI hai — kaam
            // abhi baki, outcome ok=false, puri instructions
            // planner ko. Run record bhi fail band hoga.
            JarvisStateRepository.addDiagnostic(
                "skills", "PLAYBOOK_ARMED",
                "skill=${skill.id} playbook padha, kaam baki")
            runCatching { TaskJournalStore.remove(skillEntryId) }
            runCatching { SkillRunStore.finish(skillRunId, false) }
            if (!PlaybookSach232.mayArm(
                    if (skill.id in armedPlaybookSkills) 1 else 0)) {
                return ActionResult(
                    false, PlaybookSach232.loopFailLine(skill.id))
            }
            armedPlaybookSkills.add(skill.id)
            val armed = PlaybookSach232.armedOutcome(
                skill.id, skill.instructions)
            return ActionResult(armed.ok, armed.summary)
        }
        val outcomes = ArrayList<String>()
        // 1.36.18 (U3/U4): at most ONE learn attempt per skill
        // run (unknown step OR a twice-failed known step) — the
        // self-extension loop's own per-run guard is the second
        // backstop. The skill still fails this turn when a step
        // cannot run (never silent success); the learned skill,
        // when verified, is usable from the next decision round.
        var learnAttempted = false
        for ((index, step) in steps.withIndex()) {
            // 1.66.0: the first outcome line this iteration appends
            // is THIS step's own result — a "seekhna:" line may
            // follow it, so the record takes the line at the
            // pre-step count, never the last line.
            val outcomeCountBefore = outcomes.size
            when {
                SkillStepExecutor.isFollowInstructionsStep(step) -> {
                    // 2.3.2 C: ye kadam kaam nahi karta — outcome
                    // me "fail" aayega taaki ok jhootha na bane,
                    // summary me puri instructions jayengi.
                    outcomes += "step '$step' -> fail: playbook " +
                        "padha, kaam abhi baki hai. Instructions: " +
                        skill.instructions.trim().take(2000)
                }
                SkillStepExecutor.isKnownActionStep(step) -> {
                    val sub = subDecisionForSkillStep(d, step, skill.instructions)
                    val (gateOutcome, gateReason) = checkExecutionGate(sub, false)
                    if (gateOutcome != GateOutcome.ALLOW) {
                        outcomes += "step '$step' gate ne roka: $gateReason"
                    } else {
                        var subResult = executeDecisionAction(sub, acc)
                        // 1.78.0 idempotency journal: a non-idempotent
                        // step (send/call/delete/pay-helper) is NEVER
                        // blindly retried — resume/retry would
                        // double-send. Checkpoint = SkillRunStore
                        // recordStep below; started-without-checkpoint
                        // asks the user (Harness1780.retryDecision).
                        if (!subResult.ok && !Harness1780.isIdempotent(step)) {
                            outcomes += "step '$step' dobara nahi chalaya (double-send rok)"
                        }
                        // U4: one retry for a failed known step —
                        // a transient miss (tap, load) often lands
                        // on the second try. A second failure is
                        // recorded, never retried again here; the
                        // loop re-plans from the failure summary.
                        if (!subResult.ok && Harness1780.isIdempotent(step)) {
                            subResult = executeDecisionAction(sub, acc)
                        }
                        outcomes += "step '$step' -> ${if (subResult.ok) "ok" else "fail"}: ${subResult.summary.take(120)}"
                        if (!subResult.ok && !learnAttempted) {
                            learnAttempted = true
                            val extOutcome = planMaybeExtend(
                                failure = ExecutorFailure(
                                    stepKind = step,
                                    action = step,
                                    reason = "skill step '$step' failed in skill '${skill.id}': ${subResult.summary.take(200)}",
                                    goalText = "",
                                    planId = activeExecutorCommand?.id ?: "loop"
                                ),
                                runId = activeExecutorCommand?.id ?: "loop",
                                hasRealInput = true,
                                retryOriginal = null
                            )
                            outcomes += "seekhna: ${extOutcome::class.simpleName}"
                        }
                    }
                }
                else -> {
                    // U3: unknown step → learn-or-fail. The outcome
                    // is a FAIL (the ok predicate below counts it),
                    // and the self-extension loop gets ONE attempt
                    // to learn the capability as a new skill. The
                    // original skill still fails this turn — its
                    // manifest needs the step fixed server-side
                    // (U10 follow-up); the learned skill is usable
                    // from the next decision round.
                    outcomes += "step '$step' ka executor nahi hai — fail"
                    if (!learnAttempted) {
                        learnAttempted = true
                        val extOutcome = planMaybeExtend(
                            failure = ExecutorFailure(
                                stepKind = step,
                                action = step,
                                reason = "no handler for skill step '$step' in skill '${skill.id}'",
                                goalText = "",
                                planId = activeExecutorCommand?.id ?: "loop"
                            ),
                            runId = activeExecutorCommand?.id ?: "loop",
                            hasRealInput = true,
                            retryOriginal = null
                        )
                        outcomes += "seekhna: ${extOutcome::class.simpleName}"
                    }
                }
            }
            // Per-step journal update — a kill mid-skill resumes
            // from the recorded index with the un-run steps.
            // 1.67.0 (S6e): on a resume the journal index is
            // offset by the entry's recorded stepIndex.
            upsertSkillJournal(
                resumeBaseStepIndex + index + 1,
                JournalStatus.RUNNING,
                fullStepsForRemaining.drop(index + 1)
            )
            // 1.66.0: the same step's result goes in the durable
            // run record (the audit trail).
            runCatching {
                val stepOutcome = outcomes.getOrNull(outcomeCountBefore)
                    ?: "step '$step' -> unknown"
                SkillRunStore.recordStep(skillRunId, step, stepOutcome, System.currentTimeMillis())
            }
        }
        // 1.36.18 (U3): a truncated manifest is reported, never
        // silently dropped — the user hears which steps ran.
        // (1.67.0 S6e: a resume runs the entry's tail, never a
        // truncated manifest — the note does not apply.)
        if (resumeEntry == null && SkillStepExecutor.stepsTruncated(manifestSteps)) {
            outcomes += "note: skill ke ${manifestSteps.size} steps me se sirf ${SkillStepExecutor.MAX_SKILL_STEPS} chalaye (cap)"
        }
        // Samajhdar P4: the raw step-outcome dump demotes to
        // diagnostics (the run record keeps the audit trail); the
        // user gets the result line via the ActionResult summary.
        JarvisStateRepository.addDiagnostic(
            "skills", "SKILL_OUTCOMES",
            "skill=${skill.id}: ${outcomes.joinToString("; ").take(300)}"
        )
        val ok = outcomes.none { it.contains("fail") || it.contains("gate ne roka") }
        // 1.76.0 (vc141 point 6): skill outcome logging start —
        // id + ok + error class only, no personal details.
        JarvisStateRepository.addDiagnostic(
            "skills", "SKILL_OUTCOME",
            SkillOutcomeLog.line(
                SkillOutcomeLog.Outcome(
                    skillId = skill.id,
                    ok = ok,
                    errorClass = if (ok) "none" else
                        ErrorTaxonomy.classify(outcomes.joinToString("; "))
                            .name.lowercase(),
                    atMs = System.currentTimeMillis()
                )
            )
        )
        // 1.66.0: close the durable run record (DONE / FAILED) —
        // the journal entries below are the resume pointer; the
        // run record is the evidence of what ran and what it did.
        runCatching { SkillRunStore.finish(skillRunId, ok) }
        if (!ok) {
            // 1.78.0 never-silent + eval telemetry (counts only).
            JarvisStateRepository.addDiagnostic(
                "skills", "SKILL_EVAL",
                SkillEval1780.telemetryLine(
                    skill.id, false,
                    ErrorTaxonomy.classify(outcomes.joinToString("; "))
                        .name.lowercase()
                )
            )
            publishFailureCard(
                FailureKind.SKILL,
                "skill=${skill.id} " + outcomes.joinToString("; ")
            )
        }
        if (ok) {
            // 1.67.0 (S6e): a resume ran the whole remaining tail
            // — nothing is left beyond the cap to queue.
            val remaining = if (resumeEntry != null) {
                emptyList()
            } else {
                SkillStepExecutor.remainingSteps(skill.steps)
            }
            if (remaining.isEmpty()) {
                // All steps done, nothing beyond the cap — clear.
                runCatching { TaskJournalStore.remove(skillEntryId) }
            } else {
                // Steps beyond the per-turn cap persist as a
                // resumable skill task (QUEUED, not RUNNING).
                upsertSkillJournal(
                    resumeBaseStepIndex + steps.size,
                    JournalStatus.QUEUED,
                    remaining
                )
            }
        } else {
            // Failed with steps un-run — resumable by hand from
            // the card (the failed step re-runs on resume).
            val failedAt = outcomes.indexOfFirst { it.contains("fail") || it.contains("gate ne roka") }
                .takeIf { it >= 0 } ?: steps.size
            upsertSkillJournal(
                resumeBaseStepIndex + failedAt,
                JournalStatus.FAILED,
                fullStepsForRemaining.drop(failedAt)
            )
        }
        return ActionResult(ok, "EXECUTE_SKILL('${skill.id}') -> ${outcomes.joinToString("; ")}")
    }

    /** A sub-decision for one manifest step: this decision's fields,
     *  with the step as the action. The skill's free-text args fill
     *  the step's primary text field (and taskRef for a resume) when
     *  the model did not give one. */
    private fun subDecisionForSkillStep(
        d: AgentDecision,
        step: String,
        instructions: String = ""
    ): AgentDecision {
        var sub = d.copy(action = step)
        if (sub.text.isBlank() && d.skillArgs.isNotBlank()) sub = sub.copy(text = d.skillArgs)
        // Samajhdar P5: a locally learned browser-flow playbook
        // must reach the browser agent — the goal carries the
        // recorded tareeka (parameterised, no values), so the
        // next run re-derives steps live instead of starting cold.
        if (step == "BROWSER_AGENT" && instructions.isNotBlank() &&
            !sub.text.contains("Browser flow (pehle")
        ) {
            val base = sub.text.ifBlank { d.skillArgs }
            sub = sub.copy(
                text = (base + "\nYaad kiya hua tareeka:\n" + instructions).trim()
            )
        }
        if (step == "RESUME_TASK" && sub.taskRef.isBlank() && d.skillArgs.isNotBlank()) {
            sub = sub.copy(taskRef = d.skillArgs)
        }
        return sub
    }

    /**
     * 1.42.0 (N5 routines): run one routine by id. Loads the
     * routine, posts the visible trigger line, records the
     * firing, then replays the stored command through the normal
     * chain (handleUserCommand) — every gate, the multi-step loop
     * and skill attribution apply unchanged, so a routine is
     * never a second execution path. A one-shot routine is
     * disabled after firing (it is done — re-arming it on boot
     * would fire it late). A missing or disabled routine is a
     * diagnostic, never a crash. Called from the routine-run
     * marker intercept in handleUserCommand.
     */
    private fun runRoutine(routineId: String) {
        val routine = RoutineStore.load(context).firstOrNull { it.id == routineId }
        if (routine == null) {
            JarvisStateRepository.addDiagnostic(
                "routine", "ROUTINE_NOT_FOUND",
                "routine=$routineId — firing skipped (routine deleted?)"
            )
            return
        }
        if (!routine.enabled) return
        RoutineStore.markRun(context, routineId, System.currentTimeMillis())
        if (routine.triggerKind == RoutineStore.TriggerKind.TIME && routine.oneShotAtMs != null) {
            val routines = RoutineStore.load(context).map {
                if (it.id == routineId) it.copy(enabled = false) else it
            }
            RoutineStore.save(context, routines)
        }
        JarvisStateRepository.addChatMessage("Jarvis", "Routine '${routine.name}' chali — ${routine.command}")
        persistChat()
        handleUserCommand(routine.command, suppressYouLine = true)
    }

    /** Find a routine by name (exact case-insensitive first, then a unique contains-match). Null when none / ambiguous. */
    private fun findRoutineByName(name: String): RoutineStore.Routine? {
        val routines = RoutineStore.load(context)
        val clean = name.trim().lowercase()
        if (clean.isEmpty()) return null
        routines.firstOrNull { it.name.trim().lowercase() == clean }?.let { return it }
        val contains = routines.filter { it.name.trim().lowercase().contains(clean) }
        return contains.singleOrNull()
    }

    /** Geocode a saved address to lat/lng (blocking Geocoder on IO — deprecated in API 33 but functional; empty when no backend). */
    @Suppress("DEPRECATION")
    private suspend fun geocodeAddress(address: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        runCatching {
            val results = android.location.Geocoder(context).getFromLocationName(address, 1)
            val first = results?.firstOrNull() ?: return@runCatching null
            first.latitude to first.longitude
        }.getOrNull()
    }

    /**
     * 1.42.0 (N5 routines): the CREATE tail — permission check,
     * user confirmation, then save + arm. Shared by the direct
     * path and the "home" geocode path in the ROUTINE branch.
     * A LOCATION routine without the location permission is
     * refused cleanly (the permission is requested and the user
     * re-says the routine after granting — the turn cannot wait
     * for the async permission dialog). Returns the branch's
     * ActionResult.
     */
    private suspend fun createRoutineAfterConfirm(
        d: AgentDecision,
        parsed: RoutineStore.ParsedTrigger,
        lat: Double?,
        lng: Double?,
        command: String,
        nowMs: Long
    ): ActionResult {
        if (parsed.kind == RoutineStore.TriggerKind.LOCATION && !RoutineScheduler.hasLocationPermission(context)) {
            JarvisStateRepository.requestPermission(JarvisStateRepository.PermissionKind.LOCATION)
            val line = "Location routine ke liye location permission chahiye — upar permission maangi hai, allow karo to routine dobara banao."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            return ActionResult(false, "ROUTINE(create) -> location permission not granted, asked once")
        }
        val question = "Routine '${d.routineName.trim()}' banao? ${d.routineTrigger.trim()} par ye chalega: $command. Theek hai?"
        val reply = askUserVoice(question)
        if (reply == null) {
            val line = "Routine banane se pehle confirm chahiye — sawaal suna nahi gaya, dobara bolo to bana dunga."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            return ActionResult(false, "ROUTINE(create) -> question not spoken")
        }
        if (!isAffirmativeReply(reply.lowercase()) && !isYesReply(reply)) {
            val line = "Theek hai, routine nahi banayi."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChat()
            return ActionResult(false, "ROUTINE(create) -> user declined")
        }
        val routine = RoutineStore.Routine(
            id = RoutineStore.newId(),
            name = d.routineName.trim(),
            triggerKind = parsed.kind,
            triggerRaw = d.routineTrigger.trim(),
            cronExpr = parsed.time?.cronExpr,
            oneShotAtMs = parsed.time?.oneShotAtMs,
            latitude = lat,
            longitude = lng,
            radiusM = parsed.location?.radiusM ?: 200,
            transitionEnter = parsed.location?.enter ?: true,
            eventKind = parsed.eventKind,
            command = command,
            schedulerJobId = null,
            geofenceRequestId = null,
            enabled = true,
            createdAtMs = nowMs,
            lastRunMs = null,
            runCount = 0
        )
        return when (val armed = RoutineScheduler.arm(context, routine)) {
            is RoutineScheduler.ArmResult.Armed -> {
                val saved = RoutineStore.load(context) + armed.routine
                RoutineStore.save(context, saved)
                val line = "Routine '${routine.name}' ban gayi — ${routine.triggerRaw} par ye chalega: $command."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                ActionResult(true, "ROUTINE(create '${routine.name}') -> armed")
            }
            is RoutineScheduler.ArmResult.NeedsPermission -> {
                JarvisStateRepository.requestPermission(JarvisStateRepository.PermissionKind.LOCATION)
                JarvisStateRepository.addChatMessage("Jarvis", armed.message)
                persistChat()
                ActionResult(false, "ROUTINE(create) -> ${armed.message.take(100)}")
            }
            is RoutineScheduler.ArmResult.Error -> {
                JarvisStateRepository.addChatMessage("Jarvis", armed.message)
                persistChat()
                ActionResult(false, "ROUTINE(create) -> ${armed.message.take(100)}")
            }
        }
    }

    /**
     * Samajhdar P3 — purpose-aware foreground show: pick/reuse/
     * open the right tab FIRST (JarvisBackgroundBrowser
     * .prepareForegroundShow), then hand the URL to the host,
     * which switches to the Browser tab and loads into the now
     * -active tab only when the URL differs. Returns the honest
     * note (reused / new / cap-overwrite) for the summary; the
     * cap-overwrite case is also said in chat.
     */
    private fun showBrowserPagePurpose(url: String, purpose: String): String {
        val note = runCatching {
            JarvisBackgroundBrowser.prepareForegroundShow(context, url, purpose)
        }.getOrDefault("tab taiyaar nahi hua")
        if (note.contains("badalna pada")) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Saare 5 tab band hain — khula hua tab hi badalna pada."
            )
            persistChat()
        }
        onShowBrowserPage?.invoke(url)
        return note
    }

    private suspend fun executeDecisionAction(
        d: AgentDecision,
        acc: JarvisAccessibilityService?
    ): ActionResult {
        return when (d.action) {
            "OPEN_APP" -> {
                // 1.32.0 (BRW-3): a browser name is an EXTERNAL
                // browser — only on the user's explicit words, and
                // with Accessibility. With Accessibility off, ask
                // ONCE; a second request falls back to a plain
                // launch intent, then to Jarvis's own browser.
                // Any other app launches as before.
                if (BrowserTargetPolicy.isBrowserAppName(d.appName) && acc == null) {
                    if (!externalBrowserAccessAsked) {
                        externalBrowserAccessAsked = true
                        val line = "Apne browser (${d.appName}) ke liye Accessibility chahiye — Settings me Jarvis Accessibility ON karo, phir dobara bolo."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        speak(line, alreadyPostedToChat = true)
                        ActionResult(false, "OPEN_APP('${d.appName}') -> awaiting Accessibility (asked once)")
                    } else {
                        val pkg = BrowserTargetPolicy.packageForBrowser(d.appName)
                        val launched = pkg != null && runCatching {
                            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                            if (intent != null) {
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                                true
                            } else false
                        }.getOrDefault(false)
                        if (launched) {
                            ActionResult(true, "OPEN_APP('${d.appName}') -> opened via launch intent (Accessibility still off)")
                        } else if (onShowBrowserPage != null) {
                            onShowBrowserPage?.invoke(GOOGLE_HOME_URL)
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "Accessibility abhi bhi band hai — apna browser khol raha hoon."
                            )
                            ActionResult(true, "OPEN_APP('${d.appName}') -> fell back to own browser (Accessibility off)")
                        } else {
                            val loadSummary = executeBrowserLoad(GOOGLE_HOME_URL, speakSummary = true)
                            ActionResult(
                                lastBrowserLoadOk,
                                loadSummary + " (own browser fallback — Accessibility off)"
                            )
                        }
                    }
                } else {
                    val ok = acc?.launchApp(d.appName) ?: false
                    // 1.4.7 (B): no 800ms blind wait — the next loop
                    // step re-snapshots and observes the cold start
                    // (the old comment said exactly this).
                    ActionResult(ok, "OPEN_APP('${d.appName}') -> success=$ok")
                }
            }

            "YOUTUBE_SEARCH" -> {
                // 1.34.0 (BRW-5): opening the YouTube search page is
                // intent-only (ACTION_VIEW) — it never needed
                // Accessibility. Only find-first-video / tap-to-play
                // genuinely need it.
                if (acc == null) {
                    val query = d.text.ifBlank { d.appName }
                    val url = "https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(query, "UTF-8")
                    val ok = BrowserUrlOpener.openUrl(context, url)
                    ActionResult(
                        ok,
                        "YOUTUBE_SEARCH('$query') -> YouTube search khola (intent-only, Accessibility off)" +
                            if (ok) " — pehli video dhoondhna/chalana Accessibility ke bina nahi hoga, khud tap karo." else " — khul nahi paya."
                    )
                } else {
                    val ok = acc.searchYouTube(d.text.ifBlank { d.appName })
                    // 1.4.7 (B): no 900ms blind wait — the next loop
                    // step re-snapshots and observes the results.
                    ActionResult(ok, "YOUTUBE_SEARCH('${d.text}') -> success=$ok")
                }
            }

            "YOUTUBE_PLAY" -> {
                // Search + play the first video (LLM path: direct, no
                // confirm — the voice routine path asks first instead).
                val query = d.text.ifBlank { d.appName }
                if (acc == null) {
                    // 1.34.0 (BRW-5): intent-only open of the search
                    // results — the first-video find + tap genuinely
                    // need Accessibility, and the line says so.
                    val url = "https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(query, "UTF-8")
                    val ok = BrowserUrlOpener.openUrl(context, url)
                    ActionResult(
                        false,
                        "YOUTUBE_PLAY('$query') -> search results khole (intent-only)" +
                            if (ok) " — pehli video chalane ke liye Accessibility chahiye, khud tap karo." else " — khul nahi paye."
                    )
                } else {
                    val opened = acc.searchYouTube(query)
                    val video = acc.findFirstYouTubeVideo()
                    // 2.0.2: evidence before/after — a dispatched tap
                    // alone is not "played". Verify package stays
                    // YouTube AND (music active OR screen signature
                    // changed from search results), polling ~2.4s.
                    val preSnap = acc.captureScreenSnapshot()
                    val preSig = PhoneReport2020Policy.screenSignature(
                        preSnap.packageName,
                        preSnap.elements.map { it.text.ifBlank { it.contentDesc } }
                    )
                    // Re-resolve the video row in this fresh snapshot
                    // (findFirst's snapshot ids may already be stale).
                    val resolvedVideoId = video?.let { v ->
                        PhoneReport2020Policy.resolveTargetId(
                            PhoneReport2020Policy.TapTarget(
                                v.text, v.contentDesc, v.viewId,
                                v.centerX, v.centerY, v.isClickable
                            ),
                            preSnap.elements.map {
                                it.id to PhoneReport2020Policy.TapTarget(
                                    it.text, it.contentDesc, it.viewId,
                                    it.centerX, it.centerY, it.isClickable
                                )
                            }
                        )
                    }
                    val tapped = resolvedVideoId?.let { acc.tapNode(it) } ?: false
                    var played = false
                    if (tapped) {
                        var waited = 0L
                        while (waited <= 2_400L && !played) {
                            delay(400L); waited += 400L
                            val post = acc.captureScreenSnapshot()
                            val postSig = PhoneReport2020Policy.screenSignature(
                                post.packageName,
                                post.elements.map { it.text.ifBlank { it.contentDesc } }
                            )
                            played = post.packageName.contains("youtube", ignoreCase = true) &&
                                (acc.isMusicActive() ||
                                    PhoneReport2020Policy.screenChanged(preSig, postSig))
                        }
                    }
                    ActionResult(
                        opened && played,
                        "YOUTUBE_PLAY('$query') -> opened=$opened, video='${video?.text?.ifBlank { video?.contentDesc }}', tapped=$tapped, played=$played" +
                            if (!played) PhoneReport2020Policy.tapRecoveryHint("com.google.android.youtube") else ""
                    )
                }
            }

            "WHATSAPP_SEND" -> {
                // Caller (LLM prompt) must only use this after the user
                // explicitly said send; the voice routine path confirms
                // first. A sent message cannot be unsent reliably.
                if (acc == null) {
                    // 1.34.0 (BRW-5): intent-only open — wa.me with
                    // the message prefilled opens WhatsApp's contact
                    // picker; the user picks the contact and taps
                    // Send. The tap-Send itself genuinely needs
                    // Accessibility, and the line says so.
                    val url = "https://wa.me/?text=" + URLEncoder.encode(d.text, "UTF-8")
                    val ok = BrowserUrlOpener.openUrl(context, url)
                    ActionResult(
                        false,
                        "WHATSAPP_SEND(to='${d.contact}') -> WhatsApp khola (intent-only, message likha milega)" +
                            if (ok) " — '${d.contact}' ko khud chuno aur Send tap karo; bhejne ke liye Accessibility chahiye." else " — khul nahi paya."
                    )
                } else {
                    // 1.65.0 (§4.1): the Outbox ledger — recorded
                    // BEFORE sending, marked on the result. A
                    // duplicate (the loop retrying the same send) is
                    // refused, never sent twice.
                    val runId = activeExecutorCommand?.id ?: "loop-${System.currentTimeMillis()}"
                    val entry = recordOutboxSend(runId, "wa", d.contact, d.text)
                    if (entry == null) {
                        ActionResult(false, "WHATSAPP_SEND(to='${d.contact}') -> duplicate delivery refused (outbox: already sent in this run)")
                    } else {
                        OutboxStore.update(context, entry.id, Outbox.DeliveryState.ATTEMPTING)
                        val ok = acc.sendWhatsAppMessage(d.contact, d.text)
                        OutboxStore.update(
                            context, entry.id,
                            if (ok) Outbox.DeliveryState.DELIVERED else Outbox.DeliveryState.FAILED
                        )
                        ActionResult(ok, "WHATSAPP_SEND(to='${d.contact}') -> success=$ok")
                    }
                }
            }

            "OPEN_URL" -> {
                // A-C4: same browser-approval gate as OPEN_BROWSER,
                // http(s)-only allowlist. normalizeBrowserUrl returns
                // "" for upi:/tel:/sms:/intent: and other schemes, so
                // those are blocked at the gate, never opened.
                val url = normalizeBrowserUrl(d.text)
                if (url.isEmpty()) {
                    ActionResult(false, "OPEN_URL blocked: sirf http/https allowed hai (upi:/tel:/sms:/intent: blocked)")
                } else if (!BrowserTargetPolicy.isExplicitExternalBrowser(loopUserCommand)) {
                    // 1.32.0 (BRW-2/BRW-3): the user did NOT ask for
                    // their own browser — rewrite to Jarvis's OWN
                    // browser (the default) and recurse. An
                    // OPEN_URL that silently failed when
                    // Accessibility was off can never happen now.
                    executeDecisionAction(
                        d.copy(action = "OPEN_BROWSER", browserUrl = url),
                        acc
                    )
                } else {
                    val kind = browserApprovalKind(url)
                    if (kind == null) {
                        pendingBrowserApprovalUrl = url
                        pendingBrowserOpenExternal = true
                        pendingBrowserShowPage = false
                        // R3.10: the "ye link kholun?" question gets a
                        // card — Approve / Reject tap the same answer
                        // as the voice reply.
                        JarvisStateRepository.setTalkerCard(
                            TalkerCard(
                                kind = TalkerCardKind.APPROVAL,
                                title = "Ye link kholun?",
                                body = url,
                                approvalUrl = url
                            )
                        )
                        // 1.38.0: the HUD shows the same question
                        // with Allow / Allow all time / Deny, and
                        // auto-shows itself with the options.
                        JarvisStateRepository.requestHudPermission(
                            HudPermissionPolicy.browserOpenRequest(url)
                        )
                        JarvisStateRepository.requestShowHud()
                        speak("Ye link kholun? $url")
                        ActionResult(false, "OPEN_URL awaiting approval for '$url'")
                    } else {
                        // 1.32.0 (BRW-2): an external open is a plain
                        // ACTION_VIEW (BrowserUrlOpener) — it never
                        // needed Accessibility, and no longer fails
                        // silently when the service is off.
                        val ok = BrowserUrlOpener.openUrl(context, url)
                        // 1.4.7 (B): no 800ms blind wait — the next
                        // loop step re-snapshots the opened page.
                        ActionResult(ok, "OPEN_URL('$url') -> success=$ok ($kind)")
                    }
                }
            }

            "BROWSER_CLICK" -> {
                // 1.32.0 (BRW-1): click a link/button on the page
                // open in Jarvis's own Browser tab, by its visible
                // text — DSBridge JS on the active tab's DWebView,
                // no Accessibility. The LLM knows the text from the
                // loaded page (OPEN_BROWSER / extract).
                if (!isBrowserTabVisibleNow()) {
                    ActionResult(false, "BROWSER_CLICK('${d.text}') -> Browser tab khula nahi hai — pehle page kholo (OPEN_BROWSER)")
                } else {
                    val t = d.text.replace("'", "\\'")
                    val js = """
                        (function(){
                          var els=[...document.querySelectorAll('button,a,[role=button]')];
                          for(var e of els){ if((e.innerText||'').trim().toLowerCase()==='${t.lowercase()}'){e.click();return true;} }
                          return false;
                        })()
                    """.trimIndent()
                    val ok = evalBrowserTabJs(js) == "true"
                    ActionResult(ok, "BROWSER_CLICK('${d.text}') -> success=$ok")
                }
            }

            "BROWSER_AGENT" -> {
                // 1.36.8 (vc 90): the autonomous browser agent —
                // multi-step browser work (login, form fill, find a
                // link and do something) in its own background tab.
                // The driver speaks ONLY the result / question /
                // blocker; progress goes to chat, never to voice.
                // Samajhdar P1: no named start URL -> the distilled
                // searchQuery is the start hint (startUrlFor turns
                // it into a keyword search, never the raw goal).
                val (done, outcome) = runAutonomousBrowserTask(
                    d.text, d.browserUrl.ifBlank { d.searchQuery }
                )
                ActionResult(done, "BROWSER_AGENT('${d.text}') -> $outcome")
            }

            "REPLY_NOTIFICATION" -> {
                // 1.65.0 (§4.1): the Outbox ledger, same as
                // WHATSAPP_SEND — recorded before sending, marked on
                // the result, duplicates refused.
                val runId = activeExecutorCommand?.id ?: "loop-${System.currentTimeMillis()}"
                val entry = recordOutboxSend(runId, "reply", d.contact, d.text)
                if (entry == null) {
                    ActionResult(false, "REPLY_NOTIFICATION(to='${d.contact}') -> duplicate delivery refused (outbox: already sent in this run)")
                } else {
                    OutboxStore.update(context, entry.id, Outbox.DeliveryState.ATTEMPTING)
                    val ok = JarvisNotificationService.sendDirectReply(d.contact, d.text)
                    OutboxStore.update(
                        context, entry.id,
                        if (ok) Outbox.DeliveryState.DELIVERED else Outbox.DeliveryState.FAILED
                    )
                    ActionResult(ok, "REPLY_NOTIFICATION(to='${d.contact}', msg='${d.text}') -> success=$ok")
                }
            }

            "TAP_NODE" -> {
                // R3.2 CFD: verify via live screen, 1 retry, then
                // fail with the reason (loop decides / escalates).
                tapActionWithVerify(acc, "TAP_NODE(${d.nodeId})", null, targetNodeId = d.nodeId, allowCoordinateRetry = true) { resolvedId ->
                    acc?.tapNode(resolvedId ?: d.nodeId) ?: false
                }
            }

            "TAP_XY" -> {
                if (acc == null && isBrowserTabVisibleNow()) {
                    // 1.32.0 (BRW-1): no Accessibility — tap the
                    // element at (x, y) on the active Browser tab.
                    val js = """
                        (function(){
                          var el = document.elementFromPoint(${d.x}, ${d.y});
                          if (!el) return false;
                          el.click();
                          return true;
                        })()
                    """.trimIndent()
                    val ok = evalBrowserTabJs(js) == "true"
                    ActionResult(ok, "TAP_XY(${d.x}, ${d.y}) -> browser tab click success=$ok")
                } else if (acc == null) {
                    // 1.41.0 (P0) — Shizuku hands fallback: a real
                    // shell tap at the point, verified by a re-dump.
                    // (x, y) are raw screen pixels here, the same
                    // space the Accessibility tap uses.
                    shizukuActionWithVerify("TAP_XY(${d.x}, ${d.y})", null) {
                        ShizukuAgentHands.tap(d.x, d.y)
                    }
                } else {
                    tapActionWithVerify(acc, "TAP_XY(${d.x}, ${d.y})", null) {
                        acc?.tapCoordinates(d.x, d.y) ?: false
                    }
                }
            }

            "LONG_PRESS_XY" -> {
                if (acc == null && isBrowserTabVisibleNow()) {
                    // 1.32.0 (BRW-1): no Accessibility — dispatch a
                    // context menu on the element at (x, y) on the
                    // active Browser tab.
                    val js = """
                        (function(){
                          var el = document.elementFromPoint(${d.x}, ${d.y});
                          if (!el) return false;
                          el.dispatchEvent(new Event('contextmenu', {bubbles: true}));
                          return true;
                        })()
                    """.trimIndent()
                    val ok = evalBrowserTabJs(js) == "true"
                    ActionResult(ok, "LONG_PRESS_XY(${d.x}, ${d.y}) -> browser tab contextmenu success=$ok")
                } else if (acc == null) {
                    // 1.41.0 (P0) — Shizuku hands fallback: a long
                    // press is not a single `input` command, so the
                    // shell path sends a long swipe (same start/end
                    // point, 600 ms hold) — the gesture the shell
                    // can express. Verified by a re-dump.
                    shizukuActionWithVerify("LONG_PRESS_XY(${d.x}, ${d.y})", null) {
                        ShizukuAgentHands.swipe(d.x, d.y, d.x, d.y, durationMs = 600)
                    }
                } else {
                    tapActionWithVerify(acc, "LONG_PRESS_XY(${d.x}, ${d.y})", null) {
                        acc?.longPressCoordinates(d.x, d.y) ?: false
                    }
                }
            }

            "TYPE_TEXT" -> {
                val nodeId = if (d.nodeId > 0) d.nodeId else null
                if (acc == null && isBrowserTabVisibleNow() && nodeId == null) {
                    // 1.32.0 (BRW-1): no Accessibility — type into
                    // the FOCUSED field on the active Browser tab
                    // (a nodeId from a snapshot cannot be resolved
                    // without Accessibility, so that case keeps the
                    // honest Accessibility failure below).
                    val text = d.text
                        .replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n")
                    val js = """
                        (function(){
                          var el = document.activeElement;
                          if (!el || (el.tagName !== 'INPUT' && el.tagName !== 'TEXTAREA' && !el.isContentEditable)) return 'no-el';
                          el.focus();
                          document.execCommand('selectAll', false, null);
                          document.execCommand('insertText', false, '$text');
                          el.dispatchEvent(new Event('input', {bubbles: true}));
                          return 'ok';
                        })()
                    """.trimIndent()
                    val ok = decodeBrowserJsString(evalBrowserTabJs(js)) == "ok"
                    if (ok && d.pressEnter) {
                        evalBrowserTabJs(
                            "(function(){var el=document.activeElement;if(!el)return false;" +
                                "var f=el.closest('form');if(f){f.submit();return true;}" +
                                "el.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true}));" +
                                "return true;})()"
                        )
                    }
                    ActionResult(ok, "TYPE_TEXT(focused field, browser tab) -> success=$ok")
                } else if (acc == null && nodeId == null) {
                    // 1.41.0 (P0) — Shizuku hands fallback: `input
                    // text` types into the currently focused field
                    // (the same semantics as the Accessibility path
                    // with no nodeId). Verified by a re-dump — the
                    // typed text must appear on screen. A nodeId
                    // from a snapshot cannot be resolved without
                    // Accessibility, so that case keeps the honest
                    // Accessibility failure below (never type blind
                    // into whatever happens to be focused).
                    shizukuActionWithVerify("TYPE_TEXT(text='${d.text}', enter=${d.pressEnter})", d.text) {
                        ShizukuAgentHands.typeText(d.text, d.pressEnter)
                    }
                } else {
                    // R3.2 CFD: verify = typed text now on screen
                    // (node tree or live OCR).
                    tapActionWithVerify(acc, "TYPE_TEXT(node=$nodeId, text='${d.text}', enter=${d.pressEnter})", d.text, targetNodeId = nodeId) { resolvedId ->
                        acc?.typeText(resolvedId ?: nodeId, d.text, d.pressEnter) ?: false
                    }
                }
            }

            "SCROLL" -> {
                if (acc == null && isBrowserTabVisibleNow()) {
                    // 1.32.0 (BRW-1): no Accessibility — scroll the
                    // page open in the active Browser tab.
                    val js = when (d.direction.uppercase()) {
                        "UP", "PREVIOUS" -> "window.scrollBy(0, -window.innerHeight * 0.8); 'ok'"
                        "LEFT" -> "window.scrollBy(-window.innerWidth * 0.8, 0); 'ok'"
                        "RIGHT" -> "window.scrollBy(window.innerWidth * 0.8, 0); 'ok'"
                        else -> "window.scrollBy(0, window.innerHeight * 0.8); 'ok'"
                    }
                    val ok = decodeBrowserJsString(evalBrowserTabJs(js)) == "ok"
                    ActionResult(ok, "SCROLL(${d.direction}) -> browser tab success=$ok")
                } else if (acc == null) {
                    // 1.41.0 (P0) — Shizuku hands fallback: a shell
                    // swipe across the screen centre, verified by a
                    // re-dump.
                    shizukuActionWithVerify("SCROLL(${d.direction})", null) {
                        ShizukuAgentHands.scroll(d.direction)
                    }
                } else {
                    tapActionWithVerify(acc, "SCROLL(${d.direction})", null) {
                        acc?.scrollScreen(d.direction) ?: false
                    }
                }
            }

            "SWIPE" -> {
                // 2.3.5 directional swipe (game/menu) — asal
                // gesture, bounds+STOP service me pakka.
                if (acc == null) {
                    ActionResult(false,
                        "SWIPE -> Accessibility band hai bhai")
                } else {
                    tapActionWithVerify(acc,
                        "SWIPE(${d.x},${d.y}->${d.endX},${d.endY})",
                        null) {
                        acc.swipeCoordinates(
                            d.x, d.y, d.endX, d.endY,
                            LiveHaathPolicy.swipeDurationMs(
                                if (d.waitMs in 80..2000) d.waitMs
                                else 350))
                    }
                }
            }

            "NAVIGATE" -> {
                val ok = acc?.performSystemNavigation(d.navTarget) ?: run {
                    // 1.41.0 (P0) — Shizuku hands fallback: BACK /
                    // HOME / RECENTS as shell key events. The 1.4.4
                    // startup guard applies here too — the shell
                    // must not bypass a guard the Accessibility
                    // path respects (HOME/BACK blocked until a user
                    // command arrived after launch + UI stable).
                    // NOTIFICATIONS / QUICK_SETTINGS / LOCK_SCREEN /
                    // SCREENSHOT have no shell key and fail honestly.
                    if (d.navTarget.uppercase() in setOf("BACK", "HOME") &&
                        (!LaunchSession.userCommandIssued || !LaunchSession.uiStable)
                    ) {
                        JarvisStateRepository.addDiagnostic(
                            "nav", "NAV_BLOCKED_STARTUP",
                            "Blocked ${d.navTarget} at startup (Shizuku path): userCommandIssued=" +
                                "${LaunchSession.userCommandIssued} uiStable=${LaunchSession.uiStable} " +
                                "— no user command yet this session, nothing pressed."
                        )
                        false
                    } else {
                        val keyCode = ShizukuAgentHandsPolicy.navKeyEvent(d.navTarget)
                        if (keyCode == null) {
                            false
                        } else if (!ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)) {
                            JarvisStateRepository.addDiagnostic(
                                "nav", "NAV_SHIZUKU_GATED",
                                "NAVIGATE ${d.navTarget} needs Accessibility or Shizuku hands — both unavailable."
                            )
                            false
                        } else {
                            ShizukuAgentHands.keyEvent(keyCode)
                        }
                    }
                }
                ActionResult(ok, "NAVIGATE(${d.navTarget}) -> success=$ok")
            }

            "MEDIA_CONTROL" -> {
                val cmd = d.text.trim()
                val upper = cmd.uppercase()
                when {
                    upper.startsWith("PLAY:") -> {
                        // 1.36.18 (P0, N2): play by name — the
                        // platform media-search intent, handled by
                        // the user's own music app. No account, no
                        // key; a session cannot start new content.
                        val query = cmd.substring(5).trim()
                        val launched = MediaSessionControl.playQuery(context, query)
                        if (launched) {
                            ActionResult(true, "MEDIA_CONTROL(PLAY:$query) -> music app search opened")
                        } else {
                            val line = "'$query' bajane ke liye phone me koi music app nahi mili."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "MEDIA_CONTROL(PLAY:$query) -> no music app handles the search")
                        }
                    }
                    upper.startsWith("SPOTIFY:") -> {
                        // 1.36.18 (P0, N2): Spotify search in the
                        // Spotify app when installed. The Spotify
                        // Web API connector is NOT built yet — the
                        // honest A4 line when the app is missing.
                        val query = cmd.substring(8).trim()
                        val opened = MediaSessionControl.openSpotifySearch(context, query)
                        if (opened) {
                            ActionResult(true, "MEDIA_CONTROL(SPOTIFY:$query) -> Spotify search opened")
                        } else {
                            val line = "Spotify app phone me nahi mila — Spotify connected nahi hai. Phone ke player se bajau?"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "MEDIA_CONTROL(SPOTIFY:$query) -> Spotify app not installed")
                        }
                    }
                    upper == "WHAT_IS_PLAYING" -> {
                        val np = MediaSessionControl.nowPlaying(context)
                        if (np == null) {
                            val line = "Abhi kuch baj nahi raha hai."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "MEDIA_CONTROL(WHAT_IS_PLAYING) -> nothing playing")
                        } else {
                            val who = if (np.artist.isNotBlank()) " — ${np.artist}" else ""
                            val state = if (np.isPlaying) "baj raha hai" else "ruka hua hai"
                            val line = "Abhi $state: ${np.title}$who"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "MEDIA_CONTROL(WHAT_IS_PLAYING) -> ${np.title}$who ($state)")
                        }
                    }
                    else -> {
                        // Transport: MediaSession first (no
                        // Accessibility, no account — the active
                        // session comes from the notification
                        // listener), Accessibility media keys as
                        // the fallback when there is no session.
                        val viaSession = MediaSessionControl.transport(context, cmd)
                        if (viaSession) {
                            ActionResult(true, "MEDIA_CONTROL($cmd) -> via MediaSession")
                        } else {
                            // 1.41.0 (P0) — Shizuku hands fallback:
                            // the media key event (same mapping as
                            // the Accessibility path).
                            val ok = acc?.controlMediaPlayback(cmd) ?: run {
                                if (!ShizukuAgentHands.isEnabled(prefs.shizukuAgentHandsAllowed)) {
                                    false
                                } else {
                                    ShizukuAgentHands.keyEvent(ShizukuAgentHandsPolicy.mediaKeyEvent(cmd))
                                }
                            }
                            ActionResult(ok, "MEDIA_CONTROL($cmd) -> via Accessibility keys success=$ok")
                        }
                    }
                }
            }

            "COPY_CLIPBOARD" -> {
                val ok = acc?.copyToClipboard(d.text) ?: false
                ActionResult(ok, "COPY_CLIPBOARD('${d.text.take(25)}') -> success=$ok")
            }

            "PASTE_CLIPBOARD" -> {
                // 1.28.4 (G1): read the clipboard (service first,
                // engine fallback — same foreground rule either
                // way), never invent text. BROWSER opens a copied
                // link in-app: the user named the source in this
                // very command ("jo link copy kiya hai use kholo"),
                // so no approval card — the http(s)-only scheme
                // gate still applies via browserTargetForInput.
                // TYPE types the text into the focused field (needs
                // Accessibility for the keystrokes). The clipboard
                // text is never put in the summary in full — it can
                // be a password or an OTP; only its length is.
                val clip = acc?.pasteFromClipboard() ?: readClipboardText()
                if (clip.isNullOrBlank()) {
                    ActionResult(false, "PASTE_CLIPBOARD: clipboard khaali hai ya read nahi hua (foreground me copy karke dobara bolo)")
                } else {
                    when (resolvePasteTarget(clip, d.pasteTarget)) {
                        "BROWSER" -> {
                            val url = browserTargetForInput(clip)
                            if (url.isEmpty()) {
                                ActionResult(false, "PASTE_CLIPBOARD: clipboard me koi kholne layak link nahi hai")
                            } else if (onShowBrowserPage != null) {
                                // 1.36.17: a pasted Google sign-in
                                // link loads in the WebView with the
                                // WhopClip UA (no system browser).
                                onShowBrowserPage?.invoke(url)
                                ActionResult(true, "PASTE_CLIPBOARD opened '$url' (pasted link)")
                            } else {
                                val loadSummary = executeBrowserLoad(url, speakSummary = true)
                                ActionResult(
                                    lastBrowserLoadOk,
                                    loadSummary + " (pasted link)"
                                )
                            }
                        }
                        else -> {
                            val ok = acc?.typeText(-1, clip, false) ?: false
                            if (ok) {
                                ActionResult(true, "PASTE_CLIPBOARD typed ${clip.length} chars into the focused field")
                            } else {
                                ActionResult(false, "PASTE_CLIPBOARD: type karne ke liye Accessibility chahiye (clipboard read ho gaya, ${clip.length} chars)")
                            }
                        }
                    }
                }
            }

            "WAIT" -> {
                // 1.31.0 (E11): the duration comes from the
                // decision (waitMs, default 2000, cap 120000) —
                // the old hardcoded 1000 ms made "5 minute ruko"
                // a 1-second wait.
                delay(d.waitMs.toLong())
                ActionResult(true, "WAIT(${d.waitMs}ms)")
            }

            "DELEGATE" -> {
                // 1.65.0 (§3.9): the bounded helper sub-loop. The
                // fast model (WorkKind.CHAT) does the repetitive job
                // on its own small sense→act loop; in-app screen
                // tools only (no open_app, no data tools, no finish)
                // and the same checkExecutionGate + RiskGuard on
                // every sub-act. The sub-loop draws its calls FROM
                // the parent's budget (noteLlmCall per decide —
                // never extra) and is disabled for the rest of the
                // run after a failure / cancel / model failure.
                if (delegateDisabledForRun) {
                    ActionResult(false, "DELEGATE -> sub-loop disabled for this run (earlier failure)")
                } else {
                    val parentBudget = currentLoopBudget
                    if (parentBudget == null) {
                        ActionResult(false, "DELEGATE -> no loop budget (not in a loop run)")
                    } else {
                        val subLoop = DelegateSubLoop()
                        val subActions = mutableListOf<String>()
                        val subResult = subLoop.run(
                            job = d.delegateTask.take(500),
                            parentCallsLeft = (parentBudget.llmCallsHard - parentBudget.llmCallsUsed)
                                .coerceAtLeast(0),
                            decide = DelegateSubLoop.DecideFn { _, screenText ->
                                if (!parentBudget.noteLlmCall()) return@DecideFn null
                                val subDecision = llmClient.decideNextStep(
                                    userGoal = d.delegateTask.take(500),
                                    stepNumber = subActions.size + 1,
                                    previousActions = subActions,
                                    recentChat = emptyList(),
                                    recentNotifications = emptyList(),
                                    screenTree = screenText,
                                    hasSensitivePaymentScreen = false,
                                    workKind = WorkKind.CHAT
                                )
                                when {
                                    subDecision.decisionKind == "ERROR" -> null
                                    subDecision.action == "NONE" ->
                                        "REPORT: ${subDecision.reply.ifBlank { "Sub-task done." }.take(300)}"
                                    subDecision.action !in setOf(
                                        "TAP_NODE", "TAP_XY", "TYPE_TEXT", "LONG_PRESS_XY", "SCROLL", "WAIT"
                                    ) -> "REPORT: Sub-task needs ${subDecision.action} — main loop ko de raha hoon."
                                    else -> listOf(
                                        subDecision.action,
                                        subDecision.nodeId.toString(),
                                        subDecision.x.toString(),
                                        subDecision.y.toString(),
                                        subDecision.text.replace("|", "/"),
                                        subDecision.direction
                                    ).joinToString("|")
                                }
                            },
                            act = DelegateSubLoop.ActFn { line ->
                                val parts = line.split("|")
                                val sub = AgentDecision(
                                    reply = "", thought = "",
                                    action = parts.getOrNull(0) ?: "",
                                    nodeId = parts.getOrNull(1)?.toIntOrNull() ?: -1,
                                    x = parts.getOrNull(2)?.toIntOrNull() ?: -1,
                                    y = parts.getOrNull(3)?.toIntOrNull() ?: -1,
                                    text = parts.getOrNull(4) ?: "",
                                    direction = parts.getOrNull(5) ?: "DOWN"
                                )
                                val (gateOutcome, gateReason) = checkExecutionGate(sub, false)
                                if (gateOutcome != GateOutcome.ALLOW) {
                                    return@ActFn "failed: gate $gateOutcome — $gateReason"
                                }
                                val result = executeDecisionAction(sub, acc)
                                subActions.add("${sub.action}: ${result.summary.take(120)}")
                                if (result.ok) "ok: ${result.summary.take(120)}"
                                else "failed: ${result.summary.take(200)}"
                            },
                            sense = DelegateSubLoop.SenseFn {
                                acc?.captureScreenSnapshot(runDisplayId)?.formattedTree ?: ""
                            },
                            isCancelled = { stopRequested || !currentCoroutineContext().isActive }
                        )
                        delegateDisabledForRun = subResult.delegateDisabledForRun
                        val ok = subResult.endReason == "REPORTED"
                        ActionResult(
                            ok,
                            "DELEGATE('${d.delegateTask.take(60)}') -> ${subResult.endReason} " +
                                "(${subResult.callsUsed} calls, ${subResult.steps.size} steps): ${subResult.report.take(300)}"
                        )
                    }
                }
            }

            "FLASHLIGHT" -> {
                val ok = acc?.toggleFlashlight(d.enableFlag) ?: false
                ActionResult(ok, "FLASHLIGHT(${d.enableFlag}) -> success=$ok")
            }

            "VOLUME" -> {
                val ok = acc?.setMediaVolumePercent(d.volumePercent) ?: false
                ActionResult(ok, "VOLUME(${d.volumePercent}%) -> success=$ok")
            }

            "CALL" -> {
                // 1.36.18 (Unrestricted C1/C6): dialling is
                // decoupled from Accessibility — CallDialer dials
                // via CallPower.dial (TelecomManager) with a
                // plain ContentResolver contact lookup, and falls
                // back to ACTION_DIAL (dialler pre-filled) when
                // CALL_PHONE is not granted or the direct dial
                // fails. The confirmation (SL-5) already happened
                // in checkExecutionGate ("X ko call lagau?") before
                // this branch ran. The outgoing-dial note is
                // written by CallPower.dial itself (normalised
                // number) — the old pre-note with the raw contact
                // text is gone.
                when (val outcome = CallDialer.dial(context, d.contact, prefs.friendContact)) {
                    is CallDialer.DialOutcome.Dialled ->
                        ActionResult(true, "CALL('${d.contact}') -> dialled ${outcome.number}")
                    is CallDialer.DialOutcome.DialerOpened ->
                        ActionResult(true, "CALL('${d.contact}') -> dialler opened with ${outcome.number} (CALL_PHONE nahi hai ya direct dial fail — number bhar diya hai, call dabao)")
                    is CallDialer.DialOutcome.Failed ->
                        ActionResult(false, "CALL('${d.contact}') -> success=false reason=${outcome.reason}")
                }
            }

            "SET_ALARM" -> {
                val ok = acc?.setSystemAlarm(d.alarmHour, d.alarmMinute, d.text.ifBlank { "Jarvis Alarm" }) ?: false
                ActionResult(ok, "SET_ALARM(${d.alarmHour}:${d.alarmMinute}) -> success=$ok")
            }

            "SAVE_MEMORY" -> {
                prefs.addMemory(d.memoryNote)
                ActionResult(true, "SAVE_MEMORY('${d.memoryNote}')")
            }

            // 1.36.7 (Work tab, audit 0031 §3 gap #3): the planner
            // RESUME action — the agent resumes a stopped/unfinished
            // browser task by voice/chat, the same resume the Work
            // tab button runs (stepIndex+1, BRW-4 re-check inside
            // resumeBrowserTask). A DONE/FAILED task is never
            // silently re-run by a resume — restarting it is a
            // separate, explicit step (Work tab Restart).
            "RESUME_TASK" -> {
                val record = WorkTaskPolicy.resolveTaskRef(d.taskRef, loadBrowserTaskRecords())
                if (record == null) {
                    val line = "Wo kaam nahi mila — '${d.taskRef.take(60)}' naam ka koi kaam Work tab me nahi hai."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "RESUME_TASK('${d.taskRef}') -> not found")
                } else if (record.status in setOf("RUNNING", "QUEUED", "PARKED") && !record.discarded) {
                    resumeBrowserTask(record.taskId)
                    ActionResult(true, "RESUME_TASK('${record.goal.take(60)}') -> resumed from step ${record.stepIndex + 2}")
                } else {
                    val line = "'${record.goal.take(60)}' pehle se ${record.displayStatus()} hai — resume nahi hoga, dobara shuru karna ho to Work tab se Restart karo."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "RESUME_TASK('${record.goal.take(60)}') -> already ${record.displayStatus()}")
                }
            }

            // 1.36.10 (audit 0031 §3 gap #5): HEALTH_READ — the
            // cat-health-connect executor. Read-only Health
            // Connect data, formatted by HealthReadPolicy. If the
            // provider is missing or the permission is not
            // granted, the user is asked once and the turn stops
            // — never a guessed number, never medical advice.
            "HEALTH_READ" -> {
                val now = System.currentTimeMillis()
                val metric = d.healthMetric.lowercase()
                val period = d.healthPeriod.lowercase()
                val status = HealthConnectReader.sdkStatus(context)
                if (status != HealthConnectReader.Status.Available) {
                    val line = if (status == HealthConnectReader.Status.UpdateRequired) {
                        "Health Connect update chahiye — Play Store se update karke dobara poochho."
                    } else {
                        "Is phone me Health Connect nahi mila — Play Store se Health Connect app install karke dobara poochho."
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "HEALTH_READ($metric/$period) -> $status")
                } else {
                    val granted = runCatching {
                        HealthConnectReader.grantedPermissions(context)
                    }.getOrDefault(emptySet())
                    if (!HealthConnectReader.hasAllPermissions(granted)) {
                        JarvisStateRepository.requestPermission(
                            JarvisStateRepository.PermissionKind.HEALTH
                        )
                        val line = "Health Connect jodna hoga — upar permission maangi hai, allow karo to dobara poochho."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "HEALTH_READ($metric/$period) -> permission not granted, asked once")
                    } else {
                        val data = withContext(Dispatchers.IO) {
                            runCatching {
                                HealthConnectReader.read(context, metric, period, now)
                            }.getOrNull()
                        }
                        if (data == null) {
                            val line = "Health data padh nahi paya — Health Connect kholo aur check karo ki data sync ho raha hai."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "HEALTH_READ($metric/$period) -> read failed")
                        } else {
                            val line = HealthReadPolicy.formatRead(metric, period, data, now)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "HEALTH_READ($metric/$period) -> $line")
                        }
                    }
                }
            }

            // 1.36.18 (P0, N1 weather-news): the cat-weather-news
            // executor. City resolution: skillArgs (or text, when
            // the skill step carried it) → saved city → ask. The
            // fetch is deterministic (Open-Meteo + Google News RSS,
            // no key) — the model never invents a temperature. On
            // a successful fetch the canonical city is saved, so
            // the next "mausam kaisa hai?" needs no city. Headlines
            // are best-effort: a failed RSS still returns the
            // weather, never a failure.
            "WEATHER_NEWS" -> {
                val namedCity = (d.skillArgs.ifBlank { d.text }).trim()
                val prefs = JarvisPreferences(context)
                val city = namedCity.ifBlank { prefs.weatherCity.trim() }
                if (city.isBlank()) {
                    val line = "Kis sheher ka mausam bataun? Sheher ka naam bolo."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "WEATHER_NEWS -> no city (saved none, named none)")
                } else {
                    val geo = withContext(Dispatchers.IO) { WeatherClient.geocode(city) }
                    if (geo == null) {
                        val line = "'$city' sheher nahi mila — naam check karke dobara bolo."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "WEATHER_NEWS('$city') -> geocode found nothing")
                    } else {
                        val report = withContext(Dispatchers.IO) { WeatherClient.fetchWeather(geo) }
                        if (report == null) {
                            val line = "${geo.name} ka mausam abhi nahi mila — network check karke dobara bolo."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "WEATHER_NEWS('${geo.name}') -> forecast fetch failed")
                        } else {
                            val headlines = withContext(Dispatchers.IO) { WeatherClient.fetchHeadlines() }
                            prefs.weatherCity = geo.name
                            val line = WeatherClient.formatReport(report, headlines)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "WEATHER_NEWS('${geo.name}') -> ${report.tempC}°C, ${headlines.size} headlines")
                        }
                    }
                }
            }

            // 1.48.0 (P2, N8 expense-tracker): the cat-expense-
            // tracker executor. Bank-SMS debits (same parser as
            // UPI_HELPER, credit vetoed) + the manual voice log
            // merge into one ledger; the answer is totals + the
            // category split, never a payment, never a PIN. A LOG
            // writes only a local note in prefs. No SMS permission
            // → ask once, exactly like UPI_HELPER.
            "EXPENSE_TRACKER" -> {
                val prefs = JarvisPreferences(context)
                val query = ExpensePolicy.parseRequest(d.skillArgs.ifBlank { d.text })
                val now = System.currentTimeMillis()
                if (query.kind == ExpensePolicy.Kind.LOG) {
                    val entry = ExpensePolicy.ManualExpense(
                        query.amountPaise, query.category, query.note, now
                    )
                    val updated = ExpensePolicy.appendManual(
                        ExpensePolicy.decodeManual(prefs.expenseManualJson), entry, now
                    )
                    prefs.expenseManualJson = ExpensePolicy.encodeManual(updated)
                    val (monthStart, _) = ExpensePolicy.monthRange(now)
                    val monthTotal = ExpensePolicy.mergeEntries(
                        emptyList(), updated, monthStart, now
                    ).sumOf { it.amountPaise }
                    val notePart = if (query.note.isNotBlank()) ", ${query.note}" else ""
                    val line = "Note kar liya — ${UpiSmsPolicy.formatAmountPaise(query.amountPaise)} " +
                        "(${ExpensePolicy.categoryLabel(query.category)}$notePart). " +
                        "Is mahine manual total ${UpiSmsPolicy.formatAmountPaise(monthTotal)}."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(true, "EXPENSE_TRACKER(log ${query.amountPaise} ${query.category}) -> $line")
                } else if (!UpiSmsReader.hasSmsPermission(context)) {
                    JarvisStateRepository.requestPermission(
                        JarvisStateRepository.PermissionKind.SMS
                    )
                    val line = "Bank SMS padhne ke liye SMS permission chahiye — upar permission maangi hai, allow karo to dobara poochho."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "EXPENSE_TRACKER(${query.period}) -> permission not granted, asked once")
                } else {
                    val range = if (query.period == "month") {
                        val (start, end) = ExpensePolicy.monthRange(now)
                        HealthReadPolicy.DayRange(start, end)
                    } else {
                        HealthReadPolicy.periodRange(query.period, now)
                    }
                    val sms = withContext(Dispatchers.IO) {
                        UpiSmsReader.readSmsRows(context, range.startMs, range.endMs)
                            .mapNotNull { (body, date, sender) ->
                                UpiSmsPolicy.parseSms(body, date, sender)?.let { it to body }
                            }
                    }
                    val manual = ExpensePolicy.decodeManual(prefs.expenseManualJson)
                    val entries = ExpensePolicy.mergeEntries(sms, manual, range.startMs, range.endMs)
                    val line = ExpensePolicy.formatSummary(
                        ExpensePolicy.summarize(entries), query.period, query.kind
                    )
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(true, "EXPENSE_TRACKER(${query.period}/${query.kind}) -> $line")
                }
            }

            // 1.48.0 (P2, N9 data-analysis): the cat-data-analysis
            // executor. The sheet is read raw via FileToolRunner
            // (same Shizuku gate as FILE_READ — no Shizuku, no
            // read) and analysed deterministically by CsvPolicy:
            // totals, averages, min/max, trend, top rows. No
            // Python runs on-device (plan §6 Q4 fallback), so no
            // number is ever invented. A filename in skillArgs is
            // searched in Download + Documents; a full path rides
            // filePath. Charts as images are NOT built in v1.
            "ANALYSE_DATA" -> {
                val question = d.skillArgs.trim()
                var path = d.filePath.trim()
                var searchError = ""
                if (path.isBlank()) {
                    val fileName = CsvPolicy.fileNameFromText(question)
                    if (fileName != null) {
                        for (dir in listOf("/sdcard/Download", "/sdcard/Documents")) {
                            val res = FileToolRunner.search(dir, fileName)
                            if (res.isFailure) {
                                searchError = res.exceptionOrNull()?.message ?: ""
                                continue
                            }
                            val hit = res.getOrNull()?.lines()
                                ?.map { it.trim() }
                                ?.firstOrNull { it.startsWith("/") }
                            if (hit != null) {
                                path = hit
                                break
                            }
                        }
                    }
                }
                if (path.isBlank()) {
                    val line = if (searchError.isNotBlank()) searchError
                    else "Kaun si file analyse karun? CSV file ka naam ya poora path bolo (jaise /sdcard/Download/sales.csv)."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "ANALYSE_DATA -> no file (named none, found none)")
                } else if (!path.lowercase().endsWith(".csv") &&
                    !path.lowercase().endsWith(".tsv") &&
                    !path.lowercase().endsWith(".txt")
                ) {
                    val line = "Ye file CSV nahi lagti ('$path') — sirf .csv/.tsv files analyse karta hun."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "ANALYSE_DATA('$path') -> not a CSV")
                } else {
                    val raw = FileToolRunner.readRaw(path)
                    if (raw.isFailure) {
                        val line = raw.exceptionOrNull()?.message ?: "File padhi nahi gayi."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "ANALYSE_DATA('$path') -> ${line.take(120)}")
                    } else {
                        val summary = CsvPolicy.parse(raw.getOrThrow(), question)
                        val fileName = path.substringAfterLast("/")
                        val line = if (summary == null) {
                            "'$fileName' me analyse karne layak CSV data nahi mila — header + kam se kam 2 columns aur numeric values chahiye."
                        } else {
                            CsvPolicy.formatSummary(summary, fileName)
                        }
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(
                            summary != null,
                            "ANALYSE_DATA('$path') -> ${if (summary == null) "not a usable sheet" else "${summary.rowCount} rows, ${summary.numericColumns.size} numeric cols"}"
                        )
                    }
                }
            }

            // 1.48.0 (P2, N10 contacts-relationships): the
            // cat-contacts-relationships executor. LOOKUP reads a
            // number and NEVER dials (CALL is the separate,
            // confirmed action, SL-5); BIRTHDAYS reads the
            // contacts provider's birthday events (no birthday on
            // file = "save nahi hai", never an invented date);
            // NOTE_SAVE/NOTE_READ touch only the local prefs note
            // store. READ_CONTACTS is already asked at launch
            // (MainActivity) — a missing grant fails honestly.
            "CONTACTS" -> {
                val prefs = JarvisPreferences(context)
                val query = ContactsPolicy.parseQuery(d.skillArgs.ifBlank { d.text })
                when (query.kind) {
                    ContactsPolicy.Kind.NOTE_SAVE -> {
                        val notes = ContactsPolicy.decodeNotes(prefs.contactNotesJson)
                            .toMutableMap()
                        notes[query.name.lowercase()] = query.note
                        prefs.contactNotesJson = ContactsPolicy.encodeNotes(notes)
                        val line = "Note save kar diya — ${query.name}: ${query.note}."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "CONTACTS(note-save '${query.name}') -> $line")
                    }
                    ContactsPolicy.Kind.NOTE_READ -> {
                        val note = ContactsPolicy.noteFor(
                            ContactsPolicy.decodeNotes(prefs.contactNotesJson), query.name
                        )
                        val line = if (note != null) "${query.name} ke liye note: $note."
                        else "${query.name} ke liye koi note save nahi hai."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "CONTACTS(note-read '${query.name}') -> ${if (note == null) "none" else "found"}")
                    }
                    ContactsPolicy.Kind.LOOKUP -> {
                        if (query.name.isBlank()) {
                            val line = "Kiska number chahiye? Naam bolo."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "CONTACTS(lookup) -> no name")
                        } else {
                            val (number, error) = CallDialer.lookupContactNumber(context, query.name)
                            val line = when {
                                number != null -> "${query.name} ka number: $number."
                                error == "contact_ambiguous" -> "'${query.name}' naam ke ek se zyada contacts hain — poora naam bolo."
                                error == "permission_denied" -> "Contacts padhne ke liye permission chahiye — Settings se Contacts allow karo, phir dobara poochho."
                                else -> "'${query.name}' naam ka contact nahi mila."
                            }
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(number != null, "CONTACTS(lookup '${query.name}') -> ${error ?: number}")
                        }
                    }
                    ContactsPolicy.Kind.BIRTHDAYS -> {
                        if (!ContactsReader.hasContactsPermission(context)) {
                            val line = "Birthdays dekhne ke liye Contacts permission chahiye — Settings se Contacts allow karo, phir dobara poochho."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "CONTACTS(birthdays) -> permission not granted")
                        } else {
                            val birthdays = withContext(Dispatchers.IO) {
                                ContactsReader.readBirthdays(context)
                            }
                            val list = ContactsPolicy.upcoming(
                                birthdays, query.days, System.currentTimeMillis(), query.name
                            )
                            val line = ContactsPolicy.formatUpcoming(list, query.days, query.name)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "CONTACTS(birthdays ${query.days}d) -> ${list.size} found")
                        }
                    }
                }
            }
            // 1.49.0 (P3, N11 package-tracking): the
            // cat-package-tracking executor. AWB resolution:
            // skillArgs/text (EXECUTE_SKILL copies skillArgs into
            // text) → stored parcel → shipment-SMS scan. The
            // status is ALWAYS the last shipment SMS — the model
            // has no inbox tool, so a playbook-only tracking skill
            // could only hallucinate. No carrier API in v1 (keys/
            // accounts needed) — live status means opening the
            // carrier's tracking page, only when the user asks.
            // SMS permission mirrors UPI_HELPER: asked once, then
            // the turn fails honestly until granted.
            "PACKAGE_TRACKING" -> {
                val store = PackageStore(context)
                val input = (d.skillArgs.ifBlank { d.text }).trim()
                val awb = PackageTrackingPolicy.extractAwb(input)
                val lower = input.lowercase()
                if (awb != null) {
                    val (carrier, confidence) = PackageTrackingPolicy.detectCarrier(awb)!!
                    val stored = store.load().firstOrNull { it.awb == awb }
                    if (stored != null) {
                        val line = PackageTrackingPolicy.formatParcel(
                            stored.awb, stored.carrierName, stored.status, stored.mediumConfidence
                        )
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "PACKAGE_TRACKING('$awb') -> ${stored.status}")
                    } else {
                        store.upsert(
                            PackageStore.TrackedParcel(
                                awb = awb,
                                carrierId = carrier.id,
                                carrierName = carrier.name,
                                mediumConfidence = confidence == PackageTrackingPolicy.Confidence.MEDIUM,
                                status = PackageTrackingPolicy.ParcelStatus.UNKNOWN,
                                statusText = "",
                                lastSeenMs = System.currentTimeMillis(),
                                source = "manual"
                            )
                        )
                        val maybe = if (confidence == PackageTrackingPolicy.Confidence.MEDIUM) " lag raha hai" else ""
                        val line = "AWB $awb (${carrier.name}$maybe) note kar liya — abhi tak iska koi shipment SMS nahi mila. Jaise hi SMS aayega, status bata dunga. Live status ke liye ${carrier.name} ki tracking page kholni ho to bolo."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "PACKAGE_TRACKING('$awb') -> noted, no SMS yet")
                    }
                } else if (lower.contains("list") || lower.contains("dikhao") || lower.contains("sab")) {
                    val parcels = store.load()
                    if (parcels.isEmpty()) {
                        val line = "Abhi koi parcel track nahi ho raha — AWB bolo ya shipment SMS ka intezaar karo."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "PACKAGE_TRACKING(list) -> none tracked")
                    } else {
                        val lines = parcels.take(10).joinToString("\n") {
                            PackageTrackingPolicy.formatParcel(it.awb, it.carrierName, it.status, it.mediumConfidence)
                        }
                        val extra = if (parcels.size > 10) "\n...aur ${parcels.size - 10} parcel." else ""
                        val line = "Tumhare parcel:\n$lines$extra"
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "PACKAGE_TRACKING(list) -> ${parcels.size} parcels")
                    }
                } else {
                    if (!UpiSmsReader.hasSmsPermission(context)) {
                        JarvisStateRepository.requestPermission(
                            JarvisStateRepository.PermissionKind.SMS
                        )
                        val line = "Parcel track karne ke liye SMS permission chahiye — upar permission maangi hai, allow karo to dobara poochho."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "PACKAGE_TRACKING(scan) -> permission not granted, asked once")
                    } else {
                        val now = System.currentTimeMillis()
                        val hits = withContext(Dispatchers.IO) {
                            UpiSmsReader.readSmsRows(context, now - 90L * 24 * 60 * 60 * 1000, now, 2000)
                                .flatMap { (body, date, sender) ->
                                    PackageTrackingPolicy.parseShipmentSms(body, date, sender)
                                }
                        }
                        for (hit in hits) {
                            store.upsert(
                                PackageStore.TrackedParcel(
                                    awb = hit.awb,
                                    carrierId = hit.carrier.id,
                                    carrierName = hit.carrier.name,
                                    mediumConfidence = hit.confidence == PackageTrackingPolicy.Confidence.MEDIUM,
                                    status = hit.status,
                                    statusText = hit.statusText,
                                    lastSeenMs = hit.smsDateMs,
                                    source = "sms"
                                )
                            )
                        }
                        val parcels = store.load()
                        if (parcels.isEmpty()) {
                            val line = "Pichle 90 din me koi shipment SMS nahi mila — koi parcel track nahi ho raha. AWB bolo to use note kar lunga."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "PACKAGE_TRACKING(scan) -> no shipment SMS in 90d")
                        } else {
                            val lines = parcels.take(10).joinToString("\n") {
                                PackageTrackingPolicy.formatParcel(it.awb, it.carrierName, it.status, it.mediumConfidence)
                            }
                            val extra = if (parcels.size > 10) "\n...aur ${parcels.size - 10} parcel." else ""
                            val line = "Tumhare parcel (shipment SMS se):\n$lines$extra"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "PACKAGE_TRACKING(scan) -> ${hits.size} SMS hits, ${parcels.size} parcels")
                        }
                    }
                }
            }

            // Common-services top slice: COMMON_SERVICE — the
            // deterministic ServicePattern executor (train/PNR,
            // parcel, vehicle, bills, prices, cricket, currency,
            // AQI, everyday tools). Intent + entities are
            // extracted in code from the user's words; the
            // executor posts one structured card (source +
            // checked-at) and parks at login/OTP/captcha/payment.
            // Browser work rides executeBrowserLoad (background
            // tab, grounded search, captcha human-assist).
            "COMMON_SERVICE" -> {
                val executor = CommonServiceExecutor(
                    context = context,
                    browserLoad = { url, speakSummary, question ->
                        executeBrowserLoad(url, speakSummary, question)
                    },
                    postChat = { line ->
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                    }
                )
                val outcome = executor.run(d.skillArgs.ifBlank { d.text })
                ActionResult(outcome.ok, outcome.detail)
            }

            // 1.95.0 (vc160): SCRAPE deterministic engine.
            "SCRAPE" -> {
                val executor = ScrapeExecutor1950(
                    context = context,
                    postChat = { line ->
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                    }
                )
                val words = d.skillArgs.ifBlank { d.text }
                val outcome = executor.run(
                    if (d.browserUrl.isNotBlank() &&
                        !words.contains(d.browserUrl))
                        "$words ${d.browserUrl}" else words
                )
                ActionResult(outcome.ok, outcome.detail)
            }

            // 1.49.0 (P3, N12 podcasts-audiobooks): the
            // cat-podcasts-audiobooks executor. Resume prefers a
            // PAUSED active session (true resume, position kept);
            // otherwise the last podcast re-opens by name; play
            // by name uses the platform media-search intent (the
            // user's own podcast app / YouTube Music handles it).
            // Transport (pause/next/previous) tries MediaSession
            // first, Accessibility media keys second — the same
            // ladder as MEDIA_CONTROL. Never claims playback when
            // no app opened.
            "PODCAST_PLAY" -> {
                val transport = d.text.trim().uppercase()
                val parsed = when (transport) {
                    "PAUSE" -> PodcastPolicy.ParsedCommand(PodcastPolicy.PodcastCommand.PAUSE)
                    "NEXT" -> PodcastPolicy.ParsedCommand(PodcastPolicy.PodcastCommand.NEXT)
                    "PREVIOUS", "PREV" -> PodcastPolicy.ParsedCommand(PodcastPolicy.PodcastCommand.PREVIOUS)
                    "WHAT_IS_PLAYING" -> PodcastPolicy.ParsedCommand(PodcastPolicy.PodcastCommand.WHAT_IS_PLAYING)
                    else -> PodcastPolicy.parse(d.skillArgs.ifBlank { d.text })
                }
                when (parsed.command) {
                    PodcastPolicy.PodcastCommand.RESUME -> {
                        val np = MediaSessionControl.nowPlaying(context)
                        if (np != null && !np.isPlaying) {
                            val ok = MediaSessionControl.transport(context, "PLAY")
                            if (ok) {
                                val who = if (np.artist.isNotBlank()) " — ${np.artist}" else ""
                                val line = "Podcast dobara chala diya: ${np.title}$who"
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(true, "PODCAST_PLAY(resume) -> ${np.title}")
                            } else {
                                ActionResult(false, "PODCAST_PLAY(resume) -> session would not play")
                            }
                        } else if (np != null && np.isPlaying) {
                            val who = if (np.artist.isNotBlank()) " — ${np.artist}" else ""
                            val line = "Podcast pehle se hi baj raha hai: ${np.title}$who"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "PODCAST_PLAY(resume) -> already playing")
                        } else {
                            val last = prefs.lastPodcastQuery.trim()
                            if (last.isBlank()) {
                                val line = "Koi ruka hua podcast nahi mila — kaunsa podcast bajau, naam bolo."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "PODCAST_PLAY(resume) -> nothing to resume")
                            } else {
                                val launched = MediaSessionControl.playQuery(context, last)
                                if (launched) {
                                    val line = "'$last' podcast dobara khol diya."
                                    JarvisStateRepository.addChatMessage("Jarvis", line)
                                    persistChat()
                                    ActionResult(true, "PODCAST_PLAY(resume) -> reopened '$last'")
                                } else {
                                    val line = "'$last' kholne ke liye phone me koi podcast/music app nahi mili."
                                    JarvisStateRepository.addChatMessage("Jarvis", line)
                                    persistChat()
                                    ActionResult(false, "PODCAST_PLAY(resume) -> no app handles the search")
                                }
                            }
                        }
                    }
                    PodcastPolicy.PodcastCommand.PLAY_SHOW -> {
                        val query = parsed.query
                        val launched = MediaSessionControl.playQuery(context, query)
                        if (launched) {
                            if (PodcastPolicy.isRememberableQuery(query)) prefs.lastPodcastQuery = query
                            val line = "'$query' podcast khol diya — tumhara podcast app chalega."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "PODCAST_PLAY('$query') -> podcast app search opened")
                        } else {
                            val line = "'$query' bajane ke liye phone me koi podcast/music app nahi mili."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "PODCAST_PLAY('$query') -> no app handles the search")
                        }
                    }
                    PodcastPolicy.PodcastCommand.WHAT_IS_PLAYING -> {
                        val np = MediaSessionControl.nowPlaying(context)
                        if (np == null) {
                            val line = "Abhi kuch baj nahi raha hai."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "PODCAST_PLAY(WHAT_IS_PLAYING) -> nothing playing")
                        } else {
                            val who = if (np.artist.isNotBlank()) " — ${np.artist}" else ""
                            val state = if (np.isPlaying) "baj raha hai" else "ruka hua hai"
                            val line = "Abhi $state: ${np.title}$who"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "PODCAST_PLAY(WHAT_IS_PLAYING) -> ${np.title}$who ($state)")
                        }
                    }
                    else -> {
                        val cmd = when (parsed.command) {
                            PodcastPolicy.PodcastCommand.PAUSE -> "PAUSE"
                            PodcastPolicy.PodcastCommand.NEXT -> "NEXT"
                            else -> "PREVIOUS"
                        }
                        val viaSession = MediaSessionControl.transport(context, cmd)
                        if (viaSession) {
                            ActionResult(true, "PODCAST_PLAY($cmd) -> via MediaSession")
                        } else {
                            val ok = acc?.controlMediaPlayback(cmd) ?: false
                            ActionResult(ok, "PODCAST_PLAY($cmd) -> via Accessibility keys success=$ok")
                        }
                    }
                }
            }
            // 1.52.0 (Automation + Flow→post): the AUTOMATION
            // planner action manages the durable Automation
            // entity (create / list / enable / disable / delete
            // / run). Creation goes through AutomationScheduler
            // (validate → insert → schedule the firing alarm);
            // a delete is gated by the sensitive-confirm (the
            // gate asks first — SL-2); a run launches the
            // automation and returns at once (the run itself is
            // async, like a firing). The Flow→post chain kind is
            // chosen when the decision carries a video prompt +
            // platforms instead of a free-text command.
            "AUTOMATION" -> {
                val op = d.automationOp.lowercase()
                when (op) {
                    "list" -> {
                        val automations = AutomationStore.list(context)
                        val line = if (automations.isEmpty()) {
                            "Koi automation nahi hai — 'har subah 8 baje ye karo' bolo to pehli ban jayegi."
                        } else {
                            val nowMs = System.currentTimeMillis()
                            "Automations (${automations.size}):\n" +
                                automations.joinToString("\n") { AutomationStore.describe(it, nowMs) }
                        }
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "AUTOMATION(list) -> ${AutomationStore.list(context).size} automations")
                    }
                    "create" -> {
                        val kind = if (d.videoPrompt.isNotBlank()) {
                            AutomationStore.AutomationKind.FLOW_POST
                        } else {
                            AutomationStore.AutomationKind.COMMAND
                        }
                        val platforms = SocialPostPolicy.parsePlatforms(d.postPlatforms) ?: emptyList()
                        val draft = AutomationStore.Draft(
                            name = d.automationName,
                            kind = kind,
                            scheduleRaw = d.automationSchedule,
                            command = d.automationCommand,
                            videoPrompt = d.videoPrompt,
                            videoDurationSec = d.videoDurationSec,
                            platforms = platforms,
                            caption = d.postCaption
                        )
                        when (val result = AutomationScheduler.create(context, draft)) {
                            is AutomationScheduler.ScheduleResult.Ok -> {
                                val a = result.automation
                                val next = AutomationStore.nextRunMs(a, System.currentTimeMillis())
                                    ?.let { "Agla run: ${AutomationStore.formatTime(it)}" } ?: ""
                                val what = if (kind == AutomationStore.AutomationKind.FLOW_POST) {
                                    "Flow video (${a.videoDurationSec}s) → ${a.platforms.joinToString(", ")}. " +
                                        FlowVideoPolicy.creditsLine()
                                } else {
                                    a.command.take(80)
                                }
                                val line = "Automation ban gayi — ${a.name} (${a.scheduleRaw}). $what $next"
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(true, "AUTOMATION(create '${a.name}') -> scheduled")
                            }
                            is AutomationScheduler.ScheduleResult.Err -> {
                                JarvisStateRepository.addChatMessage("Jarvis", result.message)
                                persistChat()
                                ActionResult(false, "AUTOMATION(create) -> ${result.message}")
                            }
                        }
                    }
                    "enable", "disable" -> {
                        when (val found = AutomationStore.resolveByName(AutomationStore.list(context), d.automationName)) {
                            is AutomationStore.NameResolution.Found -> {
                                val enable = op == "enable"
                                when (val result = AutomationScheduler.setEnabled(context, found.automation.id, enable)) {
                                    is AutomationScheduler.ScheduleResult.Ok -> {
                                        val line = if (enable) {
                                            "${found.automation.name} chalu ho gayi."
                                        } else {
                                            "${found.automation.name} band ho gayi — ab nahi chalegi."
                                        }
                                        JarvisStateRepository.addChatMessage("Jarvis", line)
                                        persistChat()
                                        ActionResult(true, "AUTOMATION($op '${found.automation.name}') -> ok")
                                    }
                                    is AutomationScheduler.ScheduleResult.Err -> {
                                        JarvisStateRepository.addChatMessage("Jarvis", result.message)
                                        persistChat()
                                        ActionResult(false, "AUTOMATION($op) -> ${result.message}")
                                    }
                                }
                            }
                            is AutomationStore.NameResolution.Ambiguous -> {
                                val names = found.matches.joinToString(", ") { it.name }
                                val line = "Is naam se kai automations hain ($names) — poora naam bolo."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION($op) -> ambiguous name")
                            }
                            is AutomationStore.NameResolution.NotFound -> {
                                val line = "Is naam ki koi automation nahi hai — Automation tab me list dekho."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION($op) -> not found")
                            }
                        }
                    }
                    "delete" -> {
                        when (val found = AutomationStore.resolveByName(AutomationStore.list(context), d.automationName)) {
                            is AutomationStore.NameResolution.Found -> {
                                val ok = AutomationScheduler.delete(context, found.automation.id)
                                val line = if (ok) {
                                    "${found.automation.name} hata di — iska schedule bhi band ho gaya."
                                } else {
                                    "${found.automation.name} hatayi nahi ja saki."
                                }
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(ok, "AUTOMATION(delete '${found.automation.name}') -> $ok")
                            }
                            is AutomationStore.NameResolution.Ambiguous -> {
                                val names = found.matches.joinToString(", ") { it.name }
                                val line = "Is naam se kai automations hain ($names) — poora naam bolo."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION(delete) -> ambiguous name")
                            }
                            is AutomationStore.NameResolution.NotFound -> {
                                val line = "Is naam ki koi automation nahi hai — Automation tab me list dekho."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION(delete) -> not found")
                            }
                        }
                    }
                    "run" -> {
                        when (val found = AutomationStore.resolveByName(AutomationStore.list(context), d.automationName)) {
                            is AutomationStore.NameResolution.Found -> {
                                scope.launch { runAutomation(found.automation.id) }
                                val line = "${found.automation.name} abhi chala raha hoon."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(true, "AUTOMATION(run '${found.automation.name}') -> started")
                            }
                            is AutomationStore.NameResolution.Ambiguous -> {
                                val names = found.matches.joinToString(", ") { it.name }
                                val line = "Is naam se kai automations hain ($names) — poora naam bolo."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION(run) -> ambiguous name")
                            }
                            is AutomationStore.NameResolution.NotFound -> {
                                val line = "Is naam ki koi automation nahi hai — Automation tab me list dekho."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "AUTOMATION(run) -> not found")
                            }
                        }
                    }
                    else -> ActionResult(false, "AUTOMATION -> unknown op '$op'")
                }
            }

            // 1.52.0 (Automation + Flow→post): FLOW_VIDEO —
            // generate one clip with Google Flow / Veo in the
            // browser. The session gate runs first (no session
            // = honest "login karo", never an invented login —
            // the 1.51.0 vault auto-login is the fix path).
            // The browser driver generates + downloads; this
            // branch only names the file it found. Generation
            // spends the user's Flow credits (metered, not a
            // payment) — the chat line says so.
            "FLOW_VIDEO" -> {
                // 2.0.5: video Brain Flow lane pehle (login mode);
                // fail par purana browser Flow fallback.
                val brainVideo = if (BrainRouting.laneFor(
                        BrainWork.VIDEO, prefs.brainEnabled,
                        prefs.provider == AiProvider.BRAIN,
                        prefs.apiKey.isNotBlank()
                    ) == BrainLane.BRAIN
                ) JarvisBrain.adapter(prefs).run(BrainWork.VIDEO, d.videoPrompt,
                        onProgress = { line ->
                            JarvisStateRepository.setHudSubagentLine(line.take(90))
                        }) else null
                if (brainVideo is BrainOutcome.Success && brainVideo.files.isNotEmpty()) {
                    // Asal file aaye tabhi "ban gayi" (G-7); sab media batao.
                    // 2.0.7: gallery save+show bhi (Movies/Jarvis).
                    val names = brainVideo.files.map {
                        it.fileName.ifBlank { it.localPath } }
                    val gallery = BrainMediaSaver.saveAll(context, brainVideo.files)
                    val line = BrainMediaPolicy.mediaLine(
                        BrainWork.VIDEO, names, gallery,
                        brainVideo.countMismatch) + " " +
                        FlowVideoPolicy.creditsLine()
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(true, "FLOW_VIDEO -> brain $names")
                } else if (brainVideo != null) {
                    // G-10 dugna credit rok: Brain lane chala to purana
                    // browser video NAHI banega (timeout/human/kill/quota
                    // kuch bhi — generation chal raha ho sakta hai).
                    val line = when (brainVideo) {
                        is BrainOutcome.Failure -> {
                            if (brainVideo.code in setOf(
                                    "human_required", "login_chahiye", "login_required")) {
                                PendingBrainTask.save(BrainWork.VIDEO, d.videoPrompt)
                            }
                            brainVideo.line
                        }
                        is BrainOutcome.Success ->
                            brainVideo.text.ifBlank {
                                "Video ki file nahi aayi bhai — ban gayi ka daava nahi karunga."
                            }
                    }
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "FLOW_VIDEO -> brain fail, browser fallback band (dugna credit rok)")
                } else {
                // Brain lane OFF hai tabhi purana browser rasta.
                val flowSession = ensureAutomationSession(
                    FlowVideoPolicy.FLOW_HOST_URL, "Flow video banana"
                )
                if (!flowSession.alive) {
                    val line = FlowVideoPolicy.sessionMissingLine()
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(
                        false,
                        "FLOW_VIDEO -> no Flow session (vault try: ${flowSession.outcome})"
                    )
                } else {
                    val videoFile = generateFlowVideo(d.videoPrompt, d.videoDurationSec, emptyList())
                    if (videoFile == null) {
                        ActionResult(false, "FLOW_VIDEO -> generation/download failed")
                    } else {
                        val line = "Video ban gayi — ${videoFile.name} (Downloads/Jarvis). " +
                            FlowVideoPolicy.creditsLine()
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "FLOW_VIDEO -> ${videoFile.name}")
                    }
                }
                }
            }

            // 1.52.0 (Automation + Flow→post): POST_SOCIAL —
            // post a video file to Instagram / YouTube /
            // Facebook via each platform's web upload flow.
            // The sensitive gate already asked (SL-13) before
            // this branch runs — unless every platform has a
            // durable 'Allow all time' grant. Each platform is
            // session-checked on its own; one platform failing
            // never blocks the others.
            "POST_SOCIAL" -> {
                val platforms = SocialPostPolicy.parsePlatforms(d.postPlatforms) ?: emptyList()
                val validation = SocialPostPolicy.validatePost(platforms, d.filePath, d.postCaption)
                if (validation != null) {
                    JarvisStateRepository.addChatMessage("Jarvis", validation)
                    persistChat()
                    ActionResult(false, "POST_SOCIAL -> $validation")
                } else {
                    val videoFile = File(d.filePath)
                    if (!videoFile.isFile) {
                        val line = "Video file nahi mili — ${d.filePath} check karo."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "POST_SOCIAL -> video file missing")
                    } else {
                        val ok = postVideoToPlatforms(videoFile, platforms, d.postCaption)
                        val names = platforms.joinToString(", ") { SocialPostPolicy.displayName(it) }
                        val line = if (ok) "Post ho gayi — $names." else
                            "Post poori nahi hui — jo platform reh gaya, wo chat me hai."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(ok, "POST_SOCIAL($names) -> $ok")
                    }
                }
            }

            // 1.36.10 (audit 0031 §3 gap #8): UPI_HELPER — the
            // cat-upi-helper executor. Spending reads the user's
            // bank SMS on-device (bodies never logged); pay opens
            // a UPI link in the user's own UPI app and stops —
            // Jarvis never completes a payment, never enters a
            // PIN, never claims success. The pay branch runs only
            // after the gate's voice confirmation (payee + amount).
            "UPI_HELPER" -> {
                val now = System.currentTimeMillis()
                val upiAction = d.upiAction.uppercase()
                if (upiAction == "PAY") {
                    val amountText = if (d.upiAmount % 1.0 == 0.0) d.upiAmount.toInt().toString()
                        else "%.2f".format(d.upiAmount)
                    val link = UpiPaymentPolicy.buildUpiLink(d.upiPayee, d.upiAmount)
                    if (link == null) {
                        val line = "UPI ID ya amount theek nahi laga — '${d.upiPayee.take(40)}' ko ₹$amountText bhejne ke liye sahi UPI ID do."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "UPI_HELPER(pay) -> invalid payee/amount")
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                        val line = "UPI app khol diya — ${d.upiPayee} ko ₹$amountText bhejne ke liye wahan confirm karo. Jarvis payment poora nahi karta, PIN nahi daalta."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "UPI_HELPER(pay ${d.upiPayee} ₹$amountText) -> intent launched")
                    }
                } else {
                    if (!UpiSmsReader.hasSmsPermission(context)) {
                        JarvisStateRepository.requestPermission(
                            JarvisStateRepository.PermissionKind.SMS
                        )
                        val line = "Bank SMS padhne ke liye SMS permission chahiye — upar permission maangi hai, allow karo to dobara poochho."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "UPI_HELPER(spending) -> permission not granted, asked once")
                    } else {
                        val period = d.upiPeriod.lowercase()
                        // "month" is 30 days back; today/week reuse
                        // the health policy's day-start ranges.
                        val range = if (period == "month") {
                            HealthReadPolicy.DayRange(now - 30L * 24 * 60 * 60 * 1000, now)
                        } else {
                            HealthReadPolicy.periodRange(period, now)
                        }
                        val entries = withContext(Dispatchers.IO) {
                            UpiSmsReader.readSmsRows(context, range.startMs, range.endMs)
                                .mapNotNull { (body, date, sender) ->
                                    UpiSmsPolicy.parseSms(body, date, sender)
                                }
                        }
                        val line = UpiSmsPolicy.formatSummary(
                            UpiSmsPolicy.summarize(entries), period
                        )
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "UPI_HELPER(spending/$period) -> $line")
                    }
                }
            }

            // 1.36.10 (audit 0031 §3 gap #7): CHAT_EXPORT — the
            // chat export as an agent skill. The 1.35.0 export is
            // UI-only; this gathers the exact same turns the
            // Command tab export gathers (sections + live turns
            // with blank-sectionId → first-section rule +
            // archive + MemoryIndex summaries), writes the file
            // to JarvisExports, and stages it in the repository
            // so the Command tab export card offers Share/Save.
            // Scope "current" exports only the latest section —
            // archive turns belong to dropped sections, so they
            // are excluded (a current-section export never leaks
            // another section's content).
            "CHAT_EXPORT" -> {
                val now = System.currentTimeMillis()
                val fmt = d.exportFormat.uppercase()
                val scope = d.exportScope.lowercase()
                val sections = JarvisStateRepository.chatSections.value
                val firstId = sections.firstOrNull()?.id ?: ""
                val live = JarvisStateRepository.chatHistory.value.map {
                    ExportTurn(it.sender, it.message, it.tsMs, it.sectionId.ifBlank { firstId })
                }
                val archive = prefs.getChatArchive()
                val currentId = live.lastOrNull()?.sectionId ?: firstId
                // 1.81.0: current-scope export carries only that
                // section's summaries; all-scope carries all.
                val summaries = runCatching {
                    val idx = MemoryIndex(context)
                    val scoped = if (scope == "current") {
                        idx.summariesInSection(currentId)
                    } else idx.summaries()
                    scoped.values.filter { it.isNotBlank() }
                }.getOrDefault(emptyList())
                val scopeId = if (scope == "current") currentId else null
                val liveScoped = if (scope == "current") live.filter { it.sectionId == currentId } else live
                val sectionsScoped = if (scope == "current") sections.filter { it.id == currentId } else sections
                val archiveScoped = if (scope == "current") emptyList() else archive
                // 1.36.11: the extension comes from
                // ChatExportFormat — "Text" stays .txt (Markdown
                // body in a text file, as the Command tab writes
                // it), "Markdown"/"MD" get a real .md file.
                val bytes = when (fmt) {
                    "PDF" -> ChatExportPdf.render(
                        sectionsScoped, liveScoped, archiveScoped, summaries, true, scopeId, now
                    )
                    "JSON" -> ChatExportText.buildJson(
                        sectionsScoped, liveScoped, archiveScoped, now
                    ).toByteArray(Charsets.UTF_8)
                    else -> ChatExportText.buildMarkdown(
                        sectionsScoped, liveScoped, archiveScoped, summaries, true, scopeId, now
                    ).toByteArray(Charsets.UTF_8)
                }
                val ext = ChatExportFormat.extension(fmt)
                val base = ChatExportText.fileNameBase(now)
                val file = runCatching {
                    val dir = File(context.getExternalFilesDir(null), "JarvisExports").apply { mkdirs() }
                    File(dir, "$base.$ext").apply { writeBytes(bytes) }
                }.getOrNull()
                if (file == null) {
                    val line = "Export nahi bana — storage me likh nahi paya."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "CHAT_EXPORT($fmt/$scope) -> write failed")
                } else {
                    JarvisStateRepository.setPendingAgentExport(
                        JarvisStateRepository.AgentExport(file.absolutePath, file.name)
                    )
                    val line = "Export taiyaar hai: ${file.name} (${bytes.size / 1024} KB). Command tab se Share ya Save karo."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(true, "CHAT_EXPORT($fmt/$scope) -> ${file.name}")
                }
            }

            // 1.42.0 (Skills P1 — N5 routines): create / list /
            // run / stop / delete a user routine. A create
            // confirms the name, trigger and command with the
            // user first (askUserVoice), then arms the trigger
            // via RoutineScheduler. A routine stores the user's
            // own words; firing replays them through the normal
            // chain (runRoutine) — every gate applies at run
            // time, so a payment / OTP / captcha step asks then
            // instead of completing silently.
            "ROUTINE" -> {
                val now = System.currentTimeMillis()
                val op = d.routineOp.uppercase()
                when (op) {
                    "LIST" -> {
                        val routines = RoutineStore.load(context)
                        val line = if (routines.isEmpty()) {
                            "Koi routine nahi bani hai — 'roz subah 7 baje weather batao' jaise routine banao to main yaad rakhunga."
                        } else {
                            "Routines:\n" + routines.joinToString("\n") { RoutineStore.listLine(it) }
                        }
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "ROUTINE(list) -> ${routines.size} routines")
                    }
                    "RUN" -> {
                        val routine = findRoutineByName(d.routineName)
                        if (routine == null) {
                            val line = "'${d.routineName.take(60)}' naam ki koi routine nahi mili."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "ROUTINE(run) -> not found")
                        } else {
                            runRoutine(routine.id)
                            ActionResult(true, "ROUTINE(run '${routine.name}') -> fired")
                        }
                    }
                    "STOP" -> {
                        val routine = findRoutineByName(d.routineName)
                        if (routine == null) {
                            val line = "'${d.routineName.take(60)}' naam ki koi routine nahi mili."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "ROUTINE(stop) -> not found")
                        } else {
                            RoutineScheduler.disarm(context, routine)
                            val routines = RoutineStore.load(context).map {
                                if (it.id == routine.id) it.copy(enabled = false) else it
                            }
                            RoutineStore.save(context, routines)
                            val line = "Routine '${routine.name}' band kar di — ab nahi chalegi. Dobara chalani ho to 'run karo' bolo."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "ROUTINE(stop '${routine.name}') -> disabled")
                        }
                    }
                    "DELETE" -> {
                        val routine = findRoutineByName(d.routineName)
                        if (routine == null) {
                            val line = "'${d.routineName.take(60)}' naam ki koi routine nahi mili."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "ROUTINE(delete) -> not found")
                        } else {
                            RoutineScheduler.disarm(context, routine)
                            RoutineStore.save(context, RoutineStore.load(context).filterNot { it.id == routine.id })
                            val line = "Routine '${routine.name}' delete kar di."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "ROUTINE(delete '${routine.name}') -> deleted")
                        }
                    }
                    else -> { // CREATE
                        val command = d.text.trim()
                        val offset = RoutineStore.deviceTzOffsetMinutes(now)
                        val error = RoutineStore.validateCreate(d.routineName, d.routineTrigger, command, now, offset)
                        if (error != null) {
                            JarvisStateRepository.addChatMessage("Jarvis", error)
                            persistChat()
                            ActionResult(false, "ROUTINE(create) -> $error")
                        } else {
                            val parsed = RoutineStore.parseTrigger(d.routineTrigger, now, offset)!!
                            // LOCATION "home": resolve the saved
                            // address now (creation fails honestly
                            // when there is no address or the
                            // geocoder finds nothing).
                            var lat = parsed.location?.latitude
                            var lng = parsed.location?.longitude
                            if (parsed.kind == RoutineStore.TriggerKind.LOCATION && parsed.location?.isHome == true) {
                                val address = prefs.addressName
                                if (address.isBlank()) {
                                    val line = "Ghar ki location ke liye pehle apna address save karo (Settings me), ya coordinates do — jaise 'location 25.6,85.1 200 enter'."
                                    JarvisStateRepository.addChatMessage("Jarvis", line)
                                    persistChat()
                                    ActionResult(false, "ROUTINE(create) -> home address not saved")
                                } else {
                                    val resolved = geocodeAddress(address)
                                    if (resolved == null) {
                                        val line = "'$address' map par nahi mila — address dobara do ya coordinates do."
                                        JarvisStateRepository.addChatMessage("Jarvis", line)
                                        persistChat()
                                        ActionResult(false, "ROUTINE(create) -> home geocode failed")
                                    } else {
                                        lat = resolved.first
                                        lng = resolved.second
                                        createRoutineAfterConfirm(d, parsed, lat, lng, command, now)
                                    }
                                }
                            } else {
                                createRoutineAfterConfirm(d, parsed, lat, lng, command, now)
                            }
                        }
                    }
                }
            }

            // 1.42.0 (Skills P1 — N3 navigation): open Google
            // Maps with the route to a place. Maps app when it is
            // installed (the google.navigation intent, or the Maps
            // dir URL for transit); else the OpenStreetMap
            // directions page in the system browser. Jarvis never
            // invents an ETA — Maps shows it.
            "NAVIGATE_MAPS" -> {
                val destination = d.navDestination.trim()
                val mode = NavigationPolicy.normalizeMode(
                    d.navMode.ifBlank { prefs.navigationDefaultMode }
                )
                if (!NavigationPolicy.isValidDestination(destination)) {
                    val line = "Kahan ka rasta chahiye? Jagah ka naam do — jaise 'Patna Junction'."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "NAVIGATE_MAPS -> destination blank/invalid")
                } else {
                    val mapsInstalled = runCatching {
                        context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps") != null
                    }.getOrDefault(false)
                    val target = NavigationPolicy.openTarget(destination, mode, mapsInstalled)
                    val launched = runCatching {
                        val intent = when (target) {
                            is NavigationPolicy.OpenTarget.MapsNavigation ->
                                Intent(Intent.ACTION_VIEW, Uri.parse(target.uri))
                            is NavigationPolicy.OpenTarget.MapsDirections ->
                                Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
                            is NavigationPolicy.OpenTarget.OsmFallback ->
                                Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
                        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                    if (!launched) {
                        val line = "Maps khol nahi paya — '$destination' ka rasta dikhane me fail hua."
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "NAVIGATE_MAPS($destination/$mode) -> launch failed")
                    } else {
                        val line = NavigationPolicy.launchedLine(destination, mode, mapsInstalled)
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(true, "NAVIGATE_MAPS($destination/$mode) -> launched")
                    }
                }
            }

            // 1.42.0 (Skills P1 — N6 image-generation): make an
            // image from a prompt via the tenant's own Gemini key
            // (no new key), save it to the Gallery
            // (Pictures/Jarvis) and name the file in chat.
            // ChatEntry is text-only — there is no inline image
            // bubble in this release (BUILD_NOTES L1).
            "GENERATE_IMAGE" -> {
                val prompt = d.imagePrompt.ifBlank { d.text }.trim()
                // 2.0.5: image Brain lane pehle (Flow/Gemini/ChatGPT
                // choice+mode se); fail par BYOK Gemini key fallback.
                val brainImage = if (BrainRouting.laneFor(
                        BrainWork.IMAGE, prefs.brainEnabled,
                        prefs.provider == AiProvider.BRAIN,
                        prefs.apiKey.isNotBlank()
                    ) == BrainLane.BRAIN
                ) JarvisBrain.adapter(prefs).run(BrainWork.IMAGE, prompt,
                        onProgress = { line ->
                            JarvisStateRepository.setHudSubagentLine(line.take(90))
                        }) else null
                if (brainImage is BrainOutcome.Success && brainImage.files.isNotEmpty()) {
                    // 2.0.7: gallery save+show (Pictures/Jarvis).
                    val names = brainImage.files.map {
                        it.fileName.ifBlank { it.localPath } }
                    val gallery = BrainMediaSaver.saveAll(context, brainImage.files)
                    val line = BrainMediaPolicy.mediaLine(
                        BrainWork.IMAGE, names, gallery,
                        brainImage.countMismatch)
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(true, "GENERATE_IMAGE -> brain $names")
                } else if (brainImage is BrainOutcome.Failure &&
                    brainImage.code in setOf("human_required", "kill_switch")) {
                    // Human/kill par rukho — BYOK dusra try nahi, pending rakho.
                    PendingBrainTask.save(BrainWork.IMAGE, prompt)
                    JarvisStateRepository.addChatMessage("Jarvis", brainImage.line)
                    persistChat()
                    ActionResult(false, "GENERATE_IMAGE -> brain ${brainImage.code}")
                } else if (brainImage is BrainOutcome.Failure && prefs.apiKey.isBlank()) {
                    JarvisStateRepository.addChatMessage("Jarvis", brainImage.line)
                    persistChat()
                    ActionResult(false, "GENERATE_IMAGE -> brain ${brainImage.code}")
                } else {
                val result = ImageGenClient(prefs.apiKey).generate(prompt)
                when (result) {
                    is ImageGenClient.Result.Error -> {
                        JarvisStateRepository.addChatMessage("Jarvis", result.message)
                        persistChat()
                        ActionResult(false, "GENERATE_IMAGE -> ${result.message.take(100)}")
                    }
                    is ImageGenClient.Result.Success -> {
                        val saved = ImageGenClient.saveToGallery(
                            context, result.bytes, result.mimeType, result.fileName
                        )
                        val line = if (saved != null) {
                            "Image ban gayi — Gallery me dekh lo: $saved"
                        } else {
                            "Image ban gayi par Gallery me save nahi ho payi — dobara poochho."
                        }
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(
                            saved != null,
                            "GENERATE_IMAGE -> ${saved ?: "save failed"}"
                        )
                    }
                }
                }
            }

            // 1.42.0 (Skills P1 — N7 translation): on-device
            // translation via ML Kit (offline, free). The target
            // falls back to the saved default ("hi") and the text
            // to the decision's text (the generic executor fills
            // it from skillArgs) when the planner left them blank.
            // A missing language pack is offered as a download,
            // never a guessed translation.
            "TRANSLATE" -> {
                val text = d.translateText.ifBlank { d.text }.trim()
                val source = TranslatePolicy.normalizeTag(d.translateSource.ifBlank { TranslatePolicy.AUTO })
                val target = TranslatePolicy.normalizeTag(
                    d.translateTarget.ifBlank { prefs.translateDefaultTarget }
                )
                if (!TranslatePolicy.isValidText(text)) {
                    val line = "Translate karne wala text do — 500 akshar se kam, jaise 'good morning'."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "TRANSLATE -> text blank/too long")
                } else if (!TranslatePolicy.isValidPair(source, target)) {
                    val line = "Translation samajh nahi aaya — source aur target language sahi do (jaise 'hi' se 'en')."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "TRANSLATE($source->$target) -> invalid pair")
                } else {
                    when (val result = TranslateClient(context).translate(text, source, target)) {
                        is TranslateClient.Result.Ok -> {
                            val line = TranslatePolicy.translatedLine(result.sourceUsed, target, result.translated)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "TRANSLATE(${result.sourceUsed}->$target) -> ok")
                        }
                        is TranslateClient.Result.ModelMissing -> {
                            val line = TranslatePolicy.modelMissingLine(result.target)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "TRANSLATE -> model missing: ${result.target}")
                        }
                        is TranslateClient.Result.Error -> {
                            JarvisStateRepository.addChatMessage("Jarvis", result.message)
                            persistChat()
                            ActionResult(false, "TRANSLATE -> ${result.message.take(100)}")
                        }
                    }
                }
            }

            // 1.42.0 (Skills P1 — N4 smart-home): drive one Home
            // Assistant entity (the thin REST client). DORMANT
            // until the user connects an instance (URL + token) —
            // unconfigured, it says so honestly and never invents
            // a device or a state. A physical change always asks
            // first (the gate's SMART_HOME confirm). Google Home
            // has no REST path here — it goes through the browser
            // ("Google Home kholo" bolo).
            "SMART_HOME" -> {
                val url = prefs.homeAssistantUrl
                val token = AgentSecrets.get(context, AgentSecrets.KEY_HOME_ASSISTANT_TOKEN)
                if (!SmartHomePolicy.isConfigured(url, token)) {
                    val line = SmartHomePolicy.notConfiguredLine()
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    persistChat()
                    ActionResult(false, "SMART_HOME -> not configured")
                } else {
                    val entityQuery = d.smartHomeEntity.trim()
                    val service = SmartHomePolicy.normalizeService(d.smartHomeService)
                    val client = HomeAssistantClient(url, token)
                    val fetched = client.fetchStates()
                    if (fetched is HomeAssistantClient.StatesResult.Error) {
                        JarvisStateRepository.addChatMessage("Jarvis", fetched.message)
                        persistChat()
                        ActionResult(false, "SMART_HOME -> ${fetched.message.take(100)}")
                    } else {
                        val stateList = (fetched as HomeAssistantClient.StatesResult.Ok).states
                        val entityId = SmartHomePolicy.resolveEntity(
                            entityQuery,
                            stateList.map { it.entityId to it.friendlyName }
                        )
                        if (entityId == null) {
                            val line = SmartHomePolicy.unknownDeviceLine(entityQuery)
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "SMART_HOME -> unknown device: $entityQuery")
                        } else {
                            val domain = SmartHomePolicy.domainOf(entityId) ?: ""
                            when (val called = client.callService(domain, service, entityId, d.smartHomeValue)) {
                                is HomeAssistantClient.ServiceResult.Ok -> {
                                    val line = SmartHomePolicy.doneLine(entityId, service, called.state)
                                    JarvisStateRepository.addChatMessage("Jarvis", line)
                                    persistChat()
                                    ActionResult(true, "SMART_HOME($entityId/$service) -> ${called.state}")
                                }
                                is HomeAssistantClient.ServiceResult.Error -> {
                                    JarvisStateRepository.addChatMessage("Jarvis", called.message)
                                    persistChat()
                                    ActionResult(false, "SMART_HOME -> ${called.message.take(100)}")
                                }
                            }
                        }
                    }
                }
            }

            // Cafe 1 (CSC-on-phone): consent-bound case spine.
            // Intake/tracker/park/resume/ack/delete dispatch to
            // CafeEngine; an official portal URL opens in Jarvis's
            // own browser for the fill-assist flow. OTP/captcha/
            // payment/declaration/submit stay the person's step.
            "CAFE" -> {
                val result = CafeEngine.dispatch(
                    context, d.cafeOp, d.cafePerson, d.cafeService, d.cafeArgs
                )
                JarvisStateRepository.addChatMessage("Jarvis", result.lineHinglish)
                persistChat()
                if (result.ok && result.openUrl.isNotBlank()) {
                    if (onShowBrowserPage != null) {
                        onShowBrowserPage?.invoke(result.openUrl)
                    } else {
                        executeBrowserLoad(result.openUrl, speakSummary = false)
                    }
                }
                ActionResult(
                    result.ok,
                    "CAFE(${d.cafeOp}/${d.cafeService}) -> case=${result.caseId} ok=${result.ok}"
                )
            }

            // 1.36.16 (Audit 1 D1/D2/D3 + Audit 3 S3-2/S3-4/S3-5):
            // the generic skill executor, the live-screen read,
            // and the files-on-device actions.
            "EXECUTE_SKILL" -> {
                val result = executeSkillSteps(d, acc)
                // 1.65.0 (§11): record the use for a trial skill —
                // a trial that fails twice in its last 3 uses is
                // archived and leaves the prompt index. Catalog
                // skills have no lifecycle record, so nothing is
                // recorded for them.
                runCatching {
                    val before = SkillLifecycleStore.fromJson(
                        JarvisStore.getSection(JarvisStore.SEC_SKILL_LIFECYCLE) as? String
                    )
                    val after = SkillLifecycleStore.recordUse(before, d.skillId, result.ok)
                    if (after != before) {
                        JarvisStore.setSection(
                            JarvisStore.SEC_SKILL_LIFECYCLE,
                            SkillLifecycleStore.toJson(after)
                        )
                        if (after.isArchived(d.skillId) && !before.isArchived(d.skillId)) {
                            // Samajhdar P4: plain outcome line, no
                            // raw catalog id.
                            val line = "Ek tareeka 2 baar fail hua — use hata diya, ab wo suggest nahi karunga."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                        }
                    }
                }
                result
            }

            // 1.36.18 (Unrestricted U2): LEARN_SKILL — the planner
            // action for learning a capability on demand. The
            // capability is d.skillArgs (the user's words). The
            // DIRECT learn entry (planLearnCapability) researches,
            // installs (asking the user first, U12) and verifies a
            // skill for it, then the loop's next decision round
            // retries the original task with the new skill. The
            // outcome here reports the loop result; the task is
            // NOT marked done by learning alone — the retry must
            // succeed.
            "LEARN_SKILL" -> {
                val capability = d.skillArgs.ifBlank { d.text }.trim()
                if (capability.isBlank()) {
                    ActionResult(false, "LEARN_SKILL -> capability blank")
                } else {
                    // Samajhdar P5: LEARN_SKILL is learn-on-demand
                    // — it bypasses the ≥5-step draft-from-run
                    // gate (handover/replay checks stay for the
                    // draft path). Safety classification inside
                    // planLearnCapability is unchanged (SL-12).
                    val eligibility = SkillLifecycle.checkEligibility(
                        actionVerbs = SkillLifecycle.countActionVerbs(currentRunTrajectory),
                        skippedHandover = SkillLifecycle.hasSkippedHandover(currentRunTrajectory),
                        isReplay = runWasSeeded,
                        userFinishedIt = false,
                        mode = SkillLifecycle.LearnMode.LEARN_ON_DEMAND
                    )
                    if (!eligibility.eligible) {
                        ActionResult(false, "LEARN_SKILL('$capability') -> not eligible: ${eligibility.reason}")
                    } else {
                        val extOutcome = planLearnCapability(capability)
                        when (extOutcome) {
                        is SelfExtensionLoop.LoopOutcome.ExtendedAndVerified -> {
                            // 1.65.0 (§11): a learned skill starts
                            // as a TRIAL — 3 good uses make it
                            // formal, 2 bad of its last 3 archive it.
                            runCatching {
                                val map = SkillLifecycleStore.fromJson(
                                    JarvisStore.getSection(JarvisStore.SEC_SKILL_LIFECYCLE) as? String
                                )
                                JarvisStore.setSection(
                                    JarvisStore.SEC_SKILL_LIFECYCLE,
                                    SkillLifecycleStore.toJson(
                                        SkillLifecycleStore.recordLearned(map, extOutcome.skillId)
                                    )
                                )
                            }
                            ActionResult(true, "LEARN_SKILL('$capability') -> learned + verified as ${extOutcome.skillId} (trial — 3 good uses make it formal); retry the original task")
                        }
                        is SelfExtensionLoop.LoopOutcome.ProposalFiled ->
                            ActionResult(false, "LEARN_SKILL('$capability') -> proposal filed ${extOutcome.proposalId} (needs approval)")
                        is SelfExtensionLoop.LoopOutcome.UserItem ->
                            ActionResult(false, "LEARN_SKILL('$capability') -> ${extOutcome.reason}")
                        is SelfExtensionLoop.LoopOutcome.GiveUp ->
                            ActionResult(false, "LEARN_SKILL('$capability') -> give up: ${extOutcome.reason}")
                        }
                    }
                }
            }

            "SHOW_SCREEN" -> {
                val watcher = liveWatcher()
                if (watcher == null) {
                    // 1.36.18 (Unrestricted U8): no Accessibility
                    // ≠ no screen. Fall back to the ACTIVE browser
                    // tab: BrowserVision screenshots the WebView
                    // without Accessibility, and ScreenOcr reads it
                    // with the SAME OCR + sensitive exclusions as
                    // the watch path. Only a visible browser tab is
                    // covered — a non-browser screen still needs
                    // Accessibility (whole-screen Shizuku screencap
                    // is a later release, not this one).
                    val tabView = JarvisBackgroundBrowser.activeTabDWebView(context)
                    if (tabView == null) {
                        val line = "Screen padhne ke liye Accessibility chahiye — Settings me Jarvis Accessibility ON karo, phir dobara bolo. (Browser tab khula hota to use padh sakta tha.)"
                        JarvisStateRepository.addChatMessage("Jarvis", line)
                        persistChat()
                        ActionResult(false, "SHOW_SCREEN -> Accessibility off, no browser tab")
                    } else {
                        // 1.68.0 (§8.2): the browser-tab capture
                        // already IS a downscaled JPEG
                        // (BrowserVision) — retain those bytes for
                        // the ScreenFrameCard instead of decoding
                        // and discarding them. Published only after
                        // the exclusion + empty checks pass below;
                        // an excluded/empty/failed frame clears
                        // the published frame instead.
                        var retainedJpeg: ByteArray? = null
                        val ocr = withContext(Dispatchers.IO) {
                            runCatching {
                                val jpeg = BrowserVision.capture(tabView) ?: return@runCatching null
                                val bytes = android.util.Base64.decode(jpeg, android.util.Base64.DEFAULT)
                                retainedJpeg = bytes
                                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    ?: return@runCatching null
                                try {
                                    ScreenOcr.recognize(bitmap)
                                } finally {
                                    runCatching { bitmap.recycle() }
                                }
                            }.getOrNull()
                        }
                        when {
                            ocr == null -> {
                                JarvisStateRepository.setScreenFrame(null)
                                val line = "Browser tab padh nahi paya — screenshot nahi mila."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "SHOW_SCREEN -> browser tab capture failed")
                            }
                            ocr.excludedKind != null -> {
                                JarvisStateRepository.setScreenFrame(null)
                                val line = "Ye screen nahi padh sakta — OTP/banking/password wali screen hai."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "SHOW_SCREEN -> excluded (${ocr.excludedKind})")
                            }
                            ocr.text.isBlank() -> {
                                JarvisStateRepository.setScreenFrame(null)
                                val line = "Browser tab khali dikh raha hai — kuch padhne layak nahi mila."
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(false, "SHOW_SCREEN -> empty browser tab")
                            }
                            else -> {
                                // 1.68.0 (§8.2): the publish rule
                                // (ScreenFramePolicy) is the same one
                                // the Accessibility path uses.
                                val jpeg = retainedJpeg
                                val publish = com.jarvis.autonomous.data.ScreenFramePolicy.shouldPublish(
                                    excluded = false,
                                    textBlank = ocr.text.isBlank(),
                                    jpegBytes = jpeg
                                )
                                JarvisStateRepository.setScreenFrame(
                                    if (publish) JarvisStateRepository.ScreenFrame(
                                        jpegBytes = jpeg!!,
                                        atMs = System.currentTimeMillis(),
                                        packageName = "browser",
                                        screenKind = "normal",
                                        source = "Browser tab"
                                    ) else null
                                )
                                val text = ocr.text.take(1000)
                                val tail = if (ocr.text.length > 1000) " …aur ${ocr.text.length - 1000} chars." else ""
                                val line = "Screen par ye dikh raha hai:\n$text$tail"
                                JarvisStateRepository.addChatMessage("Jarvis", line)
                                persistChat()
                                ActionResult(true, "SHOW_SCREEN -> ${ocr.text.length} chars from browser tab (BrowserVision fallback)")
                            }
                        }
                    }
                } else {
                    val frame = withContext(Dispatchers.IO) {
                        // 1.68.0 (§8.2): publish the retained
                        // frame for the ScreenFrameCard.
                        runCatching { watcher.readScreen(publishFrame = true) }.getOrNull()
                    }
                    when {
                        frame == null -> {
                            val line = "Screen padh nahi paya — screenshot nahi mila."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "SHOW_SCREEN -> no frame")
                        }
                        frame.excluded -> {
                            // OTP / banking / password / payment —
                            // the text is EMPTY by design; never
                            // leak it, never guess it.
                            val line = "Ye screen nahi padh sakta — OTP/banking/password wali screen hai."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "SHOW_SCREEN -> excluded (${frame.screenKind})")
                        }
                        frame.text.isBlank() -> {
                            val line = "Screen khali dikh raha hai — kuch padhne layak nahi mila."
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(false, "SHOW_SCREEN -> empty screen")
                        }
                        else -> {
                            sendLiveFrameToHub(frame)
                            val text = frame.text.take(1000)
                            val tail = if (frame.text.length > 1000) " …aur ${frame.text.length - 1000} chars." else ""
                            val line = "Screen par ye dikh raha hai:\n$text$tail"
                            JarvisStateRepository.addChatMessage("Jarvis", line)
                            persistChat()
                            ActionResult(true, "SHOW_SCREEN -> ${frame.text.length} chars from ${frame.packageName}")
                        }
                    }
                }
            }

            "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
            "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK" -> {
                val result = when (d.action) {
                    "FILE_LIST" -> FileToolRunner.list(d.filePath)
                    "FILE_READ" -> FileToolRunner.read(d.filePath, d.fileOffset.coerceAtLeast(0).toLong())
                    "FILE_WRITE" -> FileToolRunner.write(d.filePath, d.fileContent)
                    "FILE_COPY" -> FileToolRunner.copy(d.filePath, d.fileDestPath)
                    "FILE_MOVE" -> FileToolRunner.move(d.filePath, d.fileDestPath)
                    "FILE_DELETE" -> FileToolRunner.delete(d.filePath)
                    "FILE_SEARCH" -> FileToolRunner.search(d.filePath, d.fileQuery)
                    else -> FileToolRunner.installApk(d.filePath)
                }
                val line = result.getOrElse { e -> e.message ?: "File kaam nahi hua." }
                JarvisStateRepository.addChatMessage("Jarvis", line)
                persistChat()
                ActionResult(
                    result.isSuccess,
                    "${d.action}('${d.filePath}') -> ${if (result.isSuccess) "ok" else "fail: ${line.take(120)}"}"
                )
            }

            "CREATE_PROJECT" -> {
                val name = d.projectName.ifBlank { "jarvis-site" }
                // 1.80.0: plan chat me visible (spoken nahi — ye
                // chat-only message hai, TTS path se nahi jata).
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    com.jarvis.autonomous.data.WebsiteQuality.planText(loopUserCommand, ProjectStore.sanitizeProjectName(name))
                )
                persistChat()
                ProjectStore.createProject(context, name, d.fileContent.ifBlank { null })
                val v = ProjectStore.validateProject(context, name)
                lastBuildValidation = v
                lastBuildWritten = v.ok
                lastBuildProject = name
                val files = ProjectStore.listProjects(context)
                    .firstOrNull { it.name == ProjectStore.sanitizeProjectName(name) }
                    ?.files ?: emptyList()
                ActionResult(
                    v.ok,
                    "CREATE_PROJECT('$name') -> files=[${files.joinToString(", ")}], " +
                        "validation=${if (v.ok) "OK" else "FAILED missing=${v.missingFiles} empty=${v.emptyFiles} invalid=${v.invalidRefs}"}, " +
                        "preview at ${ProjectStore.localhostUrl(name)}"
                )
            }

            "WRITE_PROJECT_FILE" -> {
                // Builder §5a: named -> verbatim; unnamed -> most
                // recently touched project; unnamed + none -> ASK
                // (never invent a name, never CREATE as a modify).
                var name = d.projectName.ifBlank { ProjectStore.lastTouchedProject(context) ?: "" }
                if (name.isBlank()) {
                    // B-M8: never wait for an answer to an unspoken question.
                    val answer = askUserVoice("Kaun se project me likhun? Project ka naam bolo.")?.trim() ?: ""
                    name = if (answer.isNotBlank()) {
                        ProjectStore.sanitizeProjectName(answer)
                    } else {
                        ""
                    }
                }
                if (name.isBlank()) {
                    lastBuildValidation = null
                    lastBuildWritten = false
                    ActionResult(false, "WRITE_PROJECT_FILE blocked: project naam nahi mila (written=false)")
                } else {
                    val file = d.fileName.ifBlank { "index.html" }
                    val written = ProjectStore.writeFile(context, name, file, d.fileContent)
                    val v = ProjectStore.validateProject(context, name)
                    lastBuildValidation = v
                    lastBuildWritten = written
                    lastBuildProject = name
                    ActionResult(
                        written && v.ok,
                        "WRITE_PROJECT_FILE('$name/$file', written=$written, ${d.fileContent.length} chars) -> " +
                            "validation=${if (v.ok) "OK" else "FAILED missing=${v.missingFiles} empty=${v.emptyFiles} invalid=${v.invalidRefs}"}, " +
                            "preview at ${ProjectStore.localhostUrl(name)}"
                    )
                }
            }

            // 2.1.0 F-16: READ/LIST/PATCH — edit andha nahi.
            "LIST_PROJECTS" -> {
                val projects = ProjectStore.listProjects(context)
                val line = if (projects.isEmpty()) "koi project nahi hai"
                    else projects.joinToString("\n") {
                        "${it.name}: ${it.files.joinToString(", ")}" }
                ActionResult(true, "LIST_PROJECTS ->\n$line")
            }

            "READ_PROJECT" -> {
                val name = d.projectName.ifBlank {
                    ProjectStore.lastTouchedProject(context) ?: "" }
                val file = d.fileName.ifBlank { "index.html" }
                if (name.isBlank()) {
                    ActionResult(false, "READ_PROJECT blocked: project naam nahi mila")
                } else {
                    val content = ProjectStore.readFile(context, name, file)
                    if (content.isBlank()) {
                        ActionResult(false,
                            "READ_PROJECT('$name/$file') -> file nahi mili/khaali")
                    } else {
                        ActionResult(true,
                            "READ_PROJECT('$name/$file') content:\n" +
                                content.take(8000))
                    }
                }
            }

            "PATCH_PROJECT_FILE" -> {
                val name = d.projectName.ifBlank {
                    ProjectStore.lastTouchedProject(context) ?: "" }
                val file = d.fileName.ifBlank { "index.html" }
                if (name.isBlank()) {
                    lastBuildWritten = false
                    ActionResult(false, "PATCH_PROJECT_FILE blocked: project naam nahi mila")
                } else {
                    val purana = ProjectStore.readFile(context, name, file)
                    val patched = ProjectBundle2100.applyPatch(
                        purana, d.text, d.fileContent)
                    if (patched == null) {
                        lastBuildWritten = false
                        JarvisStateRepository.addDiagnostic(
                            "website", "PATCH_FAIL",
                            "$name/$file patch exact nahi laga — READ karke dobara")
                        ActionResult(false,
                            "PATCH_PROJECT_FILE('$name/$file') -> purani line exact ek jagah nahi mili; READ_PROJECT karke sahi line do")
                    } else {
                        val written = ProjectStore.writeFile(
                            context, name, file, patched)
                        val v = ProjectStore.validateProject(context, name)
                        lastBuildValidation = v
                        lastBuildWritten = written
                        lastBuildProject = name
                        ActionResult(written,
                            "PATCH_PROJECT_FILE('$name/$file', written=$written) -> validation=${if (v.ok) "OK" else "FAILED ${v.missingFiles} ${v.emptyFiles} ${v.invalidRefs}"}")
                    }
                }
            }

            // Samajhdar P3 — planner tab verbs, wired to the
            // existing JarvisBackgroundBrowser APIs (newTab /
            // switchTab / closeTab / listTabStates — reachable
            // from the engine directly, not Compose-only).
            "TAB_LIST" -> {
                val inventory = tabInventoryText()
                if (inventory.isBlank()) {
                    ActionResult(true, "TAB_LIST -> koi tab khula nahi hai")
                } else {
                    ActionResult(true, "TAB_LIST ->\n$inventory")
                }
            }

            "TAB_OPEN" -> {
                val purpose = d.text.ifBlank { loopUserCommand }
                val label = TabPurposePolicy.labelFor(purpose)
                val rawUrl = d.browserUrl.ifBlank { d.searchQuery }
                val url = if (rawUrl.isBlank()) "" else browserTargetForInput(
                    if (SearchQueryPolicy.looksLikeSentence(rawUrl)) {
                        SearchQueryPolicy.distil(rawUrl).ifBlank { rawUrl }
                    } else rawUrl
                )
                val liveIds = JarvisBackgroundBrowser.listTabs()
                    .map { it.id }.toSet()
                val liveStates = JarvisBackgroundBrowser.listTabStates()
                    .filter { it.tabId in liveIds }
                val reusable = TabPurposePolicy.findReusableTab(
                    liveStates, label, TabPurposePolicy.hostOf(url)
                )
                when {
                    reusable != null -> {
                        JarvisBackgroundBrowser.switchTab(reusable.tabId)
                        if (label.isNotBlank()) {
                            JarvisBackgroundBrowser.setTabPurpose(reusable.tabId, label)
                        }
                        val loadNote = if (url.isNotBlank() &&
                            JarvisBackgroundBrowser.activeTabUrl() != url
                        ) {
                            val result = JarvisBackgroundBrowser.browse(
                                context, url, tabId = reusable.tabId
                            )
                            "load=${result.status}"
                        } else "page pehle se khula hai"
                        if (url.isNotBlank()) onShowBrowserPage?.invoke(url)
                        ActionResult(
                            true,
                            "TAB_OPEN -> usi kaam wala tab reuse kiya " +
                                "(${reusable.tabId}, window=" +
                                MusePattern235.windowId(label) +
                                ", purpose='$label', $loadNote) — " +
                                "continue wahi window, restart nahi"
                        )
                    }
                    else -> {
                        val created = JarvisBackgroundBrowser.newTab(
                            context, purpose = label
                        )
                        if (created == null) {
                            ActionResult(
                                false,
                                "TAB_OPEN -> naya tab nahi khula: saare 5 live " +
                                    "tab band hain. Ek tab band karke dobara bolo " +
                                    "(inventory: ${tabInventoryText().replace("\n", "; ")})"
                            )
                        } else {
                            val loadNote = if (url.isNotBlank()) {
                                val result = JarvisBackgroundBrowser.browse(
                                    context, url, tabId = created.id
                                )
                                "load=${result.status}"
                            } else "khaali tab"
                            if (url.isNotBlank()) onShowBrowserPage?.invoke(url)
                            ActionResult(
                                true,
                                "TAB_OPEN -> naya tab khola (${created.id}, " +
                                    "window=" +
                                    MusePattern235.windowId(label) +
                                    ", purpose='$label', $loadNote)"
                            )
                        }
                    }
                }
            }

            "TAB_SWITCH" -> {
                val ref = d.text.ifBlank { d.browserUrl }
                val states = JarvisBackgroundBrowser.listTabStates()
                val target = TabPurposePolicy.resolveTabRef(states, ref)
                if (target == null) {
                    ActionResult(
                        false,
                        "TAB_SWITCH('$ref') -> aisa tab nahi mila. " +
                            "Tabs: ${tabInventoryText().replace("\n", "; ")}"
                    )
                } else if (JarvisBackgroundBrowser.tabById(target.tabId) != null) {
                    JarvisBackgroundBrowser.switchTab(target.tabId)
                    val shown = JarvisBackgroundBrowser.activeTabUrl()
                        ?.takeIf { it.isNotBlank() } ?: target.url
                    if (shown.isNotBlank()) onShowBrowserPage?.invoke(shown)
                    ActionResult(
                        true,
                        "TAB_SWITCH -> '${target.purpose.ifBlank { target.tabId }}' " +
                            "tab par gaya (${target.tabId})"
                    )
                } else {
                    // Saved tab: lazy restore (async — its URL
                    // loads as the tab is created).
                    JarvisBackgroundBrowser.restoreSavedTab(context, target.tabId)
                    ActionResult(
                        true,
                        "TAB_SWITCH -> saved tab '${target.purpose.ifBlank { target.tabId }}' " +
                            "khul raha hai (${target.tabId})"
                    )
                }
            }

            "TAB_CLOSE" -> {
                val ref = d.text.ifBlank { d.browserUrl }
                val states = JarvisBackgroundBrowser.listTabStates()
                val target = TabPurposePolicy.resolveTabRef(states, ref)
                if (target == null) {
                    ActionResult(
                        false,
                        "TAB_CLOSE('$ref') -> aisa tab nahi mila. " +
                            "Tabs: ${tabInventoryText().replace("\n", "; ")}"
                    )
                } else {
                    val midStep = JarvisBackgroundBrowser.midStepTabIds() +
                        listOfNotNull(pendingBrowserAgentNeed?.tabId)
                    val decision = TabPurposePolicy.closeDecision(
                        target, JarvisBackgroundBrowser.activeTabId(),
                        midStep, confirmed = false
                    )
                    when (decision) {
                        TabPurposePolicy.CloseDecision.BLOCKED_MID_TASK ->
                            ActionResult(
                                false,
                                "TAB_CLOSE -> ye tab band nahi kiya: is par " +
                                    "kaam chal raha hai (mid-task tab kabhi " +
                                    "band nahi hota). Kaam rukne ke baad bolo."
                            )
                        TabPurposePolicy.CloseDecision.NEEDS_CONFIRM_FOREGROUND -> {
                            val reply = askUserVoice(
                                "Ye khula hua tab band kar dun?"
                            )
                            if (reply != null &&
                                (isAffirmativeReply(reply.lowercase()) || isYesReply(reply))
                            ) {
                                JarvisBackgroundBrowser.closeTab(target.tabId)
                                ActionResult(
                                    true,
                                    "TAB_CLOSE -> khula tab band kiya (${target.tabId}, user ne haan bola)"
                                )
                            } else {
                                ActionResult(
                                    false,
                                    "TAB_CLOSE -> tab band nahi kiya (user ne haan nahi bola)"
                                )
                            }
                        }
                        TabPurposePolicy.CloseDecision.ALLOW -> {
                            JarvisBackgroundBrowser.closeTab(target.tabId)
                            ActionResult(
                                true,
                                "TAB_CLOSE -> tab band kiya (${target.tabId}" +
                                    (if (target.purpose.isNotBlank()) {
                                        ", purpose='${target.purpose}'"
                                    } else "") +
                                    "; recently-closed se wapas khul sakta hai)"
                            )
                        }
                    }
                }
            }

            "OPEN_BROWSER" -> {
                // Browser §6: in-app only, never via the
                // accessibility OPEN_URL path (which may leave the
                // app). Background by default; foreground show only
                // on explicit user request, and only for
                // user-asked / user-approved URLs (§7 gate).
                // 1.4.20 (item 3): ONE search rule — spoken query
                // text maps to a Google search via
                // browserTargetForInput, not the invalid
                // "https://" prefix normalizeBrowserUrl produced.
                // Real URLs pass through unchanged; the approval
                // gate below is unchanged.
                // Samajhdar P1: a lookup carries the model's
                // distilled searchQuery — prefer it. A
                // sentence-shaped browserUrl (the model copied the
                // user's words) is distilled before it becomes a
                // search; a real URL/domain passes through
                // unchanged (browserTargetForInput, gate below
                // unchanged).
                val raw = when {
                    d.searchQuery.isNotBlank() &&
                        (d.browserUrl.isBlank() ||
                            SearchQueryPolicy.looksLikeSentence(d.browserUrl)) ->
                        SearchQueryPolicy.distil(d.searchQuery)
                            .ifBlank { d.searchQuery.trim() }
                    SearchQueryPolicy.looksLikeSentence(d.browserUrl) ->
                        SearchQueryPolicy.distil(d.browserUrl)
                            .ifBlank { d.browserUrl }
                    else -> d.browserUrl
                }
                val url = browserTargetForInput(raw)
                if (url.isEmpty()) {
                    ActionResult(false, "OPEN_BROWSER blocked: empty/blocked URL")
                } else {
                    val kind = browserApprovalKind(url)
                    if (kind == null) {
                        pendingBrowserApprovalUrl = url
                        pendingBrowserShowPage = d.browserShowPage
                        // R3.10: the "ye page kholun?" question gets a
                        // card — Approve / Reject tap the same answer
                        // as the voice reply.
                        JarvisStateRepository.setTalkerCard(
                            TalkerCard(
                                kind = TalkerCardKind.APPROVAL,
                                title = "Ye page kholun?",
                                body = url,
                                approvalUrl = url
                            )
                        )
                        // 1.38.0: the HUD shows the same question
                        // with Allow / Allow all time / Deny, and
                        // auto-shows itself with the options.
                        JarvisStateRepository.requestHudPermission(
                            HudPermissionPolicy.browserOpenRequest(url)
                        )
                        JarvisStateRepository.requestShowHud()
                        speak("Ye page kholun? $url")
                        ActionResult(false, "OPEN_BROWSER awaiting approval for '$url'")
                    } else if (d.browserShowPage) {
                        // 1.36.17: a Google sign-in URL loads in the
                        // WebView with the WhopClip UA (no system
                        // browser) — the showPage / background-load
                        // forks below handle it.
                        if (onShowBrowserPage != null) {
                            if (BrowserSearchAnswer.isSearchUrl(url)) {
                                // 1.33.0: a search question gets its
                                // ANSWER and the page — the show is
                                // IN ADDITION, never instead of the
                                // answer (the recording's second
                                // break: showPage=true opened the
                                // page and returned success with no
                                // search, no answer). Answer first
                                // (background), then show the page.
                                val loadSummary = executeBrowserLoad(
                                    url, speakSummary = d.browserSpeakSummary,
                                    question = loopUserCommand
                                )
                                val showNote = showBrowserPagePurpose(
                                    url, d.text.ifBlank { loopUserCommand }
                                )
                                ActionResult(
                                    lastBrowserLoadOk,
                                    loadSummary + " (foreground show: $showNote + background search answer)"
                                )
                            } else {
                                val showNote = showBrowserPagePurpose(
                                    url, d.text.ifBlank { loopUserCommand }
                                )
                                ActionResult(true, "OPEN_BROWSER foreground show '$url' ($kind; $showNote)")
                            }
                        } else {
                            // No foreground host (app UI not alive):
                            // fall back to the background answer
                            // rather than dropping the request.
                            // NOTE: the load runs FIRST — lastBrowserLoadOk
                            // is only meaningful after it returns.
                            val loadSummary = executeBrowserLoad(
                                url, speakSummary = d.browserSpeakSummary,
                                question = loopUserCommand
                            )
                            ActionResult(
                                lastBrowserLoadOk,
                                loadSummary + " (foreground host unavailable, background answer diya)"
                            )
                        }
                    } else {
                        val loadSummary = executeBrowserLoad(
                            url, speakSummary = d.browserSpeakSummary,
                            question = loopUserCommand
                        )
                        ActionResult(
                            lastBrowserLoadOk,
                            loadSummary + " ($kind)"
                        )
                    }
                }
            }

            else -> ActionResult(false, "UNKNOWN_ACTION(${d.action})")
        }
    }
}
