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
            // 1.25.0 (Shizuku): silent re-apply of the shell-level
            // protections (accessibility + Doze whitelist + standby
            // bucket + appops). ONLY when the Shizuku server is
            // running AND Jarvis is authorized; otherwise do nothing
            // (the settings persist across reboots anyway). No UI, no
            // notification, never blocks boot — goAsync() is finished
            // by the manager within 25 s at most.
            ShizukuManager.reapplyOnBootAsync(context, goAsync())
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
