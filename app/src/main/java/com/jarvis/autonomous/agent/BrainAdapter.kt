package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 2.0.5-PRO (vc170) — Brain SDK callback ko Jarvis ke suspend dhache me.
 * Transport alag hai taaki virtual test mock lane se asal chal sake;
 * phone par transport embedded SDK (JarvisBrain) hai — koi alag app nahi.
 * Timeout sakht, fail/human/quota par saaf Hinglish, kabhi chup nahi.
 */
interface BrainCallback {
    fun onResult(result: Map<String, Any?>)
    fun onPartial(text: String) {}
    fun onProgress(haalat: String) {}
    fun onError(code: String, wajah: String) {}
    fun onHumanRequired(wajah: String) {}
}

/** Embedded SDK ke saare kaam — Jarvis ke andar se. */
interface BrainTransport {
    fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback)
    // 2.3.1: work bhi jaye taaki SDK model chunav asal ho
    // (decide=flash-lite, deep=thinking-lite, baaki default).
    fun chatWork(work: BrainWork, provider: String, mode: String,
        prompt: String, cb: BrainCallback) = chat(provider, mode, prompt, cb)
    fun chatSimple(prompt: String, cb: BrainCallback) = chat("auto", "guest", prompt, cb)
    fun chatWithSettings(provider: String, mode: String, prompt: String,
        settings: Map<String, Any?>, cb: BrainCallback) =
        cb.onError("provider_unavailable", "settings wala rasta is transport me nahi hai")
    fun image(provider: String, mode: String, prompt: String, cb: BrainCallback)
    fun imageSimple(prompt: String, cb: BrainCallback) = image("gemini", "login", prompt, cb)
    fun imageWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) =
        image("gemini", "login", prompt, cb) // 2.3.0 image Gemini fix
    fun video(prompt: String, cb: BrainCallback)
    fun videoWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) =
        video(prompt, cb)
    fun decide(trigger: String, context: String, cb: BrainCallback)
    fun chatWithFiles(provider: String, mode: String, prompt: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback)
    fun chatWithFilesGuest(prompt: String, files: List<Pair<String, ByteArray>>, cb: BrainCallback)
    fun analyze(fileName: String, bytes: ByteArray, question: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "analyze rasta is transport me nahi hai")
    fun section(provider: String, mode: String, section: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "section rasta is transport me nahi hai")
    fun flowSettings(settings: Map<String, Any?>, cb: BrainCallback) =
        cb.onError("provider_unavailable", "flow settings rasta is transport me nahi hai")
    fun library(provider: String, mode: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "library rasta is transport me nahi hai")
    fun selfHelp(goal: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "helper rasta is transport me nahi hai")
    fun command(command: String, confirmed: Boolean, cb: BrainCallback) =
        cb.onError("provider_unavailable", "command rasta is transport me nahi hai")
    fun control(action: String, params: Map<String, Any?>, cb: BrainCallback) =
        cb.onError("provider_unavailable", "control rasta is transport me nahi hai")
    fun saveSettingProfile(profile: Map<String, Any?>, cb: BrainCallback) =
        cb.onError("provider_unavailable", "profile rasta is transport me nahi hai")
    fun settingProfiles(cb: BrainCallback) =
        cb.onError("provider_unavailable", "profile rasta is transport me nahi hai")
    fun applySettingProfile(name: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "profile rasta is transport me nahi hai")
    // Guide S6: profile naam PEHLE, prompt baad me (G-1 fix).
    fun chatWithSettingProfile(profileName: String, prompt: String, cb: BrainCallback) =
        cb.onError("provider_unavailable", "profile chat rasta is transport me nahi hai")
}

sealed interface BrainOutcome {
    data class Success(
        val text: String,
        val files: List<BrainMedia> = emptyList(),
        val provider: String = "",
        val mode: String = "",
        val state: String = "",
        /** Andar kitne raste try hue — diag ke liye, user ko nahi dikhta. */
        val attempts: Int = 1,
        val hostAction: BrainCommandPolicy.HostAction? = null,
        val countMismatch: String = "",
        val settingsReport: String = ""
    ) : BrainOutcome

    data class Failure(
        val code: String,
        val line: String,
        val attempts: Int = 1,
        val wajah: String = ""
    ) : BrainOutcome
}

class BrainAdapter(
    private val transport: BrainTransport,
    private val choice: () -> BrainLaneProvider,
    private val mode: () -> BrainMode,
    private val timeoutOverrideMs: Long? = null,
    // 2.0.6 Auto: health/cooldown yaad + login haalat + persist hook.
    private val health: BrainHealth = BrainHealth(),
    private val onHealthChanged: (BrainHealth) -> Unit = {},
    private val loggedIn: () -> Boolean = { false },
    // 2.3.8 R5: login chahiye tab full-screen signin ek baar
    // khule (gate wiring JarvisBrain me). Purana popup caller
    // hata diya gaya — alternative bache to pehle wahi chalega.
    private val onLoginNeeded: () -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    // 2.0.7 bada order: status refresh/fetch antar.
    // 2.4.3 L2 shabd sach: har second check screen par;
    // app peeche/screen band ho to 5 second antar
    // (battery), stuck pehchan me adhiktam 5s extra
    // deri — partial naam se. Behaviour wahi.
    private val statusTickMs: Long = 1_000L,
    // 2.4.6 checker: screen haalat injectable — default asal
    // AppDekh241 (false = peeche, 5x antar battery sach);
    // test foreground haalat declare kare, global leak nahi.
    private val screenParHai: () -> Boolean =
        { AppDekh241.screenParHai },
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    // 2.0.8 Brain Test: chosen provider/mode har attempt par live
    // dikhe (jod 06:48). Aam chat me null — switching chhupi rehti hai.
    private val onAttempt: ((BrainAttempt) -> Unit)? = null,
    // 2.3.2 CEO Phase 1 chhota: har attempt par checkpoint,
    // safalta par null (saaf). Store wiring JarvisBrain me.
    private val onCheckpoint: ((TaskCheckpoint232.Checkpoint?) -> Unit)? = null,
    // 2.3.3 Lane-3 test hook: stuck khamoshi seema + watchdog
    // tick chhota karke asal beech-rok naapa ja sake. Asal
    // seema StuckRetry233 ki hai (signal ke baad 20s).
    private val stuckLimitOverrideMs: Long? = null,
    private val watchdogTickMs: Long = 2_000L
) {
    private suspend fun awaitOutcome(
        work: BrainWork,
        provider: String,
        modeName: String,
        onPartial: ((String) -> Unit)?,
        attemptTimeoutMs: Long? = null,
        onProgress: ((String) -> Unit)? = null,
        start: (BrainCallback) -> Unit
    ): BrainOutcome {
        val timeout = attemptTimeoutMs ?: timeoutOverrideMs ?: BrainRouting.timeoutMs(work)
        // 2.0.9 J2: aakhri partial yaad rakho — reply browser par
        // dikha ho aur final callback timeout/error/khaali aaye
        // to wahi catch hoga, gira nahi diya jayega.
        val lastPartial = java.util.concurrent.atomic.AtomicReference("")
        // 2.3.3 Lane-3 stuck asal beech-rok: signal (partial/
        // progress) aane ke baad 20s khamoshi = atka attempt
        // cancel, autoLoop helper+retry dusre raaste se chalaye
        // (attempt timeout tak atka rehna band, audit B18).
        // 2.3.4 L3: bina-signal bhi 20s (cold 60s gap band),
        // 10s par ek sach status line, media 60s — seema
        // StuckRetry233 me sach ke saath. Watchdog sirf tab jab
        // attempt timeout seema se bada ho; kaam khatm = band
        // (idle fetch 0).
        val lastSignalMs = java.util.concurrent.atomic.AtomicLong(nowMs())
        val signalAaya = AtomicBoolean(false)
        val outcome = withTimeoutOrNull(timeout) {
            suspendCancellableCoroutine<BrainOutcome> { cont ->
                val done = AtomicBoolean(false)
                fun finish(o: BrainOutcome) {
                    if (done.compareAndSet(false, true) && cont.isActive) cont.resume(o)
                }
                val binaSignalLimit = stuckLimitOverrideMs
                    ?: StuckRetry233.silenceLimitMs(work, signalAaya = false)
                if (timeout > binaSignalLimit || stuckLimitOverrideMs != null) {
                    val watchdog = kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.Dispatchers.Default).launch {
                        var binaSignalStatusBheja = false
                        var screenBandLineBheji = false
                        while (!done.get()) {
                            delay(watchdogTickMs)
                            if (done.get()) break
                            val khamoshi = nowMs() - lastSignalMs.get()
                            // 2.4.2 P2-5: 5s khamoshi par ek
                            // partial sach line (screen band
                            // ho to lane ruk sakti hai) —
                            // 10s bina-signal/20s cancel se
                            // pehle. Media par nahi, signal
                            // ginna nahi, seema wahi.
                            if (stuckLimitOverrideMs == null &&
                                ScreenBand242.shouldLine(
                                    work in setOf(BrainWork.IMAGE,
                                        BrainWork.VIDEO,
                                        BrainWork.FILE),
                                    khamoshi, screenBandLineBheji)) {
                                screenBandLineBheji = true
                                runCatching { onProgress?.invoke(
                                    ScreenBand242.line(khamoshi)) }
                            }
                            // 2.3.4 L3: pehla signal 10s tak na
                            // aaye to sach status (signal ginna
                            // nahi — cancel seema wahi rahegi).
                            // Test override me skip.
                            if (stuckLimitOverrideMs == null &&
                                StuckRetry233.shouldBinaSignalStatus(
                                    work, khamoshi, signalAaya.get(),
                                    binaSignalStatusBheja)) {
                                binaSignalStatusBheja = true
                                runCatching { onProgress?.invoke(
                                    StuckRetry233.binaSignalStatusLine(
                                        khamoshi)) }
                            }
                            val limit = stuckLimitOverrideMs
                                ?: StuckRetry233.silenceLimitMs(
                                    work, signalAaya.get())
                            val rokna = if (stuckLimitOverrideMs != null)
                                khamoshi >= limit
                            else StuckRetry233.shouldCancel(
                                work, khamoshi, signalAaya.get(), timeout)
                            if (rokna) {
                                // Aadha jawab catch sirf lambe
                                // kaam par (tukda-resume ka ho gaya
                                // hissa); chhote kaam par Failure
                                // taaki retry pura jawab laaye,
                                // aadha hi final na ban jaye.
                                finish((if (LongTask233.eligible(work))
                                    BrainCatchPolicy.catchOutcome(
                                        lastPartial.get(), provider,
                                        modeName, "stuck_cancelled")
                                    else null)
                                    ?: BrainOutcome.Failure(
                                        "stuck_cancelled",
                                        StuckRetry233.cancelLine(khamoshi),
                                        wajah = "${khamoshi / 1000}s khamoshi"))
                                break
                            }
                        }
                    }
                    cont.invokeOnCancellation { watchdog.cancel() }
                }
                val cb = object : BrainCallback {
                    override fun onResult(result: Map<String, Any?>) {
                        val parsed = BrainRouting.parseResult(result)
                        when (parsed.state) {
                            "failed", "fail", "error" -> finish(
                                BrainOutcome.Failure(
                                    (result["error_code"] as? String) ?: "failed",
                                    BrainRouting.errorLine(
                                        (result["error_code"] as? String) ?: "",
                                        (result["error"] as? String)
                                            ?: (result["wajah"] as? String) ?: parsed.text
                                    ),
                                    wajah = (result["error"] as? String)
                                        ?: (result["wajah"] as? String) ?: parsed.text
                                )
                            )
                            "human_required" -> finish(
                                BrainOutcome.Failure(
                                    "human_required",
                                    BrainRouting.errorLine("human_required", parsed.text),
                                    wajah = parsed.text
                                )
                            )
                            else -> finish(
                                if (parsed.text.isBlank() &&
                                    parsed.files.isEmpty()
                                ) {
                                    BrainCatchPolicy.catchOutcome(
                                        lastPartial.get(), provider, modeName,
                                        "empty_final"
                                    ) ?: BrainOutcome.Success(
                                        text = parsed.text,
                                        files = parsed.files,
                                        provider = provider,
                                        mode = modeName,
                                        state = parsed.state,
                                        hostAction = parsed.hostAction,
                                        countMismatch = parsed.countMismatch,
                                        settingsReport = parsed.settingsReport
                                    )
                                } else BrainOutcome.Success(
                                    text = parsed.text,
                                    files = parsed.files,
                                    provider = provider,
                                    mode = modeName,
                                    state = parsed.state,
                                    hostAction = parsed.hostAction,
                                    countMismatch = parsed.countMismatch,
                                    settingsReport = parsed.settingsReport
                                )
                            )
                        }
                    }
                    override fun onPartial(text: String) {
                        lastSignalMs.set(nowMs())
                        signalAaya.set(true)
                        if (text.isNotBlank()) lastPartial.set(text)
                        runCatching { onPartial?.invoke(text) }
                    }
                    override fun onProgress(haalat: String) {
                        lastSignalMs.set(nowMs())
                        signalAaya.set(true)
                        runCatching { onProgress?.invoke(haalat) }
                    }
                    override fun onError(code: String, wajah: String) {
                        // Reply dikh chuka ho to error par bhi catch.
                        val caught = if (code in setOf(
                                "human_required", "login_chahiye",
                                "login_required", "quota_exceeded", "quota")
                        ) null else BrainCatchPolicy.catchOutcome(
                            lastPartial.get(), provider, modeName,
                            code.ifBlank { "failed" })
                        finish(caught ?: BrainOutcome.Failure(
                            code.ifBlank { "failed" },
                            BrainRouting.errorLine(code, wajah),
                            wajah = wajah
                        ))
                    }
                    override fun onHumanRequired(wajah: String) {
                        finish(BrainOutcome.Failure(
                            "human_required",
                            BrainRouting.errorLine("human_required", wajah),
                            wajah = wajah
                        ))
                    }
                }
                try {
                    start(cb)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    finish(BrainOutcome.Failure(
                        "provider_unavailable",
                        BrainRouting.errorLine("provider_unavailable", e.message ?: ""),
                        wajah = e.message ?: ""
                    ))
                }
            }
        }
        return outcome
            ?: BrainCatchPolicy.catchOutcome(
                lastPartial.get(), provider, modeName, "timeout")
            ?: BrainOutcome.Failure(
                "timeout", BrainRouting.errorLine("timeout", "")
            )
    }

    /**
     * 2.0.6 Auto loop: kaam-anusar kram (BrainAuto.plan) ek-ek karke
     * khud try; fail/quota/timeout/human/khaali par agla rasta khud.
     * User ko sirf jawab ya sab-fail par ek saaf line — switching
     * kabhi nahi dikhti. Health/cooldown har attempt par yaad.
     */
    private suspend fun autoLoop(
        work: BrainWork,
        onPartial: ((String) -> Unit)?,
        onProgress: ((String) -> Unit)? = null,
        goal: String = "",
        // Checker re-gate FAIL: humanLoginAtkaShared.get() run-scope state
        // hai — bad_request-retry/chunk-resume fresh autoLoop
        // me flag reset hone se dusra login chal padta tha.
        humanLoginAtkaShared:
            java.util.concurrent.atomic.AtomicBoolean =
            java.util.concurrent.atomic.AtomicBoolean(false),
        signinKhulaShared:
            java.util.concurrent.atomic.AtomicBoolean =
            java.util.concurrent.atomic.AtomicBoolean(false),
        humanLoginLock: Any = Any(),
        startFor: (BrainAttempt, BrainCallback) -> Unit
    ): BrainOutcome {
        val budget = timeoutOverrideMs ?: BrainAuto.totalBudgetMs(work)
        val deadline = nowMs() + budget
        fun signinEkBaar() {
            // Round-7 race band: claim captcha-claim wale
            // ek hi lock me — captcha pehle aaya to signin
            // kabhi nahi, signin pehle claim hua to ek baar.
            val kholo = synchronized(humanLoginLock) {
                if (signinKhulaShared.get()) false
                else { signinKhulaShared.set(true); true }
            }
            if (kholo) runCatching { onLoginNeeded() }
        }
        var remaining = LoginGate238.bacheRaste(
            BrainAuto.plan(
                work, choice(), mode(),
                runCatching { loggedIn() }.getOrDefault(false),
                health, nowMs()),
            humanLoginAtkaShared.get())
        if (remaining.isEmpty()) {
            if (humanLoginAtkaShared.get()) {
                // Login human ke baad guest rasta hi nahi bacha
                // — dusra login kabhi nahi, signin ek baar.
                signinEkBaar()
                return BrainOutcome.Failure(
                    "human_required",
                    BrainAuto.finalLine(work, "human_required", ""), 0)
            }
            val isAuto = choice() == BrainLaneProvider.AUTO && mode() == BrainMode.AUTO
            if (isAuto && !runCatching { loggedIn() }.getOrDefault(false)) {
                // 2.3.8: login-only kaam, session nahi, alternative
                // bhi nahi — full-screen signin ek baar kholo.
                signinEkBaar()
                return BrainOutcome.Failure(
                    "human_required",
                    BrainAuto.finalLine(work, "human_required", ""), 0)
            }
            // Strict choice chal hi nahi sakta — bina bole dusra nahi (G-8/G-9).
            return BrainOutcome.Failure(
                "strict_unavailable",
                BrainAuto.finalLine(work, "strict_unavailable", ""), 0)
        }
        var tried = 0
        var helperTried = false
        // Checker 2.3.8 Bug-2: login human ke baad guest
        // alternative chala to dusra login kabhi nahi (G-11).
        // Shared flag hi sach hai (parallel tukde bhi bandhe).
        var stuckCancels = 0
        var lastFailure: BrainOutcome.Failure? = null
        var previous: BrainAttempt? = null
        while (remaining.isNotEmpty()) {
            // Residual bypass jad-band: humanLoginAtkaShared.get() ke baad
            // login attempt loop-top par bhi kabhi nahi chalega.
            remaining = LoginGate238.bacheRaste(remaining, humanLoginAtkaShared.get())
            if (remaining.isEmpty()) break
            val attempt = remaining.first()
            remaining = remaining.drop(1)
            // 2.3.1: fix-lane retry skip band — duplicate attempt
            // asal retry hai, chalega (supervisor RETRY_SAME_LANE).
            val remainingMs = deadline - nowMs()
            if (tried > 0 && remainingMs <= 0) break
            if (tried > 0) {
                // Guide R6: retry se pehle rukho; partial reset taaki
                // pehle provider ka aadha jawab na dikhe/bole (G-5).
                runCatching { onPartial?.invoke("") }
                val wait = BrainAuto.retryWaitMs(lastFailure?.code ?: "")
                if (wait > 0 && timeoutOverrideMs == null) {
                    val capped = minOf(wait, (deadline - nowMs()).coerceAtLeast(0L))
                    if (capped > 0) sleeper(capped)
                }
            }
            // Checker round-3 race: chuna login attempt
            // retry-wait (sleeper suspend) ke dauraan dusre
            // tukde ke human se flag set ho sakta hai —
            // dispatch se turant pehle re-check, login phenko.
            // Check-to-dispatch beech me suspension nahi hai.
            if (attempt.mode == "login" &&
                humanLoginAtkaShared.get()) continue
            val timeout = BrainAuto.attemptTimeoutMs(
                work, (deadline - nowMs()).coerceAtLeast(1L),
                lastAttempt = remaining.isEmpty()
            )
            tried++
            previous = attempt
            runCatching { onAttempt?.invoke(attempt) }
            runCatching {
                onCheckpoint?.invoke(TaskCheckpoint232.Checkpoint(
                    work = work.name, goal = goal,
                    attempt = tried,
                    lastOutcome = lastFailure?.code ?: "chal raha hai",
                    atMs = nowMs()))
            }
            val outcome = awaitOutcome(
                work, attempt.provider, attempt.mode, onPartial, timeout, onProgress
            ) { cb ->
                // Checker round-4: check+dispatch atomic —
                // flag-set bhi isi lock me hai, isliye ya
                // dispatch flag se pehle (in-flight) ya
                // flag ke baad login start hi nahi hoga.
                synchronized(humanLoginLock) {
                    if (attempt.mode == "login" &&
                        humanLoginAtkaShared.get()) {
                        cb.onHumanRequired("login karo")
                    } else startFor(attempt, cb)
                }
            }
            when (outcome) {
                is BrainOutcome.Success -> {
                    if (outcome.text.isNotBlank() || outcome.files.isNotEmpty()) {
                        runCatching { onCheckpoint?.invoke(null) }
                        health.record(attempt, null, nowMs())
                        runCatching { onHealthChanged(health) }
                        return outcome.copy(attempts = tried)
                    }
                    health.record(attempt, "empty", nowMs())
                    runCatching { onHealthChanged(health) }
                    lastFailure = BrainOutcome.Failure(
                        "empty", BrainAuto.finalLine(work, "empty", ""), tried
                    )
                    remaining = LoginGate238.bacheRaste(
                        BrainAuto.reorderAfter(remaining, attempt, "empty"),
                        humanLoginAtkaShared.get())
                    if (humanLoginAtkaShared.get() && remaining.isEmpty()) {
                        // Guest alternative khaali jawab, guest
                        // bhi khatm — dusra login kabhi nahi,
                        // signin ek baar + sach login line.
                        runCatching { onProgress?.invoke(
                            LoginGate238.sachLine(
                                LoginGate238.Faisla.OPEN_SIGNIN_ONCE)) }
                        signinEkBaar()
                        lastFailure = BrainOutcome.Failure(
                            "human_required",
                            BrainAuto.finalLine(
                                work, "human_required", ""),
                            tried)
                        break
                    }
                }
                is BrainOutcome.Failure -> {
                    health.record(attempt, outcome.code, nowMs())
                    runCatching { onHealthChanged(health) }
                    lastFailure = outcome.copy(
                        line = BrainAuto.finalLine(work, outcome.code, outcome.wajah),
                        attempts = tried
                    )
                    // 2.3.8 L4 fasna-fix: human_required par turant
                    // park/signin nahi. Alternative (guest/dusra
                    // mode) bacha ho to pehle wahi chalega; signin
                    // screen sirf tab jab koi rasta na bache.
                    // Captcha par signin screen kabhi nahi.
                    // Alternative sirf login-atke par guest rasta
                    // hai. Guest khud human de to dusra guest nahi
                    // ghumega (G-11); duplicate same-lane bhi nahi.
                    val alternativeBacha = attempt.mode != "guest" &&
                        remaining.any { it.mode == "guest" }
                    val loginFaisla = LoginGate238.faisla(
                        outcome.code, outcome.wajah, alternativeBacha)
                    // Captcha par guest alternative asal
                    // chalta nahi (stopAfter break) — park
                    // kadam PARK_SACH hi sach hai, warna park
                    // line dabti thi (checker jad).
                    val parkKadam = if (loginFaisla ==
                        LoginGate238.Faisla.CAPTCHA_VISIBLE)
                        Park238.Kadam.PARK_SACH
                    else Park238.aglaKadam(
                        tried, helperTried, alternativeBacha,
                        loginFaisla != LoginGate238.Faisla.NONE)
                    // Checker re-gate round-6: teeno faislo par
                    // shared flag set — OPEN_SIGNIN/CAPTCHA par
                    // flag na set hone se parallel dusra tukda
                    // dusra login dispatch kar deta tha (G-11).
                    if (loginFaisla != LoginGate238.Faisla.NONE) {
                        synchronized(humanLoginLock) {
                            humanLoginAtkaShared.set(true)
                            // Captcha par signin screen kabhi
                            // nahi — claim band karo taaki
                            // dusra tukda khaali-plan par
                            // signin na khol de (round-6).
                            if (loginFaisla ==
                                LoginGate238.Faisla.CAPTCHA_VISIBLE) {
                                signinKhulaShared.set(true)
                            }
                        }
                    }
                    when (loginFaisla) {
                        LoginGate238.Faisla.TRY_ALTERNATIVE ->
                            runCatching { onProgress?.invoke(
                                LoginGate238.sachLine(loginFaisla)) }
                        LoginGate238.Faisla.OPEN_SIGNIN_ONCE -> {
                            runCatching { onProgress?.invoke(
                                LoginGate238.sachLine(loginFaisla)) }
                            signinEkBaar()
                        }
                        LoginGate238.Faisla.CAPTCHA_VISIBLE ->
                            runCatching { onProgress?.invoke(
                                LoginGate238.sachLine(loginFaisla)) }
                        LoginGate238.Faisla.NONE -> Unit
                    }
                    // 2.4.0 14:08: park par sach line —
                    // human_required park par bhi (pehle chup
                    // park hota tha, fasne ki jad).
                    val parkLine = Park240.parkSachLine(
                        parkKadam,
                        humanChahiye =
                            loginFaisla != LoginGate238.Faisla.NONE,
                        // Human/captcha par stopAfter break —
                        // bache login raste chalte nahi, isliye
                        // asal bache 0 (warna park line dabti
                        // thi, checker pakda).
                        bacheRaste = if (loginFaisla !=
                            LoginGate238.Faisla.NONE) 0
                        else remaining.size,
                        captchaHai = loginFaisla ==
                            LoginGate238.Faisla.CAPTCHA_VISIBLE,
                    )
                    parkLine?.let { line ->
                        runCatching { onProgress?.invoke(line) }
                    }
                    // 2.3.1 Supervisor solution kram ASAL execute:
                    // helper->retry usi lane->alternative->blocker.
                    val solution = WorkSupervisorPolicy.nextSolution(tried, work)
                    // Park ke baad "kadam chal raha" jhooth —
                    // park line boli ho to ye line nahi.
                    Park241.supervisorLine(
                        parkHai = parkLine != null,
                        stopHoga = BrainAuto.stopAfter(
                            outcome.code),
                        solutionNaam = solution.name,
                    )?.let { line -> runCatching {
                        onProgress?.invoke(line) } }
                    // 2.3.3 Lane-3: stuck beech-rok ginati + cap.
                    // Cap paar = aur retry nahi, sach blocker.
                    if (outcome.code == "stuck_cancelled") {
                        stuckCancels++
                        val kadam = StuckRetry233.aglaKadam(stuckCancels, work)
                        Park241.stuckLine(
                            parkHai = parkLine != null,
                            kadamNaam = kadam.name,
                            ginati = stuckCancels,
                            seema = StuckRetry233.MAX_STUCK_CANCELS,
                        )?.let { line -> runCatching {
                            onProgress?.invoke(line) } }
                        if (kadam == StuckRetry233.Kadam.SACH_BLOCKER) {
                            lastFailure = outcome.copy(
                                line = "Bhai, ye kaam baar-baar atak " +
                                    "raha hai (${outcome.wajah}) — " +
                                    "helper aur dusre raaste bhi try " +
                                    "ho gaye. Thodi der baad bolo, " +
                                    "wahi se phir chalata hun.",
                                attempts = tried)
                            break
                        }
                    }
                    // 2.0.7 bada order + 2.3.3: AI Mode atke YA
                    // koi bhi rasta stuck-cancel ho to helper se
                    // live puchho — kahan atka, aage kya kare —
                    // phir agle raste par badho. Ek baar cap.
                    if ((attempt.provider == "aimode" ||
                            outcome.code == "stuck_cancelled") &&
                        !helperTried &&
                        !BrainAuto.stopAfter(outcome.code)) {
                        helperTried = true
                        runCatching { onProgress?.invoke(
                            "Helper se puch raha hoon — kahan atka, aage kya karun…") }
                        val salah = awaitOutcome(
                            BrainWork.CHAT, "aimode", "guest", null,
                            minOf(30_000L,
                                (deadline - nowMs()).coerceAtLeast(1L))
                        ) { cb ->
                            transport.selfHelp(
                                "Ek rasta (${attempt.provider}) atka " +
                                    "hai (${outcome.code}). Kaam: " +
                                    goal.take(200) +
                                    ". Kahan atka, kya ho raha hai, " +
                                    "aage kya karna chahiye — salah do.", cb)
                        }
                        if (salah is BrainOutcome.Success &&
                            salah.text.isNotBlank()) {
                            runCatching { onProgress?.invoke(
                                "Helper salah: " +
                                    BrainTrainPolicy.sanitizeWajah(salah.text)
                                        .take(120)) }
                        }
                    }
                    // 2.3.8: alternative bacha ho to human_required
                    // par break nahi — guest/dusra mode pehle.
                    if (loginFaisla == LoginGate238.Faisla.TRY_ALTERNATIVE) {
                        synchronized(humanLoginLock) {
                            humanLoginAtkaShared.set(true) }
                        // Login raste turant hatao — remaining
                        // kram me login guest se pehle ho tab bhi
                        // dusra login kabhi nahi chalega.
                        remaining = LoginGate238.bacheRaste(
                            BrainAuto.reorderAfter(
                                remaining, attempt, outcome.code),
                            humanLoginAtkaShared.get())
                        continue
                    }
                    if (BrainAuto.stopAfter(outcome.code)) break
                    remaining = BrainAuto.reorderAfter(remaining, attempt, outcome.code)
                    if (humanLoginAtkaShared.get()) {
                        // Guest alternative fail — bache login
                        // raste hatao, sirf guest chalega. Guest
                        // bhi na bache to signin ek baar + sach
                        // login line (dusra login try kabhi nahi).
                        remaining = LoginGate238.bacheRaste(
                            remaining, humanLoginAtkaShared.get())
                        if (remaining.isEmpty()) {
                            runCatching { onProgress?.invoke(
                                LoginGate238.sachLine(
                                    LoginGate238.Faisla.OPEN_SIGNIN_ONCE)) }
                            signinEkBaar()
                            lastFailure = BrainOutcome.Failure(
                                "human_required",
                                BrainAuto.finalLine(
                                    work, "human_required", ""),
                                tried)
                            break
                        }
                    }
                }
            }
        }
        return lastFailure ?: BrainOutcome.Failure(
            "provider_unavailable",
            BrainAuto.finalLine(work, "provider_unavailable", ""), tried
        )
    }

    /**
     * 2.0.7 bada order: kaam chalte status refresh
     * (sahi format BrainMediaPolicy.statusLine) HUD/chat ko jaye.
     * 2.4.3 L2 shabd sach: har second check screen par;
     * app peeche/screen band ho to 5 second antar
     * (battery), stuck pehchan me adhiktam 5s extra
     * deri — partial naam se.
     */
    private suspend fun <T> withStatusTicker(
        work: BrainWork,
        onProgress: ((String) -> Unit)?,
        lastProgressMs: () -> Long = { nowMs() },
        lastStep: () -> String = { "" },
        block: suspend () -> T
    ): T {
        if (onProgress == null || statusTickMs <= 0) return block()
        return coroutineScope {
            val start = nowMs()
            // 2.3.0 Supervisor: check SIRF kaam chalte hue
            // (idle fetch 0), fasa lage to screen par sach
            // status + solution line. Kaam khatm = ticker band.
            // 2.4.3 L2 shabd sach: har second check screen
            // par; app peeche/screen band ho to 5 second
            // antar (battery), stuck pehchan me adhiktam
            // 5s extra deri — partial naam se.
            var stuckEpisodes = 0
            var wasStuck = false
            // 2.4.0 checker-fix 14:04: gate asal kaam-haalat
            // se — block Deferred me chalta hai, ticker sirf
            // jab tak wo pura nahi hua. Flag naam-matra tha
            // (checker pakda); ab haalat khud sach hai.
            val kaam = async { block() }
            val ticker = launch {
                // Ticker sirf kaam chalte hue; screen band
                // ho to antar 5 guna — battery bachat asal
                // asar (purana pollChale tautology tha,
                // checker pakda). Idle = ticker hi nahi.
                while (isActive && !kaam.isCompleted &&
                    WorkSupervisorPolicy.shouldTick(
                        workRunning = !kaam.isCompleted)) {
                    val now = nowMs()
                    val stuck = WorkSupervisorPolicy.isStuck(
                        true, lastProgressMs(), now)
                    if (stuck && !wasStuck) stuckEpisodes++
                    wasStuck = stuck
                    val step = if (stuck)
                        WorkSupervisorPolicy.nextSolution(
                            stuckEpisodes, work).name +
                            " — " + lastStep()
                    else lastStep()
                    runCatching {
                        onProgress(WorkSupervisorPolicy.statusLine(
                            work, now - start, stuck, step))
                    }
                    delay(if (screenParHai())
                        statusTickMs else statusTickMs * 5)
                }
            }
            try {
                kaam.await()
            } finally {
                ticker.cancel()
            }
        }
    }

    companion object {
        // Idempotency: wahi kaam chal raha ho to dusra quota nahi jalega.
        private val inFlight = mutableMapOf<String, CompletableDeferred<BrainOutcome>>()
    }

    private suspend fun deduped(
        work: BrainWork, prompt: String, block: suspend () -> BrainOutcome
    ): BrainOutcome {
        val key = BrainTrainPolicy.dedupeKey(work, prompt)
        val (deferred, owner) = synchronized(inFlight) {
            val existing = inFlight[key]
            if (existing != null) existing to false
            else {
                val d = CompletableDeferred<BrainOutcome>()
                inFlight[key] = d
                d to true
            }
        }
        if (!owner) {
            // 2.1.2 silent-fail fix: asal kaam user ne roka to
            // dusre caller ko bhi wajah mile, CE chup-chaap nahi.
            return try {
                deferred.await()
            } catch (ce: CancellationException) {
                BrainOutcome.Failure("cancelled",
                    Gap212Policy.cancelledFailureLine(work.name), 0)
            }
        }
        return try {
            val out = block()
            deferred.complete(out)
            out
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (e: Exception) {
            val out = BrainOutcome.Failure("provider_unavailable",
                BrainAuto.finalLine(work, "provider_unavailable", e.message ?: ""))
            deferred.complete(out)
            out
        } finally {
            synchronized(inFlight) { inFlight.remove(key) }
        }
    }

    /**
     * 2.0.9 J3: bhaari Brain kaam queue me kram se — ek samay
     * ek, RAM/heat seemit. Queue position status me dikhe.
     * Andar ke helper (selfHelp) queue se bahar hain, warna
     * queue ke andar queue = deadlock.
     */
    private suspend fun queued(
        work: BrainWork,
        onProgress: ((String) -> Unit)?,
        block: suspend () -> BrainOutcome
    ): BrainOutcome {
        // 2.1.1 bina-matlab queue band: halka kaam (chat/decide/
        // live/details) queue me khada nahi hoga, turant chalega.
        if (!Brain211Policy.queueYogya(work)) return block()
        return try {
        BrainWorkQueue.enqueue(work.name, { waitingBefore ->
            runCatching {
                val line = BrainWorkQueue.positionLine(1, waitingBefore)
                if (line.isNotBlank()) onProgress?.invoke(line)
            }
        }) { block() }
        } catch (cancelled: BrainWorkQueue.QueueCancelled) {
            // 2.1.2 D182: user ne ek kaam roka — wajah saaf.
            BrainOutcome.Failure(
                "cancelled",
                Gap212Policy.cancelledFailureLine(work.name), 0)
        } catch (full: BrainWorkQueue.QueueFull) {
            BrainOutcome.Failure(
                "queue_full",
                "Bahut bhaari kaam queue me hai bhai — pehle wale " +
                    "khatm hone do, phir ye wala bolo. Koi kaam gira nahi hai.",
                0)
        }
    }

    /** Chat/research/longterm/website/code/details/image/video/live-info — Auto/strict. */
    suspend fun run(
        work: BrainWork,
        prompt: String,
        onProgress: ((String) -> Unit)? = null,
        // onPartial AAKHRI param — trailing lambda wale purane caller na tootein.
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome = runInternal(
        work, prompt, onProgress, onPartial,
        java.util.concurrent.atomic.AtomicBoolean(false),
        java.util.concurrent.atomic.AtomicBoolean(false), Any())

    // Checker round-2: runParallel ke tukde ek hi kaam hain —
    // humanLoginAtkaShared.get()/signin shared AtomicBoolean se bandhe,
    // tukda dusra login/signin dobara nahi kholega.
    private suspend fun runInternal(
        work: BrainWork,
        prompt: String,
        onProgress: ((String) -> Unit)?,
        onPartial: ((String) -> Unit)?,
        humanLoginAtkaShared: java.util.concurrent.atomic.AtomicBoolean,
        signinKhulaShared: java.util.concurrent.atomic.AtomicBoolean,
        humanLoginLock: Any
    ): BrainOutcome {
        val clean = BrainTrainPolicy.redactForBrain(prompt, work).text
        val fullPrompt = BrainRouting.promptPrefix(work) + clean
        return deduped(work, fullPrompt) {
          queued(work, onProgress) {
            val runStart = nowMs()
            val lastProgress = java.util.concurrent.atomic.AtomicLong(nowMs())
            val lastStep = java.util.concurrent.atomic.AtomicReference("")
            val firstPartialMs = java.util.concurrent.atomic.AtomicLong(-1L)
            // 2.3.1 choice sach line asal dikhe (chup switch nahi).
            val sach = FixedRoutingPolicy.choiceSachLine(
                work, when (choice()) {
                    BrainLaneProvider.CHATGPT -> "chatgpt"
                    BrainLaneProvider.GEMINI -> "gemini"
                    BrainLaneProvider.FLOW -> "flow"
                    BrainLaneProvider.AI_MODE -> "aimode"
                    BrainLaneProvider.AUTO -> ""
                })
            if (sach.isNotBlank()) runCatching { onProgress?.invoke(sach) }
            val progressTap: ((String) -> Unit)? = onProgress?.let { orig ->
                { line: String ->
                    lastProgress.set(nowMs())
                    if (line.isNotBlank()) lastStep.set(line.take(60))
                    orig(line)
                }
            }
            val partialTap: ((String) -> Unit)? = { text: String ->
                lastProgress.set(nowMs())
                if (text.isNotBlank() && firstPartialMs.get() < 0L)
                    firstPartialMs.set(nowMs() - runStart)
                onPartial?.invoke(text)
            }
            fun dispatch(prompt: String): (BrainAttempt, BrainCallback) -> Unit =
                { attempt, cb ->
                    when (work) {
                        BrainWork.IMAGE ->
                            transport.image(attempt.provider, attempt.mode, prompt, cb)
                        BrainWork.VIDEO -> transport.videoWithSettings(
                            prompt,
                            mapOf("flow_settings" to mapOf(
                                "ratio" to "9:16", "count" to "x1",
                                "model" to "Veo 3.1 Lite"
                            )), cb)
                        else -> transport.chatWork(
                            work, attempt.provider, attempt.mode, prompt, cb)
                    }
                }
            val first = withStatusTicker(
                work, onProgress, { lastProgress.get() },
                { lastStep.get() }) {
                autoLoop(work, partialTap, progressTap, goal = clean,
                    humanLoginAtkaShared = humanLoginAtkaShared,
                    signinKhulaShared = signinKhulaShared,
                    humanLoginLock = humanLoginLock,
                    startFor = dispatch(fullPrompt))
            }
            // bad_request: prompt saaf karke EK baar USI kaam ka
            // retry — image/video/live chat NAHI banega (P0).
            var out = if (first is BrainOutcome.Failure &&
                first.code == "bad_request" && clean.length > 120) {
                autoLoop(work, partialTap, progressTap,
                    humanLoginAtkaShared = humanLoginAtkaShared,
                    signinKhulaShared = signinKhulaShared,
                    humanLoginLock = humanLoginLock,
                    startFor = dispatch(clean.take(500)))
            } else first
            // 2.3.3 Lane-3 long-task tukda resume: budget/timeout
            // par aadha jawab catch hua (partial_catch) to kaam
            // wahi rukta nahi — checkpoint likh kar agla tukda
            // ho-gaya summary ke saath khud chale, cap
            // LongTask233.MAX_CHUNKS, har tukde sach status.
            // Tukda fail ho to ho gaya hissa sach partial naam
            // se milega, pura daava nahi.
            var chunk = 1
            while (out is BrainOutcome.Success &&
                LongTask233.shouldResume(work, out.state, chunk)) {
                chunk++
                val hoGaya = out
                val cp = LongTask233.Checkpoint(
                    goal = clean, chunk = chunk,
                    doneSummary = hoGaya.text.takeLast(600),
                    remaining = "asal goal ka baki hissa pura karo",
                    atMs = nowMs())
                runCatching {
                    onCheckpoint?.invoke(TaskCheckpoint232.Checkpoint(
                        work = work.name, goal = clean, attempt = chunk,
                        lastOutcome = "tukda ${chunk - 1} ho gaya, " +
                            "tukda $chunk resume chal raha hai",
                        atMs = nowMs()))
                }
                runCatching { progressTap?.invoke(
                    LongTask233.chunkStatusLine(chunk)) }
                val next = withStatusTicker(
                    work, onProgress, { lastProgress.get() },
                    { lastStep.get() }) {
                    autoLoop(work, partialTap, progressTap, goal = clean,
                        humanLoginAtkaShared = humanLoginAtkaShared,
                        signinKhulaShared = signinKhulaShared,
                    humanLoginLock = humanLoginLock,
                        startFor = dispatch(
                            BrainRouting.promptPrefix(work) +
                                LongTask233.resumePrompt(cp)))
                }
                out = when (next) {
                    is BrainOutcome.Success -> hoGaya.copy(
                        text = LongTask233.merge(hoGaya.text, next.text),
                        files = hoGaya.files + next.files,
                        state = next.state,
                        attempts = hoGaya.attempts + next.attempts)
                    is BrainOutcome.Failure -> {
                        runCatching { progressTap?.invoke(
                            "Tukda $chunk fail ho gaya bhai " +
                                "(${next.code}) — ho gaya hissa " +
                                "de raha hun, pura kaam nahi hua.") }
                        hoGaya.copy(state = "partial_chunk_fail")
                    }
                }
                if (next is BrainOutcome.Failure) break
            }
            // Fast naap number me (daava nahi) — diag report me.
            if (out is BrainOutcome.Success && firstPartialMs.get() >= 0L)
                out.copy(settingsReport = out.settingsReport.ifBlank {
                    MissFix231Policy.timingLine(
                        work, firstPartialMs.get(), nowMs() - runStart) })
            else out
          }
        }
    }

    /**
     * 2.3.3 Lane-3 parallel baant: kaam tukdo me baant kar ek
     * saath chalao (cap [ParallelBaant233.MAX_PARALLEL]), har
     * tukda alag job — ek fail/cancel par baki na mare,
     * checker har tukde ka result jode. Sach seema: bhaari
     * kaam (queueYogya) andar BrainWorkQueue mutex se kram se
     * hoga (RAM/heat), halka kaam asal parallel chalega —
     * status line me ye sach bolta hai, naam ka parallel nahi.
     * Partial safalta state=parallel_partial, fail tukda
     * settingsReport me naam se; sab fail = Failure.
     */
    suspend fun runParallel(
        work: BrainWork,
        prompts: List<String>,
        onProgress: ((String) -> Unit)? = null
    ): BrainOutcome {
        val tukde = ParallelBaant233.baant(prompts)
        if (tukde.isEmpty()) return BrainOutcome.Failure(
            "bad_request", "Koi tukda diya hi nahi bhai — kaam baant kar bolo.", 0)
        runCatching { onProgress?.invoke(
            if (Brain211Policy.queueYogya(work))
                "${tukde.size} tukde baant diye bhai — bhaari kaam " +
                    "hai, garam na ho isliye ek-ek kram se chalenge."
            else
                "${tukde.size} tukde ek saath chal rahe hain bhai…") }
        val humanLoginAtkaShared =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val signinKhulaShared =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val humanLoginLock = Any()
        val results = BrainWorkQueue.enqueueParallel(
            tukde.map { tukda ->
                tukda.label to suspend {
                    when (val o = runInternal(
                        work, tukda.label, onProgress, null,
                        humanLoginAtkaShared, signinKhulaShared,
                        humanLoginLock)) {
                        is BrainOutcome.Success -> o.text
                        is BrainOutcome.Failure ->
                            throw IllegalStateException(
                                "${o.code}: ${o.line.take(120)}")
                    }
                }
            })
        val jod = ParallelBaant233.checkerJod(results)
        runCatching { onProgress?.invoke(jod.line) }
        return when {
            jod.sabOk -> BrainOutcome.Success(
                text = jod.merged, state = "parallel_ok",
                attempts = results.size, settingsReport = jod.line)
            jod.merged.isNotBlank() -> BrainOutcome.Success(
                text = jod.merged, state = "parallel_partial",
                attempts = results.size, settingsReport = jod.line)
            else -> BrainOutcome.Failure(
                "parallel_fail", jod.line, results.size)
        }
    }

    /**
     * Brain.decide sahi API (guide S7/G-4): JSON na aaye to
     * human_se_pucho sach — chat-JSON backup se dusra quota nahi.
     */
    suspend fun decide(trigger: String, context: String): BrainOutcome =
        queued(BrainWork.DECIDE, null) { decideQueued(trigger, context) }

    private suspend fun decideQueued(trigger: String, context: String): BrainOutcome {
        val cleanContext = BrainTrainPolicy.redactForBrain(context).text
        val first = awaitOutcome(BrainWork.DECIDE, "auto", "guest", null,
            BrainAuto.attemptTimeoutMs(BrainWork.DECIDE,
                timeoutOverrideMs ?: BrainAuto.totalBudgetMs(BrainWork.DECIDE))) { cb ->
            transport.decide(trigger, cleanContext, cb)
        }
        return when (first) {
            is BrainOutcome.Success -> {
                val d = BrainCommandPolicy.parseDecision(first.text)
                first.copy(text = BrainCommandPolicy.decisionLine(d),
                    state = if (d.needsHuman) "human_se_pucho" else "decided")
            }
            is BrainOutcome.Failure -> first.copy(
                line = BrainAuto.finalLine(BrainWork.DECIDE, first.code, first.wajah))
        }
    }

    /** File sawal Auto: AI Mode guest pehle, fail par login raste khud. */
    suspend fun fileChat(
        prompt: String,
        files: List<Pair<String, ByteArray>>,
        onProgress: ((String) -> Unit)? = null,
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome {
        val clean = BrainTrainPolicy.redactForBrain(prompt, BrainWork.FILE).text
        // 2.1.1: wahi file-kaam dobara = ek hi queue item/upload.
        val fileKey = clean + "|" + files.joinToString(",") {
            it.first + ":" + it.second.size }
        return deduped(BrainWork.FILE, fileKey) {
        queued(BrainWork.FILE, onProgress) {
          val lastProgress = java.util.concurrent.atomic.AtomicLong(nowMs())
          val progressTap: ((String) -> Unit)? = onProgress?.let { orig ->
            { line: String -> lastProgress.set(nowMs()); orig(line) } }
          val partialTap: ((String) -> Unit)? = { text: String ->
            lastProgress.set(nowMs()); onPartial?.invoke(text) }
          withStatusTicker(BrainWork.FILE, onProgress,
              { lastProgress.get() }) {
            // 2.3.1: file sirf login lane (asal upload).
            autoLoop(BrainWork.FILE, partialTap, progressTap, goal = clean) { attempt, cb ->
                transport.chatWithFiles(attempt.provider, attempt.mode, clean, files, cb)
            }
          }
        }
        }
    }

    /**
     * Analyze ek hi baar — fail par wahi file dusre provider ko
     * dobara upload nahi (privacy G-9). File naam asal extension ke saath.
     */
    suspend fun analyze(fileName: String, bytes: ByteArray, question: String): BrainOutcome =
        queued(BrainWork.FILE, null) { analyzeQueued(fileName, bytes, question) }

    private suspend fun analyzeQueued(fileName: String, bytes: ByteArray, question: String): BrainOutcome {
        val first = awaitOutcome(BrainWork.FILE, "auto", "guest", null,
            BrainAuto.attemptTimeoutMs(BrainWork.FILE,
                timeoutOverrideMs ?: BrainAuto.totalBudgetMs(BrainWork.FILE))) { cb ->
            transport.analyze(fileName, bytes, question, cb)
        }
        return when (first) {
            is BrainOutcome.Success ->
                if (first.text.isNotBlank() || first.files.isNotEmpty()) first
                else BrainOutcome.Failure("empty",
                    BrainAuto.finalLine(BrainWork.FILE, "empty", ""))
            is BrainOutcome.Failure -> first.copy(
                line = BrainAuto.finalLine(BrainWork.FILE, first.code, first.wajah))
        }
    }

    /** Guest helper salah (selfHelp) — atke hue kaam ke liye. */
    /** AUTO -> session ho to login, warna guest (seedhe SDK kaamo ke liye). */
    private fun resolvedModeName(): String = when (mode()) {
        BrainMode.LOGIN -> "login"
        BrainMode.GUEST -> "guest"
        BrainMode.AUTO ->
            if (runCatching { loggedIn() }.getOrDefault(false)) "login" else "guest"
    }

    suspend fun selfHelp(
        goal: String,
        kind: BrainTrainPolicy.SelfHelpKind = BrainTrainPolicy.SelfHelpKind.BROWSER_STUCK,
        alreadyTried: Boolean = false
    ): BrainOutcome {
        if (!BrainTrainPolicy.selfHelpAllowed(kind, alreadyTried)) {
            return BrainOutcome.Failure("provider_unavailable",
                "Helper salah is haalat me nahi chalegi bhai — dusra rasta chalao.")
        }
        val cleanGoal = BrainTrainPolicy.redactForBrain(goal).text
        return awaitOutcome(BrainWork.CHAT, "gemini", "guest", null) { cb ->
            transport.selfHelp(cleanGoal, cb)
        }
    }

    suspend fun library(): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.FLOW -> "flow"
            else -> "gemini"
        }
        return awaitOutcome(BrainWork.CHAT, provider, resolvedModeName(), null) { cb ->
            transport.library(provider, resolvedModeName(), cb)
        }
    }

    suspend fun section(section: String): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.FLOW -> "flow"
            BrainLaneProvider.AI_MODE -> "aimode"
            else -> "gemini"
        }
        return awaitOutcome(BrainWork.CHAT, provider, resolvedModeName(), null) { cb ->
            transport.section(provider, resolvedModeName(), section, cb)
        }
    }

    suspend fun flowSettings(settings: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "flow", "login", null) { cb ->
            transport.flowSettings(settings, cb)
        }

    suspend fun command(command: String, confirmed: Boolean = false): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.command(command, confirmed, cb)
        }

    suspend fun control(action: String, params: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.control(action, params, cb)
        }

    suspend fun saveSettingProfile(profile: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.saveSettingProfile(profile, cb)
        }

    suspend fun settingProfiles(): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.settingProfiles(cb)
        }

    suspend fun applySettingProfile(name: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.applySettingProfile(name, cb)
        }

    /** Guide S6/G-1: profile naam pehle, prompt baad me. */
    suspend fun chatWithSettingProfile(profileName: String, prompt: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.chatWithSettingProfile(profileName,
                BrainTrainPolicy.redactForBrain(prompt).text, cb)
        }

    /** Guide S5/M-1: specific model/settings, strict unavailable sach. */
    suspend fun chatWithSettings(
        prompt: String, settings: Map<String, Any?>
    ): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.FLOW -> "flow"
            BrainLaneProvider.AI_MODE -> "aimode"
            else -> "gemini"
        }
        return awaitOutcome(BrainWork.CHAT, provider, resolvedModeName(), null) { cb ->
            transport.chatWithSettings(provider, resolvedModeName(),
                BrainTrainPolicy.redactForBrain(prompt).text, settings, cb)
        }
    }
}
