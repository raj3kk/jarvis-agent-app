package com.jarvis.autonomous.agent

/**
 * 2.3.2 bug 08:22: "Gemini API key AI Brain me pehle se hai
 * lekin Gemini bolti kahan hai."
 * Jad: Live toggle ka gate chat provider bhi dekhta tha —
 * provider BRAIN/GROQ chuna ho to saved Gemini key hote hue
 * bhi Live ON nahi hota tha, aur wajah jhoothi lagti thi
 * ("Gemini key save karo" jabki key hai hi).
 * Sach niyam: Live bolne wala rasta aur key padhne wala
 * rasta EK HI key use kare — prefs.apiKey (vault). Provider
 * chat ka chunav hai, Live ka gate nahi. Gate sirf: mic on
 * + key maujood (saved ya field me likhi jo Save par wahi
 * prefs me jayegi). Pure Kotlin.
 */
object LiveKey232 {

    enum class Gate { OK, NO_MIC, NO_KEY }

    fun gate(savedKey: String, fieldKey: String,
             micOn: Boolean): Gate = when {
        !micOn -> Gate.NO_MIC
        savedKey.isBlank() && fieldKey.isBlank() -> Gate.NO_KEY
        else -> Gate.OK
    }

    fun gateLine(gate: Gate): String = when (gate) {
        Gate.OK -> ""
        Gate.NO_MIC -> "Pehle mic on karo, phir Live on karo"
        Gate.NO_KEY ->
            // 2.4.2 P0: key khana ab pehli screen par hai
            // (AI Brain me bhi) — jagah sach bolo.
            "Live ke liye Gemini key chahiye bhai — pehli " +
                "screen ke 'Gemini API key yahan dalo' khane " +
                "me key dal ke Save karo, dalte hi wahi ek " +
                "key Live bolegi."
    }

    /** Save ke baad readback wahi key ho tabhi save sach. */
    fun saveOk(written: String, readback: String): Boolean =
        written.isBlank() || readback.trim() == written.trim()

    fun saveFailLine(): String =
        "Key save nahi ho payi bhai — surakshit vault me " +
            "likhna fail hua. Dobara Save dabao; bina save " +
            "Gemini Live nahi bolegi, fallback awaaz bolegi."
}
