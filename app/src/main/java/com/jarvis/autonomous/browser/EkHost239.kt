package com.jarvis.autonomous.browser

import android.content.Context
import android.webkit.WebView
import wendu.dsbridge.DWebView

/**
 * 2.3.9 R1 — WebView banane ki EK factory. OwnLane lane/popup,
 * Terminal preview aur HUD mini-screen sab yahi se bante hain;
 * seedha WebView banana in jagahon par band. Profile/cookie/
 * settings ka sach caller ke paas hi rehta hai (login ek jar,
 * guest alag fail-closed) — factory sirf creation ek jagah
 * rakhti hai, behaviour nahi badalti. Captcha visible hi,
 * password/OTP yahan kabhi nahi.
 */
object EkHost239 {

    /** Ek WebView, caller ke context par. */
    fun create(context: Context): WebView = WebView(context)

    /** 2.4.0 R1 pura: DWebView banane ki bhi EK jagah yahi.
     * BrowserScreen tab aur JarvisJobEngine headless dono
     * yahi se bante hain — seedha DWebView banana kahin aur
     * nahi (probe gate: construction sirf is file me).
     * Profile/settings ka sach caller ke paas hi rehta hai:
     * login tab login jar, guest tab/job guest jar
     * fail-closed — factory sirf creation ek jagah rakhti
     * hai, behaviour nahi badalti. Ek login, har tab wahi
     * session (login profile ek hi). */
    fun createDWebView(context: Context): DWebView =
        DWebView(context)

    /** HUD mini-screen ke liye guest-profile WebView: login
     *  profile mini me KABHI nahi (2.3.6 sach). 2.3.9 checker
     *  B1 fix — FAIL-CLOSED: MULTI_PROFILE na mile, setProfile
     *  fail ho, ya verify par asal profile "guest" na ho to
     *  WebView destroy + null. Default jar hi purana login jar
     *  hai, us par guest mini kabhi nahi chalega. Caller
     *  (FloatingJarvisOverlay.ensureMiniScreenWebView) null
     *  sambhalta hai — mini nahi khulega, sach error dikhega. */
    fun createGuest(context: Context): WebView? {
        val web = create(context)
        val multi = runCatching {
            androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)
        var setOk = false
        var asalNaam: String? = null
        if (multi) {
            setOk = runCatching {
                androidx.webkit.ProfileStore.getInstance()
                    .getOrCreateProfile("guest")
                androidx.webkit.WebViewCompat.setProfile(web, "guest")
                asalNaam = androidx.webkit.WebViewCompat
                    .getProfile(web).name
                true
            }.getOrDefault(false)
        }
        if (!com.jarvis.autonomous.agent.PlanHandler239
                .guestChale(multi, setOk, asalNaam)) {
            runCatching { web.destroy() }
            return null
        }
        return web
    }
}
