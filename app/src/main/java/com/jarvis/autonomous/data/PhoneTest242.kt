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
 *
 * 2.4.3 L3: purane check alag item bane — 2.3.5 ke 16
 * numbered check (item 35-52; #2 login teen alag tick
 * 36-38, signal login_gemini/login_flow/login_chatgpt)
 * + 2.3.6 ke 37 (item 53-89; gin-ti vidhi
 * work/243/CHECKLIST_16_37_SOOCHI.md). Naye number
 * aakhir me hi — purane auto_N/haath_N store tick naye
 * item par jhooth nahi bante. 2.4.4: item 7 purana ghula
 * login_teeno signal BAND (signalId null, sirf haath
 * tick) — purana auto_7 store tick decode par reject
 * hoga, ghula tick sach nahi bachega; login saboot
 * 36-38 alag record tick hai (naam saboot jitna).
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
        // 2.4.4: ghula login_teeno signal band — sirf
        // haath tick, asal saboot 36-38 alag record tick.
        Item(7, "Login teeno purana ghula tick band (asal alag 36-38)"),
        Item(8, "Signin band-dobara, lane zinda; restart session bacha"),
        Item(9, "Key sach line — key hai to Live bole"),
        Item(10, "Ek browser tab-switch, ek login sab tab me"),
        Item(11, "Captcha saamne aaye, solve par wahi kaam retry"),
        // 2.4.4 G2 naam=saboot mel: live_awaaz kisi bhi
        // Live awaaz ka saboot hai, Achernar ka nahi —
        // Achernar saboot item31 achernar_awaaz alag.
        Item(12, "Live awaaz aayi (Achernar saboot item 31 alag)",
            signalId = "live_awaaz"),
        Item(13, "Message aaya awaaz aayi (shown = spoken)"),
        Item(14, "Bola to browser search nahi khula, jawab SDK se"),
        Item(15, "Bolte hue command — Live haath app khole, tap/swipe"),
        Item(16, "STOP turant ruke", signalId = "stop_ruka"),
        Item(17, "Video asal file gallery me gayi (0-byte nahi)",
            signalId = "video_bana"),
        Item(18, "File asal jawab, page ka kachra nahi"),
        Item(19, "SDK asal test button jawab de",
            signalId = "sdk_jawab"),
        Item(20, "HUD draw canvas shape + container dikha (window phone par dekhna)",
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
        Item(34, "Copy hisaab sahi (Muse ko bheja)"),
        // 35-52: 2.3.5 ke 16 numbered check alag item
        // (#2 login teen alag 36-38 — kul 18 tick-item).
        Item(35, "2.3.5#1 Login-1 Google page secure-block ya asal login, SIGNIN_PROBE log"),
        Item(36, "2.3.5#2 Login Gemini verify record tick (session zinda saboot nahi)",
            signalId = "login_gemini"),
        Item(37, "2.3.5#2 Login Flow verify record tick (session zinda saboot nahi)",
            signalId = "login_flow"),
        Item(38, "2.3.5#2 Login ChatGPT verify record tick (session zinda saboot nahi)",
            signalId = "login_chatgpt"),
        Item(39, "2.3.5#3 Login-5 band-dobara lane zinda"),
        Item(40, "2.3.5#4 Login-6 restart session bacha + Login-7 key sach line"),
        Item(41, "2.3.5#5 Live haath sach — Live me app kholo asal khule"),
        Item(42, "2.3.5#6 Turant tap — button dabao tap lage, samay naapo"),
        Item(43, "2.3.5#7 Canvas tap + swipe game screen par"),
        Item(44, "2.3.5#8 Game loop turn-based 10 kadam, STOP beech me turant"),
        Item(45, "2.3.5#9 Paisa gate game kharid button par confirm"),
        Item(46, "2.3.5#10 YouTube confirm gate Cancel=kuch nahi, Haan+consent=live, voice STOP band"),
        Item(47, "2.3.5#11 Ek browser login session lane me wahi, test popup tab me"),
        Item(48, "2.3.5#12 Achernar awaaz sach (2.3.5)"),
        Item(49, "2.3.5#13 Video sach line Flow login bina, Flow tick baad asal video"),
        Item(50, "2.3.5#14 File asal jawab, Skip to main content kachra nahi"),
        Item(51, "2.3.5#15 Message aaya awaaz aayi shown=spoken (2.3.5)"),
        Item(52, "2.3.5#16 Bola search nahi khula SDK jawab, aaj ki khabar par live research"),
        // 53-89: 2.3.6 ke 37 (L1 53-63, L2 64-71,
        // L3 72-82, L4 83-89) — sirf haath-tick, app
        // khud saboot nahi jaan sakta, khud-tick jhooth
        // nahi banega.
        Item(53, "2.3.6 L1 setup sach"),
        Item(54, "2.3.6 L1 GCP connect token na dikhe"),
        Item(55, "2.3.6 L1 chatId auto"),
        Item(56, "2.3.6 L1 chat padha"),
        Item(57, "2.3.6 L1 chat likha"),
        Item(58, "2.3.6 L1 broadcast Cancel=kuch nahi"),
        Item(59, "2.3.6 L1 broadcast do gate"),
        Item(60, "2.3.6 L1 Gemini awaaz echo"),
        Item(61, "2.3.6 L1 token expire"),
        Item(62, "2.3.6 L1 disconnect"),
        Item(63, "2.3.6 L1 privacy pause"),
        Item(64, "2.3.6 L2 do ungli multi-touch"),
        Item(65, "2.3.6 L2 joystick reactive atke nahi"),
        Item(66, "2.3.6 L2 frame verify"),
        Item(67, "2.3.6 L2 STOP turant (2.3.6)"),
        Item(68, "2.3.6 L2 paisa gate tap"),
        Item(69, "2.3.6 L2 paisa gate swipe"),
        Item(70, "2.3.6 L2 paisa gate multi"),
        Item(71, "2.3.6 L2 reflex sach seema"),
        Item(72, "2.3.6 L3 ek strip"),
        Item(73, "2.3.6 L3 login ek jagah"),
        Item(74, "2.3.6 L3 guest alag"),
        Item(75, "2.3.6 L3 lane band nahi marti"),
        Item(76, "2.3.6 L3 controls sahi tab"),
        Item(77, "2.3.6 L3 signin zinda"),
        Item(78, "2.3.6 L3 captcha zinda visible khud solve"),
        Item(79, "2.3.6 L3 cookie sach"),
        Item(80, "2.3.6 L3 JobEngine fallback"),
        Item(81, "2.3.6 L3 HUD mini sach"),
        Item(82, "2.3.6 L3 restart session (2.3.6)"),
        Item(83, "2.3.6 L4 yaad naksha MemoryMap"),
        Item(84, "2.3.6 L4 ApprovalCard paisa"),
        Item(85, "2.3.6 L4 ApprovalCard send"),
        Item(86, "2.3.6 L4 ApprovalCard expire"),
        Item(87, "2.3.6 L4 YouTube card"),
        Item(88, "2.3.6 L4 run-history RUNNING dikhe"),
        Item(89, "2.3.6 L4 run-history history dikhe"),
    )

    /**
     * 2.4.3 L3: login provider naam se alag signal —
     * Gemini/Flow/ChatGPT ek-ek tick, ek ghula tick nahi.
     * Ajnabi naam par null (tick nahi). Pure.
     */
    fun loginSignal(provider: String): String? = when (provider) {
        "Gemini" -> "login_gemini"
        "Flow" -> "login_flow"
        "ChatGPT" -> "login_chatgpt"
        else -> null
    }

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

    /**
     * Raw store value se signal naam; galat/ajnabi par
     * null. 2.4.4 P13: signal usi item ka hona chahiye
     * — dusre item ka valid signal is khane me tick
     * nahi banega (cross-item band). Bina-itemNumber
     * wala purana roop integrator ne hata diya (saare
     * caller/test itemNumber dete hain). Pure.
     */
    fun decodeAuto(raw: String?, itemNumber: Int): String? {
        val id = raw?.substringBefore("|")?.trim().orEmpty()
        val item = itemForSignal(id) ?: return null
        return if (item.number == itemNumber) id else null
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
        if (decodeAuto(p.getString(key, null), item.number) == null) {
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
                    p.getString("auto_${item.number}", null),
                    item.number),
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
