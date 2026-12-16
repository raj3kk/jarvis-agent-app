package com.jarvis.autonomous.agent

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * 2.0.8 (07:07 order) — preview ki jagah ASAL BROWSER.
 *
 * Jad saboot (AAR v0.4.7 javap): BrainEngine ke andar
 * `container: FrameLayout` decorView ke index 0 par full-size
 * laga hai aur saari lane WebView usi container me hain —
 * yahi SDK ka background browser hai. Public Brain API me
 * WebView/preview exposure nahi hai, par container/lanes
 * package-private field hain aur app ke proguard me
 * `-keep class com.raj.alagbrain.** { *; }` hai, isliye naam
 * R8 ke baad bhi bache rehte hain. Sahi rasta: wahi asal
 * container Brain Test preview host me reparent karo (SDK
 * ka apna moveTo bhi yahi karta hai), section band hone par
 * decor ke peeche wapas — background kaam bina ruke chalta
 * rahe. Screenshot/mock kabhi nahi; reflection fail ho to
 * sach line + state preview fallback.
 */
object BrainPreviewBridge {

    data class AttachResult(
        val ok: Boolean,
        val line: String,
        val laneKeys: List<String> = emptyList(),
        val activeKey: String? = null
    )

    private fun engine(): Any? = runCatching {
        val cls = Class.forName("com.raj.alagbrain.BrainEngine")
        val field = cls.getDeclaredField("I")
        field.isAccessible = true
        field.get(null)
    }.getOrNull()

    private fun fieldOf(engine: Any, name: String): Any? = runCatching {
        val f = engine.javaClass.getDeclaredField(name)
        f.isAccessible = true
        f.get(engine)
    }.getOrNull()

    fun container(): FrameLayout? =
        engine()?.let { fieldOf(it, "container") as? FrameLayout }

    @Suppress("UNCHECKED_CAST")
    fun lanes(): Map<String, WebView> {
        val e = engine() ?: return emptyMap()
        val raw = fieldOf(e, "lanes") as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, WebView>()
        for ((k, v) in raw) {
            if (k is String && v is WebView) out[k] = v
        }
        return out
    }

    fun laneKeys(): List<String> = lanes().keys.toList()

    /**
     * Asal SDK container ko preview host me lao aur chosen lane
     * front karo. Main thread par hi bulana hai. Har second
     * dobara bulane se SDK attach() ke baad bhi browser preview
     * me hi rehta hai.
     */
    fun attachTo(
        host: FrameLayout,
        chosenProvider: String = "",
        chosenMode: String = ""
    ): AttachResult {
        val container = container() ?: return AttachResult(
            false,
            "Browser lane abhi nahi khuli — Send ya signin karte " +
                "hi asal browser yahan live dikhega.")
        return runCatching {
            val parent = container.parent as? ViewGroup
            if (parent !== host) {
                parent?.removeView(container)
                host.addView(
                    container,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT))
            }
            container.visibility = View.VISIBLE
            container.alpha = 1f
            val laneMap = lanes()
            val activeKey = BrainTestPolicy.activeLaneKey(
                chosenProvider, chosenMode, laneMap.keys.toList())
            val active = activeKey?.let { laneMap[it] }
            if (active != null) {
                active.visibility = View.VISIBLE
                container.bringChildToFront(active)
            }
            AttachResult(
                true,
                "Asal browser live hai" +
                    (activeKey?.let { " — lane: $it" } ?: "") +
                    (active?.url?.takeIf { it.isNotBlank() }
                        ?.let { "\n$it" } ?: ""),
                laneMap.keys.toList(), activeKey)
        }.getOrElse {
            AttachResult(
                false,
                "Asal browser preview me nahi aa paya bhai " +
                    "(${it.message ?: "wajah nahi mili"}) — neeche " +
                    "state/status live hai, jhoothi tasveer nahi dikhayi.")
        }
    }

    /**
     * Section band: container decorView ke index 0 par wapas
     * (SDK ki asal background jagah) taaki lane garam rahe aur
     * background kaam bina ruke chale.
     */
    fun detachToBackground(activity: Activity?) {
        val container = container() ?: return
        runCatching {
            val decor = activity?.window?.decorView as? ViewGroup
                ?: return
            if (container.parent === decor) return
            (container.parent as? ViewGroup)?.removeView(container)
            decor.addView(
                container, 0,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    /**
     * 2.1.1: SDK ki ASAL login lane lao (bana na ho to SDK khud
     * banayega, profile "login" SDK createLane set karta hai).
     * HUD signin isi lane me hoga — alag throwaway browser kabhi
     * nahi (jad yahi thi: signin alag browser me, lane guest
     * page par atki). Lane container me rehti hai, destroy nahi.
     * Blocking ho sakta hai (main thread latch) — IO se bulana.
     */
    fun loginLane(provider: String): WebView? {
        val e = engine() ?: return null
        return runCatching {
            val m = e.javaClass.getDeclaredMethod(
                "lane", String::class.java, String::class.java)
            m.isAccessible = true
            m.invoke(e, provider, "login") as? WebView
        }.getOrNull()
    }

    /** Lane ka asal profile naam (saboot ke liye, credential nahi). */
    fun profileName(webView: WebView): String = runCatching {
        if (androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
            androidx.webkit.WebViewCompat.getProfile(webView).name
        } else "default(no-multi-profile)"
    }.getOrDefault("?")
}
