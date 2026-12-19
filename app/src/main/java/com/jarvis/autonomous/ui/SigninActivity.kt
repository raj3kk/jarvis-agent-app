package com.jarvis.autonomous.ui

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.autonomous.agent.AiStudioKeyFetcher
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.OwnBrainPolicy
import com.jarvis.autonomous.agent.OwnLaneEngine
import com.jarvis.autonomous.agent.PendingBrainTask
import com.jarvis.autonomous.agent.SigninCoordinator
import com.jarvis.autonomous.agent.SigninVerifyPolicy
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 2.3.0 — Full-screen signin: kaam wala asal browser (login
 * profile lane) screen par, user khud login kare. One tap teeno:
 * Gemini -> Flow -> ChatGPT watcher automatic, 3/3 par hi
 * loggedIn mark + API key + ruka kaam. Password/OTP/captcha
 * Jarvis padhta/bharta/save karta hi nahi; captcha visible.
 * Purana HUD popup rasta pura remove hai.
 */
class SigninActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var statusView: TextView
    private lateinit var stripView: TextView
    private val verified = linkedSetOf<String>()
    @Volatile private var finishedOk = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SigninCoordinator.markOpen(true)
        // 2.3.1: MainActivity kabhi khula na ho to bhi lane bane —
        // khaali signin screen band. Container yahi se host me jayega.
        JarvisBrain.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 18, 24))
        }
        stripView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(24, 20, 24, 8)
        }
        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(200, 210, 225))
            setPadding(24, 4, 24, 12)
            text = SigninVerifyPolicy.startLine() + "\n" +
                SigninVerifyPolicy.keyConsentLine() + "\n" +
                OwnLaneEngine.profileSachLine()
        }
        val bandButton = Button(this).apply {
            text = "Band karo"
            setOnClickListener { bandKaro() }
        }
        val browserHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(stripView)
        root.addView(statusView)
        root.addView(bandButton)
        root.addView(browserHost)
        setContentView(root)
        updateStrip()

        scope.launch {
            // Wahi kaam wala browser container full-screen me.
            OwnLaneEngine.lane("Gemini", "login")
            OwnLaneEngine.attachContainerTo(browserHost)
            runWatcher()
        }
    }

    private fun updateStrip() {
        stripView.text = SigninVerifyPolicy.TEENO.joinToString("   ") { p ->
            if (p in verified) "$p ✓" else "$p ●"
        }
    }

    private fun setStatus(line: String) {
        statusView.text = line
    }

    private suspend fun runWatcher() {
        // Phase 1: Gemini lane me Google signin page, user khud login.
        val gemini = OwnLaneEngine.lane("Gemini", "login")
        if (gemini == null) {
            setStatus("Signin lane nahi khuli bhai — Jarvis dobara khol kar try karo.")
            return
        }
        OwnLaneEngine.showProviderLane("Gemini")
        if (!OwnLaneEngine.probePakka("Gemini")) {
            OwnLaneEngine.loadAndWait(gemini,
                "https://accounts.google.com/ServiceLogin" +
                    "?continue=https://gemini.google.com/app", 1800)
        }
        // User login: koi kill timer nahi, screen band ho tabhi ruke.
        while (!isFinishing && !isDestroyed) {
            if (OwnLaneEngine.probePakka("Gemini")) break
            // 2.3.1 captcha/block/password haalat dikhe, chup nahi.
            val (_, flags) = OwnLaneEngine.probeFlags("Gemini")
            when {
                flags["captcha"] == true || flags["secureBlock"] == true ->
                    setStatus("Captcha/block page par hai bhai — " +
                        "khud pura karo, main dekh raha hun.")
                flags["password"] == true || flags["email"] == true ->
                    setStatus("Google page par khud login karo bhai — " +
                        "password/OTP main padhta/save karta hi nahi.")
            }
            delay(1000)
        }
        if (isFinishing || isDestroyed) return
        verified.add("Gemini"); updateStrip()
        setStatus("Gemini jud gaya bhai — ab Flow khud jud raha hai…")

        // Phase 2+3: Flow, phir ChatGPT — lane dikhti hui, auto click.
        for (provider in listOf("Flow", "ChatGPT")) {
            val ok = autoJoin(provider)
            if (ok) {
                verified.add(provider); updateStrip()
            } else if (isFinishing || isDestroyed) {
                return
            }
        }
        // Gemini dobara verify.
        if (OwnLaneEngine.probePakka("Gemini")) verified.add("Gemini")
        updateStrip()

        if (!SigninVerifyPolicy.shouldMarkLoggedIn(verified)) {
            // Partial: success ka jhooth nahi, lane dikhti rahe.
            val line = SigninVerifyPolicy.partialLine(verified)
            setStatus(line + "\n" + SigninVerifyPolicy.atkaLine(
                SigninVerifyPolicy.nextProvider(verified) ?: ""))
            JarvisStateRepository.addChatMessage("Jarvis", line)
            // Watcher chalta rahe — manual tap se pura ho to aage.
            while (!isFinishing && !isDestroyed) {
                val next = SigninVerifyPolicy.nextProvider(verified)
                if (next != null) {
                    // Bacha provider saamne dikhao taaki user
                    // manual tap kar sake; watcher khud bhi koshish kare.
                    OwnLaneEngine.showProviderLane(next)
                    val wv = OwnLaneEngine.lane(next, "login")
                    if (wv != null) {
                        val (host, flags) = OwnLaneEngine.probeFlags(next)
                        if (host.isBlank() || host == "about:blank") {
                            OwnLaneEngine.loadAndWait(wv,
                                OwnBrainPolicy.providerUrl(next), 2000)
                        } else if (flags["accountTiles"] == true) {
                            OwnLaneEngine.clickSingleAccountTile(wv)
                        } else if (flags["captcha"] != true &&
                            flags["password"] != true &&
                            flags["email"] != true) {
                            // User bhar raha ho to click nahi.
                            OwnLaneEngine.clickSignIn(wv)
                        }
                    }
                }
                for (p in SigninVerifyPolicy.TEENO) {
                    if (p !in verified && OwnLaneEngine.probePakka(p)) {
                        verified.add(p); updateStrip()
                    }
                }
                if (SigninVerifyPolicy.shouldMarkLoggedIn(verified)) break
                delay(3000)
            }
            if (!SigninVerifyPolicy.shouldMarkLoggedIn(verified)) return
        }
        completeSignin()
    }

    /** Ek provider auto-join: page kholo, sign-in click, watcher. */
    private suspend fun autoJoin(provider: String): Boolean {
        val wv = OwnLaneEngine.lane(provider, "login") ?: return false
        OwnLaneEngine.showProviderLane(provider)
        if (OwnLaneEngine.probePakka(provider)) return true
        OwnLaneEngine.loadAndWait(wv, OwnBrainPolicy.providerUrl(provider), 2600)
        val start = System.currentTimeMillis()
        var clickedAt = 0L
        while (!isFinishing && !isDestroyed) {
            if (OwnLaneEngine.probePakka(provider)) return true
            val (host, flags) = OwnLaneEngine.probeFlags(provider)
            if (flags["captcha"] == true || flags["secureBlock"] == true) {
                setStatus(SigninVerifyPolicy.atkaLine(provider) +
                    " Captcha/block page par khud pura karo bhai.")
            } else if (flags["accountTiles"] == true &&
                host == "accounts.google.com") {
                val tile = OwnLaneEngine.clickSingleAccountTile(wv)
                if (tile == "many") {
                    setStatus("Apna account khud chuno bhai — main dekh raha hun.")
                }
            } else if (System.currentTimeMillis() - clickedAt > 6000) {
                if (OwnLaneEngine.clickSignIn(wv)) {
                    clickedAt = System.currentTimeMillis()
                }
            }
            if (System.currentTimeMillis() - start >
                SigninVerifyPolicy.PHASE_TIMEOUT_MS) {
                setStatus(SigninVerifyPolicy.atkaLine(provider))
                // Seema ke baad bhi watcher: manual tap se pura ho
                // to machine khud aage badhe (upar partial loop).
                return OwnLaneEngine.probePakka(provider)
            }
            delay(1000)
        }
        return false
    }

    @Volatile private var completeDone = false

    private suspend fun completeSignin() {
        finishedOk = true
        JarvisBrain.markLoggedIn(true)
        setStatus("Teeno jud gaya bhai — API key check/ban rahi hai…")
        val prefs = JarvisPreferences(this)
        // 2.3.1: purani key par "ban gayi" jhooth band — verify
        // hamesha, line sach (nayi bani / purani verify / fail).
        val (result, nayiKoshish) = withContext(Dispatchers.IO) {
            runCatching { AiStudioKeyFetcher(this@SigninActivity, prefs)
                .verifyExistingOrFetch() }.getOrNull()
                ?: (null to true)
        }
        val keyState = when {
            result is AiStudioKeyFetcher.Result.Saved && nayiKoshish ->
                com.jarvis.autonomous.agent.MissFix231Policy
                    .KeyState.NAYI_BANI
            result is AiStudioKeyFetcher.Result.Saved ->
                com.jarvis.autonomous.agent.MissFix231Policy
                    .KeyState.PURANI_VERIFY
            else -> com.jarvis.autonomous.agent.MissFix231Policy
                .KeyState.FAIL
        }
        if (result is AiStudioKeyFetcher.Result.Failed) {
            JarvisStateRepository.addChatMessage("Jarvis", result.line)
        }
        val pending = runCatching {
            PendingBrainTask.runAfterLogin(prefs, this)
        }.getOrDefault(false)
        val line = com.jarvis.autonomous.agent.MissFix231Policy
            .keySuccessLine(keyState, pending)
        val keySet = keyState != com.jarvis.autonomous.agent
            .MissFix231Policy.KeyState.FAIL
        completeDone = true
        setStatus(line)
        JarvisStateRepository.addChatMessage("Jarvis", line)
        JarvisStateRepository.addDiagnostic(
            "brain", "SIGNIN_TEENO_PAKKA",
            "verified=${verified.joinToString(",")} keySet=$keySet")
        delay(1500) // teeno hare tick dikhe, phir band
        if (!isFinishing && !isDestroyed) finish()
    }

    private fun bandKaro() {
        if (finishedOk && !completeDone) {
            setStatus("Teeno jud gaya bhai — API key ban rahi hai, " +
                "ek pal rukho, phir khud band ho jayega.")
            return
        }
        if (!finishedOk) {
            val line = SigninVerifyPolicy.bandLine(verified)
            JarvisStateRepository.addChatMessage("Jarvis", line)
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        bandKaro()
    }

    override fun onDestroy() {
        SigninCoordinator.markOpen(false)
        // Container wapas UI ke peeche — lane/session zinda rahe.
        runCatching { OwnLaneEngine.detachContainerToDecor(this) }
        scope.cancel()
        super.onDestroy()
    }
}
