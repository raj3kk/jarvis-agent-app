package com.jarvis.autonomous.agent

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * 2.2.0 — preview ki jagah ASAL BROWSER, ab Jarvis ki apni
 * lane (SDK gaya). Apna container Brain Test host me reparent,
 * band hone par decor ke peeche wapas. Screenshot/mock kabhi nahi.
 */
object BrainPreviewBridge {

    data class AttachResult(
        val ok: Boolean,
        val line: String,
        val laneKeys: List<String> = emptyList(),
        val activeKey: String? = null
    )

    fun container(): FrameLayout? = OwnLaneEngine.containerView()
    fun lanes(): Map<String, WebView> = OwnLaneEngine.lanesMap()
    fun laneKeys(): List<String> = OwnLaneEngine.laneKeys()

    fun attachTo(
        host: FrameLayout,
        chosenProvider: String = "",
        chosenMode: String = ""
    ): AttachResult {
        val container = container() ?: return AttachResult(
            false,
            "Browser lane abhi nahi khuli \u2014 Send ya signin karte " +
                "hi asal browser yahan live dikhega.")
        return runCatching {
            val parent = container.parent as? ViewGroup
            if (parent !== host) {
                parent?.removeView(container)
                host.addView(container, FrameLayout.LayoutParams(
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
            AttachResult(true,
                "Asal browser live hai" +
                    (activeKey?.let { " \u2014 lane: $it" } ?: "") +
                    (active?.url?.takeIf { it.isNotBlank() }
                        ?.let { "\n$it" } ?: ""),
                laneMap.keys.toList(), activeKey)
        }.getOrElse {
            AttachResult(false,
                "Asal browser preview me nahi aa paya bhai " +
                    "(${it.message ?: "wajah nahi mili"}) \u2014 neeche " +
                    "state/status live hai, jhoothi tasveer nahi dikhayi.")
        }
    }

    fun detachToBackground(activity: Activity?) {
        val container = container() ?: return
        runCatching {
            val decor = activity?.window?.decorView as? ViewGroup ?: return
            if (container.parent === decor) return
            (container.parent as? ViewGroup)?.removeView(container)
            decor.addView(container, 0, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    suspend fun loginLane(provider: String): WebView? =
        OwnLaneEngine.loginLane(provider)

    fun profileName(webView: WebView): String =
        OwnLaneEngine.profileName(webView)
}
