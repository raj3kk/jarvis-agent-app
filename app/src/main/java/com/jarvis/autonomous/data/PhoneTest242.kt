package com.jarvis.autonomous.data

import android.content.Context

/**
 * 2.4.2 P1 — phone-test checklist Jarvis ke andar.
 *
 * Sach niyam: tick sirf asal saboot par. Khud-tick tabhi jab
 * asal caller [signal] bheje (login verify record, SDK asal
 * jawab, HUD asal draw, video asal gallery file, screen asal
 * khuli, key dala+Gemini boli, Live awaaz, STOP ruka).
 * Signal bina tick kabhi nahi; ajnabi signal id ignore.
 * Haath-tick user khud kare, nishan alag — copy hisaab me
 * saaf dikhega kaun sa tick kis saboot se hua.
 *
 * 1-6 pehle se phone par hua record hai (2026-12-20 list,
 * 5-6 fail sabit bhi hua hi hai — test hua, pass nahi).
 * Wo store me nahi, [Item.pehleHua] se hamesha hua dikhta
 * hai; haath se untick nahi hota (record jhooth nahi hoga).
 *
 * Tick store alag SharedPreferences file "phone_test_242" —
 * restart/install OVER par bacha rahega. Isme sirf number,
 * signal naam aur samay hai; key/OTP/personal kabhi nahi.
 *
 * Dusri team (P0) ka contract — signal tabhi bhejo jab baat
 * asal sach ho:
 * - "key_dala": maujooda caller (GeminiKeyCard242, MainActivity
 *   settings save) key save+readback sach par bhejta hai,
 *   Gemini boli se PEHLE. Isliye item 30 ka naam sirf "key
 *   dala save hua" hai — boli ka saboot live_awaaz/
 *   achernar_awaaz alag hai. Naam bada, saboot chhota =
 *   jhootha tick, isliye naam saboot jitna hi.
 * - "live_awaaz": Live se asal awaaz aayi (item 12).
 * - "achernar_awaaz": awaaz Achernar voice me aayi (item 31),
 *   live_awaaz se alag saboot hai, alag bhejo.
 * - Item 29 (key khana dikha) sirf haath-tick: khana
 *   dikhna phone-test pass ka saboot nahi, signal nahi.
 * - "stop_ruka": STOP par kaam asal ruka (item 16).
 */
object PhoneTest242 {

    const val PREFS_NAME = "phone_test_242"

    data class Item(
        val number: Int,
        val naam: String,
        /** Asal signal id jo is item ko khud-tick kare; null =
         *  sirf haath-tick (app khud saboot nahi jaan sakta). */
        val signalId: String? = null,
        /** 1-6: pehle se phone par hua record. */
        val pehleHua: Boolean = false
    )

    /** Ek item ka tick saboot — khud aur haath alag. */
    data class TickState(
        val autoSignal: String? = null,
        val haath: Boolean = false
    )

    enum class Nishan { PEHLE_HUA, KHUD, HAATH, KHUD_HAATH, BAKI }

    val items: List<Item> = listOf(
        // 1-6: phone par hua (2026-12-20 list se, naam wahi).
        Item(1, "1.66.0 superpowers install + SP9 pass (2026-12-11)",
            pehleHua = true),
        Item(2, "1.77.0 first-run + self-update phone confirmed (2026-12-11)",
            pehleHua = true),
        Item(3, "2.0.1 install hua, bug report aaya (timeout/tap/speak/mic)",
            pehleHua = true),
        Item(4, "Guest chat/image jawab aaya (19 Dec log)",
            pehleHua = true),
        Item(5, "Video login par atka — fail sabit (19 Dec log)",
            pehleHua = true),
        Item(6, "Message aata hai awaaz nahi — fail sabit (20 Dec)",
            pehleHua = true),
        // 7-28: bacha (2026-12-20 list se, naam wahi).
        Item(7, "Login teeno tick — Gemini/Flow/ChatGPT ek-ek",
            signalId = "login_teeno"),
        Item(8, "Signin band-dobara, lane zinda; restart session bacha"),
        Item(9, "Key sach line — key hai to Live bole"),
        Item(10, "Ek browser tab-switch, ek login sab tab me"),
        Item(11, "Captcha saamne aaye, solve par wahi kaam retry"),
        Item(12, "Live default zinda, Achernar awaaz",
            signalId = "live_awaaz"),
        Item(13, "Message aaya awaaz aayi (shown = spoken)"),
        Item(14, "Bola to browser search nahi khula, jawab SDK se"),
        Item(15, "Bolte hue command — Live haath app khole, tap/swipe"),
        Item(16, "STOP turant ruke", signalId = "stop_ruka"),
        Item(17, "Video sach line ya asal video bane",
            signalId = "video_bana"),
        Item(18, "File asal jawab, page ka kachra nahi"),
        Item(19, "SDK asal test button jawab de",
            signalId = "sdk_jawab"),
        Item(20, "HUD draw screen kisi app ke upar, haath-draw",
            signalId = "hud_draw"),
        Item(21, "Game khele, dusre round park na ho"),
        Item(22, "YouTube live + audience chat (token setup ke baad)"),
        Item(23, "Section purani baat yaad rakhe"),
        Item(24, "Long kaam checkpoint, restart par wahi se chale"),
        Item(25, "Idle battery/heat normal, fetch zero"),
        Item(26, "Memory dekhna/mitana, export"),
        Item(27, "Paise/send/delete confirm + STOP"),
        Item(28, "Update install OVER, data bache"),
        // 29-34: 2.4.2 naye check.
        Item(29, "Key khana dikha (pehli screen/settings)"),
        Item(30, "Key dala save hua (boli ka tick item 12/31)",
            signalId = "key_dala"),
        Item(31, "Achernar awaaz aayi", signalId = "achernar_awaaz"),
        Item(32, "Checklist screen khuli", signalId = "checklist_khuli"),
        Item(33, "Haath tick hua", signalId = "haath_tick"),
        // 34 ka saboot app khud nahi jaan sakta (hisaab Muse
        // tak sahi pahuncha ya nahi) — sirf haath-tick, sach.
        Item(34, "Copy hisaab sahi (Muse ko bheja)")
    )

    /** Signal id se item; ajnabi id par null (tick nahi). Pure. */
    fun itemForSignal(id: String): Item? =
        items.firstOrNull { it.signalId == id }

    /** Item + saboot se nishan. Pure. */
    fun nishan(item: Item, state: TickState?): Nishan = when {
        item.pehleHua -> Nishan.PEHLE_HUA
        state?.autoSignal != null && state.haath -> Nishan.KHUD_HAATH
        state?.autoSignal != null -> Nishan.KHUD
        state?.haath == true -> Nishan.HAATH
        else -> Nishan.BAKI
    }

    fun hua(item: Item, state: TickState?): Boolean =
        nishan(item, state) != Nishan.BAKI

    // ---- Store encode/decode (pure, test ke liye alag) ----

    /** "signalId|atMs" — sirf naam+samay, aur kuch nahi. */
    fun encodeAuto(signalId: String, atMs: Long): String =
        "$signalId|$atMs"

    /** Raw store value se signal naam; galat/ajnabi par null,
     *  taaki purana ya haath ka likha jhootha tick na bane. */
    fun decodeAuto(raw: String?): String? {
        val id = raw?.substringBefore("|")?.trim().orEmpty()
        return if (id.isNotEmpty() && itemForSignal(id) != null) id
        else null
    }

    fun encodeHaath(atMs: Long): String = "1|$atMs"

    fun decodeHaath(raw: String?): Boolean =
        raw?.substringBefore("|")?.trim() == "1"

    // ---- Asal store (SharedPreferences, alag file) ----

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(
            PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Asal signal par khud-tick. Caller sach ki zimmedari leta
     * hai (upar contract). Ajnabi id par false, tick nahi.
     * Pehle se tick ho to saboot purana hi rahega (pehla sach).
     */
    fun signal(context: Context, id: String): Boolean {
        val item = itemForSignal(id) ?: return false
        if (item.pehleHua) return false
        val p = prefs(context)
        val key = "auto_${item.number}"
        if (decodeAuto(p.getString(key, null)) == null) {
            p.edit().putString(
                key, encodeAuto(id, System.currentTimeMillis()))
                .apply()
        }
        return true
    }

    /** Haath tick/untick. Untick sirf haath saboot hatata hai;
     *  khud-tick (asal signal) haath se mit-ta nahi. */
    fun haathTick(context: Context, number: Int, tick: Boolean) {
        val item = items.firstOrNull { it.number == number } ?: return
        if (item.pehleHua) return
        val p = prefs(context)
        val key = "haath_${item.number}"
        if (tick) {
            p.edit().putString(
                key, encodeHaath(System.currentTimeMillis())).apply()
            // Haath tick asal hua — item 33 ka saboot yahi hai.
            if (number != 33) signal(context, "haath_tick")
        } else {
            p.edit().remove(key).apply()
        }
    }

    /** Saare item ke tick saboot store se. */
    fun states(context: Context): Map<Int, TickState> {
        val p = prefs(context)
        return items.associate { item ->
            item.number to TickState(
                autoSignal = decodeAuto(
                    p.getString("auto_${item.number}", null)),
                haath = decodeHaath(
                    p.getString("haath_${item.number}", null)))
        }
    }

    // ---- Copy hisaab (pure) ----

    private fun nishanShabd(item: Item, state: TickState?): String =
        when (nishan(item, state)) {
            Nishan.PEHLE_HUA -> "pehle se hua"
            Nishan.KHUD -> "khud tick (${state?.autoSignal})"
            Nishan.HAATH -> "haath tick"
            Nishan.KHUD_HAATH ->
                "khud tick (${state?.autoSignal}) + haath tick"
            Nishan.BAKI -> "bacha"
        }

    /**
     * Pura tick hisaab copy/share ke liye. Sirf version,
     * tareekh, number-naam-nishan — key/OTP/personal detail
     * isme aa hi nahi sakti (input me hai hi nahi).
     */
    fun copyText(
        version: String,
        date: String,
        states: Map<Int, TickState>
    ): String {
        val huaItems = items.filter { hua(it, states[it.number]) }
        val bakiItems = items.filter { !hua(it, states[it.number]) }
        return buildString {
            appendLine("Jarvis Phone Test Hisaab")
            appendLine("Version: $version")
            appendLine("Tareekh: $date")
            appendLine("Hua: ${huaItems.size}/${items.size}, " +
                "Bacha: ${bakiItems.size}")
            appendLine()
            appendLine("HUA:")
            if (huaItems.isEmpty()) appendLine("- (kuch nahi)")
            huaItems.forEach { item ->
                appendLine("${item.number}. [x] ${item.naam} " +
                    "(${nishanShabd(item, states[item.number])})")
            }
            appendLine()
            appendLine("BACHA:")
            if (bakiItems.isEmpty()) appendLine("- (kuch nahi)")
            bakiItems.forEach { item ->
                appendLine("${item.number}. [ ] ${item.naam}")
            }
        }.trimEnd()
    }
}
