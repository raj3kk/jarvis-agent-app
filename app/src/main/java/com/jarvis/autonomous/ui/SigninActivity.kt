package com.jarvis.autonomous.ui

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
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
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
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
 * Purana popup rasta pura remove hai (2.3.8 caller grep 0).
 */
class SigninActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var statusView: TextView
    private lateinit var stripView: TextView
    private val verified = linkedSetOf<String>()
    @Volatile private var finishedOk = false
    // 2.3.5: key kadam Gemini pakka hote hi (3/3 ka intezaar
    // nahi, Audit A Jad 8) — ek hi baar chalega.
    private var keyJob: Deferred<Pair<AiStudioKeyFetcher.Result?, Boolean>>? = null
    // 2.3.9 checker M3: auto key fetch+save par consent gate —
    // checkbox haan bina key kadam nahi chalega (signin khud
    // nahi rukta, sirf key wala hissa rukta hai, sach line ke
    // saath). Consent baad me do to key kadam tab chalega.
    @Volatile private var keyConsentDiya = false
    // 2.4.3 L3: key kadam ke baad tick reset ke liye
    // checkbox ka reference (har haal reset).
    private var consentBoxRef: CheckBox? = null
    private var secureReloadDone = false

    /** Per-provider haalat persist — screen band/process death
     *  par bhi sach bache (sirf naam+samay). */
    private fun persistVerified() {
        JarvisPreferences(this).brainTeenoVerifyRaw =
            SigninVerifyPolicy.encodeState(
                verified, System.currentTimeMillis())
        if (SigninVerifyPolicy.shouldMarkLoggedIn(verified)) {
            JarvisBrain.markLoggedIn(true)
        }
    }

    private fun markVerified(provider: String) {
        if (verified.add(provider)) {
            updateStrip()
            persistVerified()
            if (provider == "Gemini") startKeyKadam()
        }
    }

    private fun startKeyKadam() {
        if (keyJob != null) return
        if (!com.jarvis.autonomous.agent.ApiKeyConsent239
                .saveChale(keyConsentDiya)) {
            setStatus("Gemini jud gaya bhai — API key ke liye " +
                "upar consent checkbox par haan karo, tabhi key " +
                "khud ban ke set hogi. Bina haan key save nahi " +
                "karunga; signin aage badhta rahega.")
            return
        }
        val prefs = JarvisPreferences(this)
        keyJob = scope.async {
            try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        AiStudioKeyFetcher(
                            this@SigninActivity, prefs)
                            .verifyExistingOrFetch(
                                "aistudio_signin")
                    }.getOrNull() ?: (null to true)
                }
            } finally {
                // Consent ek key kadam ke liye — safal ho
                // ya fail, tick reset (dusri key bina nayi
                // haan save nahi hogi).
                keyConsentDiya = false
                consentBoxRef?.isChecked = false
            }
        }
    }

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
                ApiKeyConsentRecord243.sachLine(
                    JarvisPreferences(this@SigninActivity)
                        .apiKeyConsent(),
                    JarvisPreferences(this@SigninActivity)
                        .apiKey.isNotBlank()) + "\n" +
                OwnLaneEngine.profileSachLine()
        }
        val bandButton = Button(this).apply {
            text = "Band karo"
            setOnClickListener { bandKaro() }
        }
        // Checker M3 consent checkbox (ApiKeyConsent239 wahi
        // chetaavni jo Onboarding/Brain settings/MainActivity
        // settings par hai — signin rasta bhi ab usi gate se).
        // 2.4.3 L3: default tick asal record+key par hi;
        // record na ho to tick khaali, backfill nahi.
        val signinPrefs = JarvisPreferences(this)
        keyConsentDiya = ApiKeyConsentRecord243.defaultTick(
            signinPrefs.apiKeyConsent(),
            signinPrefs.apiKey.isNotBlank())
        val consentBox = CheckBox(this).apply {
            isChecked = keyConsentDiya
            text = com.jarvis.autonomous.agent.ApiKeyConsent239
                .consentLabel() + " (login ke baad API key khud " +
                "ban ke set hogi)"
            setTextColor(Color.rgb(200, 210, 225))
            setPadding(24, 8, 24, 8)
            setOnCheckedChangeListener { _, checked ->
                keyConsentDiya = checked
                if (checked && "Gemini" in verified) {
                    startKeyKadam()
                    keyJob?.let { job ->
                        scope.launch {
                            val (result, _) = job.await()
                            val line = when (result) {
                                is AiStudioKeyFetcher.Result.Saved ->
                                    result.line
                                is AiStudioKeyFetcher.Result.Failed ->
                                    result.line
                                null -> "API key kadam nahi chala bhai."
                            }
                            JarvisStateRepository
                                .addChatMessage("Jarvis", line)
                        }
                    }
                }
            }
        }
        val browserHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        consentBoxRef = consentBox
        root.addView(stripView)
        root.addView(statusView)
        root.addView(consentBox)
        root.addView(bandButton)
        root.addView(browserHost)
        setContentView(root)
        // Pichhli baar jo jud gaya tha wahi se shuru — shuru se
        // verify ka jhooth nahi, watcher asal probe se pakka
        // karega hi.
        verified.addAll(SigninVerifyPolicy.decodeState(
            JarvisPreferences(this).brainTeenoVerifyRaw))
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
            val (host1, flags) = OwnLaneEngine.probeFlags("Gemini")
            when {
                flags["secureBlock"] == true && !secureReloadDone -> {
                    // Ek baar sahi-UA reload, phir sach seema —
                    // infinite loop band (Audit A Jad 2).
                    secureReloadDone = true
                    setStatus("Google block page aaya bhai — sahi " +
                        "tareeke se ek baar dobara khol raha hun…")
                    OwnLaneEngine.loadAndWait(gemini,
                        "https://accounts.google.com/ServiceLogin" +
                            "?continue=https://gemini.google.com/app", 1800)
                }
                flags["secureBlock"] == true ->
                    setStatus("Google is browser ko rok raha hai bhai — " +
                        "ye WebView ki seema ho sakti hai. Page saamne " +
                        "hai, khud try karo; na ho to Band karke batao, " +
                        "dusra rasta (Custom Tab) tumhare faisle se aayega.")
                flags["captcha"] == true ->
                    setStatus("Captcha page par hai bhai — " +
                        "khud pura karo, main dekh raha hun.")
                flags["accountTiles"] == true &&
                    host1 == "accounts.google.com" -> {
                    // Phase-1 me bhi single-tile click (Jad 4).
                    if (OwnLaneEngine.clickSingleAccountTile(gemini) == "many") {
                        setStatus("Apna account khud chuno bhai — main dekh raha hun.")
                    }
                }
                flags["password"] == true || flags["email"] == true ->
                    setStatus("Google page par khud login karo bhai — " +
                        "password/OTP main padhta/save karta hi nahi.")
            }
            delay(1000)
        }
        if (isFinishing || isDestroyed) return
        markVerified("Gemini")
        setStatus("Gemini jud gaya bhai — login pakka, API key " +
            "check ho rahi hai, ab Flow khud jud raha hai…")

        // Phase 2+3: Flow, phir ChatGPT — lane dikhti hui, auto click.
        for (provider in listOf("Flow", "ChatGPT")) {
            val ok = autoJoin(provider)
            if (ok) {
                markVerified(provider)
            } else if (isFinishing || isDestroyed) {
                return
            }
        }
        // Gemini dobara verify.
        if (OwnLaneEngine.probePakka("Gemini")) markVerified("Gemini")
        updateStrip()

        if (!SigninVerifyPolicy.teenoPakka(verified)) {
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
                        markVerified(p)
                    }
                }
                if (SigninVerifyPolicy.teenoPakka(verified)) break
                delay(3000)
            }
            if (!SigninVerifyPolicy.teenoPakka(verified)) return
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
        persistVerified()
        OwnLaneEngine.flushCookies()
        setStatus("Teeno jud gaya bhai — API key check/ban rahi hai…")
        val prefs = JarvisPreferences(this)
        // 2.3.5: key kadam Gemini pakka par shuru ho chuka tha;
        // yahan usi ka result lo (dobara fetch nahi). 2.3.1 sach
        // line kayam: nayi bani / purani verify / fail.
        startKeyKadam()
        val (result, nayiKoshish) = keyJob?.await() ?: (null to true)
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
        persistVerified()
        OwnLaneEngine.flushCookies()
        // Container wapas UI ke peeche — lane/session zinda rahe.
        runCatching { OwnLaneEngine.detachContainerToDecor(this) }
        scope.cancel()
        super.onDestroy()
    }
}
