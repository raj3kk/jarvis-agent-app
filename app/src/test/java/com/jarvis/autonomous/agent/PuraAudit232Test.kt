package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.ApiKeyVault232
import com.jarvis.autonomous.data.ChatHistoryCap232
import com.jarvis.autonomous.voice.GeminiLivePolicy
import com.jarvis.autonomous.voice.LiveVoice232
import org.junit.Assert.*
import org.junit.Test

/**
 * 2.3.2 pura-audit fix — har P0/P1 gap ka checker test.
 * Policy pure hai; wiring engine/UI me hai (final audit grep).
 */
class PuraAudit232Test {

    // ---- A-P0-5: section 80-cap — per-section, global nahi ----
    @Test fun sectionCapDusraSectionPuranaNahiKhata() {
        val a = (1..80).map { "a$it" to "secA" }
        val b = (1..80).map { "b$it" to "secB" }
        val (kept, dropped) = ChatHistoryCap232.trim(a + b) { it.second }
        assertEquals(160, kept.size)
        assertTrue(dropped.isEmpty())
        // Ek aur A turn: sirf sabse purana A jaye, B pura bache.
        val (kept2, dropped2) = ChatHistoryCap232.trim(
            a + b + ("a81" to "secA")) { it.second }
        assertEquals(160, kept2.size)
        assertEquals(listOf("a1" to "secA"), dropped2)
        assertEquals(80, kept2.count { it.second == "secB" })
    }

    @Test fun sectionCapGlobalCeilingBhiHai() {
        val many = (1..3000).map { "m$it" to "sec${it % 60}" }
        val (kept, dropped) = ChatHistoryCap232.trim(many) { it.second }
        assertTrue(kept.size <= ChatHistoryCap232.GLOBAL_MAX)
        assertEquals(3000, kept.size + dropped.size)
        // Sabse taaza hamesha bache.
        assertEquals("m3000" to "sec0", kept.last())
    }

    // ---- A-P0-3: popup save sach line ----
    @Test fun popupSaveJhoothaSuccessNahi() {
        val fail = PopupSave232.saveLine(emptyList(), "report.pdf")
        assertFalse(fail.contains("save ho gaya"))
        assertTrue(fail.contains("nahi ho paya"))
        val ok = PopupSave232.saveLine(
            listOf("Pictures/Jarvis/x.png"), "x.png")
        assertTrue(ok.contains("save ho gaya"))
        assertTrue(ok.contains("Pictures/Jarvis/x.png"))
    }

    // ---- B11: key plaintext -> vault migration plan ----
    @Test fun keyVaultMigrationPlan() {
        assertEquals(ApiKeyVault232.Plan.MIGRATE_PLAIN,
            ApiKeyVault232.plan(plainKey = "k1", vaultKey = ""))
        assertEquals(ApiKeyVault232.Plan.USE_VAULT_CLEAR_PLAIN,
            ApiKeyVault232.plan(plainKey = "k1", vaultKey = "k1"))
        assertEquals(ApiKeyVault232.Plan.USE_VAULT,
            ApiKeyVault232.plan(plainKey = "", vaultKey = "k1"))
        assertEquals(ApiKeyVault232.Plan.NONE,
            ApiKeyVault232.plan(plainKey = "", vaultKey = ""))
        // Vault me alag key: vault jeete, plaintext saaf ho.
        assertEquals(ApiKeyVault232.Plan.USE_VAULT_CLEAR_PLAIN,
            ApiKeyVault232.plan(plainKey = "purani", vaultKey = "nayi"))
    }

    // ---- B20: own-lane captcha saamne + ek retry ----
    @Test fun captchaPehliBaarSaamneAurRetry() {
        assertEquals(CaptchaLane232.Action.SHOW_AND_RETRY,
            CaptchaLane232.onCaptcha(alreadyRetried = false))
        assertEquals(CaptchaLane232.Action.HUMAN_LINE,
            CaptchaLane232.onCaptcha(alreadyRetried = true))
        // Solve pakka: lagatar 2 probe saaf tabhi.
        assertFalse(CaptchaLane232.solved(consecutiveClearProbes = 1))
        assertTrue(CaptchaLane232.solved(consecutiveClearProbes = 2))
        assertTrue(CaptchaLane232.sachLine("Gemini")
            .contains("saamne khula"))
    }

    // ---- B14: Live net-check voicePath asal gate ----
    @Test fun liveNetNaHoToSwaraPehle() {
        assertEquals(GeminiLivePolicy.VoicePath.SWARA_FALLBACK,
            GeminiLivePolicy.voicePath(
                hasKey = true, hasNet = false,
                userStarted = true, liveEnabled = true))
        assertEquals(GeminiLivePolicy.VoicePath.LIVE,
            GeminiLivePolicy.voicePath(
                hasKey = true, hasNet = true,
                userStarted = true, liveEnabled = true))
        assertTrue(GeminiBaat242.fallbackWajahLine(
            GeminiBaat242.FallbackWajah.NO_NET).contains("net", true))
    }

    // ---- B4: search FixedRouting enforce ----
    @Test fun searchResultSirfImageVideoLive() {
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.IMAGE))
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.VIDEO))
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.LIVE_INFO))
        assertFalse(FixedRoutingPolicy.searchResultAllowed(BrainWork.CHAT))
        // Search-answer sawal = live research, AI Mode guest fix.
        assertEquals("aimode",
            FixedRoutingPolicy.searchAnswerProvider())
        assertTrue(FixedRoutingPolicy.searchSachLine()
            .contains("AI Mode"))
    }

    // ---- B10: key-create dialog kadam allowlist ----
    @Test fun keyDialogKadamAllowlist() {
        assertEquals(KeyDialog232.Step.CLICK_CREATE,
            KeyDialog232.nextStep("CREATE:Create API key"))
        assertEquals(KeyDialog232.Step.CLICK_NEW_PROJECT,
            KeyDialog232.nextStep("DIALOG:Create API key in new project"))
        assertEquals(KeyDialog232.Step.CLICK_PROJECT,
            KeyDialog232.nextStep("PROJECT:My First Project"))
        assertEquals(KeyDialog232.Step.HUMAN_TERMS,
            KeyDialog232.nextStep("TERMS:I agree"))
        assertEquals(KeyDialog232.Step.DONE_KEY,
            KeyDialog232.nextStep("KEY:AIzaSyDUMMYDUMMYDUMMYDUMMYDUMMYDUMMY12"))
        assertEquals(KeyDialog232.Step.FAIL,
            KeyDialog232.nextStep("UNKNOWN:https://x"))
        // Password/OTP wala kadam kabhi click nahi.
        assertEquals(KeyDialog232.Step.FAIL,
            KeyDialog232.nextStep("DIALOG:Enter password"))
    }

    // ---- C: playbook jhoothi safalta band ----
    @Test fun playbookArmedSafaltaNahi() {
        val out = PlaybookSach232.armedOutcome(
            "web-research", "Pehle search karo, phir source do.")
        assertFalse(out.ok)
        assertTrue(out.summary.contains("kaam abhi baki"))
        assertTrue(out.summary.contains("Pehle search karo"))
        // Dobara armed = loop, sach fail.
        assertFalse(PlaybookSach232.mayArm(armedCountForSkill = 1))
        assertTrue(PlaybookSach232.mayArm(armedCountForSkill = 0))
    }

    // ---- D-7: gate asal button label padhe ----
    @Test fun gateButtonLabelPadhtaHai() {
        // Model text khaali, label "Pay Now" — confirm zaruri.
        val risk = GateLabel232.combinedRisk(
            decisionText = "", appName = "", contact = "",
            buttonLabel = "Pay Now",
            declaredRisk = "safe", deleteScope = "")
        assertTrue(risk.needsConfirm)
        assertEquals(RiskGuard.Tier.MONEY, risk.tier)
        // Label "Back" — koi confirm nahi.
        val safe = GateLabel232.combinedRisk(
            decisionText = "", appName = "", contact = "",
            buttonLabel = "Back",
            declaredRisk = "safe", deleteScope = "")
        assertFalse(safe.needsConfirm)
    }

    // ---- D-8: carve-out "paid" ab "pay now" ko nahi dabata ----
    @Test fun carveOutPayNowKoNahiDabata() {
        val c = RiskGuard.classify("already paid, ab pay now dabao")
        assertEquals(RiskGuard.Tier.MONEY, c.tier)
        assertEquals(RiskGuard.Strength.STRONG, c.strength)
        // Sirf status wala text ab bhi saaf.
        val status = RiskGuard.classify("payment successful")
        assertEquals(RiskGuard.Tier.NONE, status.tier)
        val hist = RiskGuard.classify("payment history dekho")
        assertEquals(RiskGuard.Tier.NONE, hist.tier)
    }

    // ---- D-2: gate direct — sensitive faisla pure hisaab ----
    @Test fun gateSensitiveFaisla() {
        assertTrue(GateLabel232.isSensitiveAction("WHATSAPP_SEND"))
        assertTrue(GateLabel232.isSensitiveAction("FILE_DELETE"))
        assertTrue(GateLabel232.isSensitiveAction("CALL"))
        assertFalse(GateLabel232.isSensitiveAction("OPEN_APP"))
        assertFalse(GateLabel232.isSensitiveAction("READ_SCREEN"))
    }

    // ---- Live voice select: 30 awaaz, front 7 ----
    @Test fun liveVoiceTeesAwaazFrontSaat() {
        assertEquals(30, LiveVoice232.VOICES.size)
        assertEquals(30, LiveVoice232.VOICES.distinct().size)
        assertEquals(
            listOf("Charon", "Fenrir", "Orus", "Puck", "Kore",
                "Sulafat", "Gacrux"),
            LiveVoice232.VOICES.take(7))
        assertEquals("Achernar", LiveVoice232.DEFAULT)
        assertEquals("Kore", LiveVoice232.validate("Kore"))
        assertEquals("Achernar", LiveVoice232.validate("galat-naam"))
        assertEquals("Achernar", LiveVoice232.validate(""))
        assertEquals("Fenrir", LiveVoice232.validate(" fenrir "))
    }

    // ---- Live system instruction trained ----
    @Test fun liveSystemInstructionTrained() {
        val s = LiveVoice232.systemInstruction()
        assertTrue(s.contains("Hinglish"))
        assertTrue(s.contains("bhai"))
        assertTrue(s.contains("chhota"))
        assertTrue(s.contains("do_task"))
        assertTrue(s.contains("OTP"))
        assertTrue(s.contains("Paisa"))
        // Function-calling bolte hue: NON_BLOCKING sach instruction me.
        assertTrue(s.contains("bolte hue"))
        // Order 08:24: jo chala hai wahi Brain — pura kaam,
        // jarurat par solution khud dhundhe, aadha na chhode.
        assertTrue(s.contains("Brain ho"))
        assertTrue(s.contains("solution khud dhundho"))
        assertTrue(s.contains("aadha"))
    }

    // ---- CEO 07:57: HUD draw/image/likhe + browser full-screen ----
    @Test fun liveHudAurBrowserTools() {
        val s = LiveVoice232.systemInstruction()
        assertTrue(s.contains("show_on_hud"))
        assertTrue(s.contains("open_browser_fullscreen"))
        assertEquals("gemini", LiveVoice232.laneProvider("Gemini"))
        assertEquals("flow", LiveVoice232.laneProvider("flow"))
        assertEquals("aimode", LiveVoice232.laneProvider("ai mode"))
        assertEquals("gemini", LiveVoice232.laneProvider("galat"))
    }

    // ---- CEO Phase 1 chhota: checkpoint + restart card ----
    @Test fun checkpointLikhaAurRestartCard() {
        val cp = TaskCheckpoint232.Checkpoint(
            work = "IMAGE", goal = "poster banao",
            attempt = 2, lastOutcome = "fail: quota",
            atMs = 1_000L)
        val raw = TaskCheckpoint232.encode(cp)
        val back = TaskCheckpoint232.decode(raw)
        assertEquals(cp, back)
        assertTrue(TaskCheckpoint232.restartCardLine(cp)
            .contains("poster banao"))
        assertTrue(TaskCheckpoint232.restartCardLine(cp)
            .contains("aage badhau"))
        // Purana checkpoint (2 ghante se zyada) card nahi banega.
        assertFalse(TaskCheckpoint232.fresh(cp, 1_000L + 3 * 3600_000L))
        assertTrue(TaskCheckpoint232.fresh(cp, 1_000L + 600_000L))
        assertNull(TaskCheckpoint232.decode("kharab"))
        assertNull(TaskCheckpoint232.decode(""))
    }

    // ---- Supervisor attempt-cancel: atka to beech me roko ----
    @Test fun supervisorAtkaAttemptCancel() {
        // Pehla stuck episode: sirf status, cancel nahi.
        assertFalse(TaskCheckpoint232.shouldCancelAttempt(
            stuckEpisodes = 1, stuckForMs = 25_000L))
        // Dusra episode / lamba atka: attempt cancel, agla rasta.
        assertTrue(TaskCheckpoint232.shouldCancelAttempt(
            stuckEpisodes = 2, stuckForMs = 45_000L))
        assertTrue(TaskCheckpoint232.shouldCancelAttempt(
            stuckEpisodes = 1, stuckForMs = 90_000L))
    }

    // ---- HUD drag bounds: screen se bahar khoye nahi ----
    @Test fun hudDragBoundsClamp() {
        assertEquals(0, TaskCheckpoint232.clampHud(
            x = -500, screen = 1080, view = 200))
        assertEquals(880, TaskCheckpoint232.clampHud(
            x = 5000, screen = 1080, view = 200))
        assertEquals(300, TaskCheckpoint232.clampHud(
            x = 300, screen = 1080, view = 200))
        // View screen se bada: 0 par rakho.
        assertEquals(0, TaskCheckpoint232.clampHud(
            x = 100, screen = 300, view = 500))
    }

    // ---- SDK asal test/upgrade (user order 08:00) ----
    @Test fun sdkLaneSachAurSeema() {
        // Jo SDK nahi kar sakta, sach naam se.
        assertTrue(SdkLane232.seemaLine().contains("image"))
        assertTrue(SdkLane232.seemaLine().contains("browser lane"))
        // Parallel chat: purana chup overwrite nahi, sach band.
        assertTrue(SdkLane232.supersedeLine().contains("naya sawal"))
        // Asal test ka sawal + pass pehchan.
        assertTrue(SdkLane232.testPrompt().isNotBlank())
        assertTrue(SdkLane232.testPass("Namaste bhai, main taiyaar hun"))
        assertFalse(SdkLane232.testPass(""))
        assertFalse(SdkLane232.testPass("error"))
        assertTrue(SdkLane232.testResultLine(true, 4200)
            .contains("pass"))
        assertTrue(SdkLane232.testResultLine(false, 0)
            .contains("fail"))
    }

    // ---- Bug 08:22: key hai phir Gemini bolti kahan ----
    @Test fun liveGateEkHiKey() {
        // Saved key hai, provider kuch bhi ho — Live chalegi.
        assertEquals(LiveKey232.Gate.OK,
            LiveKey232.gate(savedKey = "AIza-x", fieldKey = "",
                micOn = true))
        // Field me nayi key likhi, save baki — bhi chalegi
        // (Save par wahi key prefs me jayegi, ek hi key).
        assertEquals(LiveKey232.Gate.OK,
            LiveKey232.gate(savedKey = "", fieldKey = "AIza-y",
                micOn = true))
        // Key hi nahi — sach wajah key, provider nahi.
        assertEquals(LiveKey232.Gate.NO_KEY,
            LiveKey232.gate(savedKey = "", fieldKey = " ",
                micOn = true))
        assertTrue(LiveKey232.gateLine(LiveKey232.Gate.NO_KEY)
            .contains("key"))
        // Mic band — pehle mic.
        assertEquals(LiveKey232.Gate.NO_MIC,
            LiveKey232.gate(savedKey = "AIza-x", fieldKey = "",
                micOn = false))
        // Save verify: readback blank = save fail sach line.
        assertFalse(LiveKey232.saveOk("AIza-x", ""))
        assertTrue(LiveKey232.saveOk("AIza-x", "AIza-x"))
        assertTrue(LiveKey232.saveFailLine().contains("save"))
    }
}
