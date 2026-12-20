package com.jarvis.autonomous.agent

import android.app.Activity
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import java.lang.ref.WeakReference

/**
 * 2.3.0 — login chahiye tab full-screen kaam wala browser khule.
 * Purana popup (email/password background fill) pura remove
 * hai (2.3.8: caller grep 0): user khud page par login karta hai, one tap teeno judte
 * hain. Throttle: band karne ke baad tang nahi; screen khuli ho
 * to dobara nahi. Password yahan kabhi nahi aata.
 */
object BrainSigninGate {

    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile private var lastShownMs: Long = 0L

    // 2.3.5 shown=spoken: sach line chat ke saath boli bhi
    // jaye. FGS speakWrapped yahan bandhta hai; hook na ho to
    // chat line hi sach hai (chup daava nahi).
    @Volatile var onSpeakLine: ((String) -> Unit)? = null

    fun register(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun clear(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    /** Login-needed par full-screen signin kholo (throttle + ek samay ek). */
    fun request(prefs: JarvisPreferences) {
        val activity = activityRef?.get()
        val now = System.currentTimeMillis()
        if (!SigninVerifyPolicy.shouldAutoOpen(
                lastShownMs, now, JarvisBrain.loggedIn(),
                SigninCoordinator.isOpen)) {
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_GATE_SKIP",
                "throttle/login/open last=$lastShownMs")
            return
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_GATE_NO_ACTIVITY",
                "activity nahi mili — Settings signin button rasta hai")
            val line = SigninVerifyPolicy.startLine()
            JarvisStateRepository.addChatMessage("Jarvis", line)
            runCatching { onSpeakLine?.invoke(line) }
            return
        }
        lastShownMs = now
        JarvisStateRepository.addDiagnostic(
            "brain", "SIGNIN_GATE_OPEN",
            "login-needed par full-screen signin khul raha hai")
        SigninCoordinator.start(activity)
    }
}
