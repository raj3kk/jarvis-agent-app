package com.jarvis.autonomous.ui

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.autonomous.agent.CaptchaLane232
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.OwnLaneEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 2.3.2 B20 — Own-lane captcha SAAMNE: wahi kaam wala browser
 * (lane container) full-screen, user khud captcha solve kare.
 * Solve pakka (lagatar 2 probe saaf) hote hi screen band aur
 * wahi kaam ek baar dobara chalta hai (OwnLaneEngine retry).
 * User band kare to kaam sach line ke saath rukta hai.
 * Jarvis captcha kabhi solve nahi karta; password/OTP yahan
 * padha/bhara/save nahi hota.
 */
class CaptchaLaneActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var statusView: TextView
    private var provider: String = "gemini"
    private var mode: String = "login"
    private var showOnly: Boolean = false
    @Volatile private var solved = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        provider = intent.getStringExtra(EXTRA_PROVIDER) ?: "gemini"
        mode = intent.getStringExtra(EXTRA_MODE) ?: "login"
        showOnly = intent.getBooleanExtra(EXTRA_SHOW_ONLY, false)
        JarvisBrain.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 18, 24))
        }
        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(24, 20, 24, 12)
            text = if (showOnly) {
                "Ye raha alag browser full-screen bhai — " +
                    "kaam wala page saamne hai. Band karne par " +
                    "Jarvis wapas peeche chala jayega."
            } else CaptchaLane232.sachLine(provider)
        }
        val bandButton = Button(this).apply {
            text = if (showOnly) "Band karo"
                else "Band karo (kaam ruk jayega)"
            setOnClickListener { bandKaro() }
        }
        val browserHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(statusView)
        root.addView(bandButton)
        root.addView(browserHost)
        setContentView(root)

        scope.launch {
            OwnLaneEngine.lane(provider, mode)
            OwnLaneEngine.attachContainerTo(browserHost)
            OwnLaneEngine.showProviderLane(provider, mode)
            var clearProbes = 0
            while (!showOnly && !isFinishing && !isDestroyed) {
                val (_, flags) = OwnLaneEngine.probeFlags(provider, mode)
                val captchaHai = flags["captcha"] == true ||
                    flags["secureBlock"] == true
                clearProbes = if (captchaHai) 0 else clearProbes + 1
                if (CaptchaLane232.solved(clearProbes)) {
                    solved = true
                    statusView.text =
                        "Captcha ho gaya bhai — wahi kaam dobara " +
                            "chal raha hai."
                    delay(600)
                    break
                }
                delay(1000)
            }
            if (!showOnly && !isFinishing && !isDestroyed) {
                OwnLaneEngine.detachContainerToDecor(this@CaptchaLaneActivity)
                if (solved) OwnLaneEngine.retryAfterCaptcha()
                else OwnLaneEngine.cancelCaptchaRetry()
                finish()
            }
        }
    }

    private fun bandKaro() {
        OwnLaneEngine.detachContainerToDecor(this)
        if (!showOnly && !solved) OwnLaneEngine.cancelCaptchaRetry()
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PROVIDER = "captcha_provider"
        const val EXTRA_MODE = "captcha_mode"
        const val EXTRA_SHOW_ONLY = "lane_show_only"
    }
}
