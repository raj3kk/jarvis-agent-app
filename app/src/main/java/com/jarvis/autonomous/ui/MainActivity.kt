package com.jarvis.autonomous.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import com.jarvis.autonomous.browser.BrowserLane233
import com.jarvis.autonomous.browser.JarvisBrowserFileHost
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import android.provider.OpenableColumns
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.R
import com.jarvis.autonomous.agent.BrainMediaPolicy
import com.jarvis.autonomous.agent.GeminiBaat242
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.agent.BrainOutcome
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.BrainSigninGate
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.agent.SeeAskPolicy
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.AgentSecrets
import com.jarvis.autonomous.data.CaptchaStatus
import com.jarvis.autonomous.data.CrashUploadClient
import com.jarvis.autonomous.agent.FailureKind
import com.jarvis.autonomous.agent.NeverSilent1780
import com.jarvis.autonomous.agent.ResumeGate2010
import com.jarvis.autonomous.data.DocConfirmClient
import com.jarvis.autonomous.data.DocConfirmState
import com.jarvis.autonomous.data.DocConfirmStatus
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.FileDocumentStorage
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.ShareSurface
import com.jarvis.autonomous.data.JarvisDiagnosticsFile
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.LicenceKeyStore
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.PlanView
import com.jarvis.autonomous.live.LiveStreamCoordinator
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ChatEntry
import com.jarvis.autonomous.data.ChatExportPdf
import com.jarvis.autonomous.data.ChatExportText
import com.jarvis.autonomous.data.ChatSection
import com.jarvis.autonomous.data.ChatSectionStore
import com.jarvis.autonomous.data.ExportTurn
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.OnboardingPolicy
import com.jarvis.autonomous.data.PageState1980
import com.jarvis.autonomous.data.MemoryClient
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.TrainedIngestion
import kotlinx.coroutines.delay
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.data.SkillApprovalClient
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LaunchSession
import com.jarvis.autonomous.data.LearnedRoutineStore
import com.jarvis.autonomous.data.PreviousBounce
import com.jarvis.autonomous.data.BlockRecord
import com.jarvis.autonomous.data.SelfExtensionStore
import com.jarvis.autonomous.data.buildBounceReportText
import com.jarvis.autonomous.data.clearStaleBounceReport
import com.jarvis.autonomous.data.detectPreviousBounce
import com.jarvis.autonomous.data.writeBounceReportFile
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.JarvisForegroundService
import com.jarvis.autonomous.service.JarvisWhiteboardService
import com.jarvis.autonomous.shizuku.ShizukuGuard
import com.jarvis.autonomous.shizuku.ShizukuManager
import com.jarvis.autonomous.shell.WatchdogBootstrap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// AUREON theme (1.68.0 + amendment): black #000000 + beige
// #ECD3B5 + maroon #7E101D on every surface (user order
// 2026-12-11, third colour clarified as maroon as displayed —
// replaces the 1.54.0 royal navy/gold/cream). Every literal in
// the app now resolves through JarvisTheme (ui/JarvisTheme.kt).
// Containers are set explicitly so no Material default (purple
// secondaryContainer on the selected drawer item / chip) survives:
// selected = maroon with beige content (7.35:1).
private val JarvisColorScheme = lightColorScheme(
    primary = JarvisTheme.Primary,
    onPrimary = JarvisTheme.OnDark,
    primaryContainer = JarvisTheme.Primary,
    onPrimaryContainer = JarvisTheme.OnDark,
    secondary = JarvisTheme.Accent,
    onSecondary = JarvisTheme.OnAccent,
    secondaryContainer = JarvisTheme.Accent,
    onSecondaryContainer = JarvisTheme.OnAccent,
    tertiary = JarvisTheme.Tertiary,
    onTertiary = JarvisTheme.OnDark,
    background = JarvisTheme.Cream,
    onBackground = JarvisTheme.Ink,
    surface = JarvisTheme.Surface,
    onSurface = JarvisTheme.Ink,
    surfaceVariant = JarvisTheme.Cream,
    onSurfaceVariant = JarvisTheme.Ink,
    outline = JarvisTheme.Accent,
    error = JarvisTheme.Error,
    onError = JarvisTheme.OnDark
)

/** 2.1.2 D164: bade-akshar toggle turant laagu (root recompose). */
object BadeAksharUiState {
    var on by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {

    // R3.5: browser file-chooser host — the in-app WebView runs on
    // the application context and cannot launch a picker itself, so
    // MainActivity owns the system pickers and delivers the result
    // to the WebView's ValueCallback. Single file (GetContent) or
    // multiple (OpenMultipleDocuments) per the chooser params.
    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null

    private val pickBrowserSingleFile = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val cb = pendingFileChooserCallback
        pendingFileChooserCallback = null
        pendingFileChooserParams = null
        cb?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
    }

    private val pickBrowserMultipleFiles = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val cb = pendingFileChooserCallback
        pendingFileChooserCallback = null
        pendingFileChooserParams = null
        cb?.onReceiveValue(uris.toTypedArray())
    }

    // 1.31.0 (G7): camera capture for <input type=file
    // capture="camera"> in the in-app browser. The photo lands
    // in cacheDir and is shared via the FileProvider
    // (<cache-path> in file_paths.xml — WITHOUT it
    // getUriForFile throws; the same entry also fixes
    // TrainedJarvisScreen.startPhoto, which writes to cacheDir
    // too). The permission grant flow is in-app: CAMERA is
    // requested when capture is asked, TakePicture launches on
    // grant, and a deny falls back to the picker honestly —
    // never a crash, never a stuck ValueCallback. Deliberately
    // NOT copied from TrainedJarvisScreen.startPhoto, which
    // launches TakePicture with NO permission check.
    private var pendingFileChooserParams: WebChromeClient.FileChooserParams? = null
    private var pendingCameraPhotoUri: Uri? = null

    private val takeBrowserPhoto = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val cb = pendingFileChooserCallback
        pendingFileChooserCallback = null
        pendingFileChooserParams = null
        val uri = pendingCameraPhotoUri
        pendingCameraPhotoUri = null
        cb?.onReceiveValue(if (ok && uri != null) arrayOf(uri) else null)
    }

    private val requestBrowserCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchBrowserCamera()
        } else {
            JarvisStateRepository.addLog(
                "Camera permission nahi mili — file picker khul raha hai."
            )
            launchBrowserPicker()
        }
    }

    // 1.35.0 (chat export): SAF save for the generated export file.
    // The bytes + name are staged by the Command tab, then the
    // user picks where the file lands (Downloads, Drive, ...).
    private var pendingExportBytes: ByteArray? = null
    private var pendingExportName: String = ""

    private val createExportDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val bytes = pendingExportBytes
        val name = pendingExportName
        pendingExportBytes = null
        pendingExportName = ""
        if (uri != null && bytes != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                JarvisStateRepository.addLog("Chat export save hua: $name")
            }.onFailure {
                JarvisStateRepository.addLog("Chat export save nahi hua: ${it.message?.take(100)}")
            }
        }
    }

    private fun launchExportSave(bytes: ByteArray, fileName: String) {
        pendingExportBytes = bytes
        pendingExportName = fileName
        runCatching { createExportDocument.launch(fileName) }.onFailure {
            pendingExportBytes = null
            pendingExportName = ""
            JarvisStateRepository.addLog("Save picker nahi khula: ${it.message?.take(100)}")
        }
    }

    // 1.37.0 (YouTube Live v1): screen-capture consent for the
    // live stream. Android 14 rule — the capture intent MUST be
    // launched BEFORE the mediaProjection foreground service
    // starts, so the Activity owns the launcher and hands the
    // result to LiveStreamCoordinator, which starts the service.
    // A denied result returns the Live tab to IDLE honestly
    // (no service, no stream).
    private val requestLiveProjection = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        LiveStreamCoordinator.onProjectionResult(this, result.resultCode, result.data)
    }

    private fun launchLiveProjection() {
        val manager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        runCatching {
            requestLiveProjection.launch(manager.createScreenCaptureIntent())
        }.onFailure {
            JarvisStateRepository.addLog(
                "Screen capture ki permission nahi khuli: ${it.message?.take(100)}"
            )
        }
    }

    /** 1.31.0 (G7): TakePicture with a FileProvider cache URI. */
    private fun launchBrowserCamera() {
        val file = File(cacheDir, "browser-photo-${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            JarvisStateRepository.addLog(
                "Camera photo URI nahi bani — file picker khul raha hai."
            )
            launchBrowserPicker()
            return
        }
        pendingCameraPhotoUri = uri
        runCatching { takeBrowserPhoto.launch(uri) }.onFailure {
            pendingCameraPhotoUri = null
            launchBrowserPicker()
        }
    }

    /** 1.36.10 (G7): camera grant flow shared by the CAMERA mode
     *  and the CHOICE dialog's Camera item — permission request
     *  when needed, TakePicture on grant, picker fallback on deny. */
    private fun launchBrowserCameraOrRequest() {
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            launchBrowserCamera()
        } else {
            runCatching {
                requestBrowserCameraPermission.launch(Manifest.permission.CAMERA)
            }.onFailure { launchBrowserPicker() }
        }
    }

    /** 1.31.0 (G7): system picker, honouring params.acceptTypes. */
    private fun launchBrowserPicker() {
        val params = pendingFileChooserParams
        val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val types = JarvisBrowserFileHost.pickerMimeTypes(params?.acceptTypes)
        runCatching {
            if (multiple) {
                pickBrowserMultipleFiles.launch(types)
            } else {
                pickBrowserSingleFile.launch(types.first())
            }
        }.onFailure {
            val cb = pendingFileChooserCallback
            pendingFileChooserCallback = null
            pendingFileChooserParams = null
            cb?.onReceiveValue(null)
        }
    }

    // F24 (1.30.0): Store-ready gate for the first UI paint —
    // JarvisMainApp is composed only after the background Store
    // load below completes (see onCreate). The loading gate in
    // setContent reads this; nothing else reads it.
    private val storeReadyState = mutableStateOf(false)

    companion object {
        /** R3.3: overlay panel action (add_doc / add_image / add_link). */
        const val EXTRA_OVERLAY_ACTION = "extra_overlay_action"
        /** R3.9: FCM tap payload (kind + text) — Talker speaks it. */
        const val EXTRA_FCM_KIND = "extra_fcm_kind"
        const val EXTRA_FCM_TEXT = "extra_fcm_text"
        /** R4.2: FCM deep-link ids (hub sends job_id / skill_id in data). */
        const val EXTRA_FCM_JOB_ID = "extra_fcm_job_id"
        const val EXTRA_FCM_SKILL_ID = "extra_fcm_skill_id"
    }

    /**
     * R3.3/R3.9: handle a launch intent (onCreate + onNewIntent).
     * Overlay action → Trained tab (9) + the overlay-action flow
     * (the Trained tab launches the picker). FCM tap → forward the
     * payload to the FGS, which makes the Talker speak it.
     */
    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        // 1.85.0 (vc150, B5): share-to-Jarvis — shared text/link
        // pending card banta hai (section 22); khud kuch run nahi
        // hota, user tap kare tabhi command banta hai.
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val item = ShareSurface.parseSharedText(
                intent.getStringExtra(Intent.EXTRA_SUBJECT),
                intent.getStringExtra(Intent.EXTRA_TEXT),
                System.currentTimeMillis()
            )
            if (item != null) {
                ShareSurface.savePendingShare(this, item)
                JarvisStateRepository.requestOpenTab(22)
            }
        }
        when (intent.getStringExtra(EXTRA_OVERLAY_ACTION)) {
            "add_doc" -> {
                JarvisStateRepository.setOverlayAction(JarvisStateRepository.OverlayAction.ADD_DOC)
                JarvisStateRepository.requestOpenTab(9)
            }
            "add_image" -> {
                JarvisStateRepository.setOverlayAction(JarvisStateRepository.OverlayAction.ADD_IMAGE)
                JarvisStateRepository.requestOpenTab(9)
            }
            "add_link" -> {
                JarvisStateRepository.setOverlayAction(JarvisStateRepository.OverlayAction.ADD_LINK)
                JarvisStateRepository.requestOpenTab(9)
            }
        }
        val fcmText = intent.getStringExtra(EXTRA_FCM_TEXT).orEmpty()
        if (fcmText.isNotBlank()) {
            val fcmKind = intent.getStringExtra(EXTRA_FCM_KIND).orEmpty()
            // R4.2 — deep-link: the tap opens the screen the push is
            // about (skill → Skills/approve card on tab 3, due-job →
            // cron list on tab 2, memory → Trained tab 9). The
            // job/skill id rides along in the intent for future
            // per-item highlight — today the tab opens and the item
            // is visible in its list (no per-job detail screen
            // exists yet; the id is logged, not faked as a detail
            // view). Unknown kinds change no tab. The Talker speak
            // below still runs for every kind (R3.9 behaviour kept).
            when (fcmKind) {
                "skill_approved" -> JarvisStateRepository.requestOpenTab(3)
                "due-job" -> JarvisStateRepository.requestOpenTab(2)
                "memory_push" -> JarvisStateRepository.requestOpenTab(9)
            }
            val speak = Intent(this, JarvisForegroundService::class.java).apply {
                action = JarvisForegroundService.ACTION_SPEAK_FCM_PUSH
                putExtra(JarvisForegroundService.EXTRA_FCM_KIND, fcmKind)
                putExtra(JarvisForegroundService.EXTRA_FCM_TEXT, fcmText)
            }
            startServiceCompat(speak)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // R3.3/R3.9: overlay action / FCM tap on the launch intent.
        handleLaunchIntent(intent)
        // 1.4.4 launch-bounce catcher: FIRST line — a launcher tap
        // writes this before ANY service/greeting/composition work,
        // so a bounce that kills the process mid-startup still
        // leaves a start marker with no LAUNCH_UI after it.
        JarvisStateRepository.addDiagnostic(
            "launch", "LAUNCH_START", "MainActivity created (launcher tap)."
        )
        // 2.0.5: Brain SDK Jarvis ke andar init (alag app nahi).
        // 2.0.9 startup crash guard: Brain init pehle paint ke
        // baad, guard ke andar — SDK ki koi gadbadi app khulna
        // kabhi na roke ("khulte hi band" wala loop band).
        window.decorView.postDelayed({
            runCatching {
                if (!isFinishing && !isDestroyed &&
                    JarvisPreferences(this).brainEnabled) {
                    JarvisBrain.init(this)
                }
            }
        }, 900L)
        // 2.3.8: login chahiye tab full-screen signin khule (ek baar).
        BrainSigninGate.register(this)
        // 1.4.4 per-launch guard window: reset HOME/BACK blocking
        // for THIS launch (see LaunchSession.onActivityLaunch).
        LaunchSession.onActivityLaunch()
        // 1.37.0 (YouTube Live v1): bind the screen-capture consent
        // launcher so the Live tab's Go Live can request it.
        LiveStreamCoordinator.launchProjectionIntent = { launchLiveProjection() }
        // F24 (1.30.0): the Jarvis Store load is OFF the main
        // thread now — the old code loaded it synchronously here
        // (first-launch-after-upgrade ANR risk on a large history).
        // The load runs on a background thread; the first UI paint
        // of JarvisMainApp is gated on storeReadyState (see
        // setContent), and the Store-dependent restores below
        // (Swara flag, chat restore, plan seed) run in the same
        // post-load callback, since they read prefs via
        // isMigrated(). The FGS loads the Store itself the same
        // way (idempotent), so starting the service below does not
        // wait on this load.
        Thread {
            val storeLoadStartMs = System.currentTimeMillis()
            JarvisStore.load(this)
            runCatching {
                JarvisStateRepository.addDiagnostic(
                    "store", "STORE_LOAD_MS",
                    "ms=${System.currentTimeMillis() - storeLoadStartMs}"
                )
            }
            runOnUiThread {
                // 1.4.5 (item 6): seed the Swara ON/OFF flow's single source
                // (repository flow) from prefs at launch.
                JarvisStateRepository.setSwaraEnabled(JarvisPreferences(this).swaraEnabled)
                // 1.15.0 memory-loss fix (F1): restore the saved chat history
                // ONCE at process start, before any UI turn or persist can run.
                // Same background-thread pattern as diagnostics; the
                // repository's AtomicBoolean makes the restore exactly-once
                // even if the service restores too.
                Thread {
                    runCatching {
                        val prefs = JarvisPreferences(this)
                        val saved = prefs.getSavedChatHistory()
                        JarvisStateRepository.restoreChatHistory(saved)
                        // 1.35.0: sections + detector seeding, right
                        // after the history restore.
                        JarvisStateRepository.restoreChatSections(prefs.getChatSections())
                    }
                }.start()
                // 1.4.21 Agent Mode: seed the plan card from the persisted
                // plan file so it is correct even before the service resume
                // runs (same background-thread pattern as diagnostics).
                Thread {
                    runCatching {
                        AgentPlanStore.load(this)?.let { JarvisStateRepository.setPlanState(it.toView()) }
                    }
                }.start()
                storeReadyState.value = true
            }
        }.start()
        JarvisEventLog.init(this)
        // 1.4.5 (item 6): load the PERSISTED diagnostics into the
        // in-memory mirror on a background thread — a fresh
        // post-bounce launch previously showed an empty Diagnostics
        // section (mirror starts empty) until NEW entries arrived,
        // looking evidence-free.
        Thread {
            runCatching { JarvisStateRepository.loadPersistedDiagnostics() }
        }.start()
        // 1.4.4 out-of-app report: detection + file write ALSO run
        // here on a background thread — NOT only from the Command
        // tab card. If the app bounces before any UI is composed,
        // the card can never run, but this thread still writes the
        // previous session's bounce report to
        // Documents/JarvisDiagnostics/last-bounce-report.txt, so
        // the user can copy it from a file manager even when the
        // app never stays open. The next launch re-detects and
        // rewrites it if this thread dies mid-write. Never on the
        // main thread (a slow MediaStore write must not ANR the
        // launch it is trying to diagnose). Fully best-effort:
        // any failure is swallowed, launch continues normally.
        Thread {
            runCatching {
                // 1.4.5 (item 6): ATOMIC claim — exactly one of the
                // three detection threads (Activity, service,
                // Command-tab card) detects + publishes; losers read
                // repository flows. Null detection deletes stale
                // report copies (clean launch leaves no old report).
                if (LaunchSession.claimBounceCheck()) {
                    val found = detectPreviousBounce()
                    if (found != null) {
                        val path = writeBounceReportFile(
                            this, buildBounceReportText(found)
                        )
                        LaunchSession.bounce = found
                        LaunchSession.bounceFilePath = path
                        JarvisStateRepository.setBounceReport(found, path)
                    } else {
                        LaunchSession.bounce = null
                        JarvisStateRepository.setBounceReport(null, "")
                        clearStaleBounceReport(this)
                    }
                }
            }
        }.start()
        // R3.5: register this Activity as the browser's file-chooser
        // host (see the fields above). Cleared in onDestroy.
        // 1.31.0 (G7): capture="camera" + image accept → the
        // in-app camera grant flow (permission request when
        // needed, TakePicture on grant, picker fallback on deny);
        // 1.36.10 (G7): image-only accept WITHOUT capture → a
        // Camera/Files choice dialog (the common
        // <input type=file accept="image/*"> case never got a
        // camera offer before); anything else → the picker,
        // honouring acceptTypes. A dismiss ALWAYS falls back to
        // the picker — the ValueCallback is never stranded.
        JarvisBrowserFileHost.fileChooserHost = JarvisBrowserFileHost.FileChooserHost { cb, params ->
            pendingFileChooserCallback = cb
            pendingFileChooserParams = params
            when (JarvisBrowserFileHost.chooserMode(
                params?.isCaptureEnabled == true, params?.acceptTypes
            )) {
                JarvisBrowserFileHost.FileChooserMode.CAMERA -> launchBrowserCameraOrRequest()
                JarvisBrowserFileHost.FileChooserMode.CHOICE -> {
                    runCatching {
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Photo kaise do?")
                            .setItems(arrayOf("Camera", "Files")) { _, which ->
                                if (which == 0) launchBrowserCameraOrRequest()
                                else launchBrowserPicker()
                            }
                            .setOnCancelListener { launchBrowserPicker() }
                            .show()
                    }.onFailure { launchBrowserPicker() }
                }
                JarvisBrowserFileHost.FileChooserMode.PICKER -> launchBrowserPicker()
            }
            true
        }
        startJarvisBackgroundService()
        // 1.4.18: startup greeting REMOVED — no greeting speak
        // and no greeting chat line; the service starts the
        // system-mic loop immediately when the loop restores
        // (VAD removed in 1.4.23-PRO).
        // 1.4.3 home-redirect gate: lifecycle markers are
        // PERSISTED (addDiagnostic appends to diagnostics.jsonl),
        // so a post-death report still shows whether the activity
        // was paused/destroyed or the process just died.
        JarvisStateRepository.addDiagnostic("nav", "LIFE_CREATE", "MainActivity created.")

        // 2.1.2: purana captcha auto-solve pref saaf (rasta
        // hata diya gaya hai, purani haan bachi na rahe).
        runCatching {
            val p212 = com.jarvis.autonomous.data
                .JarvisPreferences(this)
            p212.clearCaptchaAutoSolvePref()
            BadeAksharUiState.on = p212.badeAksharMode
        }
        setContent {
            // 2.1.2 D164 bade-akshar bujurg mode: poori UI ke
            // akshar ek saath bade (fontScale), layout density
            // wahi — button/chat sab padhna aasan.
            val badeAkshar = BadeAksharUiState.on
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(
                density = baseDensity.density,
                fontScale = baseDensity.fontScale *
                    com.jarvis.autonomous.agent.Gap212Policy
                        .fontScale(badeAkshar)
            )
            CompositionLocalProvider(
                LocalDensity provides scaledDensity
            ) {
            MaterialTheme(colorScheme = JarvisColorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // F24 (1.30.0): the app UI paints only after the
                    // background Store load completes — composing
                    // JarvisMainApp earlier would read prefs via a
                    // not-yet-loaded Store (stale legacy reads).
                    // The gate below is the loading screen, not the
                    // app: brand mark + progress, no plain text.
                    if (storeReadyState.value) {
                    JarvisMainApp(
                        onStartVoice = { sendServiceAction(JarvisForegroundService.ACTION_START_LISTENING) },
                        onStopMic = { sendServiceAction(JarvisForegroundService.ACTION_STOP_LISTENING) },
                        onRetryMic = { sendServiceAction(JarvisForegroundService.ACTION_RETRY_MIC) },
                        onStopTask = {
                            // 2.3.7 L2: main ek-tap STOP game loop bhi band kare
                            com.jarvis.autonomous.agent
                                .GameLoopRunner237.bandKaro()
                            sendServiceAction(JarvisForegroundService.ACTION_STOP_TASK)
                        },
                        onSendTextCommand = { text ->
                            val intent = Intent(this, JarvisForegroundService::class.java).apply {
                                action = JarvisForegroundService.ACTION_TEXT_COMMAND
                                putExtra(JarvisForegroundService.EXTRA_COMMAND_TEXT, text)
                            }
                            startServiceCompat(intent)
                        },
                        // 1.36.7-PRO: Work tab buttons — direct
                        // service actions (same Intent pattern as
                        // onSendTextCommand above).
                        onResumeWorkTask = { taskId ->
                            val intent = Intent(this, JarvisForegroundService::class.java).apply {
                                action = JarvisForegroundService.ACTION_WORK_RESUME
                                putExtra(JarvisForegroundService.EXTRA_TASK_ID, taskId)
                            }
                            startServiceCompat(intent)
                        },
                        onRestartWorkTask = { goal ->
                            val intent = Intent(this, JarvisForegroundService::class.java).apply {
                                action = JarvisForegroundService.ACTION_WORK_RESTART
                                putExtra(JarvisForegroundService.EXTRA_TASK_GOAL, goal)
                            }
                            startServiceCompat(intent)
                        },
                        onDiscardWorkTask = { taskId ->
                            val intent = Intent(this, JarvisForegroundService::class.java).apply {
                                action = JarvisForegroundService.ACTION_WORK_DISCARD
                                putExtra(JarvisForegroundService.EXTRA_TASK_ID, taskId)
                            }
                            startServiceCompat(intent)
                        },
                        onRefreshServiceSettings = {
                            sendServiceAction(JarvisForegroundService.ACTION_REFRESH_OVERLAY)
                        },
                        // 1.35.0: SAF chat-export save — the Activity
                        // member launchExportSave is not visible from
                        // the top-level JarvisMainApp composable, so
                        // it is threaded in here (Activity scope).
                        onSaveExportFile = { bytes, name -> launchExportSave(bytes, name) },
                        // See & Ask (demand-audit top slice, D7):
                        // photo Uri + question → the service action
                        // (same Intent pattern as onSendTextCommand).
                        onAskSeeAsk = { uri, question ->
                            val intent = Intent(this, JarvisForegroundService::class.java).apply {
                                action = JarvisForegroundService.ACTION_SEE_ASK
                                putExtra(JarvisForegroundService.EXTRA_SEE_ASK_URI, uri.toString())
                                putExtra(JarvisForegroundService.EXTRA_SEE_ASK_QUESTION, question)
                            }
                            startServiceCompat(intent)
                        }
                    )
                    // 2.3.6 F1: ApprovalCard asal host — paisa/
                    // public card screen par, tap se hi haan.
                    ApprovalCardHost236(
                        onStopTask = {
                            com.jarvis.autonomous.agent
                                .GameLoopRunner237.bandKaro()
                            sendServiceAction(
                                JarvisForegroundService.ACTION_STOP_TASK)
                        })
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Jarvis",
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = JarvisTheme.DisplayFont,
                                    color = JarvisTheme.Primary
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(0.5f),
                                    color = JarvisTheme.Primary
                                )
                                Text(
                                    text = "Taiyaar ho raha hai…",
                                    fontSize = 14.sp,
                                    color = JarvisTheme.Ink
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    // 1.4.3 home-redirect gates: lifecycle markers are PERSISTED
    // (addDiagnostic appends to diagnostics.jsonl), so a
    // post-death report still shows whether the activity was
    // paused/destroyed or the process just died.
    override fun onResume() {
        super.onResume()
        com.jarvis.autonomous.agent.AppDekh241.screenParHai = true
        JarvisStateRepository.addDiagnostic("nav", "LIFE_RESUME", "MainActivity resumed.")
        // 2.3.5: signin band ke baad orphan container owner
        // decor par wapas (Audit A Jad 1) — lane/session zinda.
        runCatching {
            com.jarvis.autonomous.agent.OwnLaneEngine
                .reattachIfOrphan(this)
        }
        // WAVE-2 (§A): foreground ENTRY re-qualifies the FGS
        // type set — a service downgraded to specialUse-only
        // while backgrounded re-upgrades to microphone here
        // when the mic is live (no mic tap needed). The service
        // branch (ACTION_REFRESH_FGS_TYPES) changes no mic state.
        sendServiceAction(JarvisForegroundService.ACTION_REFRESH_FGS_TYPES)
        // 1.28.0 (Batch 8 — Shizuku Always-On guard, spec §3):
        // app-side guard check on every resume. READ-ONLY — no
        // shell, no prefs writes, no re-apply here: the 15-min
        // backstop worker owns the two-tick decision and the
        // re-apply. A non-OK state is visible in diagnostics
        // immediately instead of waiting for the next worker
        // tick. Skipped entirely when the user turned the guard
        // off (disabled = no guard activity, no resume noise).
        runCatching {
            val guardPrefs = JarvisPreferences(this)
            if (guardPrefs.shizukuGuardEnabled) {
                val guardCheck = ShizukuGuard.checkAppSide(
                    this, guardPrefs.guardPausedUntilMs
                )
                if (guardCheck.state != ShizukuGuard.GuardState.OK) {
                    JarvisStateRepository.addDiagnostic(
                        "guard", "GUARD_RESUME_STATE",
                        "state=${guardCheck.state} " +
                            "settingOn=${guardCheck.settingOn} " +
                            "serviceRunning=${guardCheck.serviceRunning}"
                    )
                }
            }
        }
    }

    override fun onPause() {
        com.jarvis.autonomous.agent.AppDekh241.screenParHai = false
        JarvisStateRepository.addDiagnostic("nav", "LIFE_PAUSE", "MainActivity paused.")
        // 1.34.0 (multitask §2.1): app backgrounding is a tab-save
        // trigger — tabs + scroll + cookies flush now, so a kill
        // after this pause still restores (M5).
        JarvisBackgroundBrowser.persistTabsSoon(this)
        super.onPause()
    }

    override fun onDestroy() {
        JarvisStateRepository.addDiagnostic(
            "nav", "LIFE_DESTROY",
            "MainActivity destroyed (isFinishing=$isFinishing)."
        )
        // R3.5: the browser chooser host dies with this Activity.
        if (JarvisBrowserFileHost.fileChooserHost != null) {
            JarvisBrowserFileHost.fileChooserHost = null
        }
        BrainSigninGate.clear(this)
        pendingFileChooserCallback?.onReceiveValue(null)
        pendingFileChooserCallback = null
        pendingFileChooserParams = null
        pendingCameraPhotoUri = null
        super.onDestroy()
    }

    private fun startJarvisBackgroundService() {
        val intent = Intent(this, JarvisForegroundService::class.java)
        startServiceCompat(intent)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, JarvisForegroundService::class.java).apply {
            this.action = action
        }
        startServiceCompat(intent)
    }

    private fun startServiceCompat(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }
}

// 1.39.0: TopAppBar is @ExperimentalMaterial3Api in this Material3
// version (no other file in the app uses it yet, so there was no
// existing opt-in to follow).
/**
 * 2.4.5 Lane C — key-card origin kinara (pure faisla).
 * Jad (audit): Gemini key card Command (tab 0) + Home
 * (17) par hai, Settings (2) se card khulne ka raasta hi
 * nahi tha; drawer se ghum ke aane par wapas ka bharosa
 * sirf async back-stack par tha. Ab Settings se card
 * khule to origin yaad (wapas Settings), seedha Command
 * khule to origin saaf (wapas ka jhootha button nahi).
 * Origin button-click par turant set hota hai, effect
 * race nahi. Generic back-stack kayam hai.
 */
object KeyCardOrigin245 {
    const val TAB_COMMAND = 0
    const val TAB_SETTINGS = 2
    const val TAB_HOME = 17

    /** Card kholne wala tab hi origin; Command se khula
     *  to origin nahi (wahi ghar hai). Ajnabi tab null. */
    fun originAfterOpen(fromTab: Int): Int? =
        if (fromTab == TAB_SETTINGS || fromTab == TAB_HOME)
            fromTab else null

    /** Card wale tab (Command) par origin alag ho tabhi
     *  wapas wahi tab; warna generic back chalega. */
    fun backTab(origin: Int?, currentTab: Int): Int? =
        if (currentTab == TAB_COMMAND && origin != null &&
            origin != TAB_COMMAND) origin else null

    /** Seedha nav (drawer/request) purana origin saaf
     *  karta hai — card phir Command se khula mana
     *  jayega. Sirf key-card button origin kayam rakhta
     *  hai. */
    fun originAfterNav(
        origin: Int?, toTab: Int, viaKeyCardButton: Boolean
    ): Int? = if (viaKeyCardButton) origin else null

    fun wapasLine(origin: Int?): String? = when (origin) {
        TAB_SETTINGS ->
            "Key card Settings se khula tha bhai — " +
                "wapas Settings jaana ho to neeche wala " +
                "button dabao, Back bhi wahi le jayega."
        TAB_HOME ->
            "Key card Home se khula tha bhai — wapas " +
                "Home jaana ho to neeche wala button " +
                "dabao, Back bhi wahi le jayega."
        else -> null
    }

    fun kholoLine(): String =
        "Gemini key card kholo (Command par hai bhai) — " +
            "wapas yahi Settings par aa jaoge"
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun JarvisMainApp(
    onStartVoice: () -> Unit,
    onStopTask: () -> Unit,
    onSendTextCommand: (String) -> Unit,
    onRefreshServiceSettings: () -> Unit,
    onStopMic: () -> Unit = {},
    onRetryMic: () -> Unit = {},
    onSaveExportFile: (ByteArray, String) -> Unit = { _, _ -> },
    // See & Ask (demand-audit top slice, D7): photo Uri +
    // question → the service (threaded from setContent like
    // onSendTextCommand).
    onAskSeeAsk: (Uri, String) -> Unit = { _, _ -> },
    // 1.36.7-PRO: Work tab buttons — direct service actions
    // (Resume / Restart / Discard), threaded from setContent
    // like onSendTextCommand.
    onResumeWorkTask: (String) -> Unit = {},
    onRestartWorkTask: (String) -> Unit = {},
    onDiscardWorkTask: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { JarvisPreferences(context) }
    // 1.98.0-PRO (vc163): page/state recovery — restart/process
    // death ke baad wahi section, back dabane par pichhla page.
    // Explicit intent + pending preview restore se upar hain.
    val validTabs1980 = remember { APP_SECTIONS.map { it.index }.toSet() }
    val pageSnapshot1980 = remember { PageState1980.decode(prefs.pageState1980) }
    var selectedTab by remember {
        mutableIntStateOf(
            PageState1980.restoreTab(
                pageSnapshot1980, validTabs1980, System.currentTimeMillis(),
                pendingPreview = com.jarvis.autonomous.data.ProjectStore.pendingPreviewProject != null
            )
        )
    }
    var backStack1980 by remember {
        mutableStateOf(
            PageState1980.sanitizeStack(
                pageSnapshot1980?.backStack ?: emptyList(), validTabs1980, selectedTab
            )
        )
    }
    var prevTab1980 by remember { mutableIntStateOf(selectedTab) }
    var backNav1980 by remember { mutableStateOf(false) }
    // 2.4.5 Lane C: key-card origin (Settings/Home se
    // khula to wapas wahi; seedha Command = null).
    var keyCardOrigin245 by remember {
        mutableStateOf<Int?>(null)
    }
    LaunchedEffect(selectedTab, backStack1980) {
        if (selectedTab != prevTab1980) {
            if (!backNav1980) {
                backStack1980 = PageState1980.push(backStack1980, prevTab1980, selectedTab, validTabs1980)
            }
            backNav1980 = false
            prevTab1980 = selectedTab
        }
        val old = PageState1980.decode(prefs.pageState1980)
        prefs.pageState1980 = PageState1980.encode(
            (old ?: PageState1980.Snapshot()).copy(
                tab = selectedTab, backStack = backStack1980,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }
    // 2.3.2 idle poll band: pending preview StateFlow se,
    // 700ms loop nahi (idle fetch 0).
    val pendingPreview by com.jarvis.autonomous.data.ProjectStore
        .pendingPreviewFlow.collectAsState()
    LaunchedEffect(pendingPreview) {
        if (pendingPreview != null) {
            keyCardOrigin245 = KeyCardOrigin245
                .originAfterNav(keyCardOrigin245, 4, false)
            selectedTab = 4
        }
    }
    // 2.3.2 CEO Phase 1: adhura kaam restart card — checkpoint
    // taaza ho to chat me ek line (bolna nahi, silent start),
    // phir checkpoint saaf taaki dobara na aaye.
    LaunchedEffect(Unit) {
        val cp = com.jarvis.autonomous.agent.JarvisBrain
            .loadCheckpoint()
        if (cp != null &&
            com.jarvis.autonomous.agent.TaskCheckpoint232.fresh(
                cp, System.currentTimeMillis())) {
            com.jarvis.autonomous.data.JarvisStateRepository
                .addChatMessage(
                    "Jarvis",
                    com.jarvis.autonomous.agent.TaskCheckpoint232
                        .restartCardLine(cp))
        }
        if (cp != null) {
            com.jarvis.autonomous.agent.JarvisBrain
                .saveCheckpoint(null)
        }
    }

    // 1.77.0-PRO (vc142): first-run checklist decision. Purana user
    // (paired / licence active / key saved) silently completed mark
    // hota hai — use checklist kabhi nahi dikhti. Fresh install par
    // checklist full-screen aati hai; skip par Jarvis Home se resume.
    var showOnboarding by remember {
        val licenceActivated = context.getSharedPreferences(
            LicencePrefs.PREFS_NAME, Context.MODE_PRIVATE
        ).getBoolean(LicencePrefs.KEY_ACTIVATED, false)
        val decision = OnboardingPolicy.decide(
            state = prefs.onboardingState,
            paired = prefs.pairingPaired,
            licenceActivated = licenceActivated,
            apiKeySaved = prefs.apiKey.isNotBlank()
        )
        if (decision == OnboardingPolicy.Decision.SKIP_EXISTING_USER) {
            prefs.onboardingState = "completed"
        }
        mutableStateOf(decision == OnboardingPolicy.Decision.SHOW)
    }

    // 1.39.0: hamburger drawer + full screen. drawerState/scope open
    // and close the drawer; browserFullscreen is reported by the
    // Browser tab (its Exit/Fullscreen toggle) and hides the
    // TopAppBar while the browser is fullscreen, so the page fills
    // the whole app window. The drawer header (Google email +
    // licence) refreshes every time the drawer opens, so an
    // activation done in the Licence screen is never stale here.
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    // 1.98.0: Back = drawer band, phir pichhla page, phir home;
    // home par Back normal app-band (handler disabled).
    BackHandler(enabled = drawerState.isOpen || backStack1980.isNotEmpty() || selectedTab != 0 ||
        KeyCardOrigin245.backTab(keyCardOrigin245, selectedTab) != null) {
        if (drawerState.isOpen) {
            drawerScope.launch { drawerState.close() }
        } else if (KeyCardOrigin245.backTab(
                keyCardOrigin245, selectedTab) != null) {
            // 2.4.5: key card Settings/Home se khula tha
            // — Back pehle origin par, generic stack
            // uske baad kayam.
            val originTab = KeyCardOrigin245.backTab(
                keyCardOrigin245, selectedTab)!!
            keyCardOrigin245 = null
            backNav1980 = true
            selectedTab = originTab
        } else {
            PageState1980.back(backStack1980, selectedTab, validTabs1980)?.let { (tab, rest) ->
                backNav1980 = true
                backStack1980 = rest
                selectedTab = tab
            }
        }
    }
    var browserFullscreen by remember { mutableStateOf(false) }
    val hideTopBar = selectedTab == 5 && browserFullscreen
    var drawerGoogleEmail by remember { mutableStateOf<String?>(null) }
    var drawerLicenceActive by remember { mutableStateOf(false) }
    LaunchedEffect(drawerState.isOpen) {
        if (!drawerState.isOpen) return@LaunchedEffect
        drawerLicenceActive = context.getSharedPreferences(
            LicencePrefs.PREFS_NAME, Context.MODE_PRIVATE
        ).getBoolean(LicencePrefs.KEY_ACTIVATED, false)
        val status = withContext(Dispatchers.IO) { GoogleClient.getStatus(context) }
        drawerGoogleEmail = when (status) {
            is GoogleClient.StatusResult.Ok -> status.email
            is GoogleClient.StatusResult.Err -> null
        }
    }

    // 1.4.4 launch-bounce catcher: first composition = first UI.
    // Written ONCE per process (guarded by LaunchSession) — a
    // previous session with LAUNCH_START but no LAUNCH_UI died
    // during startup. This is composition, not a drawn frame;
    // that distinction is documented, not hidden.
    LaunchedEffect(Unit) {
        if (!LaunchSession.uiStable) {
            LaunchSession.markUiStable()
            JarvisStateRepository.addDiagnostic(
                "launch", "LAUNCH_UI", "First UI composition shown."
            )
        }
    }

    // R3.3/R3.9: intent-driven tab switch (overlay action / FCM
    // tap). One-shot: consumed + cleared here.
    val openTabRequest by JarvisStateRepository.openTabRequest.collectAsState()
    LaunchedEffect(openTabRequest) {
        val tab = openTabRequest ?: return@LaunchedEffect
        keyCardOrigin245 = KeyCardOrigin245
            .originAfterNav(keyCardOrigin245, tab, false)
        selectedTab = tab
        JarvisStateRepository.clearOpenTabRequest()
    }

    // 1.36.10: one-shot permission requests from the agent
    // (HEALTH_READ / UPI_HELPER spending). Same shape as the
    // tab-switch request above — MainActivity consumes + clears.
    // Health Connect permissions are requested as ordinary
    // runtime permissions (the system routes them to the Health
    // Connect UI); SMS is a single runtime permission. A deny is
    // reported in chat honestly — the engine never retries, and
    // the user re-asks by voice when ready.
    val healthPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (!result.values.all { it }) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Health permission nahi mili — Settings se Health Connect allow karo, phir dobara poochho."
            )
        }
    }
    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "SMS permission nahi mili — Settings se SMS allow karo, phir dobara poochho."
            )
        }
    }
    // 1.42.0 (N5 routines, location triggers): fine + coarse
    // location, asked only when the user creates a location
    // routine. A deny just means that routine cannot be created
    // (the engine says so honestly) — nothing else breaks.
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (!result.values.all { it }) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Location permission nahi mili — Settings se Location allow karo, phir routine dobara banao."
            )
        }
    }

    val pendingPermissionRequest by JarvisStateRepository.pendingPermissionRequest.collectAsState()
    LaunchedEffect(pendingPermissionRequest) {
        val kind = pendingPermissionRequest ?: return@LaunchedEffect
        JarvisStateRepository.clearPermissionRequest()
        when (kind) {
            JarvisStateRepository.PermissionKind.HEALTH -> {
                healthPermissionLauncher.launch(
                    arrayOf(
                        "android.permission.health.READ_SLEEP",
                        "android.permission.health.READ_STEPS",
                        "android.permission.health.READ_EXERCISE"
                    )
                )
            }
            JarvisStateRepository.PermissionKind.SMS -> {
                smsPermissionLauncher.launch(Manifest.permission.READ_SMS)
            }
            JarvisStateRepository.PermissionKind.LOCATION -> {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
        }
    }

    // 1.4.0 wiring: ONE shared browser host for Browser + Projects tabs.
    val browserHost = remember { BrowserHostState() }
    browserHost.onShowBrowserTab = { selectedTab = 5 }
    DisposableEffect(browserHost) {
        JarvisBrowserHost.current = browserHost
        onDispose {
            if (JarvisBrowserHost.current === browserHost) JarvisBrowserHost.current = null
        }
    }

    // 1.4.12: NO first-run voice overlay any more — Swara
    // needs no local model, so there is nothing to copy and
    // nothing to block the chat for. Launch only seeds the
    // Swara ON/OFF flow from prefs and deletes the legacy
    // bundled-voice model dir in the background on first
    // 1.4.12 run (best-effort, never blocking speech).
    LaunchedEffect(Unit) {
        // Seed the Swara ON/OFF flow from prefs at launch.
        JarvisStateRepository.setSwaraEnabled(prefs.swaraEnabled)
        Thread {
            runCatching { com.jarvis.autonomous.voice.AwaazTap240.puranaModelSaaf(context) }
        }.start()
    }

    // C-B13: the permission-result map is HANDLED, not ignored.
    // A denied mic permission explains itself in a banner, can be
    // re-requested from that banner, and disables voice UI until
    // granted (re-checked on every resume, so granting it in
    // Settings clears the banner on return).
    var micPermissionDenied by remember { mutableStateOf(false) }
    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        micPermissionDenied =
            result[Manifest.permission.RECORD_AUDIO] != true
    }
    val mainLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(mainLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                micPermissionDenied = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            }
        }
        mainLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { mainLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        // vc142: fresh install par permissions checklist me ek-ek
        // karke wajah ke saath mangi jati hain — launch par ek saath
        // barrage nahi. Purane/completed user par purana behaviour.
        if (showOnboarding) return@LaunchedEffect
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        runtimePermissionLauncher.launch(perms.toTypedArray())
    }

    // 1.39.0: hamburger drawer + full screen. The bottom tab bar is
    // GONE — every section lives in the drawer (AppNavigation.kt),
    // and the content takes the whole screen. The TopAppBar holds
    // the hamburger (top left) + the current section name; the
    // Browser tab hides it in fullscreen (hideTopBar) so the page
    // fills the whole app window.
    if (showOnboarding) {
        OnboardingScreen(
            prefs = prefs,
            onFinish = { showOnboarding = false },
            onSkip = { showOnboarding = false },
            onOpenLicence = {
                // Checklist in_progress rehti hai — wapas launch par
                // ya Jarvis Home se wahi step resume hoga.
                showOnboarding = false
                selectedTab = 6
            },
            onStarter = { starter ->
                showOnboarding = false
                selectedTab = 0
                onSendTextCommand(starter)
            }
        )
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawer(
                selectedTab = selectedTab,
                googleEmail = drawerGoogleEmail,
                licenceActivated = drawerLicenceActive,
                onSelectTab = { index ->
                    keyCardOrigin245 = KeyCardOrigin245
                        .originAfterNav(
                            keyCardOrigin245, index, false)
                    selectedTab = index
                    drawerScope.launch { drawerState.close() }
                }
            )
        }
    ) {
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            if (!hideTopBar) {
                TopAppBar(
                    title = {
                        Text(
                            sectionLabel(selectedTab),
                            fontWeight = FontWeight.Bold,
                            fontFamily = JarvisTheme.DisplayFont
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { drawerScope.launch { drawerState.open() } }
                        ) {
                            Icon(
                                Icons.Default.Menu,
                                contentDescription = "Menu kholo"
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            when (selectedTab) {
                0 -> CommandCenterScreen(
                    onStartVoice = onStartVoice,
                    onStopTask = onStopTask,
                    onSendTextCommand = onSendTextCommand,
                    onNavigatePermissions = { selectedTab = 1 },
                    voiceDisabled = micPermissionDenied,
                    onStopMic = onStopMic,
                    onRetryMic = onRetryMic,
                    onSaveExportFile = onSaveExportFile,
                    onNavigateBrowser = { selectedTab = 5 },
                    // See & Ask (1.69.0, D7): only the ask action
                    // is threaded in — the photo state + launchers
                    // live in CommandCenterScreen, reusing the
                    // 1.68.0 chat camera/gallery plumbing in ask
                    // mode (SPEC §3.5 launcher swap).
                    onAskSeeAsk = onAskSeeAsk,
                    keyCardOrigin245 = keyCardOrigin245,
                    onKeyCardBack245 = {
                        val originTab = KeyCardOrigin245
                            .backTab(keyCardOrigin245, selectedTab)
                        if (originTab != null) {
                            keyCardOrigin245 = null
                            backNav1980 = true
                            selectedTab = originTab
                        }
                    }
                )

                1 -> PermissionsChecklistScreen()

                2 -> AiBrainSettingsScreen(
                    prefs = prefs,
                    onSettingsUpdated = onRefreshServiceSettings,
                    onOpenKeyCard245 = {
                        keyCardOrigin245 = KeyCardOrigin245
                            .originAfterOpen(selectedTab)
                        selectedTab =
                            KeyCardOrigin245.TAB_COMMAND
                    }
                )

                3 -> MemoryRoutinesLogsScreen(
                    prefs = prefs,
                    onRunRoutineNow = { prompt ->
                        selectedTab = 0
                        onSendTextCommand(prompt)
                    },
                    onOpenSkillsTab = { selectedTab = 10 }
                )

                4 -> ProjectsScreen(browserHost)

                5 -> BrowserScreen(
                    browserHost,
                    onBrowserFullscreenChanged = { browserFullscreen = it }
                )

                6 -> LicenceScreen()

                7 -> WhiteboardScreen()

                8 -> TerminalScreen()

                9 -> TrainedJarvisScreen()

                10 -> SkillsScreen()

                11 -> FilesScreen()

                12 -> CallsScreen()

                // 1.36.7-PRO: Work tab — the task list (WorkScreen).
                13 -> WorkScreen(
                    onResumeTask = onResumeWorkTask,
                    onRestartTask = onRestartWorkTask,
                    onDiscardTask = onDiscardWorkTask,
                    onSendTextCommand = onSendTextCommand
                )

                // 1.37.0-PRO: Live tab — YouTube live stream control
                // panel (LiveScreen.kt). 1.53.0: + chat, multistream,
                // camera, privacy pause.
                14 -> LiveScreen()

                // 1.52.0-PRO: Automation section — the durable
                // Automation entity + Flow→post chains.
                // Section 15 on this tip (Live already takes 14).
                15 -> AutomationScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.65.0-PRO: Phone Control section — the hidden-
                // display agent, watchdog bootstrap, self-check,
                // seat queue, triage whitelist, global pause.
                // Section 16 on this tip (Automation takes 15).
                16 -> PhoneControlScreen()

                // 1.68.0 amendment: Jarvis Home — the permanent
                // non-chat blocks that used to sit above the chat
                // in Command (header/accessibility, Mic off,
                // TrustStrip, telemetry/STOP, plan, Automation
                // info, Whiteboard entry, Documents/Phone-par-
                // yaad-rakho). Command (0) is chat-only now.
                // Section 17: indices 0..16 never renumber.
                17 -> JarvisHomeScreen(
                    onStopTask = onStopTask,
                    onNavigatePermissions = { selectedTab = 1 },
                    onStopMic = onStopMic,
                    onStartVoice = onStartVoice,
                    voiceDisabled = micPermissionDenied,
                    onResumeOnboarding = { showOnboarding = true },
                    onOpenKeyCard245 = {
                        keyCardOrigin245 = KeyCardOrigin245
                            .originAfterOpen(selectedTab)
                        selectedTab =
                            KeyCardOrigin245.TAB_COMMAND
                    }
                )

                // Cafe 1: CSC-on-phone section 18.
                18 -> CafeScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.83.0 (vc148): Muse surfaces v1 section 19.
                19 -> SurfacesScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.83.0 (vc148): Memory UI section 20.
                20 -> MemoryUiScreen()

                // 1.84.0 (vc149): Triage & Trust section 21.
                21 -> TriageTrustScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.85.0 (vc150): Share & Surface section 22.
                22 -> ShareSurfaceScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.86.0 (vc151): Voice & Research section 23.
                // Tap interrupt = stop task/speech service action.
                23 -> VoiceResearchScreen(
                    onSendTextCommand = onSendTextCommand,
                    onStopSpeaking = onStopTask
                )

                // 1.87.0 (vc152): Lite & People section 24.
                24 -> LitePeopleScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.88.0 (vc153): Creator & MCP section 25.
                25 -> CreatorMcpScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.89.0 (vc154): Spaces & Connectors section 26.
                26 -> SpacesConnectorsScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.90.0 (vc155): Gmail, Drive & Activity section 27.
                27 -> GmailDriveActivityScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.92.0 (vc157): Subagent Team section 28.
                28 -> SubagentTeamScreen(
                    onSendTextCommand = onSendTextCommand
                )

                // 1.98.0-PRO (vc163): Logs alag section 29 — har log
                // details, kab-se-kab-tak range, PDF export/share.
                29 -> LogsScreen()

                // 2.4.2 P1: phone-test checklist screen
                // (asal signal par khud tick).
                31 -> PhoneTestScreen242()

            }
        }
        }
    }
        // vc142: self-update prompt (auto check 6h me ek baar;
        // force/min-version par har baar, dismiss par chup).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 64.dp)
        ) {
            AppUpdateCard(prefs = prefs, autoCheck = true)
        }
        // C-B13 mic-permission explainer banner (above content).
        if (micPermissionDenied) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.ErrorTint)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Microphone permission nahi mili — voice band hai. " +
                            "Bina mic ke Jarvis sirf text commands par kaam karega.",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                runtimePermissionLauncher.launch(
                                    arrayOf(Manifest.permission.RECORD_AUDIO)
                                )
                            }
                        ) { Text("Dobara permission maango") }
                        Button(
                            onClick = { selectedTab = 1 },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Muted
                            )
                        ) { Text("Permissions kholo") }
                    }
                }
            }
        }
    }
    }
}

@Composable
fun CommandCenterScreen(
    onStartVoice: () -> Unit,
    onStopTask: () -> Unit,
    onSendTextCommand: (String) -> Unit,
    onNavigatePermissions: () -> Unit,
    /** C-B13: true while RECORD_AUDIO is denied — voice UI disabled. */
    voiceDisabled: Boolean = false,
    /** 1.4.2: mic-off + Retry for a dead loop (see banner below). */
    onStopMic: () -> Unit = {},
    onRetryMic: () -> Unit = {},
    /** 3c: captcha card's [Main solve karta hun] — opens tab 5. */
    onNavigateBrowser: () -> Unit = {},
    /** 1.35.0: export file save (SAF) — the Activity owns the launcher. */
    onSaveExportFile: (ByteArray, String) -> Unit = { _, _ -> },
    /** See & Ask (1.69.0, D7): photo Uri + question → the
     *  service. The photo state lives in this screen (the sheet
     *  trigger); the camera/gallery launchers are the shared
     *  1.68.0 chat launchers below, run in ask mode. */
    onAskSeeAsk: (Uri, String) -> Unit = { _, _ -> },
    // 2.4.5 Lane C: key-card origin — Settings/Home se
    // khula ho to wapas button; seedha Command = null.
    keyCardOrigin245: Int? = null,
    onKeyCardBack245: () -> Unit = {}
) {
    val agentState by JarvisStateRepository.agentState.collectAsState()
    // WAVE-2 (§D-8): true playback state — the avatar ring /
    // label must follow THIS for speaking, not agentState
    // (which is set at speak-request time, before audio).
    val playbackState by JarvisStateRepository.playbackState.collectAsState()
    // 1.68.0 amendment: currentGoal / stepInfo / planState /
    // isAccessibilityConnected are collected in JarvisHomeScreen
    // (section 17) now — Command is chat-only and no longer reads
    // them. agentState/playbackState stay (3D character ring).
    val chatHistory by JarvisStateRepository.chatHistory.collectAsState()
    // 1.68.0 (§8.2): the retained screen frame for the latest
    // SHOW_SCREEN result — rendered under that OCR text line.
    val screenFrame by JarvisStateRepository.screenFrame.collectAsState()

    // 1.98.0: aadha likha draft restart ke baad wapas (sensitive
    // draft kabhi save nahi hota — PageState1980.safeDraft).
    val draftContext1980 = LocalContext.current
    var textInput by remember {
        mutableStateOf(
            PageState1980.decode(JarvisPreferences(draftContext1980).pageState1980)?.draft ?: ""
        )
    }
    val whiteboardContext = LocalContext.current

    // 1.35.0 (chat sections §3 + export §4): section state, chip
    // row, export sheet, and the section-grouped transcript.
    // 1.68.0: hoisted from the scroll Column to function scope —
    // the auto-scroll effects, upload launchers, hold-to-talk and
    // the side panel (all function-scope, above/below the Column)
    // use selectedSectionId / persistChatNow / chatSections, and
    // vals declared inside the Column lambda are invisible there
    // (that scoping broke CI compileDebugKotlin). The Column body
    // below still reads them — function scope encloses it.
    // whiteboardContext/appContext sit above this block too —
    // persistChatNow's lambda captures whiteboardContext, and a
    // capture must be declared before the lambda.
    val chatSections by JarvisStateRepository.chatSections.collectAsState()
    var selectedSectionId by remember {
        mutableStateOf<String?>(
            PageState1980.decode(JarvisPreferences(whiteboardContext).pageState1980)
                ?.chatSectionId?.ifBlank { null }
        )
    }
    // 1.98.0: chuna section + draft persist (debounced merge).
    LaunchedEffect(textInput, selectedSectionId) {
        kotlinx.coroutines.delay(400)
        val p = JarvisPreferences(whiteboardContext)
        val old = PageState1980.decode(p.pageState1980) ?: PageState1980.Snapshot()
        p.pageState1980 = PageState1980.encode(
            old.copy(
                chatSectionId = selectedSectionId ?: "",
                draft = PageState1980.safeDraft(textInput),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }
    // 1.79.0 (vc144): har section alag — default view is the
    // CURRENT section only, never the mixed "Sabhi chats".
    // (Panel se "Sabhi" ab bhi chun sakte hain, par shuruaat
    // hamesha apne section se; naya chat bilkul blank.)
    var sectionDefaultApplied by remember { mutableStateOf(false) }
    LaunchedEffect(chatSections) {
        if (!sectionDefaultApplied && chatSections.isNotEmpty()) {
            sectionDefaultApplied = true
            if (selectedSectionId == null || chatSections.none { it.id == selectedSectionId }) {
                selectedSectionId = chatSections.last().id
            }
        }
    }
    var showExportSheet by remember { mutableStateOf(false) }
    var renameSection by remember { mutableStateOf<ChatSection?>(null) }
    var renameText by remember { mutableStateOf("") }
    var moveMessage by remember { mutableStateOf<ChatEntry?>(null) }
    // 2.3.3 Lane-2: Command chat ke asal result ka show-popup
    // (media/file/website) — wahi JarvisShowPopup233 jo Brain
    // Test me hai. Null = band.
    var popupMessage233 by remember { mutableStateOf<String?>(null) }
    val exportScope = rememberCoroutineScope()
    val sectionById = chatSections.associateBy { it.id }
    // Blank sectionId (greeting seed, pre-section lines) counts
    // under the first section.
    val effectiveSectionId: (ChatEntry) -> String = { entry ->
        entry.sectionId.ifBlank { chatSections.firstOrNull()?.id ?: "" }
    }
    val persistChatNow: () -> Unit = {
        runCatching {
            val prefs = JarvisPreferences(whiteboardContext)
            prefs.saveChatHistory(JarvisStateRepository.chatHistory.value)
            prefs.saveChatSections(JarvisStateRepository.chatSections.value)
        }
    }
    // 1.4.2: terminal mic death banner state (service-written).
    val micFatal by JarvisStateRepository.micFatal.collectAsState()
    // (micLoopEnabled's normal "Mic off" control moved to Jarvis
    // Home; the mic-fatal/reconnecting banners below are transient
    // and stay here, active-only.)
    // 1.4.5 (item 4): reconnecting banner state (service-written
    // while the user-enabled loop auto-revives; null = connected
    // or loop off).
    val micReconnecting by JarvisStateRepository.micReconnecting.collectAsState()


    // 1.68.0 (§4.3): auto-scroll — the latest chat is visible
    // without manual scrolling. A manual scroll-up suppresses it
    // (the "Neeche jao ↓" button re-arms it); a section switch, a
    // user send, or tapping the input bar re-arms it. First
    // composition lands at the bottom.
    val commandScrollState = rememberScrollState()
    var autoScrollArmed by remember { mutableStateOf(true) }
    val userScrolledUp by remember {
        derivedStateOf { commandScrollState.value < commandScrollState.maxValue - 200 }
    }
    LaunchedEffect(chatHistory.size) {
        if (!autoScrollArmed) return@LaunchedEffect
        // maxValue is 0 until the first layout — wait for it.
        snapshotFlow { commandScrollState.maxValue }.first { it > 0 }
        val distance = commandScrollState.maxValue - commandScrollState.value
        if (distance > 3 * commandScrollState.viewportSize) {
            commandScrollState.scrollTo(commandScrollState.maxValue)
        } else {
            commandScrollState.animateScrollTo(commandScrollState.maxValue)
        }
    }
    LaunchedEffect(userScrolledUp) {
        if (userScrolledUp) autoScrollArmed = false
    }
    LaunchedEffect(selectedSectionId) {
        // 1.91.0: selection is real — new messages land in the
        // section the user selected, not always the last one.
        JarvisStateRepository.setSelectedSection(selectedSectionId)
        autoScrollArmed = true
        snapshotFlow { commandScrollState.maxValue }.first { it > 0 }
        commandScrollState.scrollTo(commandScrollState.maxValue)
    }

    // 1.68.0 (§5): chat side panel state. Back closes the panel
    // first (never the app). Archive counts are read only when the
    // panel opens (≤500 entries — cheap; never on every recomposition).
    var showChatPanel by remember { mutableStateOf(false) }
    BackHandler(enabled = showChatPanel) { showChatPanel = false }
    val archiveCounts = remember(showChatPanel) {
        if (showChatPanel) {
            JarvisPreferences(whiteboardContext).getChatArchive()
                .groupingBy { it.sectionId }.eachCount()
        } else emptyMap()
    }
    // 1.68.0 (§5.3): swipe from the right edge of the transcript
    // opens the panel (the "Chats" button is the reliable path;
    // the swipe is a convenience). Only a drag that STARTS within
    // 48 dp of the right edge counts — a chip-row horizontal
    // scroll is a child gesture and never reaches this detector.
    var swipeWidthPx by remember { mutableIntStateOf(0) }
    var swipeFromEdge by remember { mutableStateOf(false) }
    var swipeTotalPx by remember { mutableFloatStateOf(0f) }

    // 1.68.0 (§7.2): chat-scoped upload launchers — separate from
    // the WebView's pendingFileChooserCallback (the two must never
    // share a callback slot). Results go through the Trained
    // ingestion path (same as the Trained tab) + a chat line
    // "📎/🖼 <name> — Memory me save ho gaya"; the extracted text
    // becomes context for the next engine turn via the existing
    // Trained-merge path (no new context channel).
    val chatIngestion = remember {
        TrainedIngestion(
            whiteboardContext,
            DocumentMemoryStore(FileDocumentStorage(whiteboardContext)),
            MemoryClient(whiteboardContext.applicationContext),
            SemanticMemoryCoordinator.getInstance(whiteboardContext)
        )
    }
    var chatUploading by remember { mutableStateOf(false) }
    var chatPhotoUri by remember { mutableStateOf<Uri?>(null) }
    // See & Ask (1.69.0, SPEC §3.5 launcher swap): the 1.68.0
    // chat camera/gallery launchers below are SHARED. In ingest
    // mode (default) a photo goes to Trained memory; in ask mode
    // (pendingPhotoForSeeAsk, set by the See & Ask buttons before
    // launching) the same launcher result opens the See & Ask
    // sheet instead and NEVER touches ingestion/memory. One set
    // of launchers, two explicit modes — no duplicate plumbing.
    var seeAskPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPhotoForSeeAsk by remember { mutableStateOf(false) }
    val uploadScope = rememberCoroutineScope()
    // 1.68.0: hoisted from the scroll Column to function scope —
    // the "Neeche jao ↓" button below the Column uses it too (a
    // val declared inside the Column lambda is invisible there).
    val uiScope = rememberCoroutineScope()
    fun chatDisplayName(uri: Uri): String {
        return runCatching {
            whiteboardContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }
    fun runChatIngest(
        label: String,
        icon: String,
        block: suspend () -> TrainedIngestion.IngestResult
    ) {
        uploadScope.launch {
            chatUploading = true
            val result = runCatching { block() }
                .getOrElse { TrainedIngestion.IngestResult.Err(it.javaClass.simpleName) }
            chatUploading = false
            when (result) {
                is TrainedIngestion.IngestResult.Ok -> {
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", "$icon $label — Memory me save ho gaya"
                    )
                    persistChatNow()
                }
                is TrainedIngestion.IngestResult.Err -> {
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", "$label save nahi hua — dobara try karo (${result.reason})"
                    )
                    persistChatNow()
                }
            }
        }
    }
    // 2.0.7 bada order: upload chat jaise — attach -> bhejo ->
    // analysis show. Document/image/file/audio/video analysis
    // AI Mode guest pehle (Brain file lane, bina login bhi).
    fun runChatAnalysis(uri: Uri, name: String, mime: String) {
        val prefsNow = JarvisPreferences(whiteboardContext)
        if (!prefsNow.brainEnabled) {
            // Workflow audit: chup skip nahi, saaf wajah.
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "$name mil gayi bhai, par Brain OFF hai — analysis ke " +
                    "liye Settings me Brain ON karo, phir dobara bhejo.")
            persistChatNow()
            return
        }
        uploadScope.launch {
            val bytes = runCatching {
                whiteboardContext.contentResolver.openInputStream(uri)?.use {
                    it.readBytes()
                }
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) return@launch
            if (bytes.size > 20 * 1024 * 1024) {
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    "$name bahut badi hai bhai (20MB se upar) — analysis " +
                        "ke liye chhoti file bhejo.")
                persistChatNow()
                return@launch
            }
            JarvisStateRepository.addChatMessage(
                "Jarvis", "📎 $name mil gayi — analysis kar raha hoon…")
            persistChatNow()
            val outcome = JarvisBrain.adapter(prefsNow).fileChat(
                BrainMediaPolicy.analysisQuestion(mime, name),
                listOf(name to bytes),
                onProgress = { line ->
                    JarvisStateRepository.setHudSubagentLine(line.take(90))
                }
            )
            JarvisStateRepository.setHudSubagentLine("")
            val line = when (outcome) {
                is BrainOutcome.Success ->
                    "📎 $name analysis:\n" + outcome.text.ifBlank {
                        "Analysis khaali aaya bhai — dobara bhejo." }
                is BrainOutcome.Failure -> outcome.line
            }
            JarvisStateRepository.addChatMessage("Jarvis", line)
            persistChatNow()
        }
    }
    fun ingestChatUri(uri: Uri) {
        val mime = runCatching {
            whiteboardContext.contentResolver.getType(uri)
        }.getOrNull() ?: ""
        val name = chatDisplayName(uri)
        when {
            mime == "application/pdf" || uri.toString().endsWith(".pdf", ignoreCase = true) ->
                runChatIngest(name, "📎") { chatIngestion.ingestPdf(uri, name) }
            mime.startsWith("image/") ->
                runChatIngest(name, "🖼") { chatIngestion.ingestImage(uri, name) }
            mime.startsWith("audio/") || mime.startsWith("video/") -> {
                // Audio/video memory text nahi — seedha analysis.
                runChatAnalysis(uri, name, mime)
                return
            }
            else -> {
                val text = runCatching {
                    whiteboardContext.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull() ?: ""
                runChatIngest(name, "📎") { chatIngestion.ingestText(name, text, "pasted") }
            }
        }
        runChatAnalysis(uri, name, mime)
    }
    val pickChatDocs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> uris.forEach { ingestChatUri(it) } }
    val pickChatImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (pendingPhotoForSeeAsk) {
            pendingPhotoForSeeAsk = false
            if (uri != null) seeAskPhotoUri = uri
        } else if (uri != null) {
            ingestChatUri(uri)
        }
    }
    val takeChatPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        if (pendingPhotoForSeeAsk) {
            pendingPhotoForSeeAsk = false
            // seeAskPhotoUri was set before launch (sheet
            // trigger); a cancelled capture clears it.
            if (!ok) seeAskPhotoUri = null
        } else {
            val uri = chatPhotoUri
            if (ok && uri != null) {
                runChatIngest("photo", "🖼") { chatIngestion.ingestImage(uri, "photo") }
            }
        }
    }
    fun launchChatCamera(forSeeAsk: Boolean = false) {
        // Same pattern as launchBrowserCamera (FileProvider cache
        // URI) but chat-scoped: ingest mode goes to Trained
        // ingestion, ask mode to the See & Ask sheet — never to
        // the WebView's file-chooser callback. The ask-mode cache
        // file keeps the seeask-photo-* name so the service
        // deletes it after the ask (privacy, SPEC P8).
        pendingPhotoForSeeAsk = forSeeAsk
        val file = java.io.File(
            whiteboardContext.cacheDir,
            if (forSeeAsk) "seeask-photo-${System.currentTimeMillis()}.jpg"
            else "chat-photo-${System.currentTimeMillis()}.jpg"
        )
        val uri = runCatching {
            FileProvider.getUriForFile(
                whiteboardContext, "${whiteboardContext.packageName}.fileprovider", file
            )
        }.getOrNull()
        if (uri == null) {
            JarvisStateRepository.addChatMessage(
                "Jarvis", "Camera photo URI nahi bani — picker khul raha hai."
            )
            persistChatNow()
            pickChatImage.launch("image/*")
            return
        }
        if (forSeeAsk) seeAskPhotoUri = uri else chatPhotoUri = uri
        runCatching { takeChatPhoto.launch(uri) }.onFailure {
            if (forSeeAsk) seeAskPhotoUri = null else chatPhotoUri = null
            pickChatImage.launch("image/*")
        }
    }
    val requestChatCameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchChatCamera(pendingPhotoForSeeAsk)
        } else {
            // Deny → picker fallback honestly, never a crash
            // (ask mode keeps ask mode: DA-8).
            JarvisStateRepository.addChatMessage(
                "Jarvis", "Camera permission nahi mili — picker khul raha hai."
            )
            persistChatNow()
            pickChatImage.launch("image/*")
        }
    }
    fun launchChatCameraOrRequest(forSeeAsk: Boolean = false) {
        pendingPhotoForSeeAsk = forSeeAsk
        if (ContextCompat.checkSelfPermission(
                whiteboardContext, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            launchChatCamera(forSeeAsk)
        } else {
            runCatching {
                requestChatCameraPermission.launch(Manifest.permission.CAMERA)
            }.onFailure { pickChatImage.launch("image/*") }
        }
    }
    fun launchSeeAskGallery() {
        pendingPhotoForSeeAsk = true
        pickChatImage.launch("image/*")
    }

    // 1.68.0 (§7.3): hold-to-talk state. `holding` is the finger
    // (press ≥ 300 ms); `holdPartialText` is the live partial from
    // the FGS (shown greyed in the field as "Sun raha hoon…
    // <partial>"); `pendingHoldText` is a final that arrived
    // mid-hold (sent on finger-up); `holdSendPending` waits for
    // the FGS round-trip when the finger lifts before any final.
    var holding by remember { mutableStateOf(false) }
    var pendingHoldText by remember { mutableStateOf<String?>(null) }
    var holdSendPending by remember { mutableStateOf(false) }
    // Holding pulse — the mic button fills + pulses while the
    // user holds it (§7.3), so the hold is visible at a glance.
    val holdPulseTransition = rememberInfiniteTransition(label = "hold_pulse")
    val holdPulseScale by holdPulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hold_pulse_scale"
    )
    val holdPartialText by JarvisStateRepository.holdPartial.collectAsState()
    // 1.76.0 (vc141 point 5): loop live-partial chat bubble.
    val loopPartialText by JarvisStateRepository.loopPartial.collectAsState()
    val holdFinalValue by JarvisStateRepository.holdFinal.collectAsState()
    fun sendHoldText(text: String) {
        autoScrollArmed = true
        onSendTextCommand(text)
    }
    LaunchedEffect(holdFinalValue) {
        val final = holdFinalValue ?: return@LaunchedEffect
        if (holdSendPending) {
            holdSendPending = false
            val text = JarvisStateRepository.takeHoldFinal()
            if (!text.isNullOrBlank()) sendHoldText(text)
        } else {
            // Final arrived while still holding — keep it for
            // finger-up; never send mid-hold.
            pendingHoldText = final
        }
    }
    fun startHold() {
        if (holding || voiceDisabled) return
        holding = true
        pendingHoldText = null
        JarvisStateRepository.takeHoldFinal()
        whiteboardContext.startService(
            Intent(whiteboardContext, JarvisForegroundService::class.java).apply {
                action = JarvisForegroundService.ACTION_HOLD_START
            }
        )
    }
    fun endHold() {
        if (!holding) return
        holding = false
        whiteboardContext.startService(
            Intent(whiteboardContext, JarvisForegroundService::class.java).apply {
                action = JarvisForegroundService.ACTION_HOLD_STOP
            }
        )
        val text = pendingHoldText
        if (!text.isNullOrBlank()) {
            pendingHoldText = null
            JarvisStateRepository.takeHoldFinal()
            sendHoldText(text)
        } else {
            // No final yet — the FGS publishes one on STOP; the
            // LaunchedEffect above sends it. Guarded: a lost
            // round-trip never sends a stale turn later.
            holdSendPending = true
            uploadScope.launch {
                // 1.76.0: STT fallback capture+transcribe can
                // take ~20 s; guard window widened (stale turns
                // are cleared on hold start).
                delay(25000)
                holdSendPending = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // 2.4.3 L3: key khana Command launch par sabse
        // upar — key blank ho tab pura card, key lagi ho
        // tab chhoti sach line. Home wala pura card kayam.
        // 1.68 chat-only niyam se takrao naam se: user ka
        // key-khana order upar hai (AUDIT_A item 5).
        val commandKeyPrefs = remember {
            JarvisPreferences(whiteboardContext)
        }
        KeyCardOrigin245.wapasLine(keyCardOrigin245)
            ?.let { line ->
                Text(line, fontSize = 12.sp)
                TextButton(onClick = onKeyCardBack245) {
                    Text("← Wapas jao")
                }
            }
        GeminiKeyCard242(commandKeyPrefs, commandLaunch = true)
        // 1.4.3: the whole content above the input bar scrolls as
        // ONE column — previously only the chat LazyColumn scrolled
        // (weight 1f) while the fixed header/avatar/cards squeezed
        // it to zero height on small screens and the tab looked
        // unscrollable. The input bar stays pinned below it.
        // 1.75.0 (VOICE_FIX C1): urgent cards PINNED above
        // the scroll — approval/captcha/doc/overlay/mic
        // never scroll away.
        // 3c (D3 human-assist-first + 3b doc confirm): the captcha
        // canvas + doc confirm card sit here, directly under the
        // bounce/breaker cards — the user sees them the moment they
        // open the Command tab. Neither card blocks the rest of the
        // tab; both are one-shot (a dismiss hides the card, the
        // underlying task stays paused/aborted as reported).
        val captchaAssist by JarvisStateRepository.captchaAssist.collectAsState()
        // (docConfirm is collected inside DocConfirmTransientCard.)
        // R3.10: the Talker card (progress / approval / doc) sits
        // above the captcha + doc cards — it is the Talker's live
        // state for this turn. Approve / Reject go to the FGS,
        // which hands the tap answer to the engine.
        val talkerCard by JarvisStateRepository.talkerCard.collectAsState()
        if (talkerCard != null) {
            TalkerCardView(
                card = talkerCard!!,
                onApprove = {
                    whiteboardContext.startService(
                        Intent(whiteboardContext, JarvisForegroundService::class.java).apply {
                            action = JarvisForegroundService.ACTION_ANSWER_BROWSER_APPROVAL
                            putExtra(JarvisForegroundService.EXTRA_APPROVAL_GRANTED, true)
                        }
                    )
                },
                onReject = {
                    whiteboardContext.startService(
                        Intent(whiteboardContext, JarvisForegroundService::class.java).apply {
                            action = JarvisForegroundService.ACTION_ANSWER_BROWSER_APPROVAL
                            putExtra(JarvisForegroundService.EXTRA_APPROVAL_GRANTED, false)
                        }
                    )
                },
                onDismiss = { JarvisStateRepository.clearTalkerCard() },
                onUploadFailure = {
                    // 1.78.0: explicit tap = consent. Redacted only.
                    val cardNow = talkerCard
                    if (cardNow != null) {
                        val kind = runCatching {
                            FailureKind.valueOf(cardNow.failureKind)
                        }.getOrDefault(FailureKind.UNKNOWN)
                        val data = NeverSilent1780.card(
                            kind, cardNow.body,
                            System.currentTimeMillis(), "1.78.0-PRO"
                        )
                        exportScope.launch {
                            val ok = CrashUploadClient.upload(
                                whiteboardContext, data, consent = true
                            )
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                if (ok) "Report bhej diya. Dhanyavaad."
                                else "Report nahi gaya — COPY karke bhej do."
                            )
                            if (ok) JarvisStateRepository.clearTalkerCard()
                        }
                    }
                }
            )
        }
        if (captchaAssist != null) {
            val captcha = captchaAssist!!
            CaptchaAssistCard(
                state = captcha,
                onSolveClick = onNavigateBrowser,
                onAbortClick = {
                    val durationS = ((System.currentTimeMillis() - captcha.receivedAtMs) / 1000L)
                        .coerceAtLeast(0L)
                    HubWsClient.instance?.sendCaptchaResolved(
                        captcha.taskId, captcha.site, solved = false, aborted = true, durationS = durationS
                    )
                    JarvisBackgroundBrowser.markCaptchaAborted(captcha.taskId, captcha.url)
                },
                onTimeout = {
                    JarvisStateRepository.setCaptchaAssist(
                        captcha.copy(status = CaptchaStatus.TIMED_OUT)
                    )
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "Captcha ka time khatam — task ruka hua hai. Jab solve karna ho, [Abhi solve karo] dabao."
                    )
                },
                onRecheckClick = {
                    uiScope.launch {
                        JarvisBackgroundBrowser.recheckCaptcha(whiteboardContext, captcha.taskId)
                    }
                },
                onReopenClick = {
                    JarvisStateRepository.setCaptchaAssist(
                        captcha.copy(
                            status = CaptchaStatus.ACTIVE,
                            receivedAtMs = System.currentTimeMillis()
                        )
                    )
                },
                onDismiss = { JarvisStateRepository.setCaptchaAssist(null) }
            )
        }
        // 1.68.0 amendment: Documents (test) + "Phone par yaad
        // rakho" moved to Jarvis Home (section 17) — Command is
        // chat-only. The doc-CONFIRM card stays here as a
        // transient, active-only card (shared composable, same
        // confirm behaviour) so a pending confirm is never
        // hidden behind a tab switch; it renders nothing when
        // no confirm is pending.
        DocConfirmTransientCard()
        // 1.4.4 overlay-visibility fix (user evidence: "overlay
        // permission NAHI mili hai"): the grant flow itself was
        // already correct (Permissions tab intent + ON_RESUME
        // status), but a launch-time overlay failure surfaced
        // ONLY as a notification + log line — easy to miss, and
        // then the HUD pill just never appears with no in-app
        // reason. So the Command tab now says so plainly, with a
        // one-tap grant. Shown only while the HUD toggle is ON
        // (AI Brain me OFF karne se ye band ho jata hai) and
        // re-checked on every resume, so granting in Settings
        // clears it on return. (Transient, active-only: it stays
        // in Command under the 1.68.0 amendment — a grant the user
        // must answer is never hidden on another tab.) NOTE: this
        // banner is unreachable
        // while every launch bounces (user cannot open the app)
        // — it helps AFTER the bounce is fixed, it is NOT part
        // of the bounce fix path (see LaunchBounceCatcher header).
        val overlayLifecycleOwner = LocalLifecycleOwner.current
        var overlayTick by remember { mutableIntStateOf(0) }
        DisposableEffect(overlayLifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) overlayTick++
            }
            overlayLifecycleOwner.lifecycle.addObserver(observer)
            onDispose { overlayLifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val overlayMissing = remember(overlayTick) {
            val hudOn = whiteboardContext
                .getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
                .getBoolean("floating_overlay_enabled", true)
            hudOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                !Settings.canDrawOverlays(whiteboardContext)
        }
        if (overlayMissing) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.AmberTint)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Overlay permission nahi mili — HUD pill nahi dikhega",
                        fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Ink
                    )
                    Text(
                        "Floating pill ke liye 'Draw over apps' chahiye. Grant dabakar system screen me Jarvis ke liye toggle ON karo. (Nahi chahiye to AI Brain me Floating HUD OFF kar do.) " +
                            "Agar app khulte hi band ho raha ho to in-app Grant nahi milega — tab manual route use karo: Android Settings > Apps > Jarvis > Display over other apps > Allow. Bounce fix ke baad granted-addView path phone par verify hoga.",
                        fontSize = 12.sp, color = JarvisTheme.Ink
                    )
                    Button(
                        onClick = {
                            whiteboardContext.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${whiteboardContext.packageName}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Grant Overlay Permission", color = JarvisTheme.OnDark, fontSize = 12.sp)
                    }
                }
            }
        }

        // 1.4.2 terminal mic death banner: the old UI showed
        // NOTHING when the recognizer died terminally — the user
        // saw on/off/on flapping and silence. This banner names
        // the reason + raw code, offers Retry (fresh start, not
        // the no-op re-tap), and a Mic Off button (previously
        // buttons only ever sent START).
        if (micFatal != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.ErrorTint)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mic band ho gaya",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = JarvisTheme.Error
                    )
                    Text(
                        text = micFatal!!.reason,
                        fontSize = 12.sp,
                        color = JarvisTheme.Ink
                    )
                    // 1.4.23-PRO: mic errors carry the real system
                    // recognizer code (see MicFatalState); -1 means
                    // no code applies — showing "-1" would be noise,
                    // so the line is hidden when code < 0.
                    if (micFatal!!.code >= 0) {
                        Text(
                            text = "Recognizer error code: ${micFatal!!.code}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = JarvisTheme.Muted
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRetryMic,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                        ) {
                            Text("Retry mic", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                        Button(
                            onClick = onStopMic,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) {
                            Text("Mic off", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        } else if (micReconnecting != null) {
            // 1.4.5 (item 4): reconnecting banner — the loop is
            // ENABLED and auto-reviving (NOT stopped). Shows the
            // reason + Retry (forces a fresh stop + start) + Mic
            // off (the only true off switch besides voice stop).
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.AmberTint)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mic dobara connect ho raha hai…",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = JarvisTheme.Ink
                    )
                    Text(
                        text = micReconnecting ?: "",
                        fontSize = 12.sp,
                        color = JarvisTheme.Ink
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRetryMic,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                        ) {
                            Text("Retry mic", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                        Button(
                            onClick = onStopMic,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) {
                            Text("Mic off", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // 1.79.0 (vc144): FIXED top chat-section bar — hamesha
        // visible, scroll ke saath gayab nahi. Current section
        // 2.0.1 (UI bug 20:00 IST): chat ka naam pura screen cover
        // karta tha — jad: title par maxLines/ellipsis nahi, lamba
        // naam wrap hokar bar ko pura screen bana deta tha. Ab do
        // bounded row: upar title ek line ellipsis, neeche teen
        // button barabar width. Kul height fix, chat saaf dikhega.
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = ResumeGate2010.displayTitle(
                    selectedSectionId?.let { sectionById[it]?.title } ?: "Sabhi chats"
                ) + "  \u25BE",
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
                    .clickable { showChatPanel = true }
                    .padding(vertical = 6.dp, horizontal = 2.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { showChatPanel = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text("Chats", color = JarvisTheme.OnDark, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = {
                        val newId = JarvisStateRepository.createEmptySection()
                        persistChatNow()
                        selectedSectionId = newId
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text("Naya chat", color = JarvisTheme.OnDark, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { showExportSheet = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text("Export", color = JarvisTheme.OnDark, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { swipeWidthPx = it.width }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            swipeFromEdge = offset.x > swipeWidthPx - 48.dp.toPx()
                            swipeTotalPx = 0f
                        },
                        onDragEnd = { swipeFromEdge = false; swipeTotalPx = 0f },
                        onDragCancel = { swipeFromEdge = false; swipeTotalPx = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            if (swipeFromEdge) {
                                swipeTotalPx += dragAmount
                                if (swipeTotalPx < -120.dp.toPx()) {
                                    showChatPanel = true
                                    swipeFromEdge = false
                                    swipeTotalPx = 0f
                                }
                            }
                        }
                    )
                }
                .verticalScroll(commandScrollState)
        ) {
        val filteredHistory = if (selectedSectionId == null) chatHistory
            else chatHistory.filter { effectiveSectionId(it) == selectedSectionId }
        val selectedSection = selectedSectionId?.let { sectionById[it] }

        // Export sheet (§4.1): format + scope + options → generate
        // on Dispatchers.IO with a progress line → Share / Save.
        var exportFormat by remember { mutableStateOf("PDF") }
        var exportIncludeSystem by remember { mutableStateOf(false) }
        var exportBusy by remember { mutableStateOf(false) }
        var exportStatus by remember { mutableStateOf("") }
        var exportFile by remember { mutableStateOf<File?>(null) }
        var exportBytes by remember { mutableStateOf<ByteArray?>(null) }
        var exportName by remember { mutableStateOf("") }
        // 1.36.10: the agent's CHAT_EXPORT stages its file in the
        // repository — seed the same card the UI-only export uses
        // (bytes + name + file) and open the sheet, so Share/Save
        // are one tap away. One-shot: consumed + cleared here.
        val pendingAgentExport by JarvisStateRepository.pendingAgentExport.collectAsState()
        LaunchedEffect(pendingAgentExport) {
            val staged = pendingAgentExport ?: return@LaunchedEffect
            JarvisStateRepository.clearPendingAgentExport()
            exportScope.launch(Dispatchers.IO) {
                val bytes = runCatching { File(staged.path).readBytes() }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (bytes != null) {
                        exportFile = File(staged.path)
                        exportBytes = bytes
                        exportName = staged.name
                        exportStatus = "Taiyaar: ${staged.name} (${bytes.size / 1024} KB)"
                        showExportSheet = true
                    } else {
                        exportStatus = "Export file nahi mila: ${staged.name}"
                    }
                }
            }
        }
        if (showExportSheet) {
            AlertDialog(
                onDismissRequest = { if (!exportBusy) showExportSheet = false },
                title = { Text("Chat export karo") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Format", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("PDF", "Text", "JSON").forEach { fmt ->
                                FilterChip(
                                    selected = exportFormat == fmt,
                                    onClick = { exportFormat = fmt },
                                    label = { Text(fmt, fontSize = 11.sp) }
                                )
                            }
                        }
                        Text("Scope", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        // 1.36.16 (Audit 1 D5): the old "Ye section"
                        // chip was a no-op (onClick = {}) — a dead
                        // control in the export sheet. It is now a
                        // real per-section picker, same pattern as
                        // the chat chip row above (title • count):
                        // "Sabhi sections" exports everything, one
                        // chip per section exports only that section.
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = selectedSectionId == null,
                                onClick = { selectedSectionId = null },
                                label = { Text("Sabhi sections", fontSize = 11.sp) }
                            )
                            chatSections.forEach { section ->
                                val count = chatHistory.count { effectiveSectionId(it) == section.id }
                                FilterChip(
                                    selected = selectedSectionId == section.id,
                                    onClick = { selectedSectionId = section.id },
                                    label = { Text("${ResumeGate2010.displayTitle(section.title)} • $count", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                        FilterChip(
                            selected = exportIncludeSystem,
                            onClick = { exportIncludeSystem = !exportIncludeSystem },
                            label = { Text("System lines bhi shamil karein", fontSize = 11.sp) }
                        )
                        Text(
                            "Live 80 + archive (500 tak) verbatim. Purana chat sirf summaries me. " +
                                "1.35.0 se pehle ke timestamps unknown hain. Sirf chat text — documents alag se share karein.",
                            fontSize = 11.sp, color = JarvisTheme.Muted
                        )
                        if (exportBusy) {
                            Text("Ban raha hai…", fontSize = 12.sp)
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (exportStatus.isNotBlank()) {
                            Text(exportStatus, fontSize = 12.sp, color = JarvisTheme.Success)
                        }
                    }
                },
                confirmButton = {
                    if (exportFile == null) {
                        TextButton(
                            enabled = !exportBusy,
                            onClick = {
                                exportBusy = true
                                exportStatus = ""
                                val scopeId = selectedSectionId
                                val fmt = exportFormat
                                val includeSys = exportIncludeSystem
                                exportScope.launch(Dispatchers.IO) {
                                    val result = runCatching {
                                        val ctx = whiteboardContext
                                        val prefs = JarvisPreferences(ctx)
                                        val sections = JarvisStateRepository.chatSections.value
                                        val live = JarvisStateRepository.chatHistory.value.map {
                                            ExportTurn(it.sender, it.message, it.tsMs, effectiveSectionId(it))
                                        }
                                        val archive = prefs.getChatArchive()
                                        val summaries = (if (scopeId != null) {
                                            MemoryIndex(ctx).summariesInSection(scopeId)
                                        } else {
                                            MemoryIndex(ctx).summaries()
                                        }).values.filter { it.isNotBlank() }
                                        val now = System.currentTimeMillis()
                                        val base = ChatExportText.fileNameBase(now)
                                        val (bytes, ext) = when (fmt) {
                                            "PDF" -> ChatExportPdf.render(
                                                sections, live, archive, summaries, includeSys, scopeId, now
                                            ) to "pdf"
                                            "JSON" -> ChatExportText.buildJson(
                                                sections, live, archive, now
                                            ).toByteArray(Charsets.UTF_8) to "json"
                                            else -> ChatExportText.buildMarkdown(
                                                sections, live, archive, summaries, includeSys, scopeId, now
                                            ).toByteArray(Charsets.UTF_8) to "txt"
                                        }
                                        val dir = File(ctx.getExternalFilesDir(null), "JarvisExports").apply { mkdirs() }
                                        val file = File(dir, "$base.$ext")
                                        file.writeBytes(bytes)
                                        Triple(file, bytes, file.name)
                                    }
                                    withContext(Dispatchers.Main) {
                                        result.onSuccess { (file, bytes, name) ->
                                            exportFile = file
                                            exportBytes = bytes
                                            exportName = name
                                            exportStatus = "Taiyaar: $name (${bytes.size / 1024} KB)"
                                        }.onFailure {
                                            exportStatus = "Export nahi bana: ${it.message?.take(120)}"
                                        }
                                        exportBusy = false
                                    }
                                }
                            }
                        ) { Text("Generate karo") }
                    } else {
                        TextButton(onClick = {
                            val file = exportFile
                            if (file != null) {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        whiteboardContext,
                                        "${whiteboardContext.packageName}.fileprovider", file
                                    )
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "*/*"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    whiteboardContext.startActivity(
                                        Intent.createChooser(intent, "Share ${file.name}").apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        }) { Text("Share karo") }
                    }
                },
                dismissButton = {
                    Row {
                        if (exportFile != null) {
                            TextButton(onClick = {
                                val bytes = exportBytes
                                if (bytes != null) onSaveExportFile(bytes, exportName)
                            }) { Text("Save karein") }
                        }
                        TextButton(onClick = {
                            if (!exportBusy) {
                                showExportSheet = false
                                exportFile = null
                                exportBytes = null
                                exportStatus = ""
                            }
                        }) { Text("Band karo") }
                    }
                }
            )
        }

        // Rename / merge dialog (§1.4): long-press a section header.
        if (renameSection != null) {
            val section = renameSection!!
            AlertDialog(
                onDismissRequest = { renameSection = null },
                title = { Text("Section ka naam badlo") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            label = { Text("Section ka naam") },
                            singleLine = true
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Merge: is section ko pichle se jodo — iske saare messages pichle section me chale jayenge.",
                            fontSize = 11.sp, color = JarvisTheme.Muted
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        JarvisStateRepository.renameSection(section.id, renameText)
                        persistChatNow()
                        renameSection = null
                    }) { Text("Rename karo") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            JarvisStateRepository.mergeSectionIntoPrevious(section.id)
                            persistChatNow()
                            if (selectedSectionId == section.id) selectedSectionId = null
                            renameSection = null
                        }) { Text("Pichle se jodo") }
                        TextButton(onClick = { renameSection = null }) { Text("Band karo") }
                    }
                }
            )
        }

        // Move / split dialog (§1.4): long-press a message.
        if (moveMessage != null) {
            val entry = moveMessage!!
            AlertDialog(
                onDismissRequest = { moveMessage = null },
                title = { Text("Message ko section badlo") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        chatSections.forEach { section ->
                            TextButton(onClick = {
                                JarvisStateRepository.moveMessageToSection(entry.id, section.id)
                                persistChatNow()
                                moveMessage = null
                            }) { Text(ResumeGate2010.displayTitle(section.title), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        TextButton(onClick = {
                            val id = JarvisStateRepository.createEmptySection()
                            JarvisStateRepository.moveMessageToSection(entry.id, id)
                            persistChatNow()
                            moveMessage = null
                        }) { Text("Naya section", fontSize = 13.sp) }
                        TextButton(onClick = {
                            JarvisStateRepository.splitSectionAt(entry.id)
                            persistChatNow()
                            moveMessage = null
                        }) { Text("Yahan se alag section", fontSize = 13.sp) }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { moveMessage = null }) { Text("Band karo") }
                }
            )
        }

        // 2.3.3 Lane-2: Command chat show-popup asal result par.
        popupMessage233?.let { msg ->
            JarvisShowPopup233(
                bodyText = msg,
                files = popupFilesForMessage233(msg),
                links = popupLinksForMessage233(msg),
                onDismiss = { popupMessage233 = null }
            )
        }

        // 1.75.0 (VOICE_FIX C2): FLAT transcript — no day/
        // section grouping headers. Sections live in the side
        // panel; the slim header names the current chat.
        // 1.68.0 (§8.2): the ScreenFrameCard renders under the
        // LATEST "Screen par ye dikh raha hai:" line only — the
        // retained frame belongs to that SHOW_SCREEN result, and
        // an older line must never show a newer screen.
        val lastScreenLineId = filteredHistory
            .lastOrNull { it.message.startsWith("Screen par ye dikh raha hai:") }?.id
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(JarvisTheme.Cream)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filteredHistory.forEach { item ->
                    val isUser = item.sender == "You"
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(item.id) {
                                detectTapGestures(onLongPress = { moveMessage = item })
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            // 1.68.0 amendment: user bubble = maroon
                            // (Accent) with beige text (7.35:1);
                            // Jarvis bubble = beige with a maroon
                            // border, so the two are distinct on
                            // the beige transcript (both were the
                            // same tint before).
                            Surface(
                                color = if (isUser) JarvisTheme.Accent else JarvisTheme.Surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .then(
                                        if (isUser) Modifier
                                        else Modifier.border(
                                            1.dp, JarvisTheme.Accent,
                                            RoundedCornerShape(12.dp)
                                        )
                                    )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = item.sender,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isUser) JarvisTheme.OnAccent else JarvisTheme.Success
                                        )
                                        // tsMs == -1 (migrated old): no time, never fabricated.
                                        Text(
                                            text = item.timestamp,
                                            fontSize = 10.sp,
                                            color = if (isUser) JarvisTheme.OnAccent else JarvisTheme.Muted
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = item.message,
                                        fontSize = 13.sp,
                                        color = if (isUser) JarvisTheme.OnAccent else JarvisTheme.Ink
                                    )
                                    // 2.3.3 Lane-2: Jarvis ke asal
                                    // result (media/file/website
                                    // link ya file path) par wahi
                                    // show-popup jo Brain Test me
                                    // hai — download/save sach
                                    // result ke saath.
                                    if (BrowserLane233.shouldShowPopup(
                                            item.sender, item.message)) {
                                        Spacer(
                                            modifier = Modifier.height(4.dp))
                                        OutlinedButton(onClick = {
                                            popupMessage233 = item.message
                                        }) {
                                            Text("Popup me dikhao",
                                                fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // 1.68.0 (§8.2): the retained screen frame under
                    // the latest SHOW_SCREEN OCR line (image + time
                    // + source). No frame → the text line stands
                    // alone; a corrupt JPEG → the card is absent.
                    if (item.id == lastScreenLineId && screenFrame != null) {
                        ScreenFrameCard(screenFrame!!)
                    }
            }
        }

        } // end scrollable content column

        Spacer(modifier = Modifier.height(10.dp))

        // 1.68.0 (§4.3): while auto-scroll is suppressed (the user
        // scrolled up to read), a "Neeche jao ↓" button sits above
        // the input bar; tapping it re-arms auto-scroll and jumps
        // to the latest message.
        if (userScrolledUp && !autoScrollArmed) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = {
                        autoScrollArmed = true
                        uiScope.launch {
                            if (commandScrollState.maxValue > 0) {
                                commandScrollState.animateScrollTo(commandScrollState.maxValue)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text("Neeche jao ↓", color = JarvisTheme.OnDark, fontSize = 12.sp)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // 1.68.0 (§7.4): uploading state — the bar shows
        // "…save ho raha hai", never a dead bar.
        if (chatUploading) {
            Text(
                text = "…save ho raha hai",
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        // See & Ask (1.69.0, D7): two labelled buttons in their
        // own row above the input bar — the 1.68.0 bar below is
        // already full at 360 px (3×40 + 48 + field), so adding
        // two more icon buttons there would crush the field
        // (DA-10). These reuse the SAME chat camera/gallery
        // launchers in ask mode (SPEC §3.5): the photo opens
        // the See & Ask sheet and is never ingested to memory.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { launchChatCameraOrRequest(forSeeAsk = true) },
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = "Photo lo, poocho",
                    tint = JarvisTheme.Primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Photo lo, poochho", color = JarvisTheme.Primary, fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = { launchSeeAskGallery() },
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = "Gallery se photo",
                    tint = JarvisTheme.Primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gallery se photo", color = JarvisTheme.Primary, fontSize = 13.sp)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        // 1.76.0 (vc141 point 5): loop live-partial bubble —
        // spoken words appear in chat as they are heard,
        // before any action runs.
        if (loopPartialText.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Sun raha hoon… $loopPartialText",
                    color = JarvisTheme.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .background(
                            JarvisTheme.Surface,
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Bottom Command Input Bar (pinned below the scroll area).
        // 1.68.0 (§7.2): [doc] [image] [camera] [field]
        // [send / mic-hold] — 3×40 + 48 + field fits at 360 px
        // (the field shrinks first, never the buttons). The
        // image/camera buttons here are ingest mode (Trained
        // memory); See & Ask above is ask mode, same launchers.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { pickChatDocs.launch(arrayOf("*/*")) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = "Document upload",
                    tint = JarvisTheme.Primary
                )
            }
            IconButton(
                onClick = {
                    pendingPhotoForSeeAsk = false
                    pickChatImage.launch("image/*")
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = "Image upload",
                    tint = JarvisTheme.Primary
                )
            }
            IconButton(
                onClick = { launchChatCameraOrRequest(forSeeAsk = false) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = "Camera",
                    tint = JarvisTheme.Primary
                )
            }
            OutlinedTextField(
                value = if (holding) {
                    "Sun raha hoon…" + if (holdPartialText.isNotBlank()) " $holdPartialText" else ""
                } else textInput,
                onValueChange = {
                    // While a hold owns the turn, typing is a
                    // no-op (§7.2) — the field shows the live
                    // partial instead.
                    if (!holding) {
                        textInput = it
                        autoScrollArmed = true
                    }
                },
                placeholder = { Text("Type command or talk to Jarvis...", fontSize = 13.sp) },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { if (it.isFocused) autoScrollArmed = true },
                singleLine = true,
                readOnly = holding,
                textStyle = TextStyle(
                    color = if (holding) JarvisTheme.Muted else JarvisTheme.Ink,
                    fontSize = 13.sp
                ),
                shape = RoundedCornerShape(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            // 1.68.0 (§7.3): one button, two gestures. Short tap
            // (< 300 ms) keeps today's behaviour (tap = start the
            // always-on loop, ACTION_START_LISTENING); press-and-
            // hold listens, release sends the transcript as text.
            // While held the button is filled + pulsing so the
            // user can see it.
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .scale(if (holding) holdPulseScale else 1f)
                    .clip(CircleShape)
                    .background(
                        when {
                            holding -> JarvisTheme.Executing
                            textInput.isNotBlank() || !voiceDisabled -> JarvisTheme.Primary
                            else -> JarvisTheme.Muted
                        }
                    )
                    .pointerInput(textInput.isNotBlank()) {
                        detectTapGestures(
                            onPress = {
                                if (textInput.isNotBlank()) {
                                    val released = tryAwaitRelease()
                                    if (released) {
                                        autoScrollArmed = true
                                        onSendTextCommand(textInput)
                                        textInput = ""
                                    }
                                } else {
                                    if (voiceDisabled) return@detectTapGestures
                                    val holdJob = uploadScope.launch {
                                        delay(300)
                                        startHold()
                                    }
                                    val released = tryAwaitRelease()
                                    holdJob.cancel()
                                    if (released) {
                                        if (holding) endHold() else onStartVoice()
                                    } else {
                                        if (holding) endHold()
                                    }
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (textInput.isNotBlank()) Icons.Default.Send else Icons.Default.Mic,
                    contentDescription = if (textInput.isNotBlank()) "Send"
                    else "Speak — tap for the mic loop, hold to talk",
                    tint = JarvisTheme.OnDark
                )
            }
        }

        // See & Ask (1.69.0, D7): the sheet opens only while a
        // photo is pending; dismiss/ask clears the pending Uri.
        val pendingSeeAskUri = seeAskPhotoUri
        if (pendingSeeAskUri != null) {
            SeeAskSheet(
                photoUri = pendingSeeAskUri,
                onDismiss = { seeAskPhotoUri = null },
                onStopMic = onStopMic,
                onAsk = { question ->
                    onAskSeeAsk(pendingSeeAskUri, question)
                    seeAskPhotoUri = null
                }
            )
        }
    }

        // 1.68.0 (§5): the chat side panel overlays the whole
        // Command tab (right-edge slide-over + scrim, Command tab
        // only). It never resizes the transcript — closing it
        // returns to the exact scroll position.
        ChatSidePanel(
            visible = showChatPanel,
            sections = chatSections,
            chatHistory = chatHistory,
            archiveCounts = archiveCounts,
            selectedSectionId = selectedSectionId,
            onSelectSection = { selectedSectionId = it },
            onCreateSection = {
                val newId = JarvisStateRepository.createEmptySection()
                persistChatNow()
                selectedSectionId = newId
            },
            onRenameSection = { id, title ->
                JarvisStateRepository.renameSection(id, title)
                persistChatNow()
            },
            onDeleteSection = { id ->
                if (JarvisStateRepository.deleteSection(id)) {
                    JarvisPreferences(whiteboardContext).removeChatArchiveSection(id)
                    persistChatNow()
                    if (selectedSectionId == id) selectedSectionId = null
                }
            },
            onMergeSection = { id ->
                JarvisStateRepository.mergeSectionIntoPrevious(id)
                persistChatNow()
                if (selectedSectionId == id) selectedSectionId = null
            },
            onClose = { showChatPanel = false }
        )
    }
}


/**
 * 1.75.0 (VOICE_FIX C3): bounce/breaker root-cause cards —
 * moved from Command to Jarvis Home (section 17). Command is
 * only chat now; diagnostics live on Home.
 */
@Composable
fun RootCauseCards() {
    val whiteboardContext = LocalContext.current
    // 1.4.4 launch-bounce catcher — FIRST card, before greeting
    // and tasks: if the previous session bounced (died during
    // startup, crashed, or was killed after UI), the user gets
    // the report HERE with a Copy button immediately — even if
    // the app bounces again seconds later. Detection runs once
    // per process; the same report is ALSO written to a file
    // the user can copy from a file manager without the app
    // staying open at all (see writeBounceReportFile).
    // 1.4.5 (item 6): the card COLLECTS repository flows
    // (no snapshot-at-composition + no third racer). The
    // claimer — whichever thread wins claimBounceCheck()
    // (Activity, service, or this card) — detects + publishes
    // via setBounceReport, and this card recomposes when it
    // lands. Non-claimers skip detection entirely.
    val bounceInfo by JarvisStateRepository.bounceReport.collectAsState()
    val bounceFilePath by JarvisStateRepository.bounceFilePath.collectAsState()
    var bounceDismissed by remember { mutableStateOf(LaunchSession.bounceDismissed) }
    var bounceCopiedNote by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (LaunchSession.claimBounceCheck()) {
            val found = withContext(Dispatchers.IO) { detectPreviousBounce() }
            if (found != null) {
                val text = buildBounceReportText(found)
                val path = withContext(Dispatchers.IO) {
                    writeBounceReportFile(whiteboardContext, text)
                }
                LaunchSession.bounce = found
                LaunchSession.bounceFilePath = path
                JarvisStateRepository.setBounceReport(found, path)
            } else {
                LaunchSession.bounce = null
                JarvisStateRepository.setBounceReport(null, "")
                withContext(Dispatchers.IO) {
                    clearStaleBounceReport(whiteboardContext)
                }
            }
        }
    }
    // 1.4.5 CIRCUIT BREAKER card (WhopClip-style catcher:
    // app stays OPEN, full problem visible, copyable). Shown
    // ONLY on the launch where greeting speak was skipped
    // because the previous process died during greeting
    // speak (GREET_START without SPK_END). It sits directly
    // ABOVE the 1.4.4 bounce card, so the skip explanation
    // reads first and the FULL bounce report + its Copy
    // button follow right below it. Two proofs in one view:
    // (a) if the app stays open with greeting skipped, that
    // PROVES greeting speak was the trigger; (b) the user
    // can copy the full report without the app closing.
    // Next launch greets normally (the skip writes no
    // GREET_START, so the breaker self-clears).
    val greetSkipped by JarvisStateRepository.greetSkippedAfterSpeakDeath.collectAsState()
    var breakerDismissed by remember { mutableStateOf(false) }
    var breakerCopiedNote by remember { mutableStateOf("") }
    if (greetSkipped && !breakerDismissed) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.AmberTint)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pichhli baar greeting bolte waqt app band hua, isliye is baar greeting skip ki gayi taaki app khula rahe",
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Ink
                )
                Text(
                    "Agar is baar app khula rehta hai to ye proof hai ki greeting speak hi trigger tha. " +
                        "Agli launch par greeting wapas normal hogi. Poori report neeche wale bounce card me hai — wahan se bhi copy kar sakte ho.",
                    fontSize = 12.sp, color = JarvisTheme.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cm = whiteboardContext.getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            val text = bounceInfo?.let { buildBounceReportText(it) }
                                ?: "=== Jarvis greeting-speak breaker ===\n" +
                                    "Previous session died during greeting speak " +
                                    "(GREET_START without SPK_END) — greeting speak " +
                                    "skipped once so the app stays open.\n" +
                                    "=== end ==="
                            cm.setPrimaryClip(
                                ClipData.newPlainText("Jarvis bounce report", text)
                            )
                            breakerCopiedNote = "Copied — ab mujhe paste kar do."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Copy poori report", color = JarvisTheme.OnDark, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            JarvisStateRepository.setGreetSkippedAfterSpeakDeath(false)
                            breakerDismissed = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                    ) {
                        Text("Band karo", color = JarvisTheme.OnDark, fontSize = 12.sp)
                    }
                }
                if (breakerCopiedNote.isNotBlank()) {
                    Text(breakerCopiedNote, fontSize = 12.sp, color = JarvisTheme.Success)
                }
            }
        }
    }
    if (bounceInfo != null && !bounceDismissed) {
        val bounce = bounceInfo!!
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.ErrorTint)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pichhli baar app khulte hi band ho gaya tha — ye report mujhe bhej do",
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Error
                )
                Text("Wajah: ${bounce.classification}", fontSize = 12.sp, color = JarvisTheme.Ink)
                Text(bounce.detail, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = JarvisTheme.Muted)
                Text(
                    "File me bhi saved: $bounceFilePath",
                    fontSize = 11.sp, color = JarvisTheme.Muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cm = whiteboardContext.getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            cm.setPrimaryClip(
                                ClipData.newPlainText(
                                    "Jarvis bounce report", buildBounceReportText(bounce)
                                )
                            )
                            bounceCopiedNote = "Copied — ab mujhe paste kar do."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
                    ) {
                        Text("Copy bounce report", color = JarvisTheme.OnDark, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            LaunchSession.bounceDismissed = true
                            bounceDismissed = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                    ) {
                        Text("Band karo", color = JarvisTheme.OnDark, fontSize = 12.sp)
                    }
                }
                if (bounceCopiedNote.isNotBlank()) {
                    Text(bounceCopiedNote, fontSize = 12.sp, color = JarvisTheme.Success)
                }
            }
        }
    }
}

// See & Ask (demand-audit top slice, D7) — the sheet, the one-shot
// voice input, and the thumbnail loader. They live here (next to
// CommandCenterScreen) because the sheet is Command-tab UI; the
// answering itself lives in the service (SeeAskEngine), never here.

/**
 * See & Ask sheet: the photo the user picked, a question field
 * (typed or spoken), Poocho / Cancel, and the privacy line. The
 * sheet never sends anything itself — Poocho hands (Uri, question)
 * to the service via [onAsk]; the answer arrives in chat + speech
 * from the service.
 *
 * Spoken question: a ONE-SHOT SpeechRecognizer (hi-IN), NOT the
 * always-on mic loop — the loop owns the mic while it runs, so
 * the mic button first runs [onStopMic] (the same mic-off control
 * as the chat bar; one tap on the chat-bar mic turns the loop back
 * on). If the recognizer is unavailable or errors, the sheet says
 * so honestly and the user types instead. A blank question is
 * fine — the service asks the default ("Is photo me kya hai").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeeAskSheet(
    photoUri: Uri,
    onDismiss: () -> Unit,
    onStopMic: () -> Unit,
    onAsk: (String) -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    var question by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var voiceNote by remember { mutableStateOf("") }
    var thumbnail by remember { mutableStateOf<Bitmap?>(null) }
    val voiceInput = remember {
        SeeAskVoiceInput(appContext) { result ->
            listening = false
            when (result) {
                is SeeAskVoiceResult.Heard -> {
                    question = result.text
                    voiceNote = ""
                }
                is SeeAskVoiceResult.Failed -> voiceNote = result.reason
            }
        }
    }
    DisposableEffect(voiceInput) { onDispose { voiceInput.destroy() } }
    LaunchedEffect(photoUri) {
        thumbnail = withContext(Dispatchers.IO) { loadSeeAskThumbnail(appContext, photoUri) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Photo ke baare me poochho",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JarvisTheme.DisplayFont,
                    color = JarvisTheme.Primary
                )
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Band karo")
                }
            }
            val thumb = thumbnail
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = "Chuni hui photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                // The thumbnail decodes on IO; a photo that never
                // decodes still asks — the engine reads the Uri
                // itself and reports honestly if it cannot.
                Text(
                    text = "Photo load ho rahi hai…",
                    fontSize = 13.sp,
                    color = Color.Gray
                )
            }
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                placeholder = { Text("Sawal likho — jaise 'Is bill me total kitna hai?'", fontSize = 13.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minLines = 2,
                shape = RoundedCornerShape(12.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        voiceNote = ""
                        listening = true
                        onStopMic()
                        voiceInput.start()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (listening) JarvisTheme.AmberTint else JarvisTheme.Surface),
                    enabled = !listening
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Sawal bolo",
                        tint = JarvisTheme.Primary
                    )
                }
                Button(
                    onClick = { onAsk(question) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text("Poocho", color = Color.White, fontSize = 14.sp)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = JarvisTheme.Primary, fontSize = 14.sp)
                }
            }
            if (listening) {
                Text(text = "Sun raha hoon… bolo.", fontSize = 12.sp, color = JarvisTheme.Primary)
            }
            if (voiceNote.isNotBlank()) {
                Text(text = voiceNote, fontSize = 12.sp, color = JarvisTheme.Error)
            }
            Text(
                text = SeeAskPolicy.PRIVACY_LINE,
                fontSize = 12.sp,
                color = Color.Gray
            )
            Text(
                text = "Mic dabane par loop mic band hoga — dobara on karne ke liye chat bar ka mic dabao.",
                fontSize = 12.sp,
                color = Color.Gray
            )
        }
    }
}

/** One-shot speech result for the See & Ask sheet. */
sealed interface SeeAskVoiceResult {
    data class Heard(val text: String) : SeeAskVoiceResult
    data class Failed(val reason: String) : SeeAskVoiceResult
}

/**
 * One-shot SpeechRecognizer for the See & Ask sheet (hi-IN).
 * Deliberately separate from the always-on mic loop (VoiceManager):
 * the loop owns the mic while it runs, so the sheet stops it first
 * (see SeeAskSheet) and this recognizer runs alone. One instance,
 * destroyed with the sheet. Every failure reports honestly through
 * [onResult] — never silence, never a crash.
 */
class SeeAskVoiceInput(
    private val appContext: Context,
    private val onResult: (SeeAskVoiceResult) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            onResult(SeeAskVoiceResult.Failed("Voice input is phone par nahi mila — sawal likh lo."))
            return
        }
        stop()
        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (rec == null) {
            onResult(SeeAskVoiceResult.Failed("Voice input shuru nahi hua — sawal likh lo."))
            return
        }
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onError(error: Int) {
                val reason = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Kuch sunai nahi diya — dobara bolo ya sawal likh lo."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Kuch bola nahi — dobara bolo ya sawal likh lo."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission nahi hai — sawal likh lo."
                    else -> "Voice input fail hua — sawal likh lo."
                }
                onResult(SeeAskVoiceResult.Failed(reason))
            }
            override fun onResults(results: Bundle?) {
                val heard = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { it.isNotBlank() }
                if (heard.isNullOrBlank()) {
                    onResult(SeeAskVoiceResult.Failed("Kuch sunai nahi diya — dobara bolo ya sawal likh lo."))
                } else {
                    onResult(SeeAskVoiceResult.Heard(heard))
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { rec.startListening(intent) }.onFailure {
            onResult(SeeAskVoiceResult.Failed("Voice input shuru nahi hua — sawal likh lo."))
        }
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun destroy() = stop()
}

// 1.4.21 Agent Mode: plan card (Jarvis Home tab 17 since the
// 1.68.0 amendment, under the telemetry card). Same Card style as
// the telemetry card. Terse Hinglish,
// same voice as the app: title, numbered steps, per-step state +
// one-line evidence. Silent progress is visual only — this card
// (plus chat lines) is where a running plan is seen.
@Composable
// R1 (no-step): the plan card shows plain-words status only —
// the goal, the current activity, and the overall state. No
// numbered list, no per-unit rows, no count, no "step" word.
// The internal PlanStep list still exists (PlanView.steps);
// it is never rendered here.
fun PlanCard(plan: PlanView) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Plan: ${plan.goal}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val current = plan.steps.firstOrNull { it.state == PlanState.RUNNING }
                ?: plan.steps.firstOrNull { it.state == PlanState.BLOCKED }
                ?: plan.steps.firstOrNull { it.state == PlanState.FAILED }
                ?: plan.steps.firstOrNull { it.state == PlanState.AWAITING_USER }
            if (current != null) {
                val (line, markColor) = when (current.state) {
                    PlanState.RUNNING -> "Abhi ${current.title} chal raha hai" to JarvisTheme.Primary
                    PlanState.BLOCKED -> "Abhi ${current.title} ruk gaya" to JarvisTheme.Error
                    PlanState.FAILED -> "Abhi ${current.title} ruk gaya" to JarvisTheme.Error
                    PlanState.AWAITING_USER -> "Abhi ${current.title} — tumhara intezaar hai" to JarvisTheme.Primary
                    else -> "" to JarvisTheme.Muted
                }
                Text(
                    text = line,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisTheme.Ink
                )
                if (current.evidence.isNotBlank() && current.state != PlanState.RUNNING) {
                    Text(
                        text = current.evidence,
                        fontSize = 11.sp,
                        color = markColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (plan.completed) {
                Text(
                    text = "Plan complete — naya plan shuru karne ke liye dobara bolo.",
                    fontSize = 11.sp,
                    color = JarvisTheme.Success
                )
            }
        }
    }
}

// 2.3.9 R7: persona visuals -> Persona239.kt (JarvisPersonaAvatar wahi caller).


