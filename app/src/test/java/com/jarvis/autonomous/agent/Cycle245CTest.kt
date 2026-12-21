package com.jarvis.autonomous.agent

import com.jarvis.autonomous.ui.BROWSER_PENDING_KEY245
import com.jarvis.autonomous.ui.BROWSER_PENDING_PREFS245
import com.jarvis.autonomous.ui.BrowserBrowseStatus
import com.jarvis.autonomous.ui.BrowserPageResult
import com.jarvis.autonomous.ui.CaptchaWait
import com.jarvis.autonomous.ui.ForegroundCallbacks
import com.jarvis.autonomous.ui.KeyCardOrigin245
import com.jarvis.autonomous.ui.PendingExtraction
import com.jarvis.autonomous.ui.PopupTab244
import com.jarvis.autonomous.ui.WEBVIEW_CREATE_TIMEOUT_MS
import com.jarvis.autonomous.ui.createTabOffMainThread
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.5 Lane C — R7 BrowserScreen pure-helper kaatna
 * (vyavhaar wahi), key-card settings-origin, lambe-step
 * profile/timeout kinara. Pure faisle + asal caller
 * wiring pin; phone proof naam se baki.
 */
class Cycle245CTest {

    private fun source(rel: String): String =
        listOf(File(rel), File("app/$rel"), File("../app/$rel"))
            .firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("source not found: $rel")

    private fun main(rel: String): String = source(
        "src/main/java/com/jarvis/autonomous/$rel")

    // ---- R7: moved helpers, vyavhaar wahi ----

    @Test fun browseResultDefaultSach() {
        val r = BrowserPageResult(url = "https://example.com")
        assertEquals(BrowserBrowseStatus.COMPLETED, r.status)
        assertEquals("", r.title)
        assertEquals("", r.mainText)
        assertFalse(r.isNonHttps)
        assertEquals("", r.searchResultsJson)
        assertEquals("", r.pageDataJson)
        assertEquals(4, BrowserBrowseStatus.entries.size)
    }

    @Test fun tabCreateTimeoutAurMarkerNaamWahi() {
        assertEquals(15_000L, WEBVIEW_CREATE_TIMEOUT_MS)
        // Marker naam badla to purana pending marker
        // process-kill par kabhi nahi milega — pin.
        assertEquals("jarvis_browser_pending",
            BROWSER_PENDING_PREFS245)
        assertEquals("pending_url", BROWSER_PENDING_KEY245)
    }

    @Test fun createTabNullTimeoutNahiAurFailFallback()
        = runBlocking {
        // create() null (profile fail) timeout NAHI hai.
        val nullResult = createTabOffMainThread { null }
        assertNull(nullResult.tab)
        assertFalse(nullResult.timedOut)
        assertNull(nullResult.error)
        // Fast throw par main-thread fallback ek baar;
        // dono fail to error sach, timedOut jhooth nahi.
        var calls = 0
        val failResult = createTabOffMainThread {
            calls++
            throw IllegalStateException("provider fail")
        }
        assertEquals(2, calls)
        assertNull(failResult.tab)
        assertFalse(failResult.timedOut)
        assertNotNull(failResult.error)
    }

    @Test fun foregroundCallbacksConsoleAlagChannel() {
        var console = ""
        var error = ""
        val cb = ForegroundCallbacks(
            onProgress = {}, onTitle = {},
            onUrlChanged = {},
            onError = { error = it })
        // Default console channel error me nahi ghusta.
        cb.onConsoleError("page noise")
        assertEquals("", error)
        assertEquals("", console)
        val cb2 = ForegroundCallbacks(
            onProgress = {}, onTitle = {},
            onUrlChanged = {}, onError = {},
            onConsoleError = { console = it })
        cb2.onConsoleError("boom")
        assertEquals("boom", console)
    }

    @Test fun popupFaislaMoveKeBaadWahi() {
        assertEquals("guest", PopupTab244.popupProfile("guest"))
        assertEquals("login", PopupTab244.popupProfile("login"))
        assertEquals("login",
            PopupTab244.popupProfile("default"))
        assertNull(PopupTab244.popupProfile(null))
        assertNull(PopupTab244.popupProfile("ajnabee"))
        assertEquals("tab-100-7", PopupTab244.nextTabId(
            "tab-", 100L, 3L,
            setOf("tab-100-3", "tab-100-4", "tab-100-5",
                "tab-100-6")))
    }

    @Test fun pendingExtractionHaalatWahi() {
        val deferred = CompletableDeferred<BrowserPageResult>()
        val p = PendingExtraction(
            "tab-1", "https://example.com", deferred)
        assertEquals("https://example.com", p.effectiveUrl)
        assertFalse(p.searchMode)
        assertFalse(p.extractionStarted.get())
        assertTrue(p.extractionStarted
            .compareAndSet(false, true))
        assertFalse(p.extractionStarted
            .compareAndSet(false, true))
        val wait = CaptchaWait("t1", "example.com",
            "Browser task: example.com",
            "https://example.com")
        assertEquals("t1", wait.taskId)
    }

    @Test fun r7CallerMelSourcePin() {
        val screen = main("ui/BrowserScreen.kt")
        val helpers = main("ui/BrowserScreenHelpers245.kt")
        // Moved paribhasha helpers me, screen me dobara nahi.
        for (def in listOf(
            "enum class BrowserBrowseStatus",
            "object PopupTab244",
            "class PendingExtraction",
            "fun evaluateJs",
            "fun extractSearchCards",
            "fun checkCaptcha")) {
            assertTrue("$def helpers me nahi",
                helpers.contains(def))
            assertFalse("$def screen me dobara hai",
                screen.contains(def))
        }
        // Asal caller screen me kayam (caller-dead nahi).
        for (call in listOf(
            "createTabOffMainThread {",
            "checkCaptcha(webView",
            "extractSearchCards(webView",
            "evaluateJs(",
            "markPending(context, url)",
            "clearPendingIfMine(context, url)",
            "hostOfUrl245(url)",
            "PopupTab244")) {
            assertTrue("$call caller gayab",
                screen.contains(call))
        }
        // Composable state move nahi hua.
        assertTrue(screen.contains("fun BrowserScreen("))
        assertTrue(screen.contains("object JarvisBackgroundBrowser"))
        assertFalse(helpers.contains("@Composable"))
    }

    // ---- Key-card origin ----

    @Test fun keyCardOriginFaisla() {
        // Settings/Home se khula to origin wahi.
        assertEquals(KeyCardOrigin245.TAB_SETTINGS,
            KeyCardOrigin245.originAfterOpen(2))
        assertEquals(KeyCardOrigin245.TAB_HOME,
            KeyCardOrigin245.originAfterOpen(17))
        // Command se khula / ajnabi tab = origin nahi.
        assertNull(KeyCardOrigin245.originAfterOpen(0))
        assertNull(KeyCardOrigin245.originAfterOpen(5))
        assertNull(KeyCardOrigin245.originAfterOpen(-1))
        // Wapas sirf Command par, origin alag ho tab.
        assertEquals(2, KeyCardOrigin245.backTab(2, 0))
        assertEquals(17, KeyCardOrigin245.backTab(17, 0))
        assertNull(KeyCardOrigin245.backTab(null, 0))
        assertNull(KeyCardOrigin245.backTab(0, 0))
        assertNull(KeyCardOrigin245.backTab(2, 2))
        assertNull(KeyCardOrigin245.backTab(2, 5))
        // Seedha nav purana origin saaf; button kayam.
        assertNull(KeyCardOrigin245
            .originAfterNav(2, 0, viaKeyCardButton = false))
        assertNull(KeyCardOrigin245
            .originAfterNav(2, 5, viaKeyCardButton = false))
        assertEquals(2, KeyCardOrigin245
            .originAfterNav(2, 0, viaKeyCardButton = true))
        // Sach line origin se; seedha Command par nahi.
        assertTrue(KeyCardOrigin245.wapasLine(2)!!
            .contains("Settings"))
        assertTrue(KeyCardOrigin245.wapasLine(17)!!
            .contains("Home"))
        assertNull(KeyCardOrigin245.wapasLine(null))
        assertNull(KeyCardOrigin245.wapasLine(0))
        assertTrue(KeyCardOrigin245.kholoLine()
            .contains("Settings"))
    }

    @Test fun jarvisMainAppComposableAnnotationPin() {
        // CI 50688835292 jad: KeyCardOrigin245 object
        // @Composable aur JarvisMainApp ke beech ghus gaya
        // tha, annotation object par lag gayi, compile
        // gira. Annotation asal composable par hi rahe.
        val main = main("ui/MainActivity.kt")
        assertFalse(main.contains(
            "@Composable\n// 1.39.0: TopAppBar"))
        assertTrue(main.contains(
            "@Composable\n@OptIn(ExperimentalMaterial3Api::class)\n" +
                "fun JarvisMainApp("))
    }

    @Test fun keyCardOriginWiringPin() {
        val main = main("ui/MainActivity.kt")
        // Settings button asal caller, origin set hota hai.
        // 2.4.6: do caller (Settings + Home) — ginti pin,
        // ek chupke gire to pakda jaye. Button apni file me.
        assertEquals(2, main.split("onOpenKeyCard245 = {")
            .size - 1)
        assertEquals(2, main.split(
            ".originAfterOpen(selectedTab)").size - 1)
        assertTrue(main("ui/AiBrainSettingsScreen.kt")
            .contains("TextButton(onClick = onOpenKeyCard245)"))
        assertTrue(main("ui/JarvisHomeScreen.kt")
            .contains("TextButton(onClick = onOpenKeyCard245)"))
        // Command par wapas button + Back origin pehle.
        assertTrue(main.contains(
            "KeyCardOrigin245.wapasLine(keyCardOrigin245)"))
        assertTrue(main.contains(
            "TextButton(onClick = onKeyCardBack245)"))
        assertTrue(main.contains(
            "KeyCardOrigin245.backTab(\n                keyCardOrigin245, selectedTab) != null"))
        // Seedha nav origin saaf karta hai (drawer).
        assertTrue(main.contains(".originAfterNav("))
        // Card wahi ek jagah Command par kayam.
        assertTrue(main.contains(
            "GeminiKeyCard242(commandKeyPrefs, commandLaunch = true)"))
    }

    // ---- Lambe-step profile/timeout ----

    @Test fun lambeStepProfileFaisla() {
        val total15 = 15 * 60_000L
        // Watchdog khatm (0 ya negative) = shuru hi nahi,
        // kind chahe aam ho ya lambe.
        assertEquals(LambeStep245.Faisla.WATCHDOG_KHATM,
            LambeStep245.faisla("NOTIFY", 0L, total15))
        assertEquals(LambeStep245.Faisla.WATCHDOG_KHATM,
            LambeStep245.faisla("BROWSER_JOB", -5_000L, total15))
        // Lambe kind ko profile se kam samay = park.
        assertEquals(LambeStep245.Faisla.LAMBE_KAM_SAMAY,
            LambeStep245.faisla("BROWSER_JOB", 60_000L, total15))
        assertEquals(LambeStep245.Faisla.LAMBE_KAM_SAMAY,
            LambeStep245.faisla("DELEGATE", 89_999L, total15))
        assertEquals(LambeStep245.Faisla.LAMBE_KAM_SAMAY,
            LambeStep245.faisla("VERCEL_DEPLOY", 59_000L, total15))
        // Profile barabar/zyada = shuru.
        assertEquals(LambeStep245.Faisla.SHURU,
            LambeStep245.faisla("BROWSER_JOB", 90_000L, total15))
        assertEquals(LambeStep245.Faisla.SHURU,
            LambeStep245.faisla("BUILD", 30_000L, total15))
        // Aam kind par floor nahi — 1s bacha ho tab bhi
        // purana vyavhaar (shuru), sirf khatm par rok.
        assertEquals(LambeStep245.Faisla.SHURU,
            LambeStep245.faisla("NOTIFY", 1_000L, total15))
        assertEquals(0L, LambeStep245.profileMinMs("NOTIFY"))
        assertEquals(0L, LambeStep245.profileMinMs("AJNABI"))
        // Chhota watchdog: floor kul ke teesre hisse par
        // kata — lambe step hamesha park nahi hoga.
        assertEquals(40_000L,
            LambeStep245.floorMs("BROWSER_JOB", 120_000L))
        assertEquals(LambeStep245.Faisla.SHURU,
            LambeStep245.faisla(
                "BROWSER_JOB", 40_000L, 120_000L))
        assertEquals(90_000L,
            LambeStep245.floorMs("BROWSER_JOB", total15))
        // Remaining hisaab sach, grace nahi.
        assertEquals(60_000L, LambeStep245.remainingMs(
            15, startedAtMs = 1_000L,
            nowMs = 1_000L + 14 * 60_000L))
        assertEquals(-1_000L, LambeStep245.remainingMs(
            15, startedAtMs = 0L,
            nowMs = 15 * 60_000L + 1_000L))
    }

    @Test fun lambeStepSachLine() {
        val khatm = LambeStep245.watchdogKhatmLine("Mail bhejo", 15)
        assertTrue(khatm.contains("shuru hi nahi"))
        assertTrue(khatm.contains("15"))
        val kam = LambeStep245.lambeKamSamayLine(
            "Site kholo", "BROWSER_JOB", 60_000L, 90_000L)
        assertTrue(kam.contains("shuru nahi"))
        assertTrue(kam.contains("90s"))
        assertTrue(kam.contains("60s"))
        val timeout = LambeStep245.timeoutLine("Deploy", 15)
        assertTrue(timeout.contains("aadha hua ho sakta"))
        assertFalse(timeout.contains("atak gaya tha"))
    }

    @Test fun lambeStepWiringPin() {
        val exec = main("agent/AgentPlanExecutor.kt")
        // Asal caller executeStepTimed faisla use karta hai.
        assertTrue(exec.contains("LambeStep245.faisla("))
        assertTrue(exec.contains(
            "LambeStep245.Faisla.WATCHDOG_KHATM"))
        assertTrue(exec.contains(
            "LambeStep245.Faisla.LAMBE_KAM_SAMAY"))
        // 1-second grace wala asal code gaya (comment
        // me jad ka zikr hai, code wala roop nahi).
        assertFalse(exec.contains(
            "(System.currentTimeMillis() - budget.startedAtMs)).coerceAtLeast(1_000L)"))
        // Park par fresh budget — resume park-loop nahi.
        assertTrue(exec.contains("taskBudget = TaskBudget()"))
        // Timeout ab bhi remaining par hi bandha hai.
        assertTrue(exec.contains(
            "withTimeoutOrNull(remainingMs) { executeStep(step, plan) }"))
    }
}
