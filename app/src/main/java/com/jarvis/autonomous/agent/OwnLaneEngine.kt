package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import com.jarvis.autonomous.browser.EkHost239
import com.jarvis.autonomous.browser.EkStrip236
import com.jarvis.autonomous.browser.JarvisBrowserSetup
import com.jarvis.autonomous.browser.JarvisCookieLogin
import com.jarvis.autonomous.browser.JarvisUploadBridge
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean


/**
 * 2.4.4 P14 pure sach line: popup transport-null, nested
 * popup, cookie-manager null — teeno pehle chup fail the
 * (child host me jud ke leak / dusra popup gayab / cookie
 * na lage to login chup fail). Ab sach line UI tak.
 */
internal object OwnLanePopup244 {
    fun transportNullLine(): String =
        "Popup nahi khula bhai — transport nahi mila " +
            "(jaanch-fail, popup band, child saaf kar diya)."

    // 2.4.6 checker: cap parameter — line ka number caller
    // ke cap se hi aaye, cap badle to line jhooth na bole.
    const val POPUP_CAP246: Int = 3
    fun capLine246(cap: Int): String =
        "ek saath $cap popup khule hain bhai — isse zyada " +
            "popup nahi khulega, pehle wala popup band " +
            "karke phir try karo."

    fun cmNullLine(kahan: String): String =
        "$kahan cookie jar nahi mila bhai — cookie setting " +
            "nahi lagi, login/session pakka nahi (partial sach)."
}

/**
 * 2.2.0 — Jarvis ka KHUD ka lane engine (SDK pura hata).
 * Apni WebView lanes: login profile ek (ek signin = sab session),
 * guest profile alag. Gemini/ChatGPT/Flow/AI Mode automation
 * khud ka JS. Fast turant fetch (jod 13:52): MutationObserver
 * page se jawab aate hi bridge se push karega, 250ms poll sirf
 * fallback. Fetch structured (jod 13:53): jawab+media+link/
 * source+haalat — Jarvis samajh ke access/use karega.
 * Password/OTP yahan kabhi nahi; captcha visible hi.
 * Jod 13:56: ye ALAG browser hai pura — apna container, apni
 * lanes, login/guest profile; user ke Browser tab se bilkul
 * alag, signin/chat/media/file/key sab isi me.
 */
object OwnLaneEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lanes = ConcurrentHashMap<String, WebView>()
    // 2.3.1 per-lane lock: ek WebView par do kaam takraye nahi.
    private val laneLocks = ConcurrentHashMap<String, Mutex>()
    @Volatile private var container: FrameLayout? = null
    @Volatile private var appContext: Context? = null
    // 2.3.5 (Audit A Jad 1): owner (MainActivity — container
    // ka asal ghar) aur host (Signin/Captcha screen — sirf
    // dikhane wala) ALAG. Purana ek activityRef Signin se
    // overwrite hoke container orphan kar deta tha, phir nayi
    // lane kabhi banti hi nahi thi.
    @Volatile private var ownerRef: java.lang.ref.WeakReference<Activity>? = null
    @Volatile private var hostRef: java.lang.ref.WeakReference<Activity>? = null

    private fun isHostOnly(activity: Activity): Boolean {
        val n = activity.javaClass.simpleName
        return n == "SigninActivity" || n == "CaptchaLaneActivity"
    }

    private fun alive(ref: java.lang.ref.WeakReference<Activity>?): Activity? =
        ref?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    /** Lane banane/dikhane ke liye zinda activity: host pehle. */
    private fun anyActivity(): Activity? =
        alive(hostRef) ?: alive(ownerRef)
    @Volatile var enabled: Boolean = true
        private set

    // 2.3.7 L3: profile-fail sach line UI tak (BrowserScreen
    // laneSach ke neeche dikhata hai) — chup fallback band.
    @Volatile var lastLaneSach237: String = ""
        private set
    private val crashTimes237 =
        ConcurrentHashMap<String, MutableList<Long>>()

    /** Aakhri fetch — Jarvis samajh/access kare (jod 13:53). */
    @Volatile var lastFetch: Map<String, Any?> = emptyMap()
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        val activity = context as? Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (isHostOnly(activity)) {
            // Host owner ko kabhi overwrite nahi karega.
            hostRef = java.lang.ref.WeakReference(activity)
        } else {
            ownerRef = java.lang.ref.WeakReference(activity)
            hostRef = java.lang.ref.WeakReference(activity)
        }
        scope.launch { ensureContainer(activity) }
    }

    /**
     * MainActivity onResume: container orphan ho (parent null)
     * to owner decor ke peeche wapas lagao. Signin host par
     * container jaan-bujh kar wahan hai — use chhedo mat.
     */
    fun reattachIfOrphan(activity: Activity) {
        if (isHostOnly(activity)) return
        ownerRef = java.lang.ref.WeakReference(activity)
        val c = container ?: return
        if (c.parent == null && !activity.isFinishing &&
            !activity.isDestroyed) {
            ensureContainer(activity)
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_CONTAINER_REATTACH",
                "orphan container owner decor par wapas laga")
        }
    }

    /** UA switch + profile cookie jar sahi (default jar nahi).
     * 2.4.3 L2: getProfile fail = accept-setting skip,
     * default jar chhuo mat (guest lane par login jar
     * setting leak kinara band). */
    private fun ensureUa(wv: WebView, url: String) {
        JarvisBrowserSetup.ensureSignInMode(wv, url)
        val cm = runCatching {
            androidx.webkit.WebViewCompat.getProfile(wv).cookieManager
        }.getOrNull()
        if (cm == null) {
            // 2.4.4 P14: cm null chup skip nahi — sach line.
            lastLaneSach237 = OwnLanePopup244.cmNullLine("lane")
            return
        }
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        // cm wapas mil gaya to purani cm-null line stale nahi.
        if (lastLaneSach237 == OwnLanePopup244.cmNullLine("lane")) {
            lastLaneSach237 = ""
        }
    }

    private fun uaModeOf(wv: WebView): String = when {
        JarvisBrowserSetup.isWhopClipMode(wv) -> "signin"
        JarvisBrowserSetup.isDesktopMode(wv) -> "desktop"
        else -> "mobile"
    }

    /** Cookie flush profile jar par (session disk par pakka). */
    fun flushCookies() {
        for ((key, wv) in lanes) {
            val flushed = runCatching {
                androidx.webkit.WebViewCompat.getProfile(wv)
                    .cookieManager.flush()
            }
            if (flushed.isFailure) {
                // 2.4.4 P14: flush fail chup nahi — sach line.
                lastLaneSach237 = OwnLanePopup244.cmNullLine("lane")
                JarvisStateRepository.addDiagnostic(
                    "brain", "OWN_LANE_FLUSH_FAIL",
                    "lane=$key cookie flush fail")
            }
        }
        // 2.4.3 L2: default jar seedha flush nahi — jar
        // faisla JarvisCookieLogin fail-closed se hi.
        // 2.3.7 L3: dono profile jar (login+guest) flush —
        // default jar akela guest session disk par nahi le jata.
        runCatching { JarvisCookieLogin.flushAll() }
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        if (!on) killAll()
    }

    fun killAll() {
        scope.launch {
            for ((_, wv) in lanes) runCatching { wv.stopLoading() }
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_KILL", "apni lanes roki gayi")
        }
    }

    fun laneKeys(): List<String> = lanes.keys().toList()

    /** M3: koi lane kaam chal raha hai kya (per-lane lock
     * bandha = kaam zinda) — EkStrip takraav gate ke liye. */
    fun kuchChalRahaHai(): Boolean =
        laneLocks.values.any { it.isLocked }
    fun lanesMap(): Map<String, WebView> = lanes.toMap()
    fun containerView(): FrameLayout? = container

    private fun ensureContainer(activity: Activity): FrameLayout {
        container?.let { c ->
            // Signin screen se wapas: parent na ho to decor ke
            // peeche phir lagao (session/lane zinda rehte hain).
            if (c.parent == null && !activity.isFinishing &&
                !activity.isDestroyed) {
                val decor = activity.window.decorView as ViewGroup
                decor.addView(c, 0, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT))
            }
            return c
        }
        val c = FrameLayout(activity).apply { tag = "jarvis-apna-alag-browser" }
        val decor = activity.window.decorView as ViewGroup
        decor.addView(c, 0, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT))
        container = c
        return c
    }

    /** Lane lao/banao — main thread par hi asal kaam. */
    suspend fun lane(provider: String, mode: String): WebView? {
        // 2.3.7 L3: ajnabee mode typo guest NAHI banega —
        // lane hi nahi, sach diagnostic + UI line.
        if (mode.lowercase() !in setOf("login", "guest")) {
            lastLaneSach237 =
                "Lane mode samajh nahi aaya bhai ($mode) — " +
                    "lane nahi banayi, login/guest hi chalta hai."
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_LANE_MODE_GALAT",
                "provider=$provider mode=$mode lane roki")
            return null
        }
        val key = OwnBrainPolicy.laneKey(provider, mode)
        lanes[key]?.let { existing ->
            // 2.3.1: signin ke baad container detached na rahe —
            // existing lane par bhi decor ke peeche wapas lagao.
            val act = anyActivity()
            if (act != null) {
                withContext(Dispatchers.Main) { ensureContainer(act) }
            }
            return existing
        }
        val activity = anyActivity() ?: run {
            // Chup null band — wajah log me (Audit A Jad 1).
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_LANE_NULL",
                "lane nahi bani provider=$provider mode=$mode " +
                    "wajah=koi zinda activity nahi (owner/host dono band)")
            return null
        }
        return withContext(Dispatchers.Main) {
            lanes[key]?.let { return@withContext it }
            val wv = EkHost239.create(activity)
            wv.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
            // Profile: login ek, guest alag (ek shareer, session
            // ek jagah). 2.3.5: set ke baad verify + diagnostic —
            // silent-fail band (Audit A Jad 6).
            val chahaProfile = EkStrip236.profileFor(
                EkStrip236.Entry.LaneTab(provider, mode))
            val profileOk = runCatching {
                if (androidx.webkit.WebViewFeature.isFeatureSupported(
                        androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
                    val store = androidx.webkit.ProfileStore.getInstance()
                    store.getOrCreateProfile(chahaProfile)
                    androidx.webkit.WebViewCompat.setProfile(wv, chahaProfile)
                    androidx.webkit.WebViewCompat.getProfile(wv).name ==
                        chahaProfile
                } else false
            }.getOrDefault(false)
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_LANE_PROFILE",
                "lane=$key chaha=$chahaProfile asal=${profileName(wv)} " +
                    "ok=$profileOk")
            if (!profileOk) {
                // 2.4.2 P2-1: jaanch throw = multi null =
                // fail-closed (purana false login fail-open).
                val multi = runCatching {
                    androidx.webkit.WebViewFeature
                        .isFeatureSupported(
                            androidx.webkit.WebViewFeature
                                .MULTI_PROFILE)
                }.getOrNull()
                lastLaneSach237 = if (multi == null)
                    Profile241.jaanchFailSachLine(chahaProfile)
                else EkStrip236.profileFailSachLine(
                    chahaProfile, profileName(wv), multi)
                if (!Profile241.chaleJaanch(
                        multi, chahaProfile, profileName(wv))) {
                    // 2.4.1 R1 fail-closed dono taraf: guest
                    // ya login, asal profile chaha na ho to
                    // lane default jar par KABHI nahi —
                    // destroy + null + sach. Multi hi na ho
                    // to ek jar = ek-login pakka.
                    runCatching { wv.destroy() }
                    JarvisStateRepository.addDiagnostic(
                        "brain", "OWN_LANE_PROFILE_FAIL",
                        "lane=$key profile fail, lane roki")
                    return@withContext null
                }
            } else {
                lastLaneSach237 = ""
            }
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                allowFileAccess = false
                allowContentAccess = false
                // 2.3.0: OAuth popup (ChatGPT Continue with Google)
                // lane ke andar hi khule, usi profile me.
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
            }
            JarvisBrowserSetup.applyDesktopMode(wv)
            // 2.4.3 L2: getProfile fail = accept-setting
            // skip, default jar chhuo mat.
            val cm = runCatching {
                androidx.webkit.WebViewCompat.getProfile(wv).cookieManager
            }.getOrNull()
            if (cm == null) {
                // 2.4.4 P14: cm null par lane aage badhe to
                // sach line saath (cookie na lage to login
                // chup fail na ho).
                lastLaneSach237 = OwnLanePopup244.cmNullLine("lane")
                JarvisStateRepository.addDiagnostic(
                    "brain", "OWN_LANE_CM_NULL",
                    "lane=$key cookie jar nahi mila")
            }
            cm?.setAcceptCookie(true)
            cm?.setAcceptThirdPartyCookies(wv, true)
            // 2.4.6 nested popup: child ko wahi chrome client,
            // depth cap 3 — popup ke andar popup asal khulega,
            // cap par sach line. Profile jaanch har depth par.
            val popupKhule246 = mutableSetOf<WebView>()
            wv.webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView?, callback: android.webkit.ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    val uri = JarvisUploadBridge.takePendingUri()
                    if (uri != null) {
                        callback?.onReceiveValue(arrayOf(uri))
                        JarvisUploadBridge.signal(true)
                        return true
                    }
                    callback?.onReceiveValue(null)
                    JarvisUploadBridge.signal(false)
                    return true
                }

                override fun onCreateWindow(
                    view: WebView?, isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    val parent = view
                    if (popupKhule246.size >=
                        OwnLanePopup244.POPUP_CAP246) {
                        lastLaneSach237 =
                            OwnLanePopup244.capLine246(
                                OwnLanePopup244.POPUP_CAP246)
                        JarvisStateRepository.addDiagnostic(
                            "brain", "OWN_LANE_POPUP_NESTED_ROKA",
                            "popup cap ${OwnLanePopup244.POPUP_CAP246} khule, sach line di")
                        return false
                    }
                    if (parent == null) {
                        lastLaneSach237 =
                            OwnLanePopup244.transportNullLine()
                        JarvisStateRepository.addDiagnostic(
                            "brain", "OWN_LANE_POPUP_PARENT_NULL",
                            "popup parent nahi mila, popup roka")
                        return false
                    }
                    // 2.4.4 P14: transport PEHLE jaancho —
                    // purana child host me judne ke BAAD
                    // transport null par return false karta
                    // tha, child destroy/remove bina leak.
                    val transport = resultMsg?.obj as?
                        WebView.WebViewTransport
                    if (transport == null) {
                        lastLaneSach237 =
                            OwnLanePopup244.transportNullLine()
                        JarvisStateRepository.addDiagnostic(
                            "brain", "OWN_LANE_POPUP_TRANSPORT_NULL",
                            "popup transport nahi mila, popup roka")
                        return false
                    }
                    val child = EkHost239.create(parent.context)
                    child.layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT)
                    // 2.3.9 checker minor (B1 wala hi leak,
                    // chhota rasta): popup child ka profile
                    // parent jaisa pakka na ho to child destroy
                    // + popup mana — guest parent ka child
                    // default/login jar par kabhi nahi. Multi-
                    // profile hi na ho to parent bhi default
                    // jar par hai (guest lane pehle hi rukti
                    // hai), tab child wahi jar = sahi.
                    // 2.4.3 L2: jaanch throw = null = child
                    // destroy + false + sach (purana false
                    // profile-check skip kar deta tha).
                    val popupMulti = runCatching {
                        androidx.webkit.WebViewFeature
                            .isFeatureSupported(
                                androidx.webkit.WebViewFeature
                                    .MULTI_PROFILE)
                    }.getOrNull()
                    if (!Profile243.popupJaanchChale(popupMulti)) {
                        runCatching { child.destroy() }
                        lastLaneSach237 = Profile241
                            .jaanchFailSachLine("popup")
                        JarvisStateRepository.addDiagnostic(
                            "brain", "OWN_LANE_POPUP_JAANCH_FAIL",
                            "popup multi jaanch fail, popup roka")
                        return false
                    }
                    if (popupMulti == true) {
                        var popupSetOk = false
                        var popupAsal: String? = null
                        val parentNaam = runCatching {
                            androidx.webkit.WebViewCompat
                                .getProfile(parent).name
                        }.getOrNull()
                        if (parentNaam != null) {
                            popupSetOk = runCatching {
                                androidx.webkit.WebViewCompat
                                    .setProfile(child, parentNaam)
                                popupAsal = androidx.webkit
                                    .WebViewCompat
                                    .getProfile(child).name
                                true
                            }.getOrDefault(false)
                        }
                        if (!PlanHandler239.popupChale(
                                popupSetOk, parentNaam, popupAsal)) {
                            runCatching { child.destroy() }
                            lastLaneSach237 = Profile241
                                .jaanchFailSachLine("popup")
                            JarvisStateRepository.addDiagnostic(
                                "brain", "OWN_LANE_POPUP_PROFILE_FAIL",
                                "popup child profile fail, popup roka")
                            return false
                        }
                    }
                    child.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(true)
                    }
                    // 2.3.5 (Audit A Jad 2/4): popup child puri
                    // setup — bante hi signin UA (desktop nahi,
                    // OAuth popup Google kholta hai), profile
                    // cookie jar par third-party cookies,
                    // onPageStarted bhi. Purana child desktop
                    // UA + default jar par tha.
                    JarvisBrowserSetup.applyWhopClipMode(child)
                    // 2.4.3 L2: child jar pakka na mile to
                    // accept-setting skip — parent/default
                    // jar par child ki setting nahi.
                    val childCm = runCatching {
                        androidx.webkit.WebViewCompat.getProfile(child)
                            .cookieManager
                    }.getOrNull()
                    if (childCm == null) {
                        // 2.4.4 P14: childCm null chup nahi.
                        lastLaneSach237 =
                            OwnLanePopup244.cmNullLine("popup")
                        JarvisStateRepository.addDiagnostic(
                            "brain", "OWN_LANE_POPUP_CM_NULL",
                            "popup cookie jar nahi mila")
                    }
                    childCm?.setAcceptCookie(true)
                    childCm?.setAcceptThirdPartyCookies(child, true)
                    JarvisStateRepository.addDiagnostic(
                        "brain", "SIGNIN_POPUP",
                        "popup khula profile=${profileName(child)} " +
                            "ua=${uaModeOf(child)}")
                    child.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            v: WebView?,
                            request: android.webkit.WebResourceRequest?
                        ): Boolean {
                            val url = request?.url?.toString() ?: return false
                            if (v != null) ensureUa(v, url)
                            // M9: popup child par bhi wahi
                            // EkStrip navigate faisla (guest
                            // lane popup ajnabee/login site
                            // par nahi) + signin chhoot parent
                            // jaisi hi.
                            val prov = provider.lowercase()
                            if (prov in setOf("gemini", "flow",
                                    "chatgpt", "aimode", "ai_mode")) {
                                val host = runCatching {
                                    java.net.URI(url).host.orEmpty()
                                }.getOrDefault("").lowercase()
                                val signinChhoot = host in setOf(
                                    "myaccount.google.com",
                                    "oauth2.googleapis.com",
                                    "consent.google.com",
                                    "auth0.openai.com")
                                val nav = EkStrip236.navigateDecision(
                                    EkStrip236.Entry.LaneTab(
                                        provider, mode), url)
                                if (!nav.allowed && !signinChhoot) {
                                    lastLaneSach237 = nav.sach
                                    JarvisStateRepository
                                        .addDiagnostic(
                                            "brain",
                                            "OWN_LANE_POPUP_NAV_ROKA",
                                            "lane=$key host=$host")
                                    return true
                                }
                            }
                            return false
                        }
                        override fun onPageStarted(
                            v: WebView?, url: String?,
                            favicon: android.graphics.Bitmap?
                        ) {
                            if (v != null && url != null) ensureUa(v, url)
                        }
                        override fun onPageFinished(v: WebView?, url: String?) {
                            childCm?.flush()
                        }
                    }
                    child.webChromeClient = parent.webChromeClient
                    // 2.3.6: popup parent ke maujooda parent me
                    // (borrowed lane ho to strip body me dikhega)
                    val hostParent = (parent.parent as? ViewGroup)
                        ?: ensureContainer(activity)
                    hostParent.addView(child)
                    child.bringToFront()
                    // Transport upar pehle jaancha ja chuka
                    // (2.4.4 P14) — yahan null leak nahi.
                    transport.webView = child
                    resultMsg.sendToTarget()
                    popupKhule246.add(child)
                    return true
                }
                override fun onCloseWindow(window: WebView?) {
                    // Checker M2: main lane window.close()
                    // par lane destroy kabhi nahi — sirf
                    // asal popup child band hoga.
                    if (window == null ||
                        window !in popupKhule246) return
                    popupKhule246.remove(window)
                    (window.parent as? ViewGroup)
                        ?.removeView(window)
                    runCatching { window.destroy() }
                    flushCookies()
                    JarvisStateRepository.addDiagnostic(
                        "brain", "SIGNIN_POPUP_BAND",
                        "popup band bache=${popupKhule246.size}")
                    if (popupKhule246.isEmpty()) {
                        showLane(key)
                    }
                }
            }
            wv.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?
                ): Boolean {
                    // 2.3.0 Jad 4: Google signin URL par WhopClip UA,
                    // baaki par desktop — Browser tab wala hi niyam.
                    val url = request?.url?.toString() ?: return false
                    if (view != null && request.isForMainFrame) {
                        ensureUa(view, url)
                        // 2.3.7 L3: lane apni site se bahar nahi
                        // (EkStrip navigateDecision). Sirf jaane
                        // provider par — aistudio jaisi lane
                        // router me hai hi nahi, purana rasta.
                        // Signin redirect ke kuch host router
                        // list se bahar hain, wo roke to signin
                        // tootega — hook-side chhoot, naam se.
                        val prov = provider.lowercase()
                        if (prov in setOf("gemini", "flow",
                                "chatgpt", "aimode", "ai_mode")) {
                            val host = runCatching {
                                java.net.URI(url).host.orEmpty()
                            }.getOrDefault("").lowercase()
                            val signinChhoot = host in setOf(
                                "myaccount.google.com",
                                "oauth2.googleapis.com",
                                "consent.google.com",
                                "auth0.openai.com")
                            val nav = EkStrip236.navigateDecision(
                                EkStrip236.Entry.LaneTab(
                                    provider, mode), url)
                            if (!nav.allowed && !signinChhoot) {
                                lastLaneSach237 = nav.sach
                                JarvisStateRepository
                                    .addDiagnostic(
                                        "brain",
                                        "OWN_LANE_NAV_ROKA",
                                        "lane=$key host=$host")
                                return true
                            }
                        }
                    }
                    return false
                }
                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: android.webkit
                        .RenderProcessGoneDetail?,
                ): Boolean {
                    // 2.3.7 L3: lane crash = app crash nahi.
                    // Registry se hatao, wahi profile me nayi
                    // lane (crashRecovery faisla, loop-bound).
                    // Borrowed thi to body-host purana WebView
                    // dikhayega — borrowedKey saaf + sach,
                    // chip dobara tap par nayi lane borrow
                    // hogi (partial naam se).
                    val crashedUrl = view?.url.orEmpty()
                    val times = crashTimes237.getOrPut(key) {
                        mutableListOf()
                    }
                    // M6: 5-minute window (BrowserScreen jaisa)
                    // — zindagi bhar 2 crash par lane hamesha
                    // band nahi rahegi.
                    val abMs = System.currentTimeMillis()
                    times.removeAll {
                        abMs - it > BrowserRecovery1910.WINDOW_MS
                    }
                    val rec = EkStrip236.crashRecovery(
                        EkStrip236.Entry.LaneTab(provider, mode),
                        crashedUrl, times.size)
                    times.add(abMs)
                    lanes.remove(key)
                    if (borrowedKey == key) borrowedKey = null
                    runCatching {
                        (view?.parent as? ViewGroup)
                            ?.removeView(view)
                    }
                    runCatching { view?.destroy() }
                    lastLaneSach237 = rec.sach
                    JarvisStateRepository.addDiagnostic(
                        "brain", "OWN_LANE_CRASH",
                        "lane=$key profile=${rec.profile} " +
                            "recreate=${rec.recreate}")
                    if (rec.recreate) {
                        scope.launch {
                            val fresh = lane(provider, mode)
                            val restore = rec.restoreUrl
                            if (fresh != null &&
                                !restore.isNullOrBlank()) {
                                runCatching {
                                    fresh.loadUrl(restore)
                                }
                            }
                        }
                    }
                    return true
                }
                override fun onPageStarted(
                    view: WebView?, url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    if (view != null && url != null) {
                        ensureUa(view, url)
                    }
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    cm?.flush()
                }
            }
            ensureContainer(activity).addView(wv)
            lanes[key] = wv
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_LANE", "lane bani: $key")
            wv
        }
    }

    suspend fun loginLane(provider: String): WebView? = lane(provider, "login")

    fun profileName(webView: WebView): String = runCatching {
        if (androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
            androidx.webkit.WebViewCompat.getProfile(webView).name
        } else "default(no-multi-profile)"
    }.getOrDefault("?")

    private fun laneKeyOf(wv: WebView): String =
        lanes.entries.firstOrNull { it.value === wv }?.key ?: ""

    /** 2.3.0: active lane saamne, baaki GONE — full-screen signin ke liye. */
    fun showLane(key: String) {
        scope.launch {
            for ((k, wv) in lanes) {
                wv.visibility = if (k == key) View.VISIBLE else View.GONE
                if (k == key) wv.bringToFront()
            }
        }
    }

    // 2.3.6 ek body-host: lane registry H1 me NAHI jayegi;
    // sirf dikhne ki jagah ek. Destroy/evict/cap/history nahi.
    @Volatile private var borrowedKey: String? = null

    /** Lane WebView container se hata kar do (main thread). */
    fun borrowLaneView(key: String): WebView? {
        val wv = lanes[key] ?: return null
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.visibility = View.VISIBLE
        borrowedKey = key
        JarvisStateRepository.addDiagnostic(
            "brain", "EK_STRIP_BORROW", "key=$key profile=${profileName(wv)}")
        return wv
    }

    fun returnLaneView(wv: WebView) {
        val key = laneKeyOf(wv)
        (wv.parent as? ViewGroup)?.removeView(wv)
        container?.addView(wv)
        if (borrowedKey == key) borrowedKey = null
        JarvisStateRepository.addDiagnostic(
            "brain", "EK_STRIP_RETURN", "key=$key profile=${profileName(wv)}")
        if (key.isNotBlank()) showLane(key)
    }


    fun showProviderLane(provider: String, mode: String = "login") =
        showLane(OwnBrainPolicy.laneKey(provider, mode))

    /** Container ko signin screen me le jao (wahi browser, alag nahi). */
    fun attachContainerTo(parent: ViewGroup) {
        val c = container ?: return
        (c.parent as? ViewGroup)?.removeView(c)
        c.visibility = View.VISIBLE
        parent.addView(c, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** Signin band — container alag karo, lane destroy kabhi nahi.
     *  Agli lane() call use Main decor ke peeche phir lagayegi. */
    fun detachContainerToDecor(activity: Activity) {
        val c = container ?: return
        (c.parent as? ViewGroup)?.removeView(c)
        for ((_, wv) in lanes) wv.visibility = View.VISIBLE
        flushCookies()
        // 2.3.5: owner explicit (host kabhi owner nahi) —
        // owner zinda ho to uske decor ke peeche wapas, warna
        // orphan haalat log me sach (Main onResume reattach
        // karega), chup nahi.
        val main = alive(ownerRef)
        if (main != null && main !== activity) {
            ensureContainer(main)
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_CONTAINER_DETACH",
                "container owner decor par wapas")
        } else {
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_CONTAINER_DETACH",
                "owner zinda nahi — container intezaar me, " +
                    "Main khulte hi reattach hoga")
        }
        if (isHostOnly(activity)) hostRef = null
    }

    /** Profile sach — chup fallback band. */
    fun profileSachLine(): String {
        if (lastLaneSach237.isNotBlank()) return lastLaneSach237
        // 2.4.2 P2-1/4: jaanch throw par "alag profile
        // nahi banta" jhooth ho sakta tha — jaanch-fail
        // sach alag naam se.
        val multi = runCatching {
            androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.MULTI_PROFILE)
        }.getOrNull()
        return when (multi) {
            null -> Profile241.jaanchFailSachLine("login")
            true -> "Ek hi browser, login session ek jagah (profile: login)"
            false -> "Is phone par alag profile nahi banta bhai — session ek hi rahega."
        }
    }

    /**
     * Sign-in button click — 2.3.5 kram pakka: Continue with
     * Google > Sign/Log in with Google > akela Log in
     * (SigninVerifyPolicy.clickPriority, JS me wahi kram).
     * Sirf VISIBLE button; credential kabhi nahi — user
     * password/OTP bhar raha ho ya captcha ho to click nahi.
     */
    suspend fun clickSignIn(wv: WebView): Boolean {
        val raw = eval(wv, """
            (function(){
              function visible(e){
                if(!e) return false;
                var r=e.getBoundingClientRect();
                if(r.width<=0||r.height<=0) return false;
                var st=getComputedStyle(e);
                if(st.display==='none'||st.visibility==='hidden'||
                   st.opacity==='0') return false;
                return !!(e.offsetParent||st.position==='fixed'||
                          st.position==='sticky');
              }
              var guard=[...document.querySelectorAll(
                'input[type=password],input[type=email],' +
                'iframe[src*=recaptcha],iframe[src*=hcaptcha],' +
                'iframe[src*=turnstile],iframe[src*=cloudflare]')]
                .some(visible);
              if(guard) return 'guard';
              function prio(x){
                if(x.indexOf('continue with google')>=0) return 0;
                if(x.indexOf('sign in with google')>=0||
                   x.indexOf('log in with google')>=0||
                   x.indexOf('google se sign in')>=0||
                   x.indexOf('google se login')>=0) return 1;
                if(x==='sign in'||x==='log in'||x==='login'||
                   x.indexOf('साइन इन')>=0||
                   x.indexOf('लॉग इन')>=0) return 2;
                return 99;
              }
              var els=[...document.querySelectorAll(
                'button,a,[role=button]')].filter(visible);
              var best=null, bestP=99;
              for(var e of els){
                var x=((e.innerText||e.getAttribute('aria-label')||'')
                  .trim().toLowerCase());
                if(x.length>60) continue;
                var pr=prio(x);
                if(pr<bestP){bestP=pr;best=e;}
              }
              if(best&&bestP<99){best.click();return 'ok'+bestP;}
              return 'no';
            })()
        """.trimIndent())
        return raw.contains("ok")
    }

    /** Account chooser: ek hi tile ho to auto-click, zyada hon to user chune. */
    suspend fun clickSingleAccountTile(wv: WebView): String {
        val raw = eval(wv, """
            (function(){
              var tiles=[...document.querySelectorAll(
                '[data-identifier],li[data-authuser],div[data-identifier]')]
                .filter(function(e){
                  var r=e.getBoundingClientRect();
                  return r.width>0&&r.height>0&&
                    getComputedStyle(e).display!=='none';
                });
              if(tiles.length===1){tiles[0].click();return 'one';}
              return tiles.length>1?'many':'none';
            })()
        """.trimIndent())
        return when {
            raw.contains("one") -> "one"
            raw.contains("many") -> "many"
            else -> "none"
        }
    }

    // SIGNIN_PROBE sirf haalat badle tab (har second flood nahi).
    private val lastProbeDiag = ConcurrentHashMap<String, String>()

    private fun logProbeIfChanged(
        provider: String, wv: WebView, host: String,
        flags: Map<String, Boolean>
    ) {
        val line = SigninVerifyPolicy.probeDiagLine(
            provider, host, flags, uaModeOf(wv), profileName(wv),
            container?.parent != null)
        if (lastProbeDiag.put(provider, line) != line) {
            JarvisStateRepository.addDiagnostic(
                "brain", "SIGNIN_PROBE", line)
        }
    }

    /** Provider pakka hai kya — sahi host + 2 sanket (SigninVerifyPolicy). */
    suspend fun probePakka(provider: String): Boolean {
        val wv = lane(provider, "login") ?: return false
        val probe = evalJson(wv, PROBE_JS)
        val host = probe.optString("host", "")
        val flags = mutableMapOf<String, Boolean>()
        for (k in listOf("captcha", "secureBlock", "signInButton",
            "accountBtn", "signedIn", "signOut", "composer",
            "email", "password", "accountTiles")) {
            flags[k] = probe.optBoolean(k)
        }
        logProbeIfChanged(provider, wv, host, flags)
        return SigninVerifyPolicy.pakka(provider, host, flags)
    }

    suspend fun probeFlags(
        provider: String, mode: String = "login"
    ): Pair<String, Map<String, Boolean>> {
        val wv = lane(provider, mode) ?: return "" to emptyMap()
        val probe = evalJson(wv, PROBE_JS)
        val flags = mutableMapOf<String, Boolean>()
        for (k in listOf("captcha", "secureBlock", "signInButton",
            "accountBtn", "signedIn", "signOut", "composer",
            "email", "password", "accountTiles")) {
            flags[k] = probe.optBoolean(k)
        }
        val host = probe.optString("host", "")
        logProbeIfChanged(provider, wv, host, flags)
        return host to flags
    }

    // ---------- JS madad ----------
    suspend fun eval(webView: WebView, script: String): String =
        withContext(Dispatchers.Main) {
            val d = CompletableDeferred<String>()
            webView.evaluateJavascript(script) { d.complete(it ?: "null") }
            withTimeoutOrNull(8000L) { d.await() } ?: "null"
        }

    suspend fun evalJson(webView: WebView, script: String): JSONObject {
        val raw = eval(webView, script)
        val unq = runCatching {
            JSONObject("{\"v\":$raw}").optString("v", "{}")
        }.getOrDefault("{}")
        return runCatching { JSONObject(unq) }.getOrDefault(JSONObject())
    }

    suspend fun loadAndWait(webView: WebView, url: String, waitMs: Long = 2600L) {
        // 2.3.5 (Audit A Jad 2): load se PEHLE signin UA —
        // purana switch request jaane ke baad hota tha, Google
        // ko desktop UA wali pehli request milti thi.
        withContext(Dispatchers.Main) {
            ensureUa(webView, url)
            webView.loadUrl(url)
        }
        delay(waitMs)
    }

    private class Bridge(val onPush: (JSONObject) -> Unit) {
        @JavascriptInterface
        fun onFetch(json: String) {
            runCatching { onPush(JSONObject(json)) }
        }
    }

    /**
     * Asal kaam: provider page kholo, prompt bharo, send, turant
     * fetch (observer push + poll fallback), sthir jawab result.
     */
    fun run(
        provider: String, mode: String, prompt: String,
        kind: String, // chat | image | video | file
        files: List<Pair<String, ByteArray>> = emptyList(),
        cb: BrainCallback
    ) {
        if (!enabled) {
            cb.onError("kill_switch", "Jarvis apna system band hai")
            return
        }
        scope.launch {
            val lock = laneLocks.getOrPut(
                OwnBrainPolicy.laneKey(provider, mode)) { Mutex() }
            lock.withLock {
                runCatching { runInner(provider, mode, prompt, kind, files, cb) }
                    .onFailure { e ->
                        cb.onError("provider_unavailable",
                            e.message ?: "apna lane kaam ruk gaya")
                    }
            }
        }
    }

    // 2.3.2 B20: captcha solve ka intezaar — activity solve
    // par true, band par false bhejti hai. Ek samay ek hi.
    @Volatile private var captchaWait: CompletableDeferred<Boolean>? = null

    /** CaptchaLaneActivity: solve ho gaya, wahi kaam dobara. */
    fun retryAfterCaptcha() {
        captchaWait?.complete(true)
    }

    /** CaptchaLaneActivity: user ne band kiya. */
    fun cancelCaptchaRetry() {
        captchaWait?.complete(false)
    }

    /**
     * CEO 07:57: alag browser full-screen dikhao (show-only) —
     * wahi lane container, captcha wait nahi, band user karega.
     */
    fun openLaneFullScreen(provider: String, mode: String = "login"): Boolean {
        val ctx = alive(ownerRef) ?: alive(hostRef) ?: appContext ?: return false
        return runCatching {
            val intent = android.content.Intent(
                ctx,
                com.jarvis.autonomous.ui.CaptchaLaneActivity::class.java
            ).apply {
                putExtra(
                    com.jarvis.autonomous.ui.CaptchaLaneActivity
                        .EXTRA_PROVIDER, provider)
                putExtra(
                    com.jarvis.autonomous.ui.CaptchaLaneActivity
                        .EXTRA_MODE, mode)
                putExtra(
                    com.jarvis.autonomous.ui.CaptchaLaneActivity
                        .EXTRA_SHOW_ONLY, true)
                if (ctx !is Activity) {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun openCaptchaLane(provider: String, mode: String): Boolean {
        val ctx = alive(ownerRef) ?: alive(hostRef) ?: appContext ?: return false
        return runCatching {
            val intent = android.content.Intent(
                ctx,
                com.jarvis.autonomous.ui.CaptchaLaneActivity::class.java
            ).apply {
                putExtra(
                    com.jarvis.autonomous.ui.CaptchaLaneActivity
                        .EXTRA_PROVIDER, provider)
                putExtra(
                    com.jarvis.autonomous.ui.CaptchaLaneActivity
                        .EXTRA_MODE, mode)
                if (ctx !is Activity) {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private suspend fun runInner(
        provider: String, mode: String, prompt: String, kind: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback,
        captchaRetried: Boolean = false
    ) {
        val wv = lane(provider, mode) ?: run {
            // 2.4.2 P2-4: generic "screen khuli nahi"
            // band — asal wajah (profile jaanch/lane sach)
            // naam se, warna partial naam se.
            val wajah = lastLaneSach237.takeIf { it.isNotBlank() }
                ?: "lane nahi bani, wajah pakdi nahi gayi " +
                    "(partial sach) — app khol kar dobara bolo"
            cb.onError("provider_unavailable",
                "$provider lane nahi khuli bhai — $wajah")
            return
        }
        cb.onProgress("${provider} lane khul rahi hai…")
        val url = if (provider == "aimode") {
            "https://www.google.com/search?udm=50&aep=11&q=" +
                Uri.encode(prompt)
        } else OwnBrainPolicy.providerUrl(provider)
        val cur = withContext(Dispatchers.Main) { wv.url ?: "" }
        if (provider == "aimode" || !cur.contains(
                Uri.parse(url).host ?: "###")) {
            loadAndWait(wv, url)
        }
        // Login wall / captcha pehchan — sach, jhoothi koshish nahi.
        val probe = evalJson(wv, PROBE_JS)
        if (probe.optBoolean("captcha")) {
            // 2.3.2 B20: captcha SAAMNE khulega (full-screen lane),
            // solve par wahi kaam ek baar dobara. Dusri baar
            // captcha = sach line, loop nahi.
            when (CaptchaLane232.onCaptcha(captchaRetried)) {
                CaptchaLane232.Action.SHOW_AND_RETRY -> {
                    val wait = CompletableDeferred<Boolean>()
                    captchaWait = wait
                    cb.onProgress(CaptchaLane232.sachLine(provider))
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", CaptchaLane232.sachLine(provider))
                    if (!openCaptchaLane(provider, mode)) {
                        captchaWait = null
                        cb.onHumanRequired(
                            CaptchaLane232.sachLine(provider))
                        return
                    }
                    val solved = withTimeoutOrNull(5 * 60_000L) {
                        wait.await()
                    } ?: false
                    captchaWait = null
                    if (solved) {
                        runInner(provider, mode, prompt, kind,
                            files, cb, captchaRetried = true)
                    } else {
                        cb.onHumanRequired(CaptchaLane232.bandLine())
                    }
                }
                CaptchaLane232.Action.HUMAN_LINE ->
                    cb.onHumanRequired(CaptchaLane232.sachLine(provider))
            }
            return
        }
        if (mode == "login" && probe.optBoolean("loginWall")) {
            cb.onHumanRequired(
                "Login session nahi mila bhai — ek baar signin karo, " +
                    "teeno jud jayenge.")
            return
        }
        closePopups(wv) // C5: provider popup samajh ke band
        // 2.3.5 root: send se PEHLE baseline — page par pada
        // purana jawab/page-chrome naya jawab nahi banega
        // (file par "Skip to main content" kachra jad yahi thi).
        val baselineObj = if (provider != "aimode") {
            evalJson(wv, extractJs(provider))
        } else null
        val baselineText = baselineObj?.optString("text", "") ?: ""
        val baselineMediaPre = baselineObj
            ?.optJSONArray("media")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()
        if (provider != "aimode") {
            // File upload pehle (staged, ek-ek karke).
            for ((name, bytes) in files) {
                if (!uploadFile(wv, name, bytes)) {
                    cb.onError("bad_request",
                        "File '$name' page par upload nahi ho payi bhai")
                    return
                }
                cb.onProgress("File jud gayi: $name")
            }
            val sent = fillAndSend(wv, provider, OwnBrainPolicy.longContextPrompt(prompt))
            if (!sent) {
                cb.onError("provider_unavailable",
                    "$provider page par likhne ki jagah nahi mili " +
                        "(page badla hoga ya login aadha hai)")
                return
            }
        }
        cb.onProgress("Jawab aa raha hai — turant fetch chal raha hai…")
        // 2.3.1 purani media baseline: page par pehle se padi
        // tasveer/video naye kaam ka result nahi banegi.
        val baseline = if (kind == "image" || kind == "video") {
            baselineMediaPre
        } else emptyList()
        awaitReply(wv, provider, prompt, kind, cb, baseline,
            baselineText)
    }

    /** C5: cookie/modal popup band — Reject/Close pehle, khatarnak kabhi nahi. */
    suspend fun closePopups(wv: WebView) {
        eval(wv, """
        (function(){
          var btns=[...document.querySelectorAll('button,a,[role=button]')];
          var safe=['reject all','reject','decline','not now','no thanks',
            'close','dismiss','skip','later','got it','ok'];
          for(var s of safe){
            for(var b of btns){
              var t=(b.innerText||b.getAttribute('aria-label')||'')
                .trim().toLowerCase();
              if(t===s){ b.click(); return 'band:'+s; }
            }
          }
          return 'koi-popup-nahi';
        })()
        """.trimIndent())
    }

    private suspend fun uploadFile(
        wv: WebView, name: String, bytes: ByteArray
    ): Boolean {
        val ctx = appContext ?: return false
        val dir = File(ctx.cacheDir, "own-upload").apply { mkdirs() }
        val f = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        withContext(Dispatchers.IO) { f.writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(
            ctx, ctx.packageName + ".fileprovider", f)
        JarvisUploadBridge.armWithUri(uri)
        eval(wv, """
            (function(){var i=document.querySelector('input[type=file]');
            if(i){i.click();return 'ok';}
            var b=[...document.querySelectorAll('button')].find(function(e){
              var t=(e.innerText||'')+(e.getAttribute('aria-label')||'');
              return /attach|upload|add file|plus/i.test(t);});
            if(b){b.click();return 'btn';} return 'no';})()
        """.trimIndent())
        delay(1200)
        // Button se input khula ho to dobara click.
        eval(wv, "(function(){var i=document.querySelector('input[type=file]');" +
            "if(i){i.click();return 'ok';}return 'no';})()")
        val ok = withContext(Dispatchers.IO) {
            JarvisUploadBridge.awaitFile(10_000L)
        }
        JarvisUploadBridge.disarm()
        delay(1500)
        return ok
    }

    private suspend fun fillAndSend(
        wv: WebView, provider: String, prompt: String
    ): Boolean {
        val q = JSONObject.quote(prompt)
        val js = """
        (function(){
          var sels = ${composerSels(provider)};
          var el = null;
          for (var i=0;i<sels.length;i++){ el=document.querySelector(sels[i]); if(el) break; }
          if(!el) return 'no-composer';
          el.focus();
          document.execCommand('selectAll', false, null);
          var ok = document.execCommand('insertText', false, $q);
          if(!ok){
            if(el.tagName==='TEXTAREA'||el.tagName==='INPUT'){
              var setter=Object.getOwnPropertyDescriptor(
                window.HTMLTextAreaElement.prototype,'value').set;
              setter.call(el,$q);
            } else { el.innerText=$q; }
            el.dispatchEvent(new Event('input',{bubbles:true}));
          }
          return 'filled';
        })()
        """.trimIndent()
        val r = eval(wv, js)
        if (!r.contains("filled")) return false
        delay(500)
        val sendJs = """
        (function(){
          var sels = ${sendSels(provider)};
          for (var i=0;i<sels.length;i++){
            var b=document.querySelector(sels[i]);
            if(b && !b.disabled){ b.click(); return 'sent'; }
          }
          var btns=[...document.querySelectorAll('button')];
          for(var j=0;j<btns.length;j++){
            var t=((btns[j].innerText||'')+' '+(btns[j].getAttribute('aria-label')||'')).toLowerCase();
            if(/send|submit|generate|create/.test(t) && !btns[j].disabled){
              btns[j].click(); return 'sent-text';
            }
          }
          return 'no-send';
        })()
        """.trimIndent()
        val s = eval(wv, sendJs)
        if (s.contains("sent")) return true
        // Enter fallback.
        eval(wv, """
            (function(){var el=document.activeElement;if(!el)return 'no';
            ['keydown','keypress','keyup'].forEach(function(t){
              el.dispatchEvent(new KeyboardEvent(t,{key:'Enter',code:'Enter',keyCode:13,bubbles:true}));});
            return 'enter';})()
        """.trimIndent())
        return true
    }

    private fun composerSels(provider: String): String = when (provider) {
        "gemini" -> """['rich-textarea div[contenteditable="true"]','.ql-editor','div[contenteditable="true"]','textarea']"""
        "chatgpt" -> """['#prompt-textarea','div[contenteditable="true"]','textarea']"""
        "flow" -> """['textarea','div[contenteditable="true"]']"""
        else -> """['div[contenteditable="true"]','textarea']"""
    }

    private fun sendSels(provider: String): String = when (provider) {
        "gemini" -> """['button[aria-label*="Send"]','button.send-button','.send-button']"""
        "chatgpt" -> """['button[data-testid="send-button"]','button[aria-label*="Send"]']"""
        "flow" -> """['button[aria-label*="Generate"]','button[aria-label*="Create"]','button[type="submit"]']"""
        else -> """['button[aria-label*="Send"]']"""
    }

    private fun extractJs(provider: String): String = """
    (function(){
      var prov = ${JSONObject.quote(provider)};
      var text = '';
      function lastText(sel){
        var els=[...document.querySelectorAll(sel)];
        for(var i=els.length-1;i>=0;i--){
          var t=(els[i].innerText||'').trim();
          if(t) return t;
        }
        return '';
      }
      if(prov==='gemini'){
        text = lastText('model-response .markdown') ||
               lastText('model-response') ||
               lastText('message-content');
      } else if(prov==='chatgpt'){
        text = lastText('[data-message-author-role="assistant"] .markdown') ||
               lastText('[data-message-author-role="assistant"]');
      } else if(prov==='aimode'){
        var main=document.querySelector('main')||document.body;
        text=(main?main.innerText:'').trim();
      } else {
        text = lastText('main') || (document.body?document.body.innerText.trim():'');
      }
      var generating = !!document.querySelector(
        'button[aria-label*="Stop"],button[data-testid="stop-button"]');
      var media=[];
      document.querySelectorAll('img,video').forEach(function(m){
        var src=m.currentSrc||m.src||'';
        if(!src) return;
        if(/avatar|logo|icon|profile/i.test(src)) return;
        if(m.tagName==='IMG' && m.naturalWidth>0 && m.naturalWidth<80) return;
        media.push(src);
      });
      var links=[];
      document.querySelectorAll('a[href^="http"]').forEach(function(a){
        if(links.length<12) links.push(a.href);
      });
      return JSON.stringify({text:text.slice(0,20000),
        generating:generating, media:media.slice(-6), links:links,
        host:location.hostname, title:document.title});
    })()
    """.trimIndent()

    private suspend fun awaitReply(
        wv: WebView, provider: String, prompt: String,
        kind: String, cb: BrainCallback,
        baselineMedia: List<String> = emptyList(),
        baselineText: String = ""
    ) {
        val done = AtomicBoolean(false)
        var lastText = ""
        var stableCount = 0
        var mediaStableCount = 0
        var lastNewMedia: List<String> = emptyList()
        var lastMedia: List<String> = emptyList()
        var lastLinks: List<String> = emptyList()

        suspend fun handle(o: JSONObject): Boolean {
            val text = o.optString("text", "").trim()
            val generating = o.optBoolean("generating")
            val media = o.optJSONArray("media")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()
            val links = o.optJSONArray("links")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList()
            val newMedia = MissFix231Policy.newMediaUrls(
                baselineMedia, media)
            if (newMedia.isNotEmpty()) lastMedia = newMedia
            if (newMedia.isNotEmpty() && newMedia == lastNewMedia &&
                !generating) mediaStableCount++
            else if (newMedia != lastNewMedia) {
                lastNewMedia = newMedia; mediaStableCount = 0
            }
            if (links.isNotEmpty()) lastLinks = links
            // 2.3.5 root: chrome saaf + baseline purana jawab
            // hatao; sirf naya asal jawab partial/final bane.
            val naya = RootFix235.newReplyOnly(text, baselineText)
            val clean = if (OwnBrainPolicy.isEcho(naya, prompt)) ""
                else naya
            if (clean.isNotBlank() && clean != lastText) {
                lastText = clean
                stableCount = 0
                cb.onPartial(clean) // turant fetch — partial live
            } else if (clean.isNotBlank() && clean == lastText && !generating) {
                stableCount++
            }
            // 2.3.1 P0: media finish text par atka nahi —
            // nayi media sthir ho to text bina bhi finish.
            val mediaReady = MissFix231Policy.mediaFinishReady(
                kind, lastMedia, mediaStableCount, generating)
            val textReady = clean.isNotBlank() &&
                OwnBrainPolicy.replyStable(lastText, clean, generating) &&
                stableCount >= OwnBrainPolicy.STABLE_POLLS
            if ((textReady || mediaReady) &&
                done.compareAndSet(false, true)) {
                finishResult(wv, provider, kind, lastText, lastMedia, lastLinks, cb)
                return true
            }
            return false
        }

        // Turant fetch bridge: observer page se push karega.
        val bridgeName = "JarvisOwn"
        withContext(Dispatchers.Main) {
            runCatching { wv.removeJavascriptInterface(bridgeName) }
            wv.addJavascriptInterface(Bridge { o ->
                scope.launch { if (!done.get()) handle(o) }
            }, bridgeName)
        }
        eval(wv, observerJs(provider))
        val startMs = System.currentTimeMillis()
        var helperTried = false
        var lastPingMs = startMs
        val deadline = System.currentTimeMillis() + when (kind) {
            "video" -> 540_000L
            "image", "file" -> 270_000L
            else -> 150_000L
        }
        while (!done.get() && System.currentTimeMillis() < deadline) {
            delay(OwnBrainPolicy.POLL_FALLBACK_MS)
            val o = evalJson(wv, extractJs(provider))
            if (handle(o)) break
            if (stableCount == 0 && lastText.isBlank()) closePopups(wv)
            // C12: khud ko ping — ruke bina, haalat jaanch.
            if (System.currentTimeMillis() - lastPingMs > 15_000L) {
                lastPingMs = System.currentTimeMillis()
                JarvisStateRepository.addDiagnostic(
                    "brain", "OWN_SELF_PING",
                    "$provider/$kind ${((lastPingMs - startMs) / 1000)}s " +
                        "text=${lastText.length}")
                cb.onProgress("Kaam chal raha hai bhai, " +
                    "${((lastPingMs - startMs) / 1000)} second hue…")
            }
            // C10: 30s atke to AI Mode guest helper pura prompting.
            if (!helperTried && provider != "aimode" &&
                lastText.isBlank() &&
                System.currentTimeMillis() - startMs > 30_000L) {
                helperTried = true
                cb.onProgress("30 second atka — AI Mode helper se " +
                    "solution puchh raha hun…")
                val salah = stuckHelper(provider, kind, prompt, cb)
                // 2.3.1 salah anusar kadam; duplicate resend band.
                when (MissFix231Policy.helperAction(salah)) {
                    MissFix231Policy.HelperAction.RESEND_ONCE -> {
                        closePopups(wv)
                        if (provider != "aimode") fillAndSend(
                            wv, provider,
                            OwnBrainPolicy.longContextPrompt(prompt))
                    }
                    MissFix231Policy.HelperAction.CLOSE_POPUPS ->
                        closePopups(wv)
                    MissFix231Policy.HelperAction.WAIT -> delay(10_000L)
                    MissFix231Policy.HelperAction.NO_RESEND ->
                        closePopups(wv)
                }
            }
        }
        withContext(Dispatchers.Main) {
            runCatching { wv.removeJavascriptInterface(bridgeName) }
        }
        if (!done.get()) {
            if (lastText.isNotBlank()) {
                // Dikh raha jawab catch — gira nahi.
                done.set(true)
                finishResult(wv, provider, kind, lastText, lastMedia, lastLinks, cb)
            } else if (kind == "chat" && provider != "aimode") {
                // C12: alternative tareeka khud khoj aage badhe.
                cb.onProgress("$provider atka — AI Mode guest " +
                    "alternative se jawab la raha hun…")
                run("aimode", "guest", prompt, "chat", cb = cb)
            } else {
                cb.onError("timeout",
                    "$provider se jawab samay par nahi aaya bhai")
            }
        }
    }

    private fun observerJs(provider: String): String = """
    (function(){
      if(window.__jarvisOwnObs) return 'already';
      var extract = function(){ return ${extractJs(provider)}; };
      var timer = null;
      var push = function(){
        try{ JarvisOwn.onFetch(extract()); }catch(e){}
      };
      var obs = new MutationObserver(function(){
        if(timer) clearTimeout(timer);
        timer = setTimeout(push, 120);
      });
      obs.observe(document.body, {childList:true, subtree:true,
        characterData:true});
      window.__jarvisOwnObs = obs;
      push();
      return 'watching';
    })()
    """.trimIndent()

    /** C10: atke to AI Mode guest helper — kahan/kya/solution. */
    private suspend fun stuckHelper(
        provider: String, kind: String, prompt: String, cb: BrainCallback
    ): String {
        val d = CompletableDeferred<String>()
        run("aimode", "guest",
            "Main Jarvis assistant hun. Main $provider par $kind kaam " +
                "kar raha tha, 30 second se atka hun, jawab nahi aaya. " +
                "Kaam tha: ${prompt.take(200)}. Batao main kahan atka " +
                "ho sakta hun, kya kar raha hun, aur solution kya hai " +
                "jisse aage badhun? Chhota saaf jawab do.",
            "chat", cb = object : BrainCallback {
                override fun onResult(result: Map<String, Any?>) {
                    d.complete(BrainRouting.parseResult(result).text)
                }
                override fun onError(code: String, wajah: String) {
                    d.complete("")
                }
                override fun onHumanRequired(wajah: String) {
                    d.complete("")
                }
            })
        val salah = withTimeoutOrNull(60_000L) { d.await() }.orEmpty()
        JarvisStateRepository.addDiagnostic(
            "brain", "OWN_STUCK_HELPER",
            "$provider/$kind salah=${salah.take(160)}")
        if (salah.isNotBlank()) {
            cb.onProgress("Helper salah: ${salah.take(200)}")
        }
        return salah
    }

    private suspend fun finishResult(
        wv: WebView, provider: String, kind: String, text: String,
        mediaUrls: List<String>, links: List<String>, cb: BrainCallback
    ) {
        val files = mutableListOf<Map<String, Any?>>()
        if (kind == "image" || kind == "video") {
            for (url in mediaUrls.takeLast(3)) {
                downloadMedia(wv, url, kind)?.let { files.add(it) }
            }
        }
        val result = mutableMapOf<String, Any?>(
            "state" to "done",
            "reply" to text,
            "provider" to provider,
            "links" to links,
            "files" to files,
            "delivery" to mapOf(
                "text" to text, "files" to files, "links" to links)
        )
        lastFetch = result // Jarvis access karega (jod 13:53)
        // C10: jo kiya memory me save + trained (pattern hi,
        // personal detail kabhi nahi).
        appContext?.let { ctx ->
            scope.launch(Dispatchers.IO) {
                runCatching {
                    com.jarvis.autonomous.data.LearnedPatternStore(
                        com.jarvis.autonomous.data.FilePatternStorage(ctx))
                        .saveInstruction(
                            MissFix231Policy.patternLine(
                                provider, kind, files.size, text.length),
                            listOf(provider, kind, "apna-browser"),
                            listOf("PLAN", "LOOP"))
                }
            }
        }
        JarvisStateRepository.addDiagnostic(
            "brain", "OWN_FETCH",
            "$provider kind=$kind text=${text.length} media=${files.size} links=${links.size}")
        cb.onResult(result)
    }

    /** blob: URL page ke andar fetch karke base64 lao. */
    private suspend fun blobToDataUrl(wv: WebView, url: String): String {
        val d = CompletableDeferred<String>()
        withContext(Dispatchers.Main) {
            runCatching { wv.removeJavascriptInterface("JarvisBlob") }
            wv.addJavascriptInterface(object {
                @JavascriptInterface
                fun onBlob(data: String) { d.complete(data) }
            }, "JarvisBlob")
        }
        eval(wv, """
            (function(){
              fetch(${JSONObject.quote(url)}).then(function(r){
                return r.blob();
              }).then(function(b){
                var fr=new FileReader();
                fr.onload=function(){ JarvisBlob.onBlob(fr.result); };
                fr.onerror=function(){ JarvisBlob.onBlob(''); };
                fr.readAsDataURL(b);
              }).catch(function(){ JarvisBlob.onBlob(''); });
              return 'fetching';
            })()
        """.trimIndent())
        val out = withTimeoutOrNull(20_000L) { d.await() }.orEmpty()
        withContext(Dispatchers.Main) {
            runCatching { wv.removeJavascriptInterface("JarvisBlob") }
        }
        return out
    }

    private suspend fun downloadMedia(
        wv: WebView, url: String, kind: String
    ): Map<String, Any?>? {
        val effective = if (url.startsWith("blob:"))
            blobToDataUrl(wv, url) else url
        if (effective.isBlank()) return null
        return withContext(Dispatchers.IO) {
        runCatching {
            val ctx = appContext ?: return@runCatching null
            val ext = if (kind == "video") "mp4" else "png"
            val dir = File(ctx.getExternalFilesDir(null), "own-media")
                .apply { mkdirs() }
            val f = File(dir, "jarvis-${System.currentTimeMillis()}.$ext")
            if (effective.startsWith("data:")) {
                val b64 = effective.substringAfter("base64,", "")
                f.writeBytes(android.util.Base64.decode(b64, 0))
            } else {
                // 2.3.1 profile cookie (default jar nahi).
                // 2.4.3 L2: getProfile fail = cookie header
                // bina bhejo (partial sach diagnostic me) —
                // guest lane par login cookie leak band.
                val cookieResult = runCatching {
                    androidx.webkit.WebViewCompat.getProfile(wv)
                        .cookieManager.getCookie(effective)
                }
                if (cookieResult.isFailure) {
                    JarvisStateRepository.addDiagnostic(
                        "brain", "OWN_MEDIA_COOKIE_JAANCH_FAIL",
                        "media download cookie jaanch fail — " +
                            "cookie header bina bheja (partial sach)")
                }
                val cookie = cookieResult.getOrNull()
                val req = Request.Builder().url(effective)
                    .header("User-Agent", "Mozilla/5.0")
                    .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
                    .build()
                val client = OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body ?: return@runCatching null
                    f.outputStream().use { body.byteStream().copyTo(it) }
                }
            }
            if (f.length() <= 0L) return@runCatching null
            mapOf<String, Any?>(
                "kind" to kind, "file_name" to f.name,
                "local_path" to f.absolutePath,
                "mime" to if (kind == "video") "video/mp4" else "image/png",
                "size" to f.length())
        }.getOrNull()
        }
    }

    // 2.3.5 (Audit A Jad 3): har sanket sirf VISIBLE element
    // se — SPA hidden sign-in button/email DOM me rakhte hain,
    // purana probe unhe gin kar pakka veto kar deta tha.
    private const val PROBE_JS = """
    (function(){
      function visible(e){
        if(!e) return false;
        var r=e.getBoundingClientRect();
        if(r.width<=0||r.height<=0) return false;
        var st=getComputedStyle(e);
        if(st.display==='none'||st.visibility==='hidden'||
           st.opacity==='0') return false;
        return !!(e.offsetParent||st.position==='fixed'||
                  st.position==='sticky');
      }
      function anyVisible(sel){
        return [...document.querySelectorAll(sel)].some(visible);
      }
      var t=(document.body?document.body.innerText:'').toLowerCase();
      var captcha = anyVisible(
        'iframe[src*="recaptcha"],iframe[src*="hcaptcha"],' +
        'iframe[src*="turnstile"],iframe[src*="challenges.cloudflare"]') ||
        t.indexOf('unusual traffic')>=0 ||
        t.indexOf('verify you are human')>=0 ||
        t.indexOf('checking your browser')>=0;
      var secureBlock = t.indexOf('this browser or app may not be secure')>=0 ||
        t.indexOf('disallowed_useragent')>=0;
      function btnText(e){
        return ((e.innerText||e.getAttribute('aria-label')||'')
          .trim().toLowerCase());
      }
      var btns=[...document.querySelectorAll('button,a,[role=button]')]
        .filter(visible);
      var signBtn=btns.some(function(e){
        var x=btnText(e);
        return x==='sign in'||x==='log in'||x==='login'||
               x.indexOf('sign in with google')>=0||
               x.indexOf('continue with google')>=0||
               x.indexOf('साइन इन')>=0||x.indexOf('लॉग इन')>=0;
      });
      var accountBtn=btns.some(function(e){
        var x=btnText(e);
        return x.indexOf('google account')>=0||
               x.indexOf('google खाता')>=0||
               x.indexOf('account menu')>=0||
               x.indexOf('profile')>=0 && x.length<40;
      }) || anyVisible(
        'img[alt*="profile" i],button img[src*="googleusercontent"]');
      var signedIn = anyVisible(
        '[data-identifier],img[src*="googleusercontent"]');
      var signOut = btns.some(function(e){
        var x=btnText(e);
        return x==='sign out'||x==='log out'||x.indexOf('साइन आउट')>=0;
      });
      var composer=anyVisible(
        'div[contenteditable="true"],textarea,#prompt-textarea');
      var email=anyVisible('input[type="email"]');
      var password=anyVisible('input[type="password"]');
      var accountTiles=anyVisible(
        '[data-identifier],li[data-authuser]');
      return JSON.stringify({captcha:captcha, secureBlock:secureBlock,
        signInButton:signBtn, accountBtn:accountBtn, signedIn:signedIn,
        signOut:signOut, composer:composer, email:email, password:password,
        accountTiles:accountTiles,
        loginWall: signBtn && location.hostname.indexOf('google.com')<0,
        host:location.hostname});
    })()
    """
}
