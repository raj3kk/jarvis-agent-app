package com.jarvis.autonomous.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.jarvis.autonomous.R
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.ui.MainActivity
import java.util.Calendar

/**
 * 1.28.5 (NS-6): chain failures used to be diagnostics-only —
 * BACKSTOP_DENIED / FGS_START_FAILED / the Shizuku-down guard
 * drift lived in the diagnostics file, and the user just watched
 * Jarvis die repeatedly with no explanation and no fix offered.
 * This surfacer turns the FIRST failure of each kind per local day
 * into one notification (own channel, tap opens the app) + one
 * chat line naming the fix. Once per day per kind — never a
 * 15-min tick storm. Best-effort throughout: no notification
 * permission, no problem — the chat line + diagnostic still land.
 * The day math is pure ([dayKey] / [shouldNotify]) so it
 * unit-tests on a plain JVM.
 */
internal object ChainFailureSurfacer {

    /** Backstop could not start the foreground service (usually: battery exemption revoked). */
    const val KIND_BACKSTOP_DENIED = "backstop_denied"

    /** The service itself could not promote to foreground (same root cause, service-side). */
    const val KIND_FGS_START_FAILED = "fgs_start_failed"

    /** The Accessibility guard could not run because the Shizuku server is down. */
    const val KIND_SHIZUKU_DOWN = "shizuku_down"

    /** 1.67.0 (S3.2/S5.1): the FGS kept failing to resume pending work (3rd consecutive BACKSTOP_RESUME_MISS). Also the worker-alive "reopen Jarvis" prompt — one surface, two purposes. */
    const val KIND_RESUME_MISS = "resume_miss"

    /** 1.67.0 (S1.6): the watchdog spent its 5 re-apply attempts in one episode and the setting is still OFF/absent. */
    const val KIND_WATCHDOG_EXHAUSTED = "watchdog_exhausted"

    private const val PREFS_NAME = "jarvis_chain_failure"
    private const val KEY_PREFIX = "last_notice_day_"
    private const val NOTIFICATION_ID = 9002
    private const val CHANNEL_ID = "jarvis_chain_channel"

    /** Local calendar day as one number (year * 1000 + day-of-year) — the once-per-day key. */
    fun dayKey(nowMs: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return cal.get(Calendar.YEAR).toLong() * 1000L + cal.get(Calendar.DAY_OF_YEAR)
    }

    /** True when no notice for this kind has gone out today yet. */
    fun shouldNotify(lastNoticeDay: Long, todayDay: Long): Boolean = lastNoticeDay != todayDay

    /**
     * Surface one chain failure, at most once per local day for
     * this [kind]. Marks the day FIRST, then posts the chat line
     * and the notification — so a failing post can never re-post
     * the chat line on the next tick. Never throws.
     */
    fun surface(context: Context, kind: String, title: String, text: String) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val today = dayKey(System.currentTimeMillis())
            val last = prefs.getLong(KEY_PREFIX + kind, -1L)
            if (!shouldNotify(last, today)) return
            prefs.edit().putLong(KEY_PREFIX + kind, today).apply()
            JarvisStateRepository.addChatMessage("Jarvis", text)
            postNotification(context, title, text)
        }
    }

    /**
     * 1.30.0 (T-5 / NOTIFY tool): notification WITHOUT the chat
     * line — same once-per-day-per-kind dedupe as [surface], for
     * callers that already posted their own chat line (a parked
     * plan's Talker report) or that post one notification per call
     * (NOTIFY, with a unique kind per call so it never dedupes).
     * Never throws.
     */
    fun notifyOnly(context: Context, kind: String, title: String, text: String) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val today = dayKey(System.currentTimeMillis())
            val last = prefs.getLong(KEY_PREFIX + kind, -1L)
            if (!shouldNotify(last, today)) return
            prefs.edit().putLong(KEY_PREFIX + kind, today).apply()
            postNotification(context, title, text)
        }
    }

    private fun postNotification(context: Context, title: String, text: String) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Jarvis — kaam ruk gaya",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Jarvis baar-baar band ho raha ho to wajah + fix — din me ek baar"
                }
                nm.createNotificationChannel(channel)
            }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_jarvis_core)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFICATION_ID, notification)
        }
    }
}
