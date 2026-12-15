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
        val state: String = ""
    ) : BrainOutcome

    data class Failure(val code: String, val line: String) : BrainOutcome
}

class BrainAdapter(
    private val transport: BrainTransport,
    private val choice: () -> BrainLaneProvider,
    private val mode: () -> BrainMode,
    private val timeoutOverrideMs: Long? = null
) {
    private suspend fun awaitOutcome(
        work: BrainWork,
        provider: String,
        modeName: String,
        onPartial: ((String) -> Unit)?,
        start: (BrainCallback) -> Unit
    ): BrainOutcome {
        val timeout = timeoutOverrideMs ?: BrainRouting.timeoutMs(work)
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

    /** Chat/research/longterm/website/code/details/image/video/live-info ek rasta. */
    suspend fun run(
        work: BrainWork,
        prompt: String,
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome {
        val ch = choice()
        val md = mode()
        BrainRouting.preCheck(work, ch, md)?.let {
            return BrainOutcome.Failure("human_required", it)
        }
        val provider = BrainRouting.sdkProvider(work, ch)
        val modeName = BrainRouting.sdkMode(work, ch, md)
        val fullPrompt = BrainRouting.promptPrefix(work) + prompt
        return awaitOutcome(work, provider, modeName, onPartial) { cb ->
            when (work) {
                BrainWork.IMAGE -> transport.image(provider, modeName, fullPrompt, cb)
                BrainWork.VIDEO -> transport.videoWithSettings(
                    fullPrompt,
                    mapOf("flow_settings" to mapOf(
                        "ratio" to "9:16", "count" to "x1", "model" to "Veo 3.1 Lite"
                    )),
                    cb
                )
                BrainWork.DECIDE, BrainWork.EXECUTOR ->
                    transport.chat(provider, modeName, fullPrompt, cb)
                else -> transport.chat(provider, modeName, fullPrompt, cb)
            }
        }
    }

    /** Brain.decide — faisla JSON dhache me text bankar aata hai. */
    suspend fun decide(trigger: String, context: String): BrainOutcome =
        awaitOutcome(BrainWork.DECIDE, "auto", mode().sdkName, null) { cb ->
            transport.decide(trigger, context, cb)
        }

    /** File sawal: guest = AI Mode guest, login = chuna provider login. */
    suspend fun fileChat(
        prompt: String,
        files: List<Pair<String, ByteArray>>,
        onPartial: ((String) -> Unit)? = null
    ): BrainOutcome {
        val ch = choice()
        val md = mode()
        return if (md == BrainMode.GUEST) {
            awaitOutcome(BrainWork.FILE, "aimode", "guest", onPartial) { cb ->
                transport.chatWithFilesGuest(prompt, files, cb)
            }
        } else {
            val provider = BrainRouting.sdkProvider(BrainWork.FILE, ch)
            awaitOutcome(BrainWork.FILE, provider, "login", onPartial) { cb ->
                transport.chatWithFiles(provider, "login", prompt, files, cb)
            }
        }
    }

    suspend fun analyze(fileName: String, bytes: ByteArray, question: String): BrainOutcome =
        awaitOutcome(BrainWork.FILE, "auto", mode().sdkName, null) { cb ->
            transport.analyze(fileName, bytes, question, cb)
        }

    /** Guest helper salah (selfHelp) — atke hue kaam ke liye. */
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
        return awaitOutcome(BrainWork.CHAT, provider, mode().sdkName, null) { cb ->
            transport.library(provider, mode().sdkName, cb)
        }
    }

    suspend fun section(section: String): BrainOutcome {
        val provider = when (choice()) {
            BrainLaneProvider.CHATGPT -> "ChatGPT"
            BrainLaneProvider.FLOW -> "Flow"
            BrainLaneProvider.AI_MODE -> "AI Mode"
            else -> "Gemini"
        }
        return awaitOutcome(BrainWork.CHAT, provider, mode().sdkName, null) { cb ->
            transport.section(provider, mode().sdkName, section, cb)
        }
    }

    suspend fun flowSettings(settings: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "flow", "login", null) { cb ->
            transport.flowSettings(settings, cb)
        }

    suspend fun command(command: String, confirmed: Boolean = false): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.command(command, confirmed, cb)
        }

    suspend fun control(action: String, params: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.control(action, params, cb)
        }

    suspend fun saveSettingProfile(profile: Map<String, Any?>): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.saveSettingProfile(profile, cb)
        }

    suspend fun settingProfiles(): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.settingProfiles(cb)
        }

    suspend fun applySettingProfile(name: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.applySettingProfile(name, cb)
        }

    suspend fun chatWithSettingProfile(prompt: String, profileName: String): BrainOutcome =
        awaitOutcome(BrainWork.CHAT, "auto", mode().sdkName, null) { cb ->
            transport.chatWithSettingProfile(prompt, profileName, cb)
        }
}
