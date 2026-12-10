package com.jarvis.autonomous.call

import android.content.Context
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.voice.VoiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 1.64.0 (call receive — Mika route): the conversation that runs
 * on a Jarvis-answered call.
 *
 * SAFETY (by construction, not by policy text):
 * - Caller turns NEVER enter JarvisAgentEngine.handleUserCommand /
 *   the agent executor. They are answered through
 *   LlmClient.streamChatReply (prose-only, Gemini, sentence
 *   streaming) with a call-scoped, answer-only prompt. The caller
 *   can never trigger a tool, a call, a payment, a setting change
 *   or a message — there is no tool surface on this path at all.
 * - The AI discloses itself FIRST on every answered call, before
 *   any other speech ([greet]).
 * - History is call-scoped and in-memory only (max 10 turns);
 *   [clear] drops it on hangup. Nothing about the call is
 *   persisted except the metadata-only call log (as before).
 * - Replies are short Hinglish, spoken sentence-by-sentence
 *   through VoiceManager (Swara) — the PCM is tapped into the
 *   cellular uplink by CallAudioSession, and also plays on the
 *   phone speaker so the user can follow the conversation.
 */
class CallConversation(
    context: Context,
    private val prefs: JarvisPreferences
) {
    private val appContext = context.applicationContext
    private val llm = LlmClient(prefs)
    // No wake-word wiring on this path: the call session never
    // listens for a wake word (the caller is not the user).
    private val voice = VoiceManager(appContext, prefs, onWakeCommandDetected = { })

    /** (caller text, Jarvis reply) — in-memory only, max 10. */
    private val history = ArrayList<Pair<String, String>>()

    private var greeted = false

    companion object {
        const val DISCLOSURE =
            "Namaste, main Jarvis hoon — Priyadarshi ka AI assistant. " +
                "Ye call par main unki taraf se baat kar raha hoon. " +
                "Aap apni baat bol sakte hain."

        private const val MAX_TURNS = 10

        private fun callPrompt(history: List<Pair<String, String>>, callerText: String): String {
            val sb = StringBuilder()
            sb.append(
                "Tum Jarvis ho — ek AI assistant jo Priyadarshi ki taraf se " +
                    "ek phone call par baat kar raha hai. Caller ek aam insaan hai. " +
                    "Niyam: sirf sawaal ka jawaab do, chhota aur saaf (1-2 vaaky, Hinglish). " +
                    "Koi action mat lo, koi call/message/payment/setting mat karo, " +
                    "koi personal jaankari (number, address, OTP, password) mat maango " +
                    "aur mat do. Agar caller kuch aisa maange jo tum nahi kar sakte, " +
                    "to seedha batao ki Priyadarshi se poochh kar batayenge aur unka " +
                    "message le lo. Caller ko 'sir/madam' mat kaho; seedha, izzat se baat karo.\n"
            )
            for ((q, a) in history) {
                sb.append("Caller: ").append(q).append("\n")
                sb.append("Jarvis: ").append(a).append("\n")
            }
            sb.append("Caller: ").append(callerText).append("\nJarvis:")
            return sb.toString()
        }
    }

    /** The disclosure greeting — spoken FIRST on every answered call. */
    suspend fun greet(): Boolean {
        if (greeted) return true
        greeted = true
        JarvisStateRepository.updateCallState { it.copy(lastReplyText = DISCLOSURE) }
        return runCatching { voice.speakAndWait(DISCLOSURE) }.getOrDefault(false)
    }

    /** One caller utterance -> answer it out loud to the caller. */
    suspend fun onCallerText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        JarvisStateRepository.updateCallState { it.copy(lastCallerText = trimmed) }
        val reply = runCatching {
            withContext(Dispatchers.IO) {
                llm.streamChatReply(
                    prompt = callPrompt(history, trimmed),
                    deadlineMs = 20_000L,
                    onSentence = { sentence ->
                        JarvisStateRepository.updateCallState {
                            it.copy(lastReplyText = sentence)
                        }
                        runCatching { voice.speakAndWait(sentence) }
                    }
                )
            }
        }.getOrNull()?.trim().orEmpty()
        if (reply.isNotBlank()) {
            history.add(trimmed to reply)
            if (history.size > MAX_TURNS) history.removeAt(0)
        } else {
            // LLM failed — say so honestly instead of silence.
            val fallback = "Maaf kijiye, main samajh nahi paya — kripya dobara boliye."
            JarvisStateRepository.updateCallState { it.copy(lastReplyText = fallback) }
            runCatching { voice.speakAndWait(fallback) }
        }
    }

    /** The user typed a reply in the Calls tab — speak it to the caller. */
    suspend fun relayUserText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        JarvisStateRepository.updateCallState { it.copy(lastReplyText = trimmed) }
        return runCatching { voice.speakAndWait(trimmed) }.getOrDefault(false)
    }

    /** Drop the call-scoped history (hangup). */
    fun clear() {
        history.clear()
        greeted = false
    }
}
