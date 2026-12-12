package com.jarvis.autonomous

import android.app.Application
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.FcmTokenClient
import com.jarvis.autonomous.data.JarvisDiagnosticsFile
import com.jarvis.autonomous.agent.FailureKind
import com.jarvis.autonomous.agent.NeverSilent1780
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.TalkerCard
import com.jarvis.autonomous.data.TalkerCardKind
import com.jarvis.autonomous.service.JarvisBackstop
import com.jarvis.autonomous.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 1.4.2 bug catcher — app entry point.
 *
 * There was no Application class before; every process start now
 * installs a CHAINED uncaught-exception handler: the crash is first
 * recorded to the persisted diagnostics file (which survives the
 * process death), then the previous handler runs exactly as before,
 * so crash behaviour (system dialog / restart) is unchanged. The
 * handler never swallows a crash and never uploads anything.
 */
class JarvisApplication : Application() {
    companion object {
        /**
         * 1.4.5 (item 1b): process short name — "" for the main
         * process, ":tts" for the isolated TTS process. The old
         * code wrote an identical LAUNCH_START in EVERY process,
         * so a :tts start corrupted the breaker session slicing
         * in wasLastDeathDuringGreetingSpeak (it slices between
         * LAUNCH_START lines). Now only the main process writes
         * LAUNCH_START (tagged process=main); :tts writes
         * TTS_PROCESS_START and never LAUNCH_START. Crash entries
         * carry the same tag so a native :tts death is
         * distinguishable from a main-process crash.
         */
        fun processShortName(app: Application): String {
            // getProcessName() needs API 28+ (minSdk is 26): guard
            // by SDK first — on older devices a direct call would
            // throw NoSuchMethodError (an Error, not an Exception,
            // so a catch-Exception would NOT save it).
            val full = if (android.os.Build.VERSION.SDK_INT >= 28) {
                runCatching { Application.getProcessName() }.getOrNull()
            } else {
                null
            } ?: runCatching {
                val am = app.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                    as android.app.ActivityManager
                am.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }
                    ?.processName
            }.getOrNull()
            val pkg = app.packageName
            return when {
                full == null -> ""
                full == pkg -> ""
                full.startsWith(pkg) -> full.substring(pkg.length)
                else -> full
            }
        }
    }

    // 1.91.0: system memory pressure trims idle browser tabs
    // (pause + cache) before the renderer dies of it.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching {
            com.jarvis.autonomous.ui.JarvisBackgroundBrowser.onTrimMemory(level)
        }
    }

    override fun onCreate() {
        super.onCreate()
        JarvisDiagnosticsFile.init(filesDir)
        val proc = processShortName(this)
        if (proc == ":tts") {
            // :tts must NEVER write LAUNCH_START (breaker slicing).
            JarvisStateRepository.addDiagnosticSync(
                "tts", "TTS_PROCESS_START",
                "TTS process started (Application.onCreate, process=:tts)."
            )
        } else {
            // 1.4.4 launch-bounce catcher: LAUNCH_START is the FIRST
            // persisted marker of a process start. A previous session
            // with LAUNCH_START but no LAUNCH_UI = died during startup.
            // 1.4.5: tagged process=main so :tts starts can never
            // be mistaken for main-process boundaries.
            JarvisStateRepository.addDiagnosticSync(
                "launch", "LAUNCH_START",
                "App process started (Application.onCreate, process=main)."
            )
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                JarvisDiagnosticsFile.appendCrash(
                    thread.name, throwable,
                    processTag = if (proc.isEmpty()) "main" else proc
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
        if (proc.isEmpty()) {
            // 1.78.0 never-silent: a crash in the previous session
            // becomes a visible FAILURE card (COPY/share/consent
            // upload) on next launch — once per crash (hash dedupe),
            // never a silent death. Redacted before display.
            runCatching {
                val crash = JarvisDiagnosticsFile.readLastCrash()
                if (!crash.isNullOrBlank()) {
                    val prefs = getSharedPreferences("failure_card", MODE_PRIVATE)
                    val hash = crash.hashCode().toString()
                    if (prefs.getString("shown_crash_hash", "") != hash) {
                        prefs.edit().putString("shown_crash_hash", hash).apply()
                        val data = NeverSilent1780.card(
                            FailureKind.CRASH, crash,
                            System.currentTimeMillis(), "1.78.0-PRO"
                        )
                        JarvisStateRepository.setTalkerCard(
                            TalkerCard(
                                kind = TalkerCardKind.FAILURE,
                                title = data.title,
                                body = NeverSilent1780.honestLine(FailureKind.CRASH),
                                copyText = data.copyText,
                                failureKind = FailureKind.CRASH.name
                            )
                        )
                    }
                }
            }
            // 1.12.0 FCM: register the push token when paired (main
            // process only). Silent no-op when unpaired / no token /
            // no network — the next app start retries.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { FcmTokenClient.syncToken(applicationContext) }
            }
            // 1.15.0 (R0 backstop): enqueue the 15-min WorkManager
            // backstop (KEEP — one periodic worker per install). It
            // only acts when a plan is unfinished; otherwise it is a
            // cheap no-op. Main process only — the :tts process never
            // touches WorkManager.
            JarvisBackstop.enqueue(applicationContext)
            // 1.25.0 (Shizuku): register the Shizuku binder +
            // permission listeners once (main process only). The
            // manager keeps a StateFlow the Permissions screen reads;
            // install() is idempotent and does nothing if Shizuku is
            // not installed/running. The Shizuku UserService process
            // never runs this (its Application is a bare
            // android.app.Application, not JarvisApplication).
            ShizukuManager.install(applicationContext)
            // 1.26.0 (power features): re-apply the Telecom call
            // companion override (lost on reboot / Telecom restart).
            // Best-effort and silent — waits up to 10 s for Shizuku
            // Ready, then re-applies only if the override is gone.
            // Never blocks app start.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { CallPower.reapplyCompanionOnStart() }
            }
        }
    }
}
