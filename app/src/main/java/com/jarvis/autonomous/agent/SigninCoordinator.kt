package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.ui.SigninActivity

/**
 * 2.3.0 — Ek hi signin rasta, ek hi tap. Chat gate, Settings,
 * Brain Test, HUD — sab entry point yahi chalaye. Dusra button /
 * popup kahin nahi. Full-screen kaam wala browser khulta hai,
 * user khud login karta hai, teeno automatic judte hain.
 */
object SigninCoordinator {

    @Volatile var isOpen: Boolean = false
        private set

    fun markOpen(open: Boolean) {
        isOpen = open
    }

    fun unwrapActivity(context: Context?): Activity? {
        var c = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return c as? Activity
    }

    /** Full-screen signin kholo. Pehle se khula ho to dobara nahi. */
    fun start(context: Context): Boolean {
        if (isOpen) {
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_ALREADY_OPEN",
                "signin screen pehle se khuli hai")
            return true
        }
        val activity = unwrapActivity(context)
        return runCatching {
            val intent = Intent(context, SigninActivity::class.java)
            if (activity == null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_FULLSCREEN_OPEN",
                "kaam wala browser full-screen khula")
            true
        }.getOrElse { e ->
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_OPEN_FAIL",
                e.javaClass.simpleName + ": " + (e.message ?: ""))
            false
        }
    }
}
