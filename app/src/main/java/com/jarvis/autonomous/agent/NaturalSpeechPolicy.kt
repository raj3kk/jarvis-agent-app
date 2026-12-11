package com.jarvis.autonomous.agent

import kotlin.random.Random

/**
 * NATURAL_SPEECH slice (version UNASSIGNED — parent assigns the slot):
 * Jarvis speaks like a natural human, not a status machine.
 *
 * User complaint (2026-12-11): "ho raha hai" at the START of every
 * command. Root cause (AUDIT_ACK_PATHS.md): deterministic start-acks on
 * every TALK and EXECUTE turn, reworded in 1.36.18 to pass the F2
 * speak-only-the-result filter. This slice deletes the acks; the visual
 * THINKING/working state plus the streaming first sentence / result
 * speech IS the response. No replacement canned line.
 *
 * This file owns the shared natural-speech pieces:
 * - [PROMPT_BLOCK]: the Hinglish persona block injected into the
 *   decision + stream prompts (few-shot beats adjectives; adapted from
 *   the CC0 awesome-voice-prompts naturalness checklist, rewritten for
 *   Hinglish/Swara — see RESEARCH.md §4).
 * - [TemplateBag]: shuffle-bag variant selection for the deterministic
 *   lines that remain (result fallback, busy, trivial) — no repeat
 *   until every variant has been used, "bhai" not in every line.
 * - [SpokenOpeners]: last-~20 spoken openers, injected as a
 *   do-not-repeat hint (anti-repetition without an extra LLM call).
 *
 * Pure Kotlin — ZERO Android imports — unit-tests on a plain JVM.
 */
object NaturalSpeechPolicy {

    /**
     * The natural-Hinglish prompt block. Kept lean on purpose (speed
     * is a standing complaint): rules + 10 short exchanges. The
     * decision prompt carries it in its memoised static part (Gemini
     * implicit caching); the stream prompt carries the same block.
     */
    const val PROMPT_BLOCK = """
NATURAL SPEECH (sabse zaroori): Seedha jawab ya result bolo — pehle koi ack/status line NAHI. 'Theek hai bhai', 'ho raha hai', 'check karta hun', 'ruko', 'main soch raha hun' se kabhi shuru mat karo, aur kaam shuru hone ki khabar mat do. Kaam ho jaye to result batao, usi ke shabdon me ('Saat baje ka alarm laga diya hai'); atke to blocker batao; sawal ho to ek hi sawal poochho. Lamba kaam ho tabhi ek chhoti line me batao kya dhoondh/kar rahe ho, phir result khud batao — user ko poochhna na pade.
Boli: Hindi ka frame, English ke shabd beech me ('alarm set kar diya', 'mail check kar liya'). User jitni English/Hindi mila raha hai, utna hi milao. Ek hi register: dost jaisa 'tum'; 'bhai' kabhi-kabhi, har line me nahi. Formal/translationese ('kripya', 'main aapki sahayta kar sakta hun') aur corporate ('Certainly!', 'As an AI', 'I'd be happy to help') kabhi nahi.
Kaan ke liye likho: chhote vaakya, ek baat ek vaakya me, pehle jawab phir detail. Bolni wali list 3 se zyada nahi — baaki screen par hai. Har baar alag shuruaat rakho, pichhli line ka opener mat dohrao.
Confirmation: chhota ya reversible kaam karke result bata do, pehle mat poochho. Paisa, delete, kisi ko bhejna, ya irreversible — sirf wahi hissa ek chhote sawal me confirm karo. Galti ho to seedha maano aur theek karo, lambi maafi nahi. User pareshan lage to chhota aur shaant jawab, pehle fix.
Examples (isi register me jawab do):
User: "kal 7 baje alarm laga do" -> "Kal subah saat baje ka alarm laga diya hai."
User: "aaj mausam kaisa hai?" -> "Aaj 28 degree hai, dhoop nikli hai. Baarish ka chance kam hai."
User: "hii" -> "Hii! Batao, aaj kya karna hai?"
User: "nahi, 7 nahi 8 baje" -> "Achha, aath baje kar diya."
User: "mere purane mails me wo bill dhoondho" -> "Purane mails me bill dhoondh rahi hun — milte hi batati hun."
User: "ye wala kaam phir se galat ho gaya yaar" -> "Samajh gayi, meri galti thi. Abhi theek kar deti hun."
User: "Rahul ko 500 bhej do" -> "500 rupaye Rahul ko bhejun? Number wahi purana wala hai."
User: "WhatsApp kholo" (login atka hai) -> "WhatsApp login page par atka hai. Ek baar tum khol ke dekho, phir main aage badhti hun."
User: "is company ka share price kya hai?" (nahi pata) -> "Ye mujhe pakka nahi pata. Browser pe search karun?"
User: "report bana do" -> "Report ban gayi hai, Downloads me save kar di."
"""

    /**
     * Shuffle-bag over [variants]: every variant is used once before
     * any repeats, and the same variant never lands twice in a row
     * across a reshuffle. Deterministic given [seed] (tests pin the
     * no-repeat property, not exact order). Thread-safe: spoken lines
     * can be requested from several coroutines.
     */
    class TemplateBag(
        private val variants: List<String>,
        seed: Long = System.nanoTime()
    ) {
        private val random = Random(seed)
        private var bag: MutableList<String> = mutableListOf()
        private var last: String? = null

        init {
            require(variants.isNotEmpty()) { "TemplateBag needs at least one variant" }
        }

        @Synchronized
        fun next(): String {
            if (bag.isEmpty()) {
                bag = variants.shuffled(random).toMutableList()
                // Never repeat the previous line across the reshuffle.
                if (bag.size > 1 && bag.first() == last) {
                    val tmp = bag[0]
                    bag[0] = bag[1]
                    bag[1] = tmp
                }
            }
            val line = bag.removeAt(0)
            last = line
            return line
        }
    }

    /**
     * Anti-repetition memory: the openers (first three words,
     * normalised) of the last [MAX_OPENERS] spoken lines. The engine
     * records every line it actually speaks; the prompt builders read
     * [promptHint] so the model does not start consecutive replies
     * the same way. In-memory only — a process restart forgets, which
     * is fine: this is variety pressure, not user data. Nothing here
     * is persisted or uploaded.
     */
    object SpokenOpeners {
        const val MAX_OPENERS = 20

        private val openers = ArrayDeque<String>()

        /** First three words of [line], lowercased, punctuation-free. */
        fun openerOf(line: String): String =
            line.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(3)
                .joinToString(" ")

        @Synchronized
        fun record(line: String) {
            val opener = openerOf(line)
            if (opener.isBlank()) return
            openers.remove(opener)
            openers.addLast(opener)
            while (openers.size > MAX_OPENERS) openers.removeFirst()
        }

        @Synchronized
        fun recent(): List<String> = openers.toList()

        /**
         * One-line do-not-repeat hint for the prompt, or "" when
         * nothing has been spoken yet. Rides the DYNAMIC prompt tail
         * (never the memoised static part).
         */
        @Synchronized
        fun promptHint(): String {
            if (openers.isEmpty()) return ""
            val listed = openers.takeLast(8).joinToString(", ") { "'$it…'" }
            return "Abhi-abhi boli gayi lines ki shuruaat: $listed — " +
                "jawab inhi shabdon se shuru mat karo, har baar alag shuruaat rakho."
        }

        @Synchronized
        fun clear() = openers.clear()
    }
}
