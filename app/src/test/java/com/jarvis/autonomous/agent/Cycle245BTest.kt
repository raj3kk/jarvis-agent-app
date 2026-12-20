package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.SellingPolicy2000
import com.jarvis.autonomous.live.LiveChatPolicy
import com.jarvis.autonomous.live.YouTubeBroadcastClient
import com.jarvis.autonomous.live.YouTubeOAuthPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.4.5 Lane B: YouTube token/liveChatId sach, support
 * jawab-rasta, Swara fallback simatna, selling ginti
 * hub-mel, caller-dead safai. Pure faisle + asal caller
 * wiring grep; caller-0 = tick nahi.
 * Hub-mel saboot: 2026-12-21 live /pricing — Free 45,
 * Pro/Business 84 skills; /support 200.
 */
class Cycle245BTest {

    private fun source(rel: String): String =
        listOf(File(rel), File("app/$rel"), File("../app/$rel"))
            .firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("source not found: $rel")

    private fun main(rel: String): String = source(
        "src/main/java/com/jarvis/autonomous/$rel")

    // ---- 1. YouTube token/liveChatId fail-closed ----

    @Test fun tokenNaHoToSetupSachChatDaavaNahi() {
        val line = YouTube239.sachStatus(
            tokenHai = false, tokenExpiryMs = 0L,
            nowMs = 1_000L, liveChatIdHai = false,
            broadcastState = "")
        assertTrue(line.contains("GCP setup"))
        assertTrue(line.contains("encrypted store"))
        assertFalse(line.contains("chat padhna shuru"))
        assertEquals(
            YouTube239.Haal.TOKEN_NAHI,
            YouTube239.haal(false, 0L, 1_000L, true, "live"))
    }

    @Test fun tokenExpireLiveDaaveSePehle() {
        // Expire token par broadcast "live" purana state ho
        // tab bhi LIVE daava nahi — pehle Connect sach.
        assertEquals(
            YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, 1_000L, 1_000L, true, "live"))
        assertEquals(
            YouTubeOAuthPolicy.SetupState.EXPIRED,
            YouTubeOAuthPolicy.setupState(
                true, 0L,
                setOf(YouTubeOAuthPolicy.SCOPE_FORCE_SSL),
                1_000L))
    }

    @Test fun chatIdNaMileToPadhneKaJhoothNahi() {
        val line = YouTube239.sachStatus(
            tokenHai = true,
            tokenExpiryMs = 10_000_000L, nowMs = 1_000L,
            liveChatIdHai = false, broadcastState = "")
        assertTrue(line.contains("liveChatId abhi nahi mila"))
        assertFalse(line.contains("chat padhna shuru hoga"))
        // Resolve khaali = seema tak retry, phir sach ruko;
        // HTTP galti par retry kabhi nahi.
        assertEquals(
            YouTube240.Kadam.DOBARA_KOSHISH,
            YouTube240.aglaKadam(1, YouTube240.Natija.KHAALI))
        assertEquals(
            YouTube240.Kadam.SACH_RUKO,
            YouTube240.aglaKadam(
                YouTube240.MAX_RESOLVE_KOSHISH,
                YouTube240.Natija.KHAALI))
        assertEquals(
            YouTube240.Kadam.SACH_RUKO,
            YouTube240.aglaKadam(1, YouTube240.Natija.HTTP_GALTI))
    }

    @Test fun galatManualChatIdFailClosedWiring() {
        assertFalse(LiveChatPolicy.isValidChatId("galat id"))
        assertFalse(LiveChatPolicy.isValidChatId(""))
        val coord = main("live/LiveChatCoordinator.kt")
        // Galat manual ID chupke auto-resolve nahi.
        assertTrue(coord.contains("Manual Live Chat ID galat"))
        // Seedha startPolling bhi token wire kare.
        assertTrue(coord.contains(
            "fun startPolling(chatId: String, autoReply: Boolean, context: Context) {\n" +
                "        stopPolling()"))
        // postChatReply galat chatId/khaali par API nahi.
        assertTrue(coord.contains(
            "if (!LiveChatPolicy.isValidChatId(chatId) ||"))
        assertTrue(coord.contains("Chat jawab nahi likha bhai"))
        // Disconnect par polling band (LiveScreen caller).
        assertTrue(main("ui/LiveScreen.kt").contains(
            "LiveChatCoordinator.stopPolling()\n" +
                "                            YouTubeTokenStore.clear(context)"))
        // pickChatId asal caller hai (test-only nahi raha).
        assertTrue(main("live/YouTubeBroadcastClient.kt")
            .contains("pickChatId(active.value, emptyList())"))
        val info = YouTubeBroadcastClient.BroadcastInfo(
            "b1", "chat1", "live")
        assertEquals(
            "chat1",
            YouTubeBroadcastClient.pickChatId(
                listOf(info), emptyList()))
        assertNull(YouTubeBroadcastClient.pickChatId(
            emptyList(), emptyList()))
    }

    @Test fun geminiTapSachPartialLineMel() {
        // Tap wiring asal hai (FGS offer + service set),
        // isliye "awaaz stream me nahi jati" purana jhooth
        // hata; chat jawab fallback sach kayam.
        assertTrue(main("live/LiveVoiceTap.kt")
            .contains("fun offer"))
        val partial = Token241.partialSachLine()
        assertTrue(partial.contains("tap se"))
        assertTrue(partial.contains("phone proof baki"))
        assertTrue(partial.contains("chat jawab fallback"))
        assertFalse(partial.contains("nahi jati"))
        val live = YouTube239.sachStatus(
            true, 10_000_000L, 1_000L, true, "live")
        assertTrue(live.contains("fallback awaaz"))
        assertFalse(live.contains("nahi jati"))
        // GCP kinara screen par kadam-se hai.
        assertTrue(YouTubeOAuthPolicy.GCP_KADAM.size >= 6)
        assertTrue(main("ui/LiveScreen.kt")
            .contains("YouTubeOAuthPolicy.GCP_KADAM"))
    }

    // ---- 2. Support jawab rasta ----

    @Test fun supportJawabRastaHubTicketSach() {
        val sach = Support240.sachLine()
        assertTrue(sach.contains("hub support ticket"))
        // 2.4.5 confirmation: email jawab vaada code se
        // bada tha, jawab hub page 'Mere ticket' sach.
        assertTrue(sach.contains("Mere ticket"))
        assertFalse(sach.contains("email par milega"))
        assertTrue(sach.contains("48 ghante ka vaada"))
        assertTrue(sach.contains("nahi"))
        val saved = Support239.sachStatus(
            backendJawabAaya = false, saveHua = true)
        assertTrue(saved.contains("hub"))
        assertTrue(saved.contains("ticket"))
        // Share khule na to bheja-nahi sach, dono haal.
        assertTrue(Support240.shareFailLine(true)
            .contains("bheja nahi gaya"))
        assertTrue(Support240.shareFailLine(false)
            .contains("save bhi nahi hua"))
        // Secret rok kayam (Support240 asal caller).
        assertTrue(Support240.rokWajah(
            "mera otp 123456 hai") != null)
        val licence = main("ui/LicenceScreen.kt")
        assertTrue(licence.contains(
            "Support240.shareFailLine(saveHua)"))
        assertTrue(licence.contains(
            "Support240.rokWajah(supportText)"))
        // Save commit+read-back verify, apply-jhooth nahi.
        assertTrue(licence.contains(".commit()"))
        assertTrue(SellingPolicy2000.SUPPORT_URL
            .endsWith("/support"))
    }

    // ---- 3. Swara fallback + selling sach ----

    @Test fun sellingGintiHubMel() {
        assertEquals(45, SellingPolicy2000.FREE_SKILLS)
        assertEquals(84, SellingPolicy2000.TOTAL_SKILLS)
        val all = SellingPolicy2000.PLANS
            .flatMap { it.lines }.joinToString(" ")
        assertTrue(all.contains("45 skills"))
        assertTrue(all.contains("84 skills"))
        assertFalse(all.contains("82 skills"))
        // Daam hub-mel kayam.
        val prices = SellingPolicy2000.PLANS
            .joinToString(" ") { it.priceLine }
        assertTrue(prices.contains("₹999"))
        assertTrue(prices.contains("₹2,999"))
        // First-run awaaz sach: Gemini primary.
        val first = SellingPolicy2000.FIRST_RUN_LINES
            .joinToString(" ")
        assertTrue(first.contains("Gemini Live"))
        assertTrue(first.contains("Swara sirf fallback"))
    }

    @Test fun swaraSirfFallbackCallerSimte() {
        val swara = main("voice/SwaraTtsClient.kt")
        assertTrue(swara.contains("Swara FALLBACK voice"))
        assertFalse(swara.contains("Swara PRIMARY voice"))
        // speak ke asal caller ginati comment me bandhi.
        assertTrue(swara.contains("VoiceManager.speakViaSwaraOnce"))
        assertTrue(swara.contains("AwaazTap240.boloFallback"))
        // Live chat jawab Swara band par chup nahi —
        // sach status line (system awaaz tap me nahi).
        val coord = main("live/LiveChatCoordinator.kt")
        assertTrue(coord.contains(
            "Swara fallback band hai"))
        assertTrue(coord.contains(
            "EkFallback238.rasta("))
        // POLLING par bhi lastError dikhe (chup nahi).
        assertTrue(main("ui/LiveScreen.kt").contains(
            "chatStatus.lastError.isBlank()"))
    }

    // ---- 4. Caller-dead safai ----

    @Test fun pakkaDeadHata() {
        // clearMessages: caller 0, test 0, reflection 0
        // (script ginati 2026-12-21) — hata diya.
        assertFalse(main("live/LiveChatCoordinator.kt")
            .contains("clearMessages"))
    }
}
