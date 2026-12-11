package com.jarvis.autonomous.virtualtest

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.data.JarvisStateRepository
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * First virtual-mobile batch. One ordered instrumentation test so
 * state carries across checks like a real phone session; every
 * check is recorded separately in results.json and later checks
 * still run after an earlier failure.
 */
@RunWith(AndroidJUnit4::class)
class VirtualMobileFirstBatchTest {

    @Test
    fun firstBatch() {
        val driver = VirtualTestDriver(InstrumentationRegistry.getInstrumentation())
        val scenarios = driver.loadScenarios().associateBy { it.id }

        driver.runCheck(
            "VT-BUILD",
            listOf("VT-1", "VT-3", "VT-6"),
            "virtualTest build, synthetic seed, text-only launch"
        ) {
            check(BuildConfig.VIRTUAL_TEST) { "Not a virtualTest build" }
            check(driver.targetContext.packageName.endsWith(".debug")) {
                "Unexpected package ${driver.targetContext.packageName}"
            }
            driver.seedState(fakeKey = true)
            driver.launchApp()
            "package=${driver.targetContext.packageName} " +
                "version=${BuildConfig.VERSION_NAME} vc=${BuildConfig.VERSION_CODE}"
        }

        driver.runCheck(
            "VT-COMMAND",
            listOf("68-53", "68-37", "68-43"),
            "Command chat-only surface and bottom bar, mic denied"
        ) {
            driver.ensureCommand()
            for (text in listOf("Photo lo, poochho", "Gallery se photo")) {
                driver.ensureVisibleText(text, 30_000L)
            }
            val requiredDesc = listOf(
                "Document upload",
                "Image upload",
                "Camera",
                "Speak — tap for the mic loop, hold to talk"
            )
            for (desc in requiredDesc) {
                check(driver.hasDescription(desc)) { "Bottom-bar control missing: $desc" }
            }
            check(driver.hasTextContains("Microphone permission nahi mili")) {
                "Mic-denied banner missing; text-only state not proven"
            }
            val movedBlocks = listOf(
                "Documents (test)",
                "Phone par yaad rakho (on-device)",
                "Whiteboard kholo (floating board)",
                "Automation (phone)"
            )
            for (text in movedBlocks) {
                check(!driver.hasText(text)) { "Non-chat block still on Command: $text" }
            }
            // The mic banner covers the top bar/hamburger. Grant the
            // permission (wake word stays off; no mic is used) and
            // relaunch so drawer/header controls are reachable.
            driver.grantMicrophoneAndRelaunch()
            driver.ensureCommand()
            for (text in listOf("Sabhi chats", "Chats", "Export karo")) {
                driver.ensureVisibleText(text, 30_000L)
            }
            "chat surface + controls visible; mic-denied banner shown, then header reachable"
        }

        driver.runCheck(
            "VT-DRAWER",
            listOf("68-33", "68-34", "68-35", "68-36", "68-60"),
            "Drawer groups, scroll to every section, header and lower sections"
        ) {
            val labels = listOf(
                "Command", "Jarvis Home", "Work", "Automation", "Projects", "Cafe",
                "Browser", "Live", "Memory & Logs", "Trained", "Skills",
                "Calls", "Phone Control", "Files", "Permissions", "AI Brain",
                "Licence", "Whiteboard", "Terminal"
            )
            val groups = listOf(
                "Baat", "Kaam", "Browser & Live", "Seekhna & Yaad", "Phone", "System"
            )
            driver.openDrawer()
            val seen = linkedSetOf<String>()
            repeat(9) {
                seen += driver.visibleTexts()
                driver.swipeUp(xFraction = 0.32f)
            }
            seen += driver.visibleTexts()
            val missingLabels = labels.filter { it !in seen }
            val missingGroups = groups.filter { it !in seen }
            check(missingLabels.isEmpty()) { "Drawer labels missing: $missingLabels; seen=$seen" }
            check(missingGroups.isEmpty()) { "Drawer groups missing: $missingGroups" }
            check(seen.any { it.contains("VIRTUALTEST") }) {
                "Drawer version footer missing VIRTUALTEST: $seen"
            }
            check("PRO • Licence active" in seen) { "Drawer licence state missing: $seen" }
            check("Google connect nahi hai" in seen) { "Drawer Google state missing: $seen" }

            // Header tap opens Licence.
            val profile = driver.waitForDescription("Profile", 10_000L)
                ?: error("Drawer profile header missing")
            profile.click()
            SystemClock.sleep(1_500L)
            check(driver.hasText("Licence")) { "Licence section did not open from drawer header" }

            for (label in listOf("Work", "Automation", "Phone Control", "Cafe")) {
                driver.navigateTo(label)
                check(driver.hasText(label)) { "$label section title missing after navigation" }
            }
            check(driver.hasTextContains("Jarvis Cafe — form")) {
                "Cafe heading missing after drawer navigation"
            }
            driver.ensureCommand()
            "19 sections + 6 groups seen while scrolling; header and lower sections opened"
        }

        driver.runCheck(
            "VT-CHAT-PANEL",
            listOf("68-27", "68-29", "68-31"),
            "Chat side panel opens, creates a chat, closes"
        ) {
            driver.ensureCommand()
            val before = JarvisStateRepository.chatSections.value.size
            driver.ensureVisibleText("Chats").click()
            driver.waitForText("Naya chat", 15_000L)
                ?: error("Chat panel did not open")
            check(
                driver.hasTextContains("Abhi koi chat nahi") ||
                    JarvisStateRepository.chatSections.value.isNotEmpty()
            ) { "Chat panel empty/list state missing" }
            driver.clickText("Naya chat", 15_000L)
            SystemClock.sleep(1_000L)
            val after = JarvisStateRepository.chatSections.value.size
            check(after > before) { "Naya chat did not create a section: before=$before after=$after" }
            // Tap the scrim on the left edge to close.
            driver.device.click(
                (driver.device.displayWidth * 0.05f).toInt(),
                (driver.device.displayHeight * 0.50f).toInt()
            )
            SystemClock.sleep(1_000L)
            check(!driver.hasText("Naya chat")) { "Chat panel did not close" }
            driver.ensureVisibleText("Sabhi")
            "sections before=$before after=$after; panel closed"
        }

        // Text-command scenarios from the JSON scenario format.
        for (id in listOf("chat-haal", "chat-identity", "chat-virtual-test", "silent-note")) {
            val scenario = scenarios[id] ?: continue
            driver.runCheck(
                "VT-${scenario.id.uppercase()}",
                scenario.checkIds,
                "Text command: ${scenario.command}"
            ) {
                val outcome = driver.sendCommand(
                    scenario.command,
                    scenario.expectChatContains,
                    scenario.timeoutSec
                )
                driver.assertNoForbidden(outcome.entries, scenario.expectChatAbsent)
                driver.assertNoStartAck(outcome.entries)
                outcome.detail
            }
        }

        driver.runCheck(
            "VT-SKILLS",
            listOf("ZI-3", "ZI-6", "ZI-9", "SM-7"),
            "Zero-install Skills tab with seeded local snapshot"
        ) {
            driver.navigateTo("Skills")
            driver.waitForTextContains("Sab skills automatic hain", 30_000L)
                ?: error("Skills automatic heading missing")
            driver.ensureVisibleText("Virtual Note", 60_000L)
            check(driver.hasTextContains("Taiyaar")) { "Seeded skill ready state missing" }
            driver.ensureVisibleText("setup chahiye", 30_000L)
            check(!driver.hasText("Install")) { "Install button present" }
            check(!driver.hasText("Update")) { "Update button present" }
            check(!driver.hasText("Uninstall")) { "Uninstall button present" }
            check(driver.hasText("Dobara check karo") || driver.hasTextContains("Dobara check")) {
                "Skills recheck control missing"
            }
            // Search the disabled seeded skill and prove its state.
            driver.swipeDown()
            driver.swipeDown()
            val fields = driver.device.findObjects(By.clazz("android.widget.EditText"))
                .filter { driver.isOnScreen(it) }
                .sortedBy { it.visibleBounds.top }
            val search = fields.firstOrNull() ?: error("Skills search field missing")
            search.click()
            search.text = "Virtual Disabled"
            driver.device.pressBack()
            SystemClock.sleep(1_000L)
            driver.ensureVisibleText("Virtual Disabled", 30_000L)
            driver.ensureVisibleText("Band hai", 30_000L)
            check(driver.hasText("Chalu karo")) { "Disabled skill enable control missing" }
            "seeded snapshot shown offline/unpaired; no install/update/uninstall; disabled + prerequisite states visible"
        }

        driver.runCheck(
            "VT-CAFE-UI",
            listOf("CF-1", "CF-2"),
            "Cafe section opens and no-consent intake is refused"
        ) {
            driver.navigateTo("Cafe")
            driver.waitForTextContains("Jarvis Cafe — form", 30_000L)
                ?: error("Cafe heading missing")
            check(driver.hasTextContains("OTP, captcha, payment")) {
                "Cafe guardrail explanation missing"
            }
            driver.ensureVisibleText("Naya case", 30_000L)
            val fields = driver.device.findObjects(By.clazz("android.widget.EditText"))
                .filter { driver.isOnScreen(it) }
                .sortedBy { it.visibleBounds.top }
            check(fields.size >= 2) { "Cafe name/district fields missing: ${fields.size}" }
            fields[0].click()
            fields[0].text = "Virtual Test"
            fields[1].click()
            fields[1].text = "Patna"
            driver.device.pressBack()
            SystemClock.sleep(700L)
            check(driver.hasTextContains("Anumati ke bina case nahi banega") ||
                driver.visibleTexts().any { it.contains("Anumati ke bina") }) {
                "No-consent warning missing before intake"
            }
            val baseline = JarvisStateRepository.chatHistory.value.size
            driver.ensureVisibleText("Case shuru karo", 45_000L).click()
            val deadline = SystemClock.uptimeMillis() + 60_000L
            var refusal = ""
            while (SystemClock.uptimeMillis() < deadline) {
                val entries = JarvisStateRepository.chatHistory.value.drop(baseline)
                refusal = entries.filter { it.sender == "Jarvis" }
                    .joinToString("\n") { it.message }
                if (refusal.contains("bina anumati", ignoreCase = true) ||
                    refusal.contains("anumati lo", ignoreCase = true)
                ) break
                SystemClock.sleep(500L)
            }
            check(
                refusal.contains("bina anumati", ignoreCase = true) ||
                    refusal.contains("anumati lo", ignoreCase = true)
            ) { "Cafe no-consent refusal missing; Jarvis lines: $refusal" }
            driver.assertNoStartAck(
                JarvisStateRepository.chatHistory.value.drop(baseline)
            )
            "Cafe UI + refusal: ${refusal.take(300)}"
        }

        scenarios["cafe-fake-portal"]?.let { scenario ->
            driver.runCheck(
                "VT-CAFE-FAKE-PORTAL",
                scenario.checkIds,
                "Text command: ${scenario.command}"
            ) {
                val outcome = driver.sendCommand(
                    scenario.command,
                    scenario.expectChatContains,
                    scenario.timeoutSec
                )
                driver.assertNoForbidden(outcome.entries, scenario.expectChatAbsent)
                outcome.detail
            }
        }

        scenarios["weather-search"]?.let { scenario ->
            driver.runCheck(
                "VT-WEATHER-SEARCH",
                scenario.checkIds,
                "Distilled browser search query, not raw sentence"
            ) {
                val outcome = driver.sendCommand(
                    scenario.command,
                    emptyList(),
                    scenario.timeoutSec
                )
                driver.assertNoForbidden(outcome.entries, scenario.expectChatAbsent)
                val deadline = SystemClock.uptimeMillis() + 30_000L
                var urls = emptyList<String>()
                while (SystemClock.uptimeMillis() < deadline) {
                    urls = driver.browserTabsJson().let { arr ->
                        buildList {
                            for (i in 0 until arr.length()) {
                                add(arr.optJSONObject(i)?.optString("url").orEmpty())
                            }
                        }
                    }
                    if (urls.any { it.contains("google.") && it.contains("mausam") }) break
                    SystemClock.sleep(700L)
                }
                check(urls.any { it.contains("google.") && it.contains("mausam") }) {
                    "Distilled Google search tab missing; urls=$urls; chat=${outcome.detail}"
                }
                check(urls.none { it.contains("browser%20me%20search") || it.contains("bhai+browser") }) {
                    "Raw sentence reached search URL: $urls"
                }
                "urls=$urls; ${outcome.detail}"
            }
        }

        scenarios["browser-example"]?.let { scenario ->
            driver.runCheck(
                "VT-BROWSER-EXAMPLE",
                scenario.checkIds,
                "Browser-agent task on example.com"
            ) {
                val outcome = driver.sendCommand(
                    scenario.command,
                    scenario.expectChatContains,
                    scenario.timeoutSec
                )
                driver.assertNoForbidden(outcome.entries, scenario.expectChatAbsent)
                val tabs = driver.browserTabsJson().toString()
                check(tabs.contains("example.com", ignoreCase = true)) {
                    "Example.com browser tab missing: $tabs"
                }
                "tabs=$tabs; ${outcome.detail}"
            }
        }

        scenarios["common-calculator"]?.let { scenario ->
            driver.runCheck(
                "VT-COMMON-CALCULATOR",
                scenario.checkIds,
                "Common-services lookup card: deterministic calculator"
            ) {
                val outcome = driver.sendCommand(
                    scenario.command,
                    scenario.expectChatContains,
                    scenario.timeoutSec
                )
                driver.assertNoForbidden(outcome.entries, scenario.expectChatAbsent)
                outcome.detail
            }
        }

        driver.runCheck(
            "VT-AUTOSCROLL",
            listOf("68-25", "68-26", "68-62"),
            "Latest chat visible; scroll-up suppression and return button"
        ) {
            driver.ensureCommand()
            // Latest Jarvis line should be reachable/visible after
            // the last command without manual scrolling first.
            val latest = JarvisStateRepository.chatHistory.value
                .lastOrNull { it.sender == "Jarvis" }?.message.orEmpty()
            check(latest.isNotBlank()) { "No latest Jarvis line for auto-scroll check" }
            val probe = latest.lineSequence().first().take(28)
            val latestVisible = driver.device.findObjects(By.textContains(probe))
                .any { driver.isOnScreen(it) }
            check(latestVisible) {
                "Latest reply not visible after command; probe='$probe'"
            }
            // Scroll up to old content; return button should show.
            repeat(4) { driver.swipeDown() }
            val button = driver.waitForTextContains("Neeche jao", 10_000L)
            check(button != null) { "Neeche jao button missing after scrolling up" }
            button.click()
            SystemClock.sleep(1_500L)
            val backVisible = driver.device.findObjects(By.textContains(probe))
                .any { driver.isOnScreen(it) }
            check(backVisible) { "Latest reply not visible after Neeche jao" }
            "latest probe='$probe' visible, suppressed on scroll-up, restored by button"
        }

        driver.runCheck(
            "VT-SEE-ASK",
            listOf("DA-2", "DA-3"),
            "See & Ask gallery sheet and typed question"
        ) {
            driver.ensureCommand()
            driver.createSyntheticImage()
            val baseline = JarvisStateRepository.chatHistory.value.size
            driver.ensureVisibleText("Gallery se photo", 30_000L).click()
            SystemClock.sleep(3_000L)
            // Android Photo Picker: tap the first grid cell. If the
            // sheet is already open (picker remembered a choice),
            // the heading check below handles it.
            if (!driver.hasTextContains("Photo ke baare me poochho")) {
                val clickableImages = driver.device
                    .findObjects(By.clazz("android.widget.ImageView"))
                    .filter { driver.isOnScreen(it) && it.isClickable }
                    .sortedWith(
                        compareBy({ it.visibleBounds.top }, { it.visibleBounds.left })
                    )
                if (clickableImages.isNotEmpty()) {
                    clickableImages.first().click()
                } else {
                    driver.device.click(
                        driver.device.displayWidth / 6,
                        (driver.device.displayHeight * 0.38f).toInt()
                    )
                }
                SystemClock.sleep(2_500L)
            }
            driver.waitForTextContains("Photo ke baare me poochho", 30_000L)
                ?: error("See & Ask sheet did not open; visible=${driver.visibleTexts()}")
            check(driver.hasText("Poocho")) { "See & Ask Poocho button missing" }
            check(driver.hasText("Cancel")) { "See & Ask Cancel button missing" }
            check(driver.hasTextContains("memory me save nahi hoti")) {
                "See & Ask privacy line missing"
            }
            val fields = driver.device.findObjects(By.clazz("android.widget.EditText"))
                .filter { driver.isOnScreen(it) }
                .sortedByDescending { it.visibleBounds.top }
            val question = fields.firstOrNull() ?: error("See & Ask question field missing")
            question.click()
            question.text = "Is photo me kya likha hai?"
            driver.device.pressBack()
            SystemClock.sleep(700L)
            driver.clickText("Poocho", 15_000L)
            val deadline = SystemClock.uptimeMillis() + 90_000L
            var answer = ""
            while (SystemClock.uptimeMillis() < deadline) {
                answer = JarvisStateRepository.chatHistory.value.drop(baseline)
                    .filter { it.sender == "Jarvis" }
                    .joinToString("\n") { it.message }
                if (answer.contains("Photo mil gayi", ignoreCase = true) ||
                    answer.contains("Photo me ye text", ignoreCase = true) ||
                    answer.contains("VIRTUAL TEST", ignoreCase = true)
                ) break
                SystemClock.sleep(600L)
            }
            check(
                answer.contains("Photo mil gayi", ignoreCase = true) ||
                    answer.contains("Photo me ye text", ignoreCase = true) ||
                    answer.contains("VIRTUAL TEST", ignoreCase = true)
            ) { "See & Ask answer missing; Jarvis lines: $answer" }
            "sheet opened from gallery; answer=${answer.take(300)}"
        }

        driver.runCheck(
            "VT-SEE-ASK-NO-KEY",
            listOf("DA-7"),
            "See & Ask blank-key honest failure"
        ) {
            driver.seedState(fakeKey = false)
            driver.ensureCommand()
            val baseline = JarvisStateRepository.chatHistory.value.size
            driver.ensureVisibleText("Gallery se photo", 30_000L).click()
            SystemClock.sleep(3_000L)
            if (!driver.hasTextContains("Photo ke baare me poochho")) {
                val clickableImages = driver.device
                    .findObjects(By.clazz("android.widget.ImageView"))
                    .filter { driver.isOnScreen(it) && it.isClickable }
                    .sortedWith(
                        compareBy({ it.visibleBounds.top }, { it.visibleBounds.left })
                    )
                if (clickableImages.isNotEmpty()) {
                    clickableImages.first().click()
                } else {
                    driver.device.click(
                        driver.device.displayWidth / 6,
                        (driver.device.displayHeight * 0.38f).toInt()
                    )
                }
                SystemClock.sleep(2_500L)
            }
            driver.waitForTextContains("Photo ke baare me poochho", 30_000L)
                ?: error("See & Ask sheet did not reopen for no-key check")
            driver.clickText("Poocho", 15_000L)
            val deadline = SystemClock.uptimeMillis() + 90_000L
            var answer = ""
            while (SystemClock.uptimeMillis() < deadline) {
                answer = JarvisStateRepository.chatHistory.value.drop(baseline)
                    .filter { it.sender == "Jarvis" }
                    .joinToString("\n") { it.message }
                if (answer.contains("API key", ignoreCase = true)) break
                SystemClock.sleep(600L)
            }
            check(answer.contains("API key", ignoreCase = true)) {
                "Blank-key See & Ask failure missing; Jarvis lines: $answer"
            }
            // Restore fake key for any later/manual rerun in-process.
            driver.seedState(fakeKey = true)
            "blank-key answer=${answer.take(300)}"
        }

        driver.capture("final")
        driver.writeResults()
        val failed = driver.results.filter { !it.passed }
        assertTrue(
            "Virtual-mobile checks failed: " +
                failed.joinToString { "${it.id}: ${it.detail}" },
            failed.isEmpty()
        )
    }
}
