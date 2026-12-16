package com.jarvis.autonomous.browser

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.15.0-PRO (redesign R0) — shared WebView setup for the Whop/AutoClip-style
 * browser. Adapted from AutoClip `LoginWebView.setup` (desktop mode,
 * renderer-crash flag, silent permission denies) — NO Whop/ClipFlow
 * service code, no login URLs, no cookie-name lists, no `; wv` UA-strip
 * hack (AutoClip Client Hints supersede it).
 *
 * Two uses:
 * - [applyDesktopMode] / [applyMobileMode] / [applyBrowserMode] —
 *   the shared Browser-tab WebView
 *   ([com.jarvis.autonomous.ui.JarvisBackgroundBrowser.obtainWebView])
 *   and the JobEngine's own WebView. Desktop is the default; the
 *   Browser tab's Desktop toggle (1.39.0) switches to the stock
 *   mobile UA via [applyBrowserMode], persisted in
 *   JarvisPreferences.browserDesktopMode.
 * - [renderGoneClient] / [consumeRenderGone] — renderer death is a
 *   signal the engine can fail honestly on, never a silent blank page
 *   and never an app crash (returning true keeps the process alive).
 */
object JarvisBrowserSetup {

    /** Desktop mode is the default for every Jarvis WebView (AutoClip p65). */
    const val DESKTOP_MODE = true

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Safari/537.36"

    @Volatile
    private var renderGone = false

    /** Read the renderer-death flag once (consumed — a later check is false). */
    fun consumeRenderGone(): Boolean {
        val v = renderGone
        renderGone = false
        return v
    }

    internal fun markRenderGone() {
        renderGone = true
    }

    /** 2.1.0 popup: samajh ke band + log, andha cancel nahi. */
    fun handleJsAlert(message: String?, result: android.webkit.JsResult?) {
        val v = PopupPolicy2100.decideAlert(message)
        JarvisStateRepository.addDiagnostic("browser", "POPUP_ALERT", v.logLine)
        result?.confirm()
    }

    fun handleJsConfirm(message: String?, result: android.webkit.JsResult?) {
        val v = PopupPolicy2100.decideConfirm(message)
        JarvisStateRepository.addDiagnostic("browser", "POPUP_CONFIRM", v.logLine)
        when (v.decision) {
            PopupPolicy2100.Decision.CONFIRM -> result?.confirm()
            else -> {
                result?.cancel()
                JarvisStateRepository.addChatMessage("Jarvis", v.logLine)
            }
        }
    }

    fun handleJsPrompt(message: String?, result: android.webkit.JsPromptResult?) {
        val v = PopupPolicy2100.decidePrompt(message)
        JarvisStateRepository.addDiagnostic("browser", "POPUP_PROMPT", v.logLine)
        result?.cancel()
        JarvisStateRepository.addChatMessage("Jarvis", v.logLine)
    }

    fun handlePermissionDeny(what: String, origin: String?) {
        JarvisStateRepository.addDiagnostic(
            "browser", "PERMISSION_DENY",
            "Site ne $what manga (${origin ?: "?"}) — deny kiya, browsing ke liye zaroori nahi.")
    }

    /**
     * Desktop page mode: desktop UA string + desktop Client Hints
     * (Sec-CH-UA-Mobile: ?0, platform Windows). The UA string alone is
     * NOT enough — WebView keeps sending `Sec-CH-UA-Mobile: ?1`, so the
     * server serves the mobile bundle anyway. Also accepts cookies
     * (login persists across restarts in the WebView cookie store).
     *
     * 1.36.2 (F1, R2): `setAcceptThirdPartyCookies(webView, true)` —
     * the old line called the GETTER `acceptThirdPartyCookies`
     * (return value discarded: a no-op), so third-party cookies
     * stayed DISALLOWED on targetSdk 34 and OAuth/SSO logins looped
     * back to the login page. The setter applies to every WebView
     * that goes through here (tab + headless engine).
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun applyDesktopMode(webView: WebView) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)
        if (DESKTOP_MODE) {
            webView.settings.userAgentString = DESKTOP_UA
            try {
                WebSettingsCompat.setUserAgentMetadata(
                    webView.settings,
                    UserAgentMetadata.Builder()
                        .setMobile(false)
                        .setPlatform("Windows")
                        .setModel("")
                        .build()
                )
            } catch (_: Exception) {
                // Old WebView without Client Hints support: the UA
                // string still applies; desktop metadata is best-effort.
            }
        }
    }

    /**
     * 1.39.0 — mobile page mode: the STOCK WebView UA as-is (a mobile
     * Chrome UA, "; wv" intact) + mobile Client Hints (Sec-CH-UA-Mobile:
     * ?1, platform Android). This is the same UA the 1.36.17 WhopClip
     * sign-in mode starts from, before stripping "; wv" — here the
     * strip is NOT applied, so the page sees an ordinary mobile
     * browser. Third-party cookies stay on (same as applyDesktopMode).
     * The Browser tab's Desktop toggle calls this via
     * [applyBrowserMode] when the user switches Desktop OFF; a UA
     * change needs a page reload to take effect (the toggle reloads).
     */
    fun applyMobileMode(webView: WebView) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)
        val stock = runCatching {
            android.webkit.WebSettings.getDefaultUserAgent(webView.context)
        }.getOrNull().orEmpty()
        if (stock.isNotBlank()) webView.settings.userAgentString = stock
        try {
            WebSettingsCompat.setUserAgentMetadata(
                webView.settings,
                UserAgentMetadata.Builder()
                    .setMobile(true)
                    .setPlatform("Android")
                    .setModel("")
                    .build()
            )
        } catch (_: Exception) {
            // Old WebView without Client Hints support: the UA
            // string still applies; mobile metadata is best-effort.
        }
    }

    /** True when [webView] is currently in desktop mode (UA == DESKTOP_UA). */
    fun isDesktopMode(webView: WebView): Boolean =
        BrowserModePolicy.isDesktopUa(webView.settings.userAgentString, DESKTOP_UA)

    /**
     * 1.39.0 — apply the user's chosen mode: desktop (the default,
     * 1.15.0 R0) or mobile (stock UA). The toggle in the Browser tab
     * and tab creation both go through here so the mode is applied
     * in exactly one place.
     */
    fun applyBrowserMode(webView: WebView, desktop: Boolean) {
        when (BrowserModePolicy.restoreMode(desktop)) {
            BrowserMode.DESKTOP -> applyDesktopMode(webView)
            BrowserMode.MOBILE -> applyMobileMode(webView)
        }
    }

    /**
     * 1.36.17 — WhopClip sign-in mode (user order 2026-12-09:
     * "jaise WhopClip ka browser me hota hai, same mechanism").
     *
     * WhopClip's browser (LoginActivity.kt:79, MainActivity.kt:188)
     * takes the STOCK WebView UA — a mobile Chrome UA — and strips
     * the "; wv" token (`userAgentString.replace("; wv", "")`), so
     * the WebView presents as stock mobile Chrome. Third-party
     * cookies are on (same as applyDesktopMode, 1.36.2 F1).
     *
     * The stock UA comes from WebSettings.getDefaultUserAgent, NOT
     * from the WebView's current UA — applyDesktopMode may already
     * have replaced it with the desktop UA, which has no "; wv"
     * token to strip. Client Hints go mobile (mobile=true,
     * platform="Android") to match the UA — a desktop hint with a
     * mobile UA would be the same contradiction the desktop mode
     * avoids in the other direction.
     *
     * Honest limit (report BROWSER_SIGNIN_ROOTCAUSE §8, carried
     * into 1.36.17 APP_NOTES): Google detects an embedded WebView
     * by signals beyond the UA string (X-Requested-With is the
     * usual suspect — unverified), and WhopClip's login never
     * touches Google's endpoint, so whether the "; wv" strip
     * defeats Google's disallowed_useragent block is UNVERIFIED.
     * This change puts the exact WhopClip mechanism in Jarvis and
     * keeps the sign-in inside the WebView (no Chrome redirect);
     * phone check G1 proves whether Google accepts it.
     */
    fun applyWhopClipMode(webView: WebView) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)
        val stock = runCatching {
            android.webkit.WebSettings.getDefaultUserAgent(webView.context)
        }.getOrNull().orEmpty()
        webView.settings.userAgentString =
            BrowserSignInPolicy.whopClipUserAgent(stock)
        try {
            WebSettingsCompat.setUserAgentMetadata(
                webView.settings,
                UserAgentMetadata.Builder()
                    .setMobile(true)
                    .setPlatform("Android")
                    .setModel("")
                    .build()
            )
        } catch (_: Exception) {
            // Old WebView without Client Hints support: the UA
            // string still applies; mobile metadata is best-effort.
        }
    }

    /**
     * True when [webView] is currently in WhopClip mode — its UA
     * equals the stock UA with "; wv" stripped. Recomputed from
     * the current stock UA, so a WebView update cannot desync it.
     * False when the stock UA cannot be read (then the caller
     * treats the mode as unknown and re-applies explicitly).
     */
    fun isWhopClipMode(webView: WebView): Boolean {
        val stock = runCatching {
            android.webkit.WebSettings.getDefaultUserAgent(webView.context)
        }.getOrNull() ?: return false
        return webView.settings.userAgentString ==
            BrowserSignInPolicy.whopClipUserAgent(stock)
    }

    /**
     * 1.36.17 — per-navigation UA switch (idempotent, safe to call
     * on every main-frame navigation): a Google sign-in URL gets
     * the WhopClip UA so the sign-in stays inside the WebView; any
     * other main-frame URL restores the USER'S mode (desktop by
     * default) so normal browsing keeps serving the pages the user
     * chose. 1.39.0: the restore used to be always-desktop, which
     * would silently undo the Browser tab's Desktop toggle on the
     * next navigation — now it restores the persisted
     * browserDesktopMode (default true = desktop, unchanged
     * behaviour unless the user toggled). A no-op when the mode
     * already matches the URL. Must run on the UI thread (WebView
     * settings) — all call sites are WebViewClient callbacks,
     * navigateTo, loadAndExtract, or a mainHandler.post.
     * [desktopMode] overrides the persisted pref when given (null
     * = read the pref); no call site passes it today.
     */
    fun ensureSignInMode(webView: WebView, url: String, desktopMode: Boolean? = null) {
        if (GoogleSignInGuard.isGoogleSignInUrl(url)) {
            if (!isWhopClipMode(webView)) applyWhopClipMode(webView)
        } else {
            if (isWhopClipMode(webView)) {
                val desktop = desktopMode ?: runCatching {
                    JarvisPreferences(webView.context.applicationContext).browserDesktopMode
                }.getOrDefault(true)
                if (desktop) applyDesktopMode(webView) else applyMobileMode(webView)
            }
        }
    }

    /**
     * Silent-deny chrome client for engine WebViews: camera/mic/
     * geolocation prompts are denied without showing any system UI.
     * A mid-automation permission prompt is a failure mode — browsing
     * and file upload never need camera/mic access. JS dialogs are
     * suppressed the same way (DSBridge's default dialog handling is
     * modal and would block the engine; the shared WebView suppresses
     * them too — no Activity dialog is ever attempted from an engine
     * WebView).
     */
    fun silentDenyChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            handlePermissionDeny("camera/mic", request.origin?.toString())
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String,
            callback: GeolocationPermissions.Callback
        ) {
            handlePermissionDeny("location", origin)
            callback.invoke(origin, false, false)
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: android.webkit.JsResult?
        ): Boolean {
            handleJsAlert(message, result)
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: android.webkit.JsResult?
        ): Boolean {
            handleJsConfirm(message, result)
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: android.webkit.JsPromptResult?
        ): Boolean {
            handleJsPrompt(message, result)
            return true
        }
    }

    /**
     * 1.50.0 (vc 115) — the headless engine WebView's chrome client:
     * the silent-deny behaviour above PLUS a file-chooser answer
     * for PRE-STAGED uploads only. When the page's `<input
     * type=file>` is clicked and the bridge holds a staged Uri
     * (JarvisJobEngine `upload_staged` armed it), the chooser is
     * answered with that file immediately — no picker, no Activity,
     * no system UI. When no file is staged the chooser is cancelled
     * (onReceiveValue(null)) — the headless WebView never shows a
     * picker and never waits on one. The bridge is signalled either
     * way so an awaiting caller is released.
     */
    fun stagedUploadChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            handlePermissionDeny("camera/mic", request.origin?.toString())
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String,
            callback: GeolocationPermissions.Callback
        ) {
            handlePermissionDeny("location", origin)
            callback.invoke(origin, false, false)
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: android.webkit.JsResult?
        ): Boolean {
            handleJsAlert(message, result)
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: android.webkit.JsResult?
        ): Boolean {
            handleJsConfirm(message, result)
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: android.webkit.JsPromptResult?
        ): Boolean {
            handleJsPrompt(message, result)
            return true
        }

        override fun onShowFileChooser(
            view: WebView?,
            filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            val staged = JarvisUploadBridge.takePendingUri()
            if (staged != null) {
                filePathCallback?.onReceiveValue(arrayOf(staged))
                JarvisUploadBridge.signal(true)
            } else {
                filePathCallback?.onReceiveValue(null)
                JarvisUploadBridge.signal(false)
            }
            return true
        }
    }

    /**
     * A WebViewClient that only records renderer death. Returning true
     * tells WebView the app handled the crash — the default (false)
     * kills the app process. The engine checks [consumeRenderGone]
     * after every step and fails the job honestly (renderer_gone).
     */
    fun renderGoneClient(): WebViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(
            view: WebView,
            detail: RenderProcessGoneDetail
        ): Boolean {
            markRenderGone()
            return true
        }
    }
}
