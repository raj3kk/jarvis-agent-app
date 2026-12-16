package com.jarvis.autonomous.agent

/**
 * 2.0.9 J2 — reply catch/fetch jad fix (pure).
 *
 * Jad: provider ko send hota tha, reply browser par dikhta tha
 * (SDK onPartial har second fetch karke deta tha), par adapter
 * partial ko sirf UI ko bhej kar bhool jata tha. Final callback
 * timeout/error par aaye ya khaali aaye to pura reply gira
 * diya jata tha — "catch nahi karta kabhi-kabhi".
 *
 * Niyam: aakhri partial pakka jawab-jaisa ho to timeout/error/
 * khaali final par wahi result bane. Status-filler ("soch raha
 * hoon") jawab nahi banta.
 */
object BrainCatchPolicy {

    private val statusShabd = listOf(
        "soch raha", "soch rahi", "thinking", "loading",
        "jawab aa raha", "reply aa raha", "fetch", "rukho",
        "ruko", "intezaar", "wait", "generating", "ban raha"
    )

    /** Partial asal jawab hai ya sirf status-filler?
     *  2.1.0: status shabd wala asal jawab ("Ruko, train 5
     *  baje aayegi") gira nahi — status hisse hata kar asal
     *  content bache to catch. Chhota asal jawab bhi catch. */
    fun catchable(partial: String): Boolean {
        val t = partial.trim()
        if (t.length < 8) return false
        var bacha = t.lowercase()
        for (s in statusShabd) bacha = bacha.replace(s, " ")
        bacha = bacha.replace(
            Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        val shabd = bacha.split(Regex("\\s+")).filter { it.isNotBlank() }
        // Sirf filler bacha (hoon/hai/bhai jaisa) to jawab nahi.
        val filler = setOf("hoon", "hai", "bhai", "ho", "raha", "rahi")
        val asal = shabd.filter { it !in filler }
        if (asal.isEmpty()) return false
        val akshar = t.count { it.isLetter() }
        return akshar >= 8 && asal.joinToString("").length >= 6
    }

    /** Timeout/error/khaali par partial catch ho to Success banao. */
    fun catchOutcome(
        partial: String,
        provider: String,
        mode: String,
        code: String
    ): BrainOutcome.Success? =
        if (catchable(partial)) {
            BrainOutcome.Success(
                text = partial.trim(),
                provider = provider,
                mode = mode,
                state = "partial_catch_$code"
            )
        } else null
}
