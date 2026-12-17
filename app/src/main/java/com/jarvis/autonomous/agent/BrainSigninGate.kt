package com.jarvis.autonomous.agent

import android.app.Activity
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * 2.0.7 — login chahiye tab HUD popup KHUD khule.
 * Jad (phone 2026-12-15 19:17): popup ka ekmatra trigger Settings
 * button tha; chat me login atka to SDK ka purana HUMAN_SIGNIN
 * message aaya, popup kabhi nahi. Ab adapter human_required par
 * yahan request bhejta hai; MainActivity apna reference deti hai.
 * Throttle BrainSigninPolicy me hai — band karne par tang nahi.
 * Password yahan kabhi nahi aata; popup BrainHudSignin ka hai.
 */
object BrainSigninGate {

    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile private var lastShownMs: Long = 0L
    @Volatile private var running: Boolean = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun register(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun clear(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    /** Login-needed par popup kholo (throttle + ek samay ek). */
    fun request(prefs: JarvisPreferences) {
        val activity = activityRef?.get()
        val now = System.currentTimeMillis()
        if (!BrainSigninPolicy.shouldAutoPopup(
                lastShownMs, now, JarvisBrain.loggedIn(), running)) {
            JarvisStateRepository.addDiagnostic(
                "brain", "HUD_POPUP_SKIP",
                "throttle/login/running last=$lastShownMs running=$running")
            return
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            JarvisStateRepository.addDiagnostic(
                "brain", "HUD_POPUP_NO_ACTIVITY",
                "activity nahi mili — Settings HUD button rasta hai")
            return
        }
        lastShownMs = now
        running = true
        JarvisStateRepository.addDiagnostic(
            "brain", "HUD_POPUP_AUTO", "login-needed par popup khul raha hai")
        scope.launch {
            try {
                val result = BrainHudSignin(activity, prefs).run(activity)
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_POPUP_RESULT",
                    result.javaClass.simpleName)
                if (result is BrainHudSignin.Result.Success) {
                    JarvisStateRepository.addChatMessage("Jarvis", result.line)
                } else if (result is BrainHudSignin.Result.NeedVisible) {
                    JarvisStateRepository.addChatMessage("Jarvis", result.line)
                }
            } catch (e: Exception) {
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_POPUP_ERROR", e.javaClass.simpleName)
            } finally {
                running = false
            }
        }
    }
}
