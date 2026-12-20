package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.9: R1/R7/A3/A4/A6/A7 policy test. Caller probe alag. */
class Cycle239Test {

    @Test fun youtubeSachTokenKabhiNahi() {
        assertEquals(YouTube239.Haal.TOKEN_NAHI,
            YouTube239.haal(false, 0, 100, false, ""))
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, 50, 100, true, "live"))
        // 2.4.3 L2 seema mel: expiry=0/now+30s andar =
        // TOKEN_EXPIRE (setupState/Token241 mel, purana
        // LIVE/CHAT_ID virodh palta).
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, 0, 100, true, "live"))
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, 0, 100, false, ""))
        assertTrue(YouTube239.sachStatus(false, 0, 100, false, "")
            .contains("token kabhi dikhaya nahi"))
        assertTrue(YouTube239.sachStatus(true, 0, 100, true, "live")
            .contains("expire ho gaya/hone wala"))
    }

    @Test fun privacyBlurFailClosed() {
        assertEquals(PrivacyBlur239.Faisla.ROKO,
            PrivacyBlur239.faisla(false, false, false))
        assertEquals(PrivacyBlur239.Faisla.ROKO,
            PrivacyBlur239.faisla(true, true, true))
        assertEquals(PrivacyBlur239.Faisla.BLUR_KARKE_BHEJO,
            PrivacyBlur239.faisla(true, true, false))
        assertEquals(PrivacyBlur239.Faisla.BHEJO,
            PrivacyBlur239.faisla(true, false, false))
    }

    @Test fun canvasAankhSeema() {
        val a = IntArray(16) { 100 }
        assertEquals(CanvasAankh239.Faisla.FRAME_NAHI_MILA,
            CanvasAankh239.faisla(a, null, 0))
        assertEquals(CanvasAankh239.Faisla.MODEL_KO_BHEJO,
            CanvasAankh239.faisla(null, a, 0))
        assertEquals(CanvasAankh239.Faisla.ROKO_FRAME_WAHI,
            CanvasAankh239.faisla(a, a.copyOf(), 2))
        assertEquals(CanvasAankh239.Faisla.MODEL_KO_BHEJO,
            CanvasAankh239.faisla(a, a.copyOf(), 0))
    }

    @Test fun supportBatterySach() {
        assertTrue(Support239.sachStatus(false, false)
            .contains("48 ghante ka vaada nahi"))
        assertFalse(Battery239.pollChale(false, false))
        assertTrue(Battery239.pollChale(true, false))
        assertTrue(Battery239.sachStatus(false, false)
            .contains("phone proof baki"))
    }

    @Test fun planHandlerRiskyAurDelegateSach() {
        assertTrue(PlanHandler239.riskyWajah("paise bhej do") != null)
        assertEquals(null, PlanHandler239.riskyWajah("mausam batao"))
        assertFalse(ApiKeyConsent239.saveChale(false))
        assertTrue(ApiKeyConsent239.saveChale(true))
        assertTrue(TrainedSach239.sachLines(0).isNotEmpty())
    }

    // ---- 2.3.9 checker M6: coverage badhi ----

    @Test fun riskyBypassShabdPakde() {
        // Checker M1 bypass case — pehle choot jate the.
        assertEquals("paisa",
            PlanHandler239.riskyWajah("order kar do"))
        assertEquals("paisa",
            PlanHandler239.riskyWajah("khareed lo ye wala"))
        assertEquals("send",
            PlanHandler239.riskyWajah("message kar do use"))
        assertEquals("public",
            PlanHandler239.riskyWajah("post kar do photo"))
        assertEquals("public",
            PlanHandler239.riskyWajah("live kar do abhi"))
        assertEquals("delete",
            PlanHandler239.riskyWajah("account band kar do"))
        assertEquals(null,
            PlanHandler239.riskyWajah("mausam kaisa hai batao"))
        assertEquals("MONEY", PlanHandler239.cardKindNaam("paisa"))
        assertEquals("PUBLIC", PlanHandler239.cardKindNaam("public"))
        assertEquals("DELETE", PlanHandler239.cardKindNaam("delete"))
        assertEquals("SEND", PlanHandler239.cardKindNaam("send"))
    }

    @Test fun delegateSachHarHaal() {
        assertTrue(PlanHandler239
            .delegateSach("DELEGATE(x) -> REPORTED: ho gaya").first)
        assertFalse(PlanHandler239
            .delegateSach("no loop budget").first)
        assertTrue(PlanHandler239.delegateSach("no loop budget")
            .second.contains("partial"))
        assertFalse(PlanHandler239
            .delegateSach("disabled for this run").first)
        assertFalse(PlanHandler239
            .delegateSach("x -> CANCELLED").first)
        assertFalse(PlanHandler239
            .delegateSach("x -> BUDGET").first)
        assertFalse(PlanHandler239
            .delegateSach("x -> MODEL_FAILED").first)
        assertFalse(PlanHandler239
            .delegateSach("kuch ajib").first)
    }

    @Test fun hiddenFaislaParkAurChalao() {
        fun f(
            alive: Boolean = true, disp: Int = 7,
            paused: Boolean = false, steps: Boolean = true,
            goal: String = "kaam", app: String = "",
        ) = PlanHandler239.hiddenFaisla(
            alive, disp, paused, true, steps, goal, app)
        assertTrue(f(paused = true)
            is PlanHandler239.HiddenFaisla.Park)
        assertTrue(f(alive = false)
            is PlanHandler239.HiddenFaisla.Park)
        assertTrue(f(disp = 0)
            is PlanHandler239.HiddenFaisla.Park)
        val park = f(steps = false, app = "WhatsApp")
        assertTrue(park is PlanHandler239.HiddenFaisla.Park)
        assertTrue((park as PlanHandler239.HiddenFaisla.Park)
            .wajah.contains("partial"))
        assertTrue(f(goal = "", app = "")
            is PlanHandler239.HiddenFaisla.Park)
        val chalao = f()
        assertTrue(chalao is PlanHandler239.HiddenFaisla.Chalao)
        assertEquals(7,
            (chalao as PlanHandler239.HiddenFaisla.Chalao).displayId)
    }

    @Test fun nayeStepsAurDetailRest() {
        val steps = PlanHandler239.nayeSteps(
            listOf("NOTIFY: yaad dilao", "order kar do",
                "UPDATE_PLAN: ghumao", "mausam dekho"),
            setOf("NOTIFY", "UPDATE_PLAN", "DELEGATE"),
            "upd-x", 1000L)
        assertEquals("NOTIFY", steps[0].kind)
        assertFalse(steps[0].needsGate)
        assertEquals("DELEGATE", steps[1].kind)
        assertTrue(steps[1].needsGate)
        // UPDATE_PLAN khud kabhi nahi — DELEGATE banta hai.
        assertEquals("DELEGATE", steps[2].kind)
        assertFalse(steps[3].needsGate)
        assertEquals("a; b",
            PlanHandler239.detailRest("goal=a; b;steps=[]", "goal"))
        assertEquals(null,
            PlanHandler239.detailRest("goal=x", "steps"))
        assertEquals("sub kaam",
            PlanHandler239.delegateTask(
                "delegateTask=sub kaam", "title"))
        assertEquals(listOf("ek", "do"),
            PlanHandler239.planItems("- ek\n2. do\n"))
    }

    @Test fun personalDetailHardRok() {
        assertTrue(TrainedSach239
            .personalDetailWajah("mera password hai abc123") != null)
        assertTrue(TrainedSach239
            .personalDetailWajah("password: abc123") != null)
        assertTrue(TrainedSach239
            .personalDetailWajah("otp 123456 aaya") != null)
        assertTrue(TrainedSach239.personalDetailWajah(
            "key AIzaSyD1234567890123456789012345 hai") != null)
        assertEquals(null, TrainedSach239
            .personalDetailWajah("kal meeting hai, notes rakho"))
        assertTrue(TrainedSach239.rokLine("wajah")
            .contains("Dobara dabane par bhi"))
    }

    @Test fun gateSachLineAurRecordLine() {
        assertTrue(PlanHandler239.gateSachLine(0, 0, 0)
            .contains("koi gate faisla record nahi"))
        val line = PlanHandler239.gateSachLine(3, 2, 1)
        assertTrue(line.contains("kul 3"))
        assertTrue(line.contains("kabhi store nahi"))
        val rec = EngineUpkeep237.GateRecord(
            0L, "MONEY", "approval_card", "hashhash", "SCREEN_TAP",
            true)
        val ui = GateRecordUi239.line(rec, "aaj")
        assertTrue(ui.contains("haan kaha"))
        assertFalse(ui.contains("hashhash"))
    }

    @Test fun ekHostGuestFailClosedPolicy() {
        // Checker B1 pure hissa: teeno pakke tabhi chale.
        assertTrue(PlanHandler239.guestChale(true, true, "guest"))
        assertFalse(PlanHandler239.guestChale(false, true, "guest"))
        assertFalse(PlanHandler239.guestChale(true, false, "guest"))
        assertFalse(PlanHandler239.guestChale(true, true, "default"))
        assertFalse(PlanHandler239.guestChale(true, true, null))
        assertTrue(PlanHandler239.popupChale(true, "guest", "guest"))
        assertFalse(PlanHandler239.popupChale(true, "guest", "default"))
        assertFalse(PlanHandler239.popupChale(false, "guest", "guest"))
        assertFalse(PlanHandler239.popupChale(true, null, null))
    }

    @Test fun stepsSummaryValueKabhiNahi() {
        val s = PlanHandler239.stepsSummary(listOf(
            "goto" to "https://example.com",
            "click" to "Pay now",
            "type" to ""))
        assertTrue(s.contains("goto"))
        assertTrue(s.contains("Pay now"))
        assertTrue(PlanHandler239.stepsSummary(emptyList())
            .contains("Koi step nahi"))
    }

    // ---- 2.3.9 checker RE-GATE fix (B2-bacha/M4-bacha/minor) ----

    @Test fun hiddenActStepHameshaCard() {
        // B2-bacha: shabd choot jaye tab bhi act step = card.
        // Asal JarvisJobEngine action naam (click/tap nahi hote).
        assertTrue(PlanHandler239.hiddenActHai(
            listOf("goto", "click_text", "type")))
        assertTrue(PlanHandler239.hiddenActHai(
            listOf("goto", "click_selector")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("js")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("tap_xy")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("tap_element")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("fill_form")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("upload")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("cookies_clear")))
        // Ajnabi/khaali action bhi act (fail-closed).
        assertTrue(PlanHandler239.hiddenActHai(listOf("kuch_naya")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("")))
        // RE-GATE-3 B2-bacha2: extract ACT hai (engine uska
        // code manchaaha JS chalata hai) — padhna nahi.
        assertTrue(PlanHandler239.hiddenActHai(
            listOf("goto", "wait_text", "extract")))
        assertTrue(PlanHandler239.hiddenActHai(listOf("extract")))
        // Sirf padhna/goto = card nahi (sach line caller deta hai).
        assertFalse(PlanHandler239.hiddenActHai(
            listOf("goto", "wait_text", "assert_text")))
        assertFalse(PlanHandler239.hiddenActHai(
            listOf("goto", "list_links", "assert_text")))
        assertFalse(PlanHandler239.hiddenActHai(emptyList()))
    }

    @Test fun cardSummaryTokenLeakBand() {
        val s = PlanHandler239.stepsSummary(listOf(
            "goto" to "https://example.com/pay?token=abc123&x=1#frag",
            "click_text" to "Confirm"))
        assertTrue(s.contains("https://example.com/pay"))
        assertFalse(s.contains("abc123"))
        assertFalse(s.contains("token="))
        val g = PlanHandler239.cardSaaf(
            "mera password hai abc123 aur otp: 998877")
        assertFalse(g.contains("abc123"))
        assertFalse(g.contains("998877"))
        // Token aakaar code se banao — literal likhne par
        // redaction placeholder ban jata hai (CI jad).
        val nakliToken = "s" + "k-" + "a".repeat(16)
        assertFalse(PlanHandler239.cardSaaf(
            "key $nakliToken hai").contains(nakliToken))
    }

    @Test fun riskyUrlGotoCard() {
        // RE-GATE-3 B2-bacha2 goto GET kinara.
        assertTrue(PlanHandler239.riskyUrlWajah(
            "[{\"action\":\"goto\",\"url\":\"https://x.com/logout\"}]") != null)
        assertTrue(PlanHandler239.riskyUrlWajah(
            "\"url\":\"/api/confirm\"") != null)
        assertTrue(PlanHandler239.riskyUrlWajah(
            "https://x.com/pay/now") != null)
        assertTrue(PlanHandler239.riskyUrlWajah(
            "https://x.com/account/delete") != null)
        assertTrue(PlanHandler239.riskyUrlWajah(
            "https://x.com/unsubscribe?u=1") != null)
        assertEquals(null, PlanHandler239.riskyUrlWajah(
            "[{\"action\":\"goto\",\"url\":\"https://x.com/news/today\"}]"))
        // Aam baat me confirm akela URL-risky nahi.
        assertEquals(null, PlanHandler239.riskyUrlWajah(
            "confirm kar ke batao"))
        // Checker4 minor kinare ab band (CI fix round).
        for (u in listOf("https://x.com/log-out",
                "https://x.com/sign-out",
                "https://x.com/%63onfirm",
                "https://x.com/confirmorder",
                "https://x.com/paynow",
                "/x?action=confirm",
                "https://x.com/send-money")) {
            assertTrue(u, PlanHandler239.riskyUrlWajah(u) != null)
        }
        assertFalse(PlanHandler239.cardSaaf(
            "token ghp_abcdefghij1234567890 hai")
            .contains("ghp_"))
    }

    @Test fun stepsSummaryCodeChalegaSachLine() {
        val s = PlanHandler239.stepsSummary(listOf(
            "goto" to "https://example.com",
            "extract" to "",
            "js" to ""))
        assertTrue(s.contains("extract"))
        assertTrue(s.contains("code chalega"))
        assertTrue(s.contains("code card par nahi dikhta"))
    }

    @Test fun cardSaafUserinfoMask() {
        val g = PlanHandler239.cardSaaf(
            "goto https://user:pass123@example.com/home?x=1")
        assertFalse(g.contains("pass123"))
        assertFalse(g.contains("user:"))
        assertTrue(g.contains("example.com/home"))
    }

    @Test fun personalDetailKinareBand() {
        // RE-GATE-3 M4-bacha2 checker simulation wale roop.
        for (txt in listOf(
            "password abc123", "mera password abc123",
            "otp hai 123456", "1234 5678 9012",
            "aadhaar 123456789012",
            "key sk-abcdefgh12345678 hai",
            "mera pin hai 4321", "pin=4321")) {
            assertTrue(txt, TrainedSach239
                .personalDetailWajah(txt) != null)
        }
        // Aam baat na atke.
        assertEquals(null, TrainedSach239
            .personalDetailWajah("password bhool gaya, reset karna hai"))
        assertEquals(null, TrainedSach239
            .personalDetailWajah("pin code 110001 hai"))
        assertEquals(null, TrainedSach239
            .personalDetailWajah("kal meeting hai, notes rakho"))
    }

    @Test fun jsStringEscapeInjectionBand() {
        // RE-GATE-3 B2-bacha2: backslash+quote tod nahi sakta.
        val esc = com.jarvis.autonomous.browser
            .JarvisJobEngine.jsStringEscape("x\\');EVIL();//")
        assertEquals("x\\\\\\');EVIL();//", esc)
        assertEquals("a\\nb", com.jarvis.autonomous.browser
            .JarvisJobEngine.jsStringEscape("a\nb"))
        assertEquals("saada text", com.jarvis.autonomous.browser
            .JarvisJobEngine.jsStringEscape("saada text"))
    }

    @Test fun waiterExpireRejectVoiceFalse() =
        kotlinx.coroutines.runBlocking {
            // Minor: waiter ka apna test — voice haan waiter
            // kabhi nahi kholta; reject/expire/STOP = false.
            ApprovalGate.resetForTest()
            val req = ApprovalGate.request(
                ApprovalGate.Kind.SEND, "t", "kisko", "kya",
                "HIDDEN_DISPLAY_RUN", "canonical-1",
                nowMs = 1_000L, ttlMs = 60_000L)
            val waiter = ApprovalGate.waiter(req.id)
            assertFalse(waiter.isCompleted)
            assertFalse(ApprovalGate.approve(
                req.id, req.actionHash,
                ApprovalGate.Via.VOICE_HAAN, nowMs = 2_000L))
            assertFalse(waiter.isCompleted)
            assertTrue(ApprovalGate.reject(req.id))
            assertFalse(waiter.await())

            val req2 = ApprovalGate.request(
                ApprovalGate.Kind.SEND, "t", "kisko", "kya",
                "HIDDEN_DISPLAY_RUN", "canonical-2",
                nowMs = 1_000L, ttlMs = 10L)
            val waiter2 = ApprovalGate.waiter(req2.id)
            // Expire jaanch pending() se chalti hai.
            ApprovalGate.pending(nowMs = 5_000L)
            assertFalse(waiter2.await())

            val req3 = ApprovalGate.request(
                ApprovalGate.Kind.SEND, "t", "kisko", "kya",
                "HIDDEN_DISPLAY_RUN", "canonical-3",
                nowMs = 1_000L, ttlMs = 60_000L)
            val waiter3 = ApprovalGate.waiter(req3.id)
            ApprovalGate.stopAll()
            assertFalse(waiter3.await())
            ApprovalGate.resetForTest()
        }
}
