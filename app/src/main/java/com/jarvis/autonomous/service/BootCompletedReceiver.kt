package com.jarvis.autonomous.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.shizuku.ShizukuManager

/**
 * 2.4.5 N4 pure faisla: boot restore ka timeout kinara.
 * goAsync wala PendingResult ~10s broadcast khidki me band
 * hona chahiye; runBlocking bina timeout ke atke to process
 * kill/ANR kinara. Timeout = fail-closed sach line, safal
 * daava kabhi nahi.
 */
internal object Boot245 {
    /** Checker B-N1: nested 8s timeout hat chuka hai,
     *  isliye ghula timeout/fail wala jhooth naam
     *  gaya. Jawab na mile to asal wajah (exception
     *  naam) ke saath sach line; timeout ka naam sirf
     *  bahar wala kul-deadline BOOT_248_TIMEOUT deta hai. */
    fun restoreSachLine(
        result: String?,
        wajah: String? = null
    ): String =
        result ?: ("Boot wireless restore jawab nahi " +
            "mila (exception/fail: " +
            (wajah?.takeIf { it.isNotBlank() }
                ?: "wajah nahi mili") +
            ") — safal daava nahi; peeche atki koshish " +
            "rukne ki guarantee nahi (fail-closed sach).")

}

class BootCompletedReceiver : BroadcastReceiver() {
    /**
     * 1.4.10 (Step 5) BOOT confirmation: the receiver starts the
     * service ONLY when the user enabled auto-start-on-boot, via
     * startForegroundService (the correct API 26+ call). The
     * service create path can never crash on this start: it
     * goes through startForegroundSafe (qualified types +
     * specialUse-only retry + record-and-continue). If the
     * system denies the background start on this build/OEM,
     * FGS_START_FAILED is recorded and the service continues
     * without foreground state (it may then be killed; the mic
     * restore retries on the next app open via the onCreate
     * restore path — no silent permanent loss). No behaviour
     * change here, only the documented degradation path.
     */
    override fun onReceive(context: Context, intent: Intent?) {
        // 2.4.8 N4: kul deadline yahi se — sync kaam bhi
        // budget me gina jayega, bg thread me ghadi dobara nahi.
        val shuruMs248 = android.os.SystemClock.elapsedRealtime()
        val action = intent?.action ?: return
        // 1.28.5 (NS-5): MY_PACKAGE_REPLACED — Android kills the app
        // on every APK update, so the service is dead the moment the
        // new APK lands. Restart it the same way as boot (same
        // auto-start gate, same backstop re-arm) instead of waiting
        // up to 15+ min for the next backstop tick. The Shizuku
        // re-apply is boot-only: update keeps the system settings.
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = JarvisPreferences(context)
            if (prefs.autoStartOnBoot) {
                startServiceWithExpeditedFallback(context)
            }
            JarvisBackstop.enqueue(context)
            return
        }
        if (action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON") {
            val prefs = JarvisPreferences(context)
            if (prefs.autoStartOnBoot) {
                startServiceWithExpeditedFallback(context)
            }
            // 1.15.0 (R0 backstop): re-arm the periodic worker after
            // every boot, unconditionally — the worker itself is a
            // no-op unless a plan is unfinished, so this does not
            // start anything the user did not ask for.
            JarvisBackstop.enqueue(context)
            // 1.30.1 (exact alarms): Android clears ALL alarms on
            // reboot — re-set the alarm for every still-scheduled
            // job from the persisted list, so a "kal subah 8 baje"
            // job still fires on time after a restart instead of
            // waiting for the backstop due-check. Overdue jobs
            // fire at once via the alarm; the claim guard keeps it
            // at-most-once. Never throws; a 0 return just means no
            // scheduled jobs existed.
            LocalScheduler.rearmAlarms(context)
            // 1.42.0 (N5 routines): re-derive routine triggers
            // from their stored words (travel updates the UTC
            // cron) and re-add geofences (Android clears them on
            // reboot). TIME alarms themselves are LocalScheduler
            // jobs, so rearmAlarms above already re-set them —
            // this only fixes the timezone derivation + geofences.
            // Never throws; a 0-change run just means no enabled
            // routines existed.
            com.jarvis.autonomous.data.RoutineScheduler.rearmAll(context)
            // 1.83.0 (vc148): context-automation geofences re-arm (Android clears them on reboot).
            runCatching { com.jarvis.autonomous.data.ContextTriggerEngine.rearmAll(context) }
            // 1.25.0 (Shizuku): silent re-apply of the shell-level
            // protections (accessibility + Doze whitelist + standby
            // bucket + appops). ONLY when the Shizuku server is
            // running AND Jarvis is authorized; otherwise do nothing
            // (the settings persist across reboots anyway). No UI, no
            // notification, never blocks boot — goAsync() is finished
            // by the manager within 25 s at most.
            // 2.4.7 N4: ek hi goAsync — Shizuku + watchdog
            // dono daemon worker par, pending ek baar finish.
            bootEkGoAsync248(context, shuruMs248)
            // 1.65.0 (Phone Control): boot gains three best-effort
            // steps, all on a background thread, all honest on
            // failure — (a) the watchdog re-apply: when the grant
            // is held and the guard is enabled, Jarvis's own
            // Accessibility entry is re-applied app-side (the
            // two-tick / anti-fight / 1-per-hour rules still apply
            // — the guard tick owns the decision; this is only the
            // boot-time attempt, and it writes only when the
            // setting is actually OFF); (b) the wireless restore:
            // when the user approved it in the wizard, wireless
            // debugging is turned back ON from the existing
            // pairing (Wi-Fi must be on — a Wi-Fi-off reboot
            // stays foreground-only and says so); (c) the helper
            // restart attempt. None of these blocks boot, and none
            // of them claims success it did not verify.
        }
    }

    /** 2.4.7 N4 ek goAsync sach: pehle do alag goAsync the
     * (Shizuku 25s withTimeoutOrNull + watchdog 8s) — pehla
     * broadcast khidki (~10s) se bahar ja sakta tha aur
     * blocking call timeout se rukta bhi nahi tha. Ab ek
     * pending, dono kaam daemon thread par, kul deadline
     * 9s, finish ek hi baar finally me. Atka worker daemon
     * hai — process nahi rokta, sach line me likha hai. */
    private fun bootEkGoAsync248(context: Context, shuruMs: Long) {
        val pending = goAsync()
        Thread {
            val exec = java.util.concurrent.Executors
                .newFixedThreadPool(2) { r ->
                    Thread(r, "boot-248")
                        .apply { isDaemon = true }
                }
            try {
                // Checker B-N1 generation stamp: is boot
                // ki pehchan shuruMs hai; der-se-poora
                // worker apni line me yahi gen likhega,
                // taaki TIMEOUT ke baad chupke hua kaam
                // pehchana jaye (takraav sach dikhe).
                val generation248 = shuruMs
                val shizuku = exec.submit(
                    java.util.concurrent.Callable {
                        val line = ShizukuManager
                            .reapplyOnBoot247(context)
                        com.jarvis.autonomous.data
                            .JarvisStateRepository
                            .addDiagnostic(
                                "shizuku", "BOOT_GUARD", line)
                        if (com.jarvis.autonomous.agent
                                .Cycle248Policy.bootDerHai248(
                                    shuruMs,
                                    android.os.SystemClock
                                        .elapsedRealtime())) {
                            com.jarvis.autonomous.data
                                .JarvisStateRepository
                                .addDiagnostic(
                                    "shizuku",
                                    com.jarvis.autonomous
                                        .agent.Cycle248Policy
                                        .bootDerSePooraNaam248(
                                            "SHIZUKU"),
                                    "Boot SHIZUKU kaam kul " +
                                        "8.5s khidki ke baad " +
                                        "der se poora hua " +
                                        "(gen=$generation248) " +
                                        "— pehli TIMEOUT line " +
                                        "ke baad ye side-" +
                                        "effect laga hai.")
                        }
                        true
                    })
                val watchdog = exec.submit(
                    java.util.concurrent.Callable {
                        reapplyWatchdogAndHelperOnBoot(
                            context, shuruMs)
                        true
                    })
                for ((kaamNaam, f) in listOf(
                    "SHIZUKU" to shizuku,
                    "WATCHDOG" to watchdog)) {
                    val bacha = com.jarvis.autonomous.agent
                        .Cycle248Policy.bootBachaMs248(
                            shuruMs,
                            android.os.SystemClock
                                .elapsedRealtime())
                    val natija = try {
                        // Checker B-N1: bacha khatm par bhi
                        // poora ho chuka worker TIMEOUT nahi
                        // payega — isDone pehle, asal natija
                        // (OK/FAIL) wahi se.
                        if (f.isDone) {
                            f.get()
                            com.jarvis.autonomous.agent
                                .Cycle248Policy.BootNatija248
                                .OK to null
                        } else if (bacha <= 0L) {
                            com.jarvis.autonomous.agent
                                .Cycle248Policy.BootNatija248
                                .TIMEOUT to null
                        } else {
                            f.get(bacha,
                                java.util.concurrent
                                    .TimeUnit.MILLISECONDS)
                            com.jarvis.autonomous.agent
                                .Cycle248Policy.BootNatija248
                                .OK to null
                        }
                    } catch (e: java.util.concurrent
                        .TimeoutException) {
                        com.jarvis.autonomous.agent
                            .Cycle248Policy.BootNatija248
                            .TIMEOUT to e
                    } catch (e: java.util.concurrent
                        .ExecutionException) {
                        com.jarvis.autonomous.agent
                            .Cycle248Policy.BootNatija248
                            .FAIL to (e.cause ?: e)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        com.jarvis.autonomous.agent
                            .Cycle248Policy.BootNatija248
                            .RUKA to e
                    }
                    if (natija.first != com.jarvis.autonomous
                            .agent.Cycle248Policy
                            .BootNatija248.OK) {
                        com.jarvis.autonomous.data
                            .JarvisStateRepository
                            .addDiagnostic(
                                "phone-control",
                                com.jarvis.autonomous.agent
                                    .Cycle248Policy
                                    .bootDiagnosticNaam248(
                                        natija.first, kaamNaam),
                                "Boot $kaamNaam kaam kul " +
                                    "8.5s khidki (onReceive " +
                                    "se, gen=$generation248) " +
                                    "me poora nahi: " +
                                    com.jarvis.autonomous
                                        .agent.Cycle248Policy
                                        .bootWajah248(
                                            natija.second) +
                                    " — atka worker der se " +
                                    "poora ho sakta hai, " +
                                    "rukne ki guarantee nahi " +
                                    "(partial sach).")
                    }
                }
            } catch (e: Exception) {
                com.jarvis.autonomous.data
                    .JarvisStateRepository.addDiagnostic(
                        "phone-control", "BOOT_248_FAIL_SETUP",
                        "Boot kaam fail: " +
                            com.jarvis.autonomous.agent
                                .Cycle248Policy.bootWajah248(e))
            } finally {
                exec.shutdownNow()
                pending.finish()
            }
        }.start()
    }

    /**
     * 1.65.0 (Phone Control): the boot-time watchdog + wireless
     * + helper attempt. Runs on a background thread (the receiver
     * must return fast); every step is best-effort and reports
     * its real result as a diagnostic.
     */
    private fun reapplyWatchdogAndHelperOnBoot(
        context: Context, shuruMs248: Long
    ) {
            // Checker B-N1: exception yahan nigla nahi
            // jayega — Callable se bahar jayega taaki
            // BOOT_248_FAIL_WATCHDOG asal naam aaye
            // (pehle ye naam dead tha, har exception
            // "timeout/fail" ghula naam pata tha).
            val bootNatija248 = runCatching {
                // 2.4.6 N4: poora (a)+(b) daemon worker par,
                // boot thread sirf Future.get — blocking call
                // atke tab bhi pending.finish() khidki me.
                // 2.4.8: nested 8s timeout hata — ek hi kul
                // deadline bahar wale pool par hai.
                val prefs = JarvisPreferences(context)
                val phoneState = com.jarvis.autonomous.data.PhoneControlStore.load(context)
                // (a) Watchdog re-apply — only when the grant is
                // held, the guard is enabled, and the setting is
                // actually OFF (read first, write only on drift).
                if (prefs.watchdogEnabled && prefs.shizukuGuardEnabled &&
                    com.jarvis.autonomous.service.WatchdogReapply.hasGrant(context)
                ) {
                    val settingOn = runCatching {
                        android.provider.Settings.Secure.getString(
                            context.contentResolver,
                            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                        )?.contains(context.packageName) == true
                    }.getOrDefault(false)
                    if (!settingOn) {
                        val ok = com.jarvis.autonomous.service.WatchdogReapply.reapplyOwnService(context)
                        com.jarvis.autonomous.data.JarvisStateRepository.addDiagnostic(
                            "phone-control", "WATCHDOG_BOOT",
                            if (ok) "Boot: watchdog ne Accessibility dobara ON kiya (grant se)."
                            else "Boot: watchdog re-apply fail — guard tick phir try karega."
                        )
                    }
                }
                // (b)+(c) Wireless restore + helper restart.
                if (phoneState.paired) {
                    // 2.4.5 N4: runBlocking sirf is bg thread par
                    // (main thread kabhi nahi) AUR timeout ke
                    // saath — attempt atke to goAsync khidki ke
                    // andar fail-closed band, pending.finish()
                    // finally me pakka.
                    val result = kotlinx.coroutines.runBlocking {
                        com.jarvis.autonomous.shell.WirelessDebugRestore.attempt(
                            context = context,
                            paired = true,
                            restoreAllowed = phoneState.wirelessRestoreEnabled,
                            grantHeld = com.jarvis.autonomous.service.WatchdogReapply.hasGrant(context),
                            startHelper = {
                                val cert = com.jarvis.autonomous.shell.HelperMain.releaseCertSha256(
                                    context, context.packageName
                                ) ?: phoneState.certSha256
                                if (cert.isBlank()) false
                                else {
                                    val started = com.jarvis.autonomous.shell.HelperProcess.startViaShizuku(context, cert)
                                    if (started.state == com.jarvis.autonomous.shell.HelperProcess.HelperState.ALIVE) {
                                        val live = com.jarvis.autonomous.shell.HelperProcess.status()
                                        com.jarvis.autonomous.data.PhoneControlStore.save(
                                            context,
                                            phoneState.copy(
                                                certSha256 = cert,
                                                helperAlive = true,
                                                helperDisplayId = live.displayId,
                                                helperTrusted = live.trusted
                                            )
                                        )
                                        true
                                    } else false
                                }
                            }
                        )
                    }
                    com.jarvis.autonomous.data.JarvisStateRepository.addDiagnostic(
                        "phone-control", "BOOT_RESTORE",
                        "Boot wireless restore: " +
                            Boot245.restoreSachLine(
                                result?.toString())
                    )
                }
                true
            }
            val der248 = com.jarvis.autonomous.agent
                .Cycle248Policy.bootDerHai248(
                    shuruMs248,
                    android.os.SystemClock.elapsedRealtime())
            if (der248) {
                com.jarvis.autonomous.data
                    .JarvisStateRepository.addDiagnostic(
                        "phone-control",
                        com.jarvis.autonomous.agent
                            .Cycle248Policy
                            .bootDerSePooraNaam248("WATCHDOG"),
                        "Boot WATCHDOG kaam kul 8.5s " +
                            "khidki ke baad der se " +
                            (if (bootNatija248.isSuccess)
                                "poora hua" else "fail hua") +
                            " (gen=$shuruMs248) — pehli " +
                            "TIMEOUT line ke baad ye " +
                            "side-effect laga hai.")
            }
            bootNatija248.getOrElse { e ->
                com.jarvis.autonomous.data
                    .JarvisStateRepository.addDiagnostic(
                        "phone-control", "BOOT_RESTORE",
                        "Boot wireless restore: " +
                            Boot245.restoreSachLine(
                                null,
                                com.jarvis.autonomous.agent
                                    .Cycle248Policy
                                    .bootWajah248(e)))
                throw e
            }
    }

    /**
     * 1.34.0 (B2): boot/update fallback. Android 12+ denies a
     * background startForegroundService from a receiver when the
     * app has no battery exemption (or the OEM blocks it) — the
     * throw used to end the boot path silently. Now the throw
     * falls back to an EXPEDITED one-time backstop worker
     * (WorkManager 2.9.0 supports setExpedited), which runs with
     * foreground priority and starts the service itself; when the
     * expedited quota is spent it degrades to a normal
     * non-expedited work request instead of dropping the start.
     * Decided by BackstopWakePolicy.shouldFallbackToExpeditedWorker.
     */
    private fun startServiceWithExpeditedFallback(context: Context) {
        val serviceIntent = Intent(context, JarvisForegroundService::class.java)
        val threw = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }.exceptionOrNull()
        val prefs = JarvisPreferences(context)
        if (BackstopWakePolicy.shouldFallbackToExpeditedWorker(
                fgsStartThrew = threw != null, autoStartOn = prefs.autoStartOnBoot
            )
        ) {
            runCatching {
                val request = OneTimeWorkRequestBuilder<JarvisBackstopWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(
                        "jarvis-backstop-boot-fallback",
                        androidx.work.ExistingWorkPolicy.REPLACE,
                        request
                    )
            }
        }
    }
}
