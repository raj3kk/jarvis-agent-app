package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 2.0.5-PRO (vc170) — Brain SDK callback ko Jarvis ke suspend dhache me.
 * Transport alag hai taaki virtual test mock lane se asal chal sake;
 * phone par transport embedded SDK (BrainSdk) hai — koi alag app nahi.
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
    fun chatSimple(prompt: String, cb: BrainCallback) = chat("auto", "guest", prompt, cb)
    fun chatWithSettings(provider: String, mode: String, prompt: String,
        settings: Map<String, Any?>, cb: BrainCallback) = chat(provider, mode, prompt, cb)
    fun image(provider: String, mode: String, prompt: String, cb: BrainCallback)
    fun imageSimple(prompt: String, cb: BrainCallback) = image("gemini", "login", prompt, cb)
    fun imageWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) =
        image("flow", "login", prompt, cb)
    fun video(prompt: String, cb: BrainCallback)
    fun videoWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) =
        video(prompt, cb)
    fun decide(trigger: String, context: String, cb: BrainCallback)
    fun chatWithFiles(provider: String, mode: String, prompt: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback)
    fun chatWithFilesGuest(prompt: String, files: List<Pair<String, ByteArray>>, cb: BrainCallback)
    fun analyze(fileName: String, bytes: ByteArray, question: String, cb: BrainCallback) =
        chat("auto", "guest", question, cb)
    fun section(provider: String, mode: String, section: String, cb: BrainCallback) =
        chat(provider, mode, section, cb)
    fun flowSettings(settings: Map<String, Any?>, cb: BrainCallback) =
        chat("flow", "login", "flow settings", cb)
    fun library(provider: String, mode: String, cb: BrainCallback) =
        chat(provider, mode, "library", cb)
    fun selfHelp(goal: String, cb: BrainCallback) = chat("gemini", "guest", goal, cb)
    fun command(command: String, confirmed: Boolean, cb: BrainCallback) =
        chat("auto", "guest", command, cb)
    fun control(action: String, params: Map<String, Any?>, cb: BrainCallback) =
        chat("auto", "guest", action, cb)
    fun saveSettingProfile(profile: Map<String, Any?>, cb: BrainCallback) =
        chat("auto", "guest", "save profile", cb)
    fun settingProfiles(cb: BrainCallback) = chat("auto", "guest", "profiles", cb)
    fun applySettingProfile(name: String, cb: BrainCallback) =
        chat("auto", "guest", name, cb)
    fun chatWithSettingProfile(prompt: String, profileName: String, cb: BrainCallback) =
        chat("auto", "guest", prompt, cb)
}

sealed interface BrainOutcome {
    data class Success(
        val text: String,
        val files: List<BrainMedia> = emptyList(),
        val provider: String = "",
        val mode: String = "",
        val state: String = "",
        /** Andar kitne raste try hue — diag ke liye, user ko nahi dikhta. */
        val attempts: Int = 1
    ) : BrainOutcome

    data class Failure(
        val code: String,
        val line: String,
        val attempts: Int = 1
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
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private suspend fun awaitOutcome(
        work: BrainWork,
        provider: String,
        modeName: String,
        onPartial: ((String) -> Unit)?,
        attemptTimeoutMs: Long? = null,
        start: (BrainCallback) -> Unit
    ): BrainOutcome {
        val timeout = attemptTimeoutMs ?: timeoutOverrideMs ?: BrainRouting.timeoutMs(work)
        val outcome = withTimeoutOrNull(timeout) {
            suspendCancellableCoroutine<BrainOutcome> { cont ->
                val done = AtomicBoolean(false)
                fun finish(o: BrainOutcome) {
                    if (done.compareAndSet(false, true) && cont.isActive) cont.resume(o)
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
                                    )
                                )
                            )
                            "human_required" -> finish(
                                BrainOutcome.Failure(
                                    "human_required",
                                    BrainRouting.errorLine("human_required", parsed.text)
                                )
                            )
                            else -> finish(
                                BrainOutcome.Success(
                                    text = parsed.text,
                                    files = parsed.files,
                                    provider = provider,
                                    mode = modeName,
                                    state = parsed.state
                                )
                            )
                        }
                    }
                    override fun onPartial(text: String) {
                        runCatching { onPartial?.invoke(text) }
                    }
                    override fun onError(code: String, wajah: String) {
                        finish(BrainOutcome.Failure(
                            code.ifBlank { "failed" },
                            BrainRouting.errorLine(code, wajah)
                        ))
                    }
                    override fun onHumanRequired(wajah: String) {
                        finish(BrainOutcome.Failure(
                            "human_required",
                            BrainRouting.errorLine("human_required", wajah)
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
                        BrainRouting.errorLine("provider_unavailable", e.message ?: "")
                    ))
                }
            }
        }
        return outcome ?: BrainOutcome.Failure(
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
        startFor: (BrainAttempt, BrainCallback) -> Unit
    ): BrainOutcome {
        val budget = timeoutOverrideMs ?: BrainAuto.totalBudgetMs(work)
        val deadline = nowMs() + budget
        var remaining = BrainAuto.plan(
            work, choice(), mode(), runCatching { loggedIn() }.getOrDefault(false),
            health, nowMs()
        )
        var tried = 0
        var lastFailure: BrainOutcome.Failure? = null
        var previous: BrainAttempt? = null
        while (remaining.isNotEmpty()) {
            val attempt = remaining.first()
            remaining = remaining.drop(1)
            // Video retry sirf lane_busy par; wahi rasta dobara warna nahi
            if (attempt == previous && lastFailure?.code != "lane_busy") continue
            val remainingMs = deadline - nowMs()
            if (tried > 0 && remainingMs <= 0) break
            val timeout = BrainAuto.attemptTimeoutMs(
                work, remainingMs.coerceAtLeast(1L), lastAttempt = remaining.isEmpty()
            )
            tried++
            previous = attempt
            val outcome = awaitOutcome(
                work, attempt.provider, attempt.mode, onPartial, timeout
            ) { cb -> startFor(attempt, cb) }
            when (outcome) {
                is BrainOutcome.Success -> {
                    if (outcome.text.isNotBlank() || outcome.files.isNotEmpty()) {
                        health.record(attempt, null, nowMs())
                        runCatching { onHealthChanged(health) }
                        return outcome.copy(attempts = tried)
                    }
                    // Khaali jawab = fail, agla rasta khud
                    health.record(attempt, "empty", nowMs())
                    runCatching { onHealthChanged(health) }
                    lastFailure = BrainOutcome.Failure(
                        "empty", BrainAuto.finalLine(work, "empty", ""), tried
                    )
                    remaining = BrainAuto.reorderAfter(remaining, attempt, "empty")
                }
                is BrainOutcome.Failure -> {
                    health.record(attempt, outcome.code, nowMs())
                    runCatching { onHealthChanged(health) }
                    lastFailure = outcome.copy(
                        line = BrainAuto.finalLine(work, outcome.code, ""),
                        attempts = tried
                    )
                    if (outcome.code == "kill_switch") break
                    remaining = BrainAuto.reorderAfter(remaining, attempt, outcome.code)
                }
            }
        }
        return lastFailure ?: BrainOutcome.Failure(
            "provider_unavailable",
            BrainAuto.finalLine(work, "provider_unavailable", ""), tried
        )
    }

    /** Chat/research/longterm/website/code/details/image/video/live-info — Auto. */
    suspend fun run(
        work: BrainWork,
        prompt: String,
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome {
        val fullPrompt = BrainRouting.promptPrefix(work) + prompt
        return autoLoop(work, onPartial) { attempt, cb ->
            when (work) {
                BrainWork.IMAGE ->
                    transport.image(attempt.provider, attempt.mode, fullPrompt, cb)
                BrainWork.VIDEO -> transport.videoWithSettings(
                    fullPrompt,
                    mapOf("flow_settings" to mapOf(
                        "ratio" to "9:16", "count" to "x1", "model" to "Veo 3.1 Lite"
                    )),
                    cb
                )
                else -> transport.chat(attempt.provider, attempt.mode, fullPrompt, cb)
            }
        }
    }

    /** Brain.decide pehle; fail par Auto chat backup khud. */
    suspend fun decide(trigger: String, context: String): BrainOutcome {
        val first = awaitOutcome(BrainWork.DECIDE, "auto", "guest", null,
            BrainAuto.attemptTimeoutMs(BrainWork.DECIDE,
                timeoutOverrideMs ?: BrainAuto.totalBudgetMs(BrainWork.DECIDE))) { cb ->
            transport.decide(trigger, context, cb)
        }
        if (first is BrainOutcome.Success && first.text.isNotBlank()) return first
        if (first is BrainOutcome.Failure && first.code == "kill_switch") {
            return first.copy(line = BrainAuto.finalLine(BrainWork.DECIDE, first.code, ""))
        }
        return run(BrainWork.DECIDE, "Trigger: $trigger\nContext: $context\n" +
            "Faisla JSON dhache me do.")
    }

    /** File sawal Auto: AI Mode guest pehle, fail par login raste khud. */
    suspend fun fileChat(
        prompt: String,
        files: List<Pair<String, ByteArray>>,
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome = autoLoop(BrainWork.FILE, onPartial) { attempt, cb ->
        if (attempt.provider == "aimode" && attempt.mode == "guest") {
            transport.chatWithFilesGuest(prompt, files, cb)
        } else {
            transport.chatWithFiles(attempt.provider, attempt.mode, prompt, files, cb)
        }
    }

    /** Analyze pehle; fail par file Auto raste khud. */
    suspend fun analyze(fileName: String, bytes: ByteArray, question: String): BrainOutcome {
        val first = awaitOutcome(BrainWork.FILE, "auto", "guest", null,
            BrainAuto.attemptTimeoutMs(BrainWork.FILE,
                timeoutOverrideMs ?: BrainAuto.totalBudgetMs(BrainWork.FILE))) { cb ->
            transport.analyze(fileName, bytes, question, cb)
        }
        if (first is BrainOutcome.Success && first.text.isNotBlank()) return first
        if (first is BrainOutcome.Failure && first.code == "kill_switch") {
            return first.copy(line = BrainAuto.finalLine(BrainWork.FILE, first.code, ""))
        }
        return fileChat(question, listOf(fileName to bytes))
    }

    /** Guest helper salah (selfHelp) — atke hue kaam ke liye. */
    /** AUTO -> session ho to login, warna guest (seedhe SDK kaamo ke liye). */
    private fun resolvedModeName(): String = when (mode()) {
        BrainMode.LOGIN -> "login"
        BrainMode.GUEST -> "guest"
        BrainMode.AUTO ->
            if (runCatching { loggedIn() }.getOrDefault(false)) "login" else "guest"
    }

    suspend fun selfHelp(goal: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "gemini", "guest", null) { cb ->
            transport.selfHelp(goal, cb)
        }

    suspend fun library(): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "ChatGPT"
            BrainLaneProvider.FLOW -> "Flow"
            else -> "Gemini"
        }
        return awaitOutcome(BrainWork.CHAT, provider, resolvedModeName(), null) { cb ->
            transport.library(provider, resolvedModeName(), cb)
        }
    }

    suspend fun section(section: String): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "ChatGPT"
            BrainLaneProvider.FLOW -> "Flow"
            BrainLaneProvider.AI_MODE -> "AI Mode"
            else -> "Gemini"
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

    suspend fun chatWithSettingProfile(prompt: String, profileName: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", resolvedModeName(), null) { cb ->
            transport.chatWithSettingProfile(prompt, profileName, cb)
        }
}
