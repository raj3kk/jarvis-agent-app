package com.jarvis.autonomous.browser

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.webkit.WebView

/**
 * 1.65.0-PRO (vc 130) — Mika §5.5: own WebView on the virtual
 * display (the browser half).
 *
 * The 1.50.0 spike proved display creation only. 1.65.0 attaches
 * Jarvis's own WebView via Presentation on the helper's display:
 * a background browse gets a tab hosted on the virtual display
 * instead of an unattached application-context WebView. This
 * makes the browser agent truly background (the user keeps the
 * main screen even for web work).
 *
 * TabManager.acquireBackgroundTab gains a display target;
 * JarvisJobEngine.makeWebView stays for the headless path (no
 * display). The `probe_virtual_display` job step is kept as a
 * diagnostic and now reports the REAL host state (display id,
 * trusted or degraded, helper reachable) instead of the spike's
 * create-and-release result.
 *
 * This class owns the Presentation + WebView lifecycle on one
 * display. Release it when the tab closes (a leaked
 * Presentation keeps the display alive).
 */
class VirtualDisplayHost(
    private val context: Context,
    private val displayId: Int
) {

    private var presentation: Presentation? = null
    private var webView: WebView? = null

    /** The Display for [displayId], or null when it does not exist (helper down / display released). */
    fun display(): Display? {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return null
        return dm.getDisplay(displayId)
    }

    /** True when the helper display exists and can host a Presentation. */
    fun canHost(): Boolean = display() != null

    /**
     * Host [webView] on the virtual display via a Presentation.
     * The WebView is created by the caller (JarvisJobEngine's
     * makeWebView) with the display's context; this class shows
     * it. Returns false when the display is gone (the caller
     * falls back to the headless path — never a crash).
     */
    fun host(webView: WebView): Boolean {
        val display = display() ?: return false
        return runCatching {
            val presentation = object : Presentation(context, display) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(webView)
                }
            }
            presentation.show()
            this.presentation = presentation
            this.webView = webView
            true
        }.getOrDefault(false)
    }

    /** Release the Presentation (the WebView itself is owned by the caller). */
    fun release() {
        runCatching { presentation?.dismiss() }
        presentation = null
        webView = null
    }
}
