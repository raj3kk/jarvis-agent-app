package com.jarvis.autonomous.shizuku

import android.Manifest
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.JarvisNotificationService
import com.jarvis.autonomous.shell.WatchdogBootstrap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * 1.25.0 (Shizuku): the bridge between Jarvis and the Shizuku app.
 *
 * WHAT SHIZUKU IS (honest version): Shizuku is a SEPARATE app with
 * its own privileged server process (started via wireless debugging
 * or root). It CANNOT be bundled or embedded inside Jarvis's APK.
 * What Jarvis CAN do is bind to the Shizuku app the user already
 * installed, get one-time authorization, and then run shell commands
 * as the ADB shell identity (UID 2000) — enough to enable Jarvis's
 * own Accessibility service, whitelist Jarvis from Doze/App Standby,
 * and grant Jarvis's runtime permissions, all with ONE tap.
 *
 * WHAT IT CANNOT DO: it cannot stop the user (or the system, on a
 * manual force-stop) from killing Jarvis; it cannot keep the Shizuku
 * server itself alive across a reboot (the server must be restarted
 * via wireless debugging after every reboot — on Android 13+ Shizuku
 * can auto-start on a trusted Wi-Fi); and the shell identity is NOT
 * root (no access to other apps' private files).
 *
 * Design (verified against the Shizuku-API README + the
 * RikkaApps/Shizuku-API demo + an independent source-verified
 * client research note, all on API lib 13.1.5 / server 13.6.0):
 *  - State machine, never cached uid/version outside Ready.
 *  - Listeners registered ONCE in [install] (from
 *    JarvisApplication.onCreate, main process only).
 *  - One-shot shell commands go through a bound UserService
 *    ([ShizukuShellService]) — Shizuku.newProcess() is deprecated
 *    and private; UserService is the documented replacement.
 *  - The service is single-flight (Mutex) and daemon(false): it is
 *    unbound (remove=true) after each protection run, so no
 *    shell-UID process lingers.
 */
object ShizukuManager {

    /** The Shizuku manager app. */
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    /** Play Store page for the Shizuku app. */
    const val SHIZUKU_PLAY_STORE_URL =
        "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api"

    private const val PERMISSION_REQUEST_CODE = 0x5A1C
    private const val BIND_TIMEOUT_MS = 35_000L
    private const val EXEC_TIMEOUT_MS = 15_000
    private const val BOOT_REAPPLY_TIMEOUT_MS = 25_000L

    private const val JARVIS_PACKAGE = BuildConfig.APPLICATION_ID
    private val ACCESSIBILITY_COMPONENT =
        "$JARVIS_PACKAGE/${JarvisAccessibilityService::class.java.canonicalName}"

    /**
     * 1.28.0 (Batch 8, P-07): the notification-listener component
     * (already declared in the manifest with
     * BIND_NOTIFICATION_LISTENER_SERVICE — no manifest change).
     */
    private val NOTIFICATION_LISTENER_COMPONENT =
        "$JARVIS_PACKAGE/${JarvisNotificationService::class.java.canonicalName}"

    sealed interface ShizukuState {
        /** Shizuku app is not installed at all. */
        data object NotInstalled : ShizukuState

        /** Installed, but its server is not running (reboot / stopped). */
        data object ServerNotRunning : ShizukuState

        /** Server older than v11 — UserService is unsupported. */
        data class Unsupported(val version: Int) : ShizukuState

        /** Binder alive, Jarvis not authorized yet. */
        data class NeedsPermission(val permanentlyDenied: Boolean) : ShizukuState

        /** Binder alive and Jarvis authorized. uid 0 = root, 2000 = adb shell. */
        data class Ready(
            val uid: Int,
            val version: Int,
            val patch: Int,
            val serviceBound: Boolean
        ) : ShizukuState
    }

    /**
     * One protection step of the one-tap run, with its result.
     * [group] is "core" (P-01–P-08 — a failure here is a real
     * problem) or "extra" (P-09–P-10 — a failure there never blocks
     * the core steps; the card lists them separately).
     */
    data class ProtectionStep(
        val title: String,
        val ok: Boolean,
        val detail: String,
        val group: String = "core"
    )

    class ShellException(val exitCode: Int, val stdout: String, val stderr: String) :
        RuntimeException("exit $exitCode: ${stderr.ifBlank { stdout }.trim()}")

    /**
     * 1.26.0 (M0 probe P3): the answer from the shell-uid service
     * about [android.media.AudioManager.isPstnCallAudioInterceptable].
     * [supported] false means the hidden API could not be called at
     * all on this build — the probe reports UNKNOWN, never a pass
     * and never a fail. [interceptable] true is the M0 audio gate
     * together with P2.
     */
    data class CallAudioInterceptableResult(
        val supported: Boolean,
        val interceptable: Boolean,
        val error: String
    )

    private val _state = MutableStateFlow<ShizukuState>(ShizukuState.ServerNotRunning)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var installed = false

    @Volatile
    private var service: IShizukuShellService? = null

    private var pendingBind: CompletableDeferred<IShizukuShellService>? = null
    private var pendingPermission: CompletableDeferred<Boolean>? = null
    private val execMutex = Mutex()

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(BuildConfig.APPLICATION_ID, ShizukuShellService::class.java.name)
    )
        .daemon(false) // die with the app; default is true (lingers)
        .processNameSuffix("shizuku-shell") // REQUIRED (NPE without it)
        .debuggable(BuildConfig.DEBUG)
        .tag("jarvis-shizuku-shell") // stable across R8 renames
        .version(BuildConfig.VERSION_CODE) // bump => server restarts the service

    private val connection = object : ServiceConnection {
        // Both callbacks are posted to the main looper by
        // ShizukuServiceConnection.
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                pendingBind?.completeExceptionally(
                    IllegalStateException("invalid binder for $name")
                )
                pendingBind = null
                return
            }
            val svc = IShizukuShellService.Stub.asInterface(binder)
            service = svc
            pendingBind?.complete(svc)
            pendingBind = null
            _state.update { s ->
                if (s is ShizukuState.Ready) s.copy(serviceBound = true) else s
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            _state.update { s ->
                if (s is ShizukuState.Ready) s.copy(serviceBound = false) else s
            }
        }
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener { refreshState() }

    private val binderDead = Shizuku.OnBinderDeadListener {
        service = null
        pendingBind?.completeExceptionally(IllegalStateException("Shizuku binder died"))
        pendingBind = null
        pendingPermission?.complete(false)
        pendingPermission = null
        _state.value = ShizukuState.ServerNotRunning
    }

    private val permissionResult =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode != PERMISSION_REQUEST_CODE) return@OnRequestPermissionResultListener
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            pendingPermission?.complete(granted)
            pendingPermission = null
            refreshState()
        }

    /**
     * Call once, from JarvisApplication.onCreate (main process only).
     * Registers the three Shizuku listeners; the sticky binder
     * listener fires immediately if the binder is already there.
     */
    fun install(context: Context) {
        if (installed) return
        installed = true
        appContext = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        refreshState()
    }

    fun refreshState() {
        _state.value = computeState()
    }

    /**
     * 1.36.18 (Unrestricted U9): guided restart — opens the
     * Shizuku app ONCE per process when a file call finds the
     * server not running, so the user lands on the "Start"
     * button instead of a bare "Shizuku app kholo" line. The
     * server itself cannot be started by Jarvis (it needs the
     * user's tap in the Shizuku app, or adb) — this only opens
     * the app. Returns true when an intent was fired (app or
     * Play Store fallback when not installed). Best-effort, never
     * throws; the once-per-process guard stops repeated opens on
     * every file call in the same session.
     */
    private val nudgeFired = java.util.concurrent.atomic.AtomicBoolean(false)

    fun nudgeShizukuApp(): Boolean {
        if (!nudgeFired.compareAndSet(false, true)) return false
        val ctx = appContext ?: return false
        return runCatching {
            val launch = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            if (launch != null) {
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(launch)
                return@runCatching true
            }
            val market = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("market://details?id=$SHIZUKU_PACKAGE")
            ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (runCatching { ctx.startActivity(market) }.isSuccess) return@runCatching true
            val web = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(SHIZUKU_PLAY_STORE_URL)
            ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
            ctx.startActivity(web)
            true
        }.getOrDefault(false)
    }

    private fun computeState(): ShizukuState = runCatching {
        val ctx = appContext ?: return ShizukuState.ServerNotRunning
        if (!isShizukuInstalled(ctx)) return ShizukuState.NotInstalled
        if (!Shizuku.pingBinder()) return ShizukuState.ServerNotRunning
        if (Shizuku.isPreV11()) return ShizukuState.Unsupported(-1)
        val version = Shizuku.getVersion()
        if (version < 11) return ShizukuState.Unsupported(version)
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            return ShizukuState.NeedsPermission(
                permanentlyDenied = Shizuku.shouldShowRequestPermissionRationale()
            )
        }
        ShizukuState.Ready(
            uid = Shizuku.getUid(),
            version = version,
            patch = Shizuku.getServerPatchVersion(),
            serviceBound = service?.asBinder()?.pingBinder() == true
        )
    }.getOrElse {
        // IllegalStateException("binder haven't been received") etc.
        ShizukuState.ServerNotRunning
    }

    private fun isShizukuInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * Shows the Shizuku permission dialog (shown by the Shizuku app).
     * Returns true when granted. Returns false immediately if the
     * binder is absent or the user chose "don't ask again" (in that
     * case the user must allow Jarvis inside the Shizuku app).
     */
    suspend fun requestPermission(): Boolean {
        when (val s = computeState()) {
            is ShizukuState.Ready -> return true
            is ShizukuState.NeedsPermission -> if (s.permanentlyDenied) return false
            else -> return false
        }
        pendingPermission?.let { return it.await() }
        val deferred = CompletableDeferred<Boolean>()
        pendingPermission = deferred
        return runCatching {
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            deferred.await()
        }.getOrElse {
            pendingPermission = null
            false
        }
    }

    private suspend fun bindService(): IShizukuShellService {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        pendingBind?.let { return it.await() }
        val st = computeState()
        check(st is ShizukuState.Ready) { "Shizuku not ready: $st" }
        check(st.version >= 10) { "UserService requires Shizuku API 10, got ${st.version}" }
        val deferred = CompletableDeferred<IShizukuShellService>()
        pendingBind = deferred
        return try {
            // bindUserService must run on the main thread.
            withContext(Dispatchers.Main) { Shizuku.bindUserService(userServiceArgs, connection) }
            // The server drops the record after 30 s if the service
            // never starts — never wait forever (and never call the
            // ServiceConnection, so a timeout must fail loudly here).
            withTimeout(BIND_TIMEOUT_MS) { deferred.await() }
        } catch (t: Throwable) {
            pendingBind = null
            throw t
        }
    }

    /**
     * Runs `sh -c <cmd>` as the shell identity (UID 2000, or 0 under
     * root). Returns the stdout on exit 0; throws [ShellException]
     * (with exit code + stdout + stderr) otherwise.
     */
    suspend fun exec(cmd: String, timeoutMs: Int = EXEC_TIMEOUT_MS): Result<String> =
        runCatching {
            val svc = bindService()
            val bundle = execMutex.withLock {
                withContext(Dispatchers.IO) { svc.exec(cmd, timeoutMs) }
            }
            val code = bundle.getInt("code", -1)
            val out = bundle.getString("out").orEmpty()
            val err = bundle.getString("err").orEmpty()
            if (code != 0) throw ShellException(code, out, err)
            out
        }

    /**
     * 1.26.0 (M0 probe P3): asks the shell-uid service whether the
     * system says a PSTN call-audio tap is possible. Runs over the
     * same serialised exec path as [exec] (same bind, same mutex,
     * same IO dispatcher) — safe to call from any suspend scope.
     * The service answers from the Bundle: supported=false means
     * the hidden API could not be called on this build (reported
     * UNKNOWN by the caller — never a pass, never a fail).
     */
    suspend fun isCallAudioInterceptable(): Result<CallAudioInterceptableResult> =
        runCatching {
            val svc = bindService()
            val bundle = execMutex.withLock {
                withContext(Dispatchers.IO) { svc.isCallAudioInterceptable() }
            }
            CallAudioInterceptableResult(
                supported = bundle.getBoolean("supported", false),
                interceptable = bundle.getBoolean("interceptable", false),
                error = bundle.getString("error").orEmpty()
            )
        }

    /**
     * 1.65.0 (watchdog bootstrap — the Shizuku fallback for
     * [com.jarvis.autonomous.shell.WatchdogBootstrap.runGrant]):
     * grant WRITE_SECURE_SETTINGS + allow the
     * ACCESS_RESTRICTED_SETTINGS app-op, via two shell commands,
     * then VERIFY by read-back (never assumed). The helper's
     * `grant_watchdog` op is tried FIRST — this runs only when
     * the helper is down. Wizard-only: called from the Phone
     * Control wizard, never from a background tick. A failure
     * here never blocks the core protections — the wizard shows
     * the exact failing command and offers a retry.
     */
    suspend fun grantWatchdog(): ProtectionStep {
        val title = "Watchdog grant (WRITE_SECURE_SETTINGS)"
        val grant = exec("pm grant $JARVIS_PACKAGE android.permission.WRITE_SECURE_SETTINGS")
        if (grant.isFailure) {
            return ProtectionStep(
                title, false,
                "pm grant failed: ${grant.exceptionOrNull()?.message}",
                group = "extra"
            )
        }
        val appOps = exec("appops set --uid $JARVIS_PACKAGE ACCESS_RESTRICTED_SETTINGS allow")
        if (appOps.isFailure) {
            return ProtectionStep(
                title, false,
                "appops set failed: ${appOps.exceptionOrNull()?.message}",
                group = "extra"
            )
        }
        val verification = com.jarvis.autonomous.shizuku.WatchdogGrantVerifyPolicy.verify(
            pmCheckOutput = exec("pm check-permission android.permission.WRITE_SECURE_SETTINGS $JARVIS_PACKAGE")
                .getOrNull().orEmpty(),
            appOpsOutput = exec("appops get $JARVIS_PACKAGE ACCESS_RESTRICTED_SETTINGS")
                .getOrNull().orEmpty()
        )
        return if (verification.granted) {
            ProtectionStep(title, true, "Watchdog grant verified (read-back)", group = "extra")
        } else {
            ProtectionStep(title, false, verification.failureReason, group = "extra")
        }
    }

    /** Stops and kills the shell process (server sends transaction 16777115). */
    fun unbindService() {
        runCatching { Shizuku.unbindUserService(userServiceArgs, connection, true) }
        service = null
        _state.update { s ->
            if (s is ShizukuState.Ready) s.copy(serviceBound = false) else s
        }
    }

    // ---- Call audio (1.64.0 — Mika route) ------------------------

    /** Modes on the AIDL wire (mirror ShellCallAudio). */
    object CallAudioMode {
        const val AUTO = 0
        const val DIRECT = 1
        const val REDIRECT = 2
    }

    data class CallAudioOpen(
        val ok: Boolean,
        val backend: String,
        val captureRate: Int,
        val playRate: Int,
        val downlink: android.os.ParcelFileDescriptor?,
        val uplink: android.os.ParcelFileDescriptor?,
        val error: String
    )

    data class CallAudioStats(
        val active: Boolean,
        val backend: String,
        val downBytes: Long,
        val upBytes: Long,
        val downStallMs: Long,
        val rebuilds: Int,
        val silenced: Boolean,
        val error: String
    )

    private fun openResult(bundle: android.os.Bundle): CallAudioOpen =
        CallAudioOpen(
            ok = bundle.getBoolean("ok", false),
            backend = bundle.getString("backend").orEmpty(),
            captureRate = bundle.getInt("captureRate", 0),
            playRate = bundle.getInt("playRate", 0),
            downlink = bundle.getParcelable("downlink"),
            uplink = bundle.getParcelable("uplink"),
            error = bundle.getString("error").orEmpty()
        )

    private fun statsResult(bundle: android.os.Bundle): CallAudioStats =
        CallAudioStats(
            active = bundle.getBoolean("active", false),
            backend = bundle.getString("backend").orEmpty(),
            downBytes = bundle.getLong("downBytes", 0),
            upBytes = bundle.getLong("upBytes", 0),
            downStallMs = bundle.getLong("downStallMs", 0),
            rebuilds = bundle.getInt("rebuilds", 0),
            silenced = bundle.getBoolean("silenced", false),
            error = bundle.getString("error").orEmpty()
        )

    /**
     * Probes one call-audio backend in the shell process. Same
     * bind + mutex + IO pattern as [isCallAudioInterceptable].
     */
    suspend fun probeCallAudio(mode: Int): Result<CallAudioOpen> =
        runCatching {
            val svc = bindService()
            val bundle = execMutex.withLock {
                withContext(Dispatchers.IO) { svc.probeCallAudio(mode) }
            }
            openResult(bundle)
        }

    /** Opens a call-audio session; the returned PFDs are the PCM pipes. */
    suspend fun openCallAudio(mode: Int, owner: String): Result<CallAudioOpen> =
        runCatching {
            val svc = bindService()
            val bundle = execMutex.withLock {
                withContext(Dispatchers.IO) { svc.openCallAudio(mode, owner) }
            }
            openResult(bundle)
        }

    /** Stops a call-audio session (closes both pipes in the shell). */
    suspend fun stopCallAudio(owner: String): Result<android.os.Bundle> =
        runCatching {
            val svc = bindService()
            execMutex.withLock {
                withContext(Dispatchers.IO) { svc.stopCallAudio(owner) }
            }
        }

    /** Flushes the uplink (interrupt the AI mid-utterance). */
    suspend fun flushCallAudio(owner: String): Result<android.os.Bundle> =
        runCatching {
            val svc = bindService()
            execMutex.withLock {
                withContext(Dispatchers.IO) { svc.flushCallAudio(owner) }
            }
        }

    /** Polls session health (bytes, stalls, rebuilds, silenced). */
    suspend fun callAudioStats(owner: String): Result<CallAudioStats> =
        runCatching {
            val svc = bindService()
            val bundle = execMutex.withLock {
                withContext(Dispatchers.IO) { svc.callAudioStats(owner) }
            }
            statsResult(bundle)
        }

    // ---- The one-tap protection run ------------------------------------

    /**
     * Runs every shell-level protection, in order, and returns one
     * [ProtectionStep] per group with its real result (read back from
     * the system, not assumed). Binds the UserService once for the
     * whole run and unbinds it at the end, so no shell-UID process
     * lingers. Safe to call when not Ready — every step then fails
     * fast with a clear reason and nothing is half-applied silently.
     *
     * 1.28.0 (Batch 8, §2): P-07 (notification listener) + P-08
     * (usage access) join the core steps; P-09 (WRITE_SETTINGS) +
     * P-10 (auto-revoke OFF) run as the "Extra grants" group behind
     * the same button — a failure there never blocks the core
     * steps. P-11 (SCHEDULE_EXACT_ALARM) is NOT run: the spec
     * marks it PROOF and the phone proof is still owed.
     */
    suspend fun applyProtections(context: Context): List<ProtectionStep> {
        val steps = mutableListOf<ProtectionStep>()
        try {
            steps += enableAccessibilityStep()
            steps += dozeWhitelistStep()
            steps += standbyBucketStep()
            steps += appOpsStep()
            steps += runtimeGrantsStep(context)
            steps += notificationListenerStep()
            steps += usageAccessStep(context)
            steps += writeSettingsStep(context)
            steps += autoRevokeStep()
        } finally {
            unbindService()
        }
        refreshState()
        return steps
    }

    /**
     * 1.28.0 (Batch 8, §3.2 + §4.1): the guard's periodic
     * re-apply. Read-first, write-only-missing: each check runs
     * first (through the same bound service), and only the steps
     * whose check fails are executed — a tick with no drift binds
     * once, reads, and writes nothing. Binds once for the whole
     * run and unbinds at the end. Returns only the steps that were
     * actually (re-)applied (empty = no drift). Safe to call when
     * not Ready — every check then fails and every step fails
     * fast; the caller (the watchdog) should only call this when
     * the state is Ready.
     */
    suspend fun reapplyGuarded(context: Context): List<ProtectionStep> {
        val steps = mutableListOf<ProtectionStep>()
        try {
            if (!checkAccessibilityEnabled()) steps += enableAccessibilityStep()
            if (!checkDozeWhitelisted()) steps += dozeWhitelistStep()
            if (!checkStandbyBucketActive()) steps += standbyBucketStep()
            if (!checkAppOpsAllowed()) steps += appOpsStep()
            if (!checkRuntimeGrants(context)) steps += runtimeGrantsStep(context)
            if (!checkNotificationListener()) steps += notificationListenerStep()
            if (!checkUsageAccess(context)) steps += usageAccessStep(context)
            if (!checkWriteSettings(context)) steps += writeSettingsStep(context)
            if (!checkAutoRevokeIgnored()) steps += autoRevokeStep()
        } finally {
            unbindService()
        }
        refreshState()
        return steps
    }

    /** Read-back verification for the watchdog grant (S1.3). Safe to call when not Ready — every read then fails and the grant does not verify. */
    suspend fun verifyWatchdogGrant(): WatchdogGrantVerifyPolicy.Verification {
        return try {
            val pmOut = exec(
                "pm check-permission ${WatchdogBootstrap.WATCHDOG_PERMISSION} $JARVIS_PACKAGE"
            ).getOrNull().orEmpty()
            val opOut = exec(
                "cmd appops get $JARVIS_PACKAGE ${WatchdogBootstrap.WATCHDOG_APPOP}"
            ).getOrNull().orEmpty()
            val readOk = exec(
                "settings get secure enabled_accessibility_services"
            ).isSuccess
            WatchdogGrantVerifyPolicy.verify(pmOut, opOut, readOk)
        } finally {
            unbindService()
        }
    }

    /**
     * 1.28.0 (Batch 8, §4.2): shell FGS restart — PROOF-GATED
     * (phone proof P-K3). `am start-foreground-service` + a
     * `dumpsys activity services` read-back. SHIPPED DISABLED
     * behind [com.jarvis.autonomous.data.JarvisPreferences.fgsShellRestartEnabled]
     * (default OFF); do NOT enable until P-K3 proves on the Vivo
     * that the service actually comes back without opening the
     * app. Two spec complications respected: (a) the start sends
     * NO action, so the service starts mic-OFF — the mic starts
     * only on the user's tap, as always (onStartCommand gates
     * listening on explicit actions; startForegroundSafe picks
     * specialUse-only when the mic is off); (b) the unreliable
     * SYSTEM_ALERT_WINDOW exemption is NOT relied on — the P-02
     * Doze whitelist is the exemption this restart leans on.
     * Returns true only when the service is verified running
     * afterwards (not just exit 0).
     */
    suspend fun restartForegroundServiceViaShell(): Boolean {
        try {
            val start = exec(
                "am start-foreground-service -n $JARVIS_PACKAGE/.service.JarvisForegroundService"
            )
            if (start.isFailure) return false
            val verify = exec(
                "dumpsys activity services $JARVIS_PACKAGE | grep -i jarvisforegroundservice"
            ).getOrNull().orEmpty()
            return verify.contains("JarvisForegroundService", ignoreCase = true)
        } finally {
            unbindService()
        }
    }

    /**
     * Boot re-apply: silent, best-effort, never blocks boot and never
     * shows anything. Only runs when Shizuku is actually usable right
     * now; if the server is not running, do nothing — the settings
     * persist across reboots anyway, and the next app open shows the
     * real state. The [pendingResult] is always finished (capped at
     * [BOOT_REAPPLY_TIMEOUT_MS]).
     *
     * 1.28.0 (Batch 8, §3.2.2): also records a BOOT_GUARD
     * diagnostic line — "ran" (with the step count) or "server
     * down" — so the next app open can show whether boot re-apply
     * ran or the server was down.
     */
    fun reapplyOnBootAsync(
        context: Context,
        pendingResult: BroadcastReceiver.PendingResult
    ) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var recorded = false
            try {
                withTimeoutOrNull(BOOT_REAPPLY_TIMEOUT_MS) {
                    if (computeState() is ShizukuState.Ready) {
                        val steps = applyProtections(context.applicationContext)
                        val okCount = steps.count { it.ok }
                        JarvisStateRepository.addDiagnostic(
                            "shizuku", "BOOT_GUARD",
                            "Boot guard ran: $okCount/${steps.size} protection steps OK " +
                                "(Shizuku Ready tha)."
                        )
                    } else {
                        JarvisStateRepository.addDiagnostic(
                            "shizuku", "BOOT_GUARD",
                            "Boot guard: Shizuku server down tha — kuch re-apply nahi hua " +
                                "(settings reboot ke baad bhi rehte hain)."
                        )
                    }
                    recorded = true
                }
                if (!recorded) {
                    JarvisStateRepository.addDiagnostic(
                        "shizuku", "BOOT_GUARD",
                        "Boot guard: 25 s me poora nahi hua (timeout) — agle app open par card se check karo."
                    )
                }
            } catch (e: Exception) {
                // Silent by design: boot must never be blocked.
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    // ---- Read-first checks (1.28.0, Batch 8, §4.1) ----------------
    //
    // Each check reads the CURRENT state back from the system and
    // returns false on any read failure (never assume). The steps
    // below AND [reapplyGuarded] both use them, so a run writes
    // only what is actually missing.

    private suspend fun checkAccessibilityEnabled(): Boolean {
        val services = exec("settings get secure enabled_accessibility_services")
            .getOrNull().orEmpty()
        val enabled = exec("settings get secure accessibility_enabled")
            .getOrNull()?.trim().orEmpty()
        return services.contains(ACCESSIBILITY_COMPONENT, ignoreCase = true) &&
            enabled == "1"
    }

    private suspend fun checkDozeWhitelisted(): Boolean =
        exec("dumpsys deviceidle whitelist").getOrNull().orEmpty()
            .contains(JARVIS_PACKAGE)

    private suspend fun checkStandbyBucketActive(): Boolean {
        val verify = exec("am get-standby-bucket $JARVIS_PACKAGE")
            .getOrNull()?.trim().orEmpty()
        return verify == "10" || verify.equals("ACTIVE", ignoreCase = true)
    }

    private suspend fun checkAppOpsAllowed(): Boolean {
        val ops = listOf(
            "RUN_ANY_IN_BACKGROUND",
            "ACCESS_RESTRICTED_SETTINGS",
            "SYSTEM_ALERT_WINDOW"
        )
        for (op in ops) {
            val out = exec("cmd appops get $JARVIS_PACKAGE $op")
                .getOrNull().orEmpty()
            if (!out.contains("allow", ignoreCase = true)) return false
        }
        return true
    }

    private suspend fun checkRuntimeGrants(context: Context): Boolean {
        val perms = listOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS
        )
        return perms.all {
            ContextCompat.checkSelfPermission(context, it) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private suspend fun checkNotificationListener(): Boolean =
        exec("settings get secure enabled_notification_listeners")
            .getOrNull().orEmpty()
            .contains(NOTIFICATION_LISTENER_COMPONENT, ignoreCase = true)

    private suspend fun checkUsageAccess(context: Context): Boolean {
        val appop = exec("cmd appops get $JARVIS_PACKAGE GET_USAGE_STATS")
            .getOrNull().orEmpty()
        // 1.36.15: the appop read-back IS the grant. The old code
        // also required queryUsageStatsCount() > 0, but that gate
        // could never pass (see usageAccessStep) and can still
        // false-negative on a real fresh grant (aggregation lag).
        // The usage count is now a diagnostic, reported in the
        // step detail — not a gate.
        return ExtraGrantVerifyPolicy.usageAccessPassed(appop)
    }

    /**
     * Usage entries in the last 7 days (diagnostic only — see
     * [ExtraGrantVerifyPolicy]). INTERVAL_BEST + a 7-day window so
     * a real grant with lagging aggregation still shows data; the
     * old INTERVAL_DAILY 24 h window returned 0 right after a
     * grant even when the grant was real. 0 when the grant is
     * missing or there is no usage yet.
     */
    private fun queryUsageStatsCount(context: Context): Int {
        return runCatching {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE)
                as? UsageStatsManager ?: return 0
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_BEST,
                now - 7L * 24L * 3_600_000L,
                now
            ).orEmpty()
            stats.size
        }.getOrDefault(0)
    }

    private suspend fun checkWriteSettings(context: Context): Boolean {
        val appop = exec("cmd appops get $JARVIS_PACKAGE WRITE_SETTINGS")
            .getOrNull().orEmpty()
        return ExtraGrantVerifyPolicy.writeSettingsPassed(
            appop, Settings.System.canWrite(context)
        )
    }

    private suspend fun checkAutoRevokeIgnored(): Boolean =
        exec("cmd appops get $JARVIS_PACKAGE AUTO_REVOKE_PERMISSIONS_IF_UNUSED")
            .getOrNull().orEmpty()
            .contains("ignore", ignoreCase = true)

    // ---- Individual steps (each verifies by reading back) --------------

    private suspend fun enableAccessibilityStep(): ProtectionStep {
        val title = "Accessibility ON"
        if (checkAccessibilityEnabled()) {
            return ProtectionStep(title, true, "pehle se ON hai")
        }
        // Never overwrite the list: other accessibility services
        // (e.g. TalkBack) live in the same colon-separated value.
        // If the READ fails, stop here — writing with only Jarvis
        // would silently wipe every other service from the list.
        val currentResult = exec("settings get secure enabled_accessibility_services")
        if (currentResult.isFailure) {
            return ProtectionStep(
                title, false,
                "settings get failed: ${currentResult.exceptionOrNull()?.message}"
            )
        }
        val current = currentResult.getOrNull()?.trim().orEmpty()
        if (!current.contains(ACCESSIBILITY_COMPONENT, ignoreCase = true)) {
            val updated = if (current.isBlank() || current == "null") {
                ACCESSIBILITY_COMPONENT
            } else {
                "$current:$ACCESSIBILITY_COMPONENT"
            }
            val put = exec("settings put secure enabled_accessibility_services $updated")
            if (put.isFailure) {
                return ProtectionStep(
                    title, false,
                    "settings put failed: ${put.exceptionOrNull()?.message}"
                )
            }
        }
        val enable = exec("settings put secure accessibility_enabled 1")
        if (enable.isFailure) {
            return ProtectionStep(
                title, false,
                "accessibility_enabled failed: ${enable.exceptionOrNull()?.message}"
            )
        }
        val verify = exec("settings get secure enabled_accessibility_services")
            .getOrNull().orEmpty()
        val verifyEnabled = exec("settings get secure accessibility_enabled")
            .getOrNull()?.trim().orEmpty()
        return if (verify.contains(ACCESSIBILITY_COMPONENT, ignoreCase = true) &&
            verifyEnabled == "1"
        ) {
            ProtectionStep(title, true, "JarvisAccessibilityService enabled")
        } else {
            ProtectionStep(
                title, false,
                "verify failed: services=[$verify] enabled=[$verifyEnabled]"
            )
        }
    }

    private suspend fun dozeWhitelistStep(): ProtectionStep {
        val title = "Doze whitelist"
        if (checkDozeWhitelisted()) {
            return ProtectionStep(title, true, "pehle se whitelist me hai")
        }
        val add = exec("cmd deviceidle whitelist +$JARVIS_PACKAGE")
        val addResult = if (add.isFailure) {
            // Older spelling of the same command.
            exec("dumpsys deviceidle whitelist +$JARVIS_PACKAGE")
        } else {
            add
        }
        if (addResult.isFailure) {
            return ProtectionStep(
                title, false,
                "whitelist add failed: ${addResult.exceptionOrNull()?.message}"
            )
        }
        val verify = exec("dumpsys deviceidle whitelist").getOrNull().orEmpty()
        return if (verify.contains(JARVIS_PACKAGE)) {
            ProtectionStep(title, true, "Doze + App Standby se exempt")
        } else {
            ProtectionStep(title, false, "verify failed: whitelist me package nahi mila")
        }
    }

    private suspend fun standbyBucketStep(): ProtectionStep {
        val title = "Standby bucket ACTIVE"
        if (checkStandbyBucketActive()) {
            return ProtectionStep(title, true, "pehle se ACTIVE hai")
        }
        val bucket = exec("am set-standby-bucket $JARVIS_PACKAGE ACTIVE")
        if (bucket.isFailure) {
            return ProtectionStep(
                title, false,
                "set-standby-bucket failed: ${bucket.exceptionOrNull()?.message}"
            )
        }
        val inactive = exec("am set-inactive $JARVIS_PACKAGE false")
        if (inactive.isFailure) {
            return ProtectionStep(
                title, false,
                "set-inactive failed: ${inactive.exceptionOrNull()?.message}"
            )
        }
        // `am get-standby-bucket` prints the bucket value: 10 = ACTIVE.
        // Some builds print the name instead — accept either.
        val verify = exec("am get-standby-bucket $JARVIS_PACKAGE")
            .getOrNull()?.trim().orEmpty()
        return if (verify == "10" || verify.equals("ACTIVE", ignoreCase = true)) {
            ProtectionStep(title, true, "bucket=$verify")
        } else {
            ProtectionStep(
                title, false,
                "verify: bucket=[$verify] (10/ACTIVE chahiye)"
            )
        }
    }

    private suspend fun appOpsStep(): ProtectionStep {
        val title = "Background appops"
        if (checkAppOpsAllowed()) {
            return ProtectionStep(title, true, "pehle se allow hain")
        }
        val ops = listOf(
            "RUN_ANY_IN_BACKGROUND",
            "ACCESS_RESTRICTED_SETTINGS",
            "SYSTEM_ALERT_WINDOW"
        )
        for (op in ops) {
            val r = exec("cmd appops set $JARVIS_PACKAGE $op allow")
            if (r.isFailure) {
                return ProtectionStep(
                    title, false,
                    "$op: ${r.exceptionOrNull()?.message}"
                )
            }
        }
        for (op in ops) {
            val out = exec("cmd appops get $JARVIS_PACKAGE $op")
                .getOrNull().orEmpty()
            if (!out.contains("allow", ignoreCase = true)) {
                return ProtectionStep(title, false, "$op verify: [$out]")
            }
        }
        return ProtectionStep(
            title, true,
            "RUN_ANY_IN_BACKGROUND + ACCESS_RESTRICTED_SETTINGS + SYSTEM_ALERT_WINDOW = allow"
        )
    }

    private suspend fun runtimeGrantsStep(context: Context): ProtectionStep {
        val title = "Runtime permissions"
        if (checkRuntimeGrants(context)) {
            return ProtectionStep(title, true, "sab pehle se granted hain")
        }
        // Only permissions the app actually declares in its manifest
        // can be granted with `pm grant`. CAMERA is declared
        // (AndroidManifest.xml:15, 1.31.0) but granted in-app via
        // the TakePicture flow, never via shell — so it stays out
        // of this list. (1.67.0: the old comment here said CAMERA
        // "is not declared" — stale since 1.31.0.)
        val perms = listOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS
        )
        val granted = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (perm in perms) {
            val short = perm.substringAfterLast('.')
            if (ContextCompat.checkSelfPermission(context, perm) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                granted += short
                continue
            }
            val r = exec("pm grant $JARVIS_PACKAGE $perm")
            if (r.isSuccess && ContextCompat.checkSelfPermission(context, perm) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                granted += short
            } else {
                failed += short
            }
        }
        return if (failed.isEmpty()) {
            ProtectionStep(title, true, "granted: ${granted.joinToString()}")
        } else {
            ProtectionStep(
                title, false,
                "grant nahi hua: ${failed.joinToString()} " +
                    "(pehle se granted: ${granted.joinToString()})"
            )
        }
    }

    // ---- 1.28.0 (Batch 8, §2.2) — new grants ------------------------
    //
    // P-07 + P-08 are core steps (same shape as the five above).
    // P-09 + P-10 are the "Extra grants" group (group = "extra") —
    // a failure there never blocks the core steps. P-11
    // (SCHEDULE_EXACT_ALARM) is deliberately NOT here: the spec
    // marks it PROOF and the phone proof is still owed. P-12–P-18
    // are NOT implemented (spec §2.3: not needed / NO).

    /**
     * P-07 — Notification-listener access for the
     * JarvisNotificationService (already declared in the manifest).
     * Privacy: this lets Jarvis read notification CONTENT (that is
     * the feature — notification announce). It stays on the phone,
     * is never uploaded, and the card says so in its own text.
     */
    private suspend fun notificationListenerStep(): ProtectionStep {
        val title = "Notification listener"
        val privacy =
            "Notification content phone par hi rehta hai, kabhi upload nahi hota."
        if (checkNotificationListener()) {
            return ProtectionStep(title, true, "pehle se allowed hai. $privacy")
        }
        val allow = exec("cmd notification allow_listener $NOTIFICATION_LISTENER_COMPONENT")
        if (allow.isFailure) {
            return ProtectionStep(
                title, false,
                "allow_listener failed: ${allow.exceptionOrNull()?.message}"
            )
        }
        return if (checkNotificationListener()) {
            ProtectionStep(title, true, "JarvisNotificationService allowed. $privacy")
        } else {
            ProtectionStep(
                title, false,
                "verify failed: enabled_notification_listeners me component nahi mila"
            )
        }
    }

    /**
     * P-08 — Usage access (GET_USAGE_STATS): lets Jarvis know which
     * app is in the foreground / recent usage (agent context). Does
     * NOT read other apps' private data. Verified by the appop
     * read-back ([ExtraGrantVerifyPolicy]); the usage count is
     * reported in the detail as a diagnostic, not a gate.
     *
     * 1.36.15 root cause (user phone report 2026-12-08): the grant
     * never landed because the app never declared
     * PACKAGE_USAGE_STATS in the manifest — the shell set exited 0
     * but the mode stayed "default", and queryUsageStats() could
     * never return data (SecurityException → 0), so the old
     * `usageCount > 0` gate could never pass. The manifest now
     * declares it; the set is followed by a 1 s settle delay and
     * a re-read before deciding.
     */
    private suspend fun usageAccessStep(context: Context): ProtectionStep {
        val title = ExtraGrantVerifyPolicy.USAGE_ACCESS_TITLE
        if (checkUsageAccess(context)) {
            return ProtectionStep(
                title, true,
                ExtraGrantVerifyPolicy.usageAccessDetail(
                    exec("cmd appops get $JARVIS_PACKAGE GET_USAGE_STATS")
                        .getOrNull().orEmpty(),
                    queryUsageStatsCount(context)
                )
            )
        }
        val set = exec("cmd appops set $JARVIS_PACKAGE GET_USAGE_STATS allow")
        if (set.isFailure) {
            return ProtectionStep(
                title, false,
                "appops set failed: ${set.exceptionOrNull()?.message}"
            )
        }
        // The set exits 0 even when the system has not applied it
        // yet — settle, then read back (appop + usage count) once
        // more before deciding.
        delay(1_000L)
        val appop = exec("cmd appops get $JARVIS_PACKAGE GET_USAGE_STATS")
            .getOrNull().orEmpty()
        val usageCount = queryUsageStatsCount(context)
        return if (ExtraGrantVerifyPolicy.usageAccessPassed(appop)) {
            ProtectionStep(
                title, true,
                ExtraGrantVerifyPolicy.usageAccessDetail(appop, usageCount)
            )
        } else {
            ProtectionStep(
                title, false,
                ExtraGrantVerifyPolicy.usageAccessDetail(appop, usageCount)
            )
        }
    }

    /**
     * P-09 (Extra grants) — Modify system settings (WRITE_SETTINGS):
     * lets the app itself write Settings.System keys (brightness,
     * ringtone, screen timeout) without sending the user to the
     * Settings toggle. Verified by the appop read-back AND
     * Settings.System.canWrite().
     *
     * 1.36.15 root cause (user phone report 2026-12-08): same
     * missing-declaration bug as P-08 — the app never declared
     * WRITE_SETTINGS, so the shell set exited 0 but the mode
     * stayed "default" and canWrite() stayed false. The manifest
     * now declares it; the set is followed by a 1 s settle delay
     * and a re-check. If it still fails, the card shows the
     * Settings fallback button (ACTION_MANAGE_WRITE_SETTINGS) —
     * the official path that always works.
     */
    private suspend fun writeSettingsStep(context: Context): ProtectionStep {
        val title = ExtraGrantVerifyPolicy.WRITE_SETTINGS_TITLE
        if (checkWriteSettings(context)) {
            return ProtectionStep(
                title, true, "pehle se allowed hai", group = "extra"
            )
        }
        val set = exec("cmd appops set $JARVIS_PACKAGE WRITE_SETTINGS allow")
        if (set.isFailure) {
            return ProtectionStep(
                title, false,
                "appops set failed: ${set.exceptionOrNull()?.message}",
                group = "extra"
            )
        }
        // Settle, then re-check (appop + canWrite()) once more
        // before deciding — the set exits 0 before the system
        // applies it.
        delay(1_000L)
        val appop = exec("cmd appops get $JARVIS_PACKAGE WRITE_SETTINGS")
            .getOrNull().orEmpty()
        return if (checkWriteSettings(context)) {
            ProtectionStep(
                title, true,
                "WRITE_SETTINGS allow — Settings.System.canWrite = true",
                group = "extra"
            )
        } else {
            ProtectionStep(
                title, false,
                ExtraGrantVerifyPolicy.writeSettingsDetail(
                    appop, Settings.System.canWrite(context)
                ),
                group = "extra"
            )
        }
    }

    /**
     * P-10 (Extra grants) — Auto-revoke OFF ("Pause app activity
     * if unused"): Android auto-revokes permissions and force-stops
     * an app the user has not opened for months. This op disables
     * that for Jarvis. Long-tail protection, not urgent (the user
     * opens Jarvis daily today).
     */
    private suspend fun autoRevokeStep(): ProtectionStep {
        val title = "Auto-revoke OFF"
        if (checkAutoRevokeIgnored()) {
            return ProtectionStep(
                title, true, "pehle se ignore hai", group = "extra"
            )
        }
        val set = exec(
            "cmd appops set $JARVIS_PACKAGE AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore"
        )
        if (set.isFailure) {
            return ProtectionStep(
                title, false,
                "appops set failed: ${set.exceptionOrNull()?.message}",
                group = "extra"
            )
        }
        return if (checkAutoRevokeIgnored()) {
            ProtectionStep(
                title, true,
                "AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore — permissions auto-revoke nahi honge",
                group = "extra"
            )
        } else {
            ProtectionStep(
                title, false,
                "verify failed: appop me 'ignore' nahi mila",
                group = "extra"
            )
        }
    }
}
