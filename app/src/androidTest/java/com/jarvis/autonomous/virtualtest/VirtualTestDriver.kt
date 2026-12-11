package com.jarvis.autonomous.virtualtest

import android.app.Instrumentation
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.agent.VirtualTestLlm
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ChatEntry
import com.jarvis.autonomous.data.InstalledSkills
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.ui.JarvisBackgroundBrowser
import com.jarvis.autonomous.ui.LicencePrefs
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** One text-command scenario from virtual-test-scenarios.json. */
data class VirtualScenario(
    val id: String,
    val checkIds: List<String>,
    val command: String,
    val expectChatContains: List<String>,
    val expectChatAbsent: List<String>,
    val timeoutSec: Long
)

/** One exercised check. A check is recorded only after it really ran. */
data class VirtualCheckResult(
    val id: String,
    val checkIds: List<String>,
    val name: String,
    val passed: Boolean,
    val detail: String,
    val durationMs: Long,
    val screenshot: String,
    val hierarchy: String
)

data class VirtualCommandOutcome(
    val baseline: Int,
    val entries: List<ChatEntry>,
    val detail: String
)

/**
 * Virtual-mobile driver: seeds synthetic state, drives the real
 * Command chat UI with UIAutomator, waits on the real chat
 * repository, and writes screenshots/hierarchies/chat snapshots
 * for the workflow artifact. It never uses the microphone.
 */
class VirtualTestDriver(private val instrumentation: Instrumentation) {
    val targetContext: Context = instrumentation.targetContext
    private val testContext: Context = instrumentation.context
    val device: UiDevice = UiDevice.getInstance(instrumentation)

    val artifactDir: File =
        File(
            targetContext.getExternalFilesDir(null) ?: targetContext.filesDir,
            "virtual-test"
        ).apply { mkdirs() }

    val results = mutableListOf<VirtualCheckResult>()
    private val startedAtMs = System.currentTimeMillis()

    fun loadScenarios(): List<VirtualScenario> {
        val raw = testContext.assets.open("virtual-test-scenarios.json")
            .bufferedReader().use { it.readText() }
        val arr = JSONObject(raw).optJSONArray("scenarios") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    VirtualScenario(
                        id = o.optString("id"),
                        checkIds = o.optJSONArray("checkIds").toStringList(),
                        command = o.optString("command"),
                        expectChatContains = o.optJSONArray("expectChatContains").toStringList(),
                        expectChatAbsent = o.optJSONArray("expectChatAbsent").toStringList(),
                        timeoutSec = o.optLong("timeoutSec", 60L).coerceIn(10L, 180L)
                    )
                )
            }
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    /**
     * Synthetic CI state only. The sentinel key is refused unless
     * this is the virtualTest build type, so a debug/release
     * androidTest run can never send it to a real provider.
     */
    fun seedState(fakeKey: Boolean = true) {
        check(!fakeKey || BuildConfig.VIRTUAL_TEST) {
            "Refusing to seed the virtual-test sentinel outside virtualTest build"
        }
        JarvisStore.load(targetContext)
        InstalledSkills.init(targetContext)

        val prefs = JarvisPreferences(targetContext)
        prefs.provider = AiProvider.GEMINI
        prefs.apiKey = if (fakeKey) VirtualTestLlm.FAKE_API_KEY else ""
        prefs.swaraEnabled = false
        prefs.wakeWordEnabled = false
        prefs.floatingOverlayEnabled = false
        prefs.liveModeEnabled = false
        prefs.offlineSttEnabled = false
        prefs.shizukuAgentHandsAllowed = false
        prefs.shizukuGuardEnabled = false
        prefs.phoneControlEnabled = false
        prefs.watchdogEnabled = false
        prefs.speculationEnabled = false
        prefs.delegateEnabled = false
        prefs.notificationTriageEnabled = false
        prefs.jarvisTalksEnabled = false
        prefs.callAutoAnswerEnabled = false
        prefs.callRecordingEnabled = false
        prefs.pairingPaired = false
        prefs.pairingDeviceId = "virtual-test-device"
        prefs.pairingTenantId = "virtual-test-tenant"
        prefs.pairingPairedAtMs = 0L
        prefs.skillsBlocklistCleared = true
        prefs.skillsSyncPending = false
        prefs.lastSkillsSyncMs = System.currentTimeMillis()

        targetContext.getSharedPreferences(LicencePrefs.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(LicencePrefs.KEY_ACTIVATED, true)
            .commit()

        val skills = JSONArray()
            .put(
                skillJson(
                    id = "virtual-test-note",
                    name = "Virtual Note",
                    description = "Synthetic note playbook for virtual-mobile tests",
                    category = "virtual",
                    tier = "free",
                    trigger = "virtual note banao",
                    instructions = "Note taiyaar karo aur sirf result batao.",
                    enabled = true
                )
            )
            .put(
                skillJson(
                    id = "virtual-test-accessibility",
                    name = "Virtual Accessibility Setup",
                    description = "Synthetic prerequisite-badge skill",
                    category = "accessibility",
                    tier = "free",
                    trigger = "virtual accessibility check",
                    instructions = "Setup state batao.",
                    enabled = true
                )
            )
            .put(
                skillJson(
                    id = "virtual-test-disabled",
                    name = "Virtual Disabled",
                    description = "Synthetic disabled skill",
                    category = "virtual",
                    tier = "pro",
                    trigger = "virtual disabled chalao",
                    instructions = "Ye band hai.",
                    enabled = false
                )
            )
        val section = JSONObject()
            .put("syncedAtMs", System.currentTimeMillis())
            .put("skills", skills)
        JarvisStore.setSection(JarvisStore.SEC_INSTALLED_SKILLS, section)
        targetContext.getSharedPreferences("jarvis_installed_skills", Context.MODE_PRIVATE)
            .edit()
            .putString("installed_skills_json_v1", section.toString())
            .commit()
    }

    private fun skillJson(
        id: String,
        name: String,
        description: String,
        category: String,
        tier: String,
        trigger: String,
        instructions: String,
        enabled: Boolean
    ): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("description", description)
        .put("category", category)
        .put("tier", tier)
        .put("installed", true)
        .put("trigger", trigger)
        .put("instructions", instructions)
        .put("allowedTools", JSONArray())
        .put("steps", JSONArray().put("follow-skill-instructions"))
        .put("gate", "none")
        .put("argsJson", "")
        .put("version", "1.0.0")
        .put("enabled", enabled)
        .put("updateAvailable", false)
        .put("latestVersion", "")

    fun enableAccessibilityService() {
        val component =
            "${targetContext.packageName}/com.jarvis.autonomous.service.JarvisAccessibilityService"
        runCatching {
            instrumentation.uiAutomation.executeShellCommand(
                "settings put secure enabled_accessibility_services $component"
            ).close()
            instrumentation.uiAutomation.executeShellCommand(
                "settings put secure accessibility_enabled 1"
            ).close()
        }
        SystemClock.sleep(1_500L)
    }

    fun grantMicrophoneAndRelaunch() {
        instrumentation.uiAutomation.grantRuntimePermission(
            targetContext.packageName,
            android.Manifest.permission.RECORD_AUDIO
        )
        launchApp()
    }

    fun launchApp() {
        enableAccessibilityService()
        val intent = targetContext.packageManager
            .getLaunchIntentForPackage(targetContext.packageName)
            ?: error("No launcher intent for ${targetContext.packageName}")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        targetContext.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(targetContext.packageName).depth(0)), 20_000L)
        handlePermissionDialogs(20_000L)
        val launchDeadline = SystemClock.uptimeMillis() + 90_000L
        var commandVisible = false
        while (SystemClock.uptimeMillis() < launchDeadline) {
            dismissSystemDialogs()
            if (hasText("Conversation & Action Transcript") ||
                hasDescription("Document upload")
            ) {
                commandVisible = true
                break
            }
            handlePermissionDialogs(2_000L)
            SystemClock.sleep(500L)
        }
        check(commandVisible) { "Jarvis Command UI did not appear" }
        // Let async chat restore / service start settle before the
        // first baseline is taken.
        SystemClock.sleep(2_000L)
        handlePermissionDialogs(3_000L)
    }

    /** Dismiss emulator system ANR dialogs that can cover the app. */
    fun dismissSystemDialogs(): Boolean {
        val anr = device.findObject(By.textContains("isn't responding"))
            ?: device.findObject(By.textContains("isn’t responding"))
        if (anr != null) {
            device.findObject(By.text("Wait"))?.click()
                ?: device.findObject(By.text("Close app"))?.click()
            SystemClock.sleep(1_000L)
            return true
        }
        return false
    }

    /** Deny microphone (and any other runtime prompt) deterministically. */
    fun handlePermissionDialogs(timeoutMs: Long) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        val denyLabels = listOf("Don't allow", "Don’t allow", "Deny", "No thanks", "Not now")
        while (SystemClock.uptimeMillis() < deadline) {
            if (dismissSystemDialogs()) continue
            var clicked = false
            for (label in denyLabels) {
                val obj = device.findObject(By.text(label))
                if (obj != null) {
                    obj.click()
                    clicked = true
                    SystemClock.sleep(700L)
                    break
                }
            }
            if (!clicked) {
                if (device.currentPackageName == targetContext.packageName) return
                SystemClock.sleep(400L)
            }
        }
    }

    private fun waitPolling(timeoutMs: Long, find: () -> UiObject2?): UiObject2? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            dismissSystemDialogs()
            find()?.let { return it }
            SystemClock.sleep(400L)
        }
        dismissSystemDialogs()
        return find()
    }

    fun waitForText(text: String, timeoutMs: Long = 20_000L): UiObject2? =
        waitPolling(timeoutMs) { device.findObject(By.text(text)) }

    fun waitForTextContains(text: String, timeoutMs: Long = 20_000L): UiObject2? =
        waitPolling(timeoutMs) { device.findObject(By.textContains(text)) }

    fun waitForDescription(desc: String, timeoutMs: Long = 20_000L): UiObject2? =
        waitPolling(timeoutMs) { device.findObject(By.desc(desc)) }

    fun hasText(text: String): Boolean = device.hasObject(By.text(text))

    fun hasTextContains(text: String): Boolean = device.hasObject(By.textContains(text))

    fun hasDescription(desc: String): Boolean = device.hasObject(By.desc(desc))

    fun hierarchyText(): String {
        val file = File(artifactDir, "hierarchy-current.xml")
        return runCatching {
            FileOutputStream(file).use { device.dumpWindowHierarchy(it) }
            file.readText()
        }.getOrDefault("")
    }

    fun clickText(text: String, timeoutMs: Long = 20_000L): UiObject2 {
        val obj = waitForText(text, timeoutMs)
            ?: error("Text not found: $text")
        obj.click()
        device.waitForIdle(3_000L)
        return obj
    }

    fun clickTextContains(text: String, timeoutMs: Long = 20_000L): UiObject2 {
        val obj = waitForTextContains(text, timeoutMs)
            ?: error("Text containing not found: $text")
        obj.click()
        device.waitForIdle(3_000L)
        return obj
    }

    fun clickDescription(desc: String, timeoutMs: Long = 20_000L): UiObject2 {
        val obj = waitForDescription(desc, timeoutMs)
            ?: error("Content description not found: $desc")
        obj.click()
        device.waitForIdle(3_000L)
        return obj
    }

    fun swipeUp(xFraction: Float = 0.5f, steps: Int = 18) {
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(
            (w * xFraction).toInt(), (h * 0.78f).toInt(),
            (w * xFraction).toInt(), (h * 0.30f).toInt(),
            steps
        )
        device.waitForIdle(2_000L)
        SystemClock.sleep(500L)
    }

    fun swipeDown(xFraction: Float = 0.5f, steps: Int = 18) {
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(
            (w * xFraction).toInt(), (h * 0.30f).toInt(),
            (w * xFraction).toInt(), (h * 0.78f).toInt(),
            steps
        )
        device.waitForIdle(2_000L)
        SystemClock.sleep(500L)
    }

    fun openDrawer() {
        dismissSystemDialogs()
        if (hasText("Baat") && hasText("Command")) return
        val menu = waitForDescription("Menu kholo", 3_000L)
        if (menu != null) {
            menu.click()
            if (waitForText("Baat", 5_000L) != null) return
        }
        // Material3 TopAppBar exposes the hamburger as a clickable node
        // without its icon description in UIAutomator on API 35, and the
        // mic-denied banner can cover it visually. Tap its position
        // directly. Do not use a left-edge swipe: on API 35 that is the
        // system Back gesture and leaves the app (run 48801904580).
        repeat(3) {
            dismissSystemDialogs()
            device.click(
                (device.displayWidth * 0.07f).toInt(),
                (device.displayHeight * 0.063f).toInt()
            )
            if (waitForText("Baat", 5_000L) != null) return
        }
        error("Drawer did not open")
    }

    fun closeDrawerIfOpen() {
        if (hasText("Baat") && hasDescription("Profile")) {
            device.pressBack()
            SystemClock.sleep(700L)
        }
    }

    /**
     * Open a drawer section by visible label, scrolling the drawer
     * until it appears. Returns every label seen while scrolling.
     */
    fun navigateTo(label: String): Set<String> {
        val seen = linkedSetOf<String>()
        openDrawer()
        // Search from wherever the drawer scroll state was left:
        // down-list first, then back to the top, then down again.
        val moves = listOf(
            { swipeUp(xFraction = 0.32f) },
            { swipeDown(xFraction = 0.32f) },
            { swipeUp(xFraction = 0.32f) }
        )
        for (move in moves) {
            repeat(8) {
                seen += visibleTexts()
                val target = drawerTarget(label)
                if (target != null) {
                    target.click()
                    device.waitForIdle(4_000L)
                    SystemClock.sleep(1_000L)
                    return seen
                }
                move()
            }
        }
        seen += visibleTexts()
        error("Drawer section not reachable: $label; seen=${seen.sorted()}")
    }

    private fun drawerTarget(label: String): UiObject2? =
        device.findObjects(By.text(label))
            .filter {
                it.visibleBounds.left < device.displayWidth * 0.85f &&
                    it.visibleBounds.top > device.displayHeight * 0.12f &&
                    it.visibleBounds.centerY() in 0 until device.displayHeight
            }
            .sortedByDescending { it.visibleBounds.top }
            .firstOrNull()

    fun visibleTexts(): Set<String> {
        val hierarchy = hierarchyText()
        val texts = Regex("""text="([^"]*)"""")
            .findAll(hierarchy)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toSet()
        val descriptions = Regex("""content-desc="([^"]*)"""")
            .findAll(hierarchy)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toSet()
        return texts + descriptions
    }

    /** Scroll the main content until [text] is actually on screen. */
    fun ensureVisibleText(text: String, timeoutMs: Long = 30_000L): UiObject2 {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var direction = -1 // -1 = reveal upper content, 1 = lower
        var stepsInDirection = 0
        while (SystemClock.uptimeMillis() < deadline) {
            dismissSystemDialogs()
            val obj = device.findObjects(By.text(text))
                .firstOrNull { isOnScreen(it) }
                ?: device.findObjects(By.textContains(text))
                    .firstOrNull { isOnScreen(it) }
            if (obj != null) return obj
            if (direction < 0) swipeDown() else swipeUp()
            stepsInDirection++
            if (stepsInDirection >= 5) {
                direction = -direction
                stepsInDirection = 0
            }
        }
        error("Text never became visible: $text")
    }

    fun ensureVisibleDescription(desc: String, timeoutMs: Long = 30_000L): UiObject2 {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var direction = 1
        var stepsInDirection = 0
        while (SystemClock.uptimeMillis() < deadline) {
            val obj = device.findObjects(By.desc(desc)).firstOrNull { isOnScreen(it) }
            if (obj != null) return obj
            if (direction > 0) swipeUp() else swipeDown()
            stepsInDirection++
            if (stepsInDirection >= 5) {
                direction = -direction
                stepsInDirection = 0
            }
        }
        error("Description never became visible: $desc")
    }

    fun isOnScreen(obj: UiObject2): Boolean {
        val b = obj.visibleBounds
        return b.width() > 0 && b.height() > 0 &&
            b.centerX() in 0 until device.displayWidth &&
            b.centerY() in 0 until device.displayHeight
    }

    fun ensureCommand() {
        closeDrawerIfOpen()
        if (hasDescription("Document upload") &&
            device.hasObject(By.clazz("android.widget.EditText"))
        ) return
        navigateTo("Command")
        waitForDescription("Document upload", 30_000L)
            ?: error("Command bottom bar did not appear")
    }

    private fun commandField(): UiObject2 {
        val fields = device.findObjects(By.clazz("android.widget.EditText"))
            .filter { it.visibleBounds.height() > 0 && it.visibleBounds.width() > 0 }
            .sortedByDescending { it.visibleBounds.top }
        return fields.firstOrNull() ?: error("Command text field not found")
    }

    fun waitForAgentIdle(timeoutMs: Long): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (JarvisStateRepository.agentState.value.name == "IDLE") return true
            SystemClock.sleep(400L)
        }
        return JarvisStateRepository.agentState.value.name == "IDLE"
    }

    /**
     * Type one command into the real chat field, tap Send, then
     * wait for the expected Jarvis chat lines. Completion is the
     * expected chat evidence plus a short settle; agent state is
     * recorded in the detail rather than hidden.
     */
    fun sendCommand(
        command: String,
        expectContains: List<String>,
        timeoutSec: Long
    ): VirtualCommandOutcome {
        ensureCommand()
        waitForAgentIdle(45_000L)
        val baseline = JarvisStateRepository.chatHistory.value.size
        val field = commandField()
        field.click()
        SystemClock.sleep(500L)
        field.text = command
        SystemClock.sleep(500L)
        // Hide keyboard so it cannot cover Send; text stays.
        device.pressBack()
        SystemClock.sleep(700L)
        val send = waitForDescription("Send", 10_000L)
            ?: error("Send button did not appear for command: $command")
        send.click()

        val deadline = SystemClock.uptimeMillis() + timeoutSec * 1_000L
        var entries = emptyList<ChatEntry>()
        while (SystemClock.uptimeMillis() < deadline) {
            entries = JarvisStateRepository.chatHistory.value.drop(baseline)
            val jarvisText = entries.filter { it.sender == "Jarvis" }
                .joinToString("\n") { it.message }
            val userSeen = entries.any { it.sender == "You" }
            val expectedSeen = expectContains.all {
                jarvisText.contains(it, ignoreCase = true)
            }
            if (userSeen && expectedSeen && entries.any { it.sender == "Jarvis" }) {
                // Settle: catch a trailing ack/process line too.
                SystemClock.sleep(1_800L)
                entries = JarvisStateRepository.chatHistory.value.drop(baseline)
                break
            }
            SystemClock.sleep(500L)
        }
        entries = JarvisStateRepository.chatHistory.value.drop(baseline)
        val jarvisText = entries.filter { it.sender == "Jarvis" }
            .joinToString("\n") { it.message }
        check(entries.any { it.sender == "You" }) {
            "User line never posted for command: $command; entries=$entries"
        }
        check(entries.any { it.sender == "Jarvis" }) {
            "No Jarvis reply within ${timeoutSec}s for command: $command"
        }
        for (expected in expectContains) {
            check(jarvisText.contains(expected, ignoreCase = true)) {
                "Expected chat text missing: '$expected'; Jarvis lines: $jarvisText"
            }
        }
        val idle = waitForAgentIdle(20_000L)
        return VirtualCommandOutcome(
            baseline = baseline,
            entries = entries,
            detail = "agentIdle=$idle; jarvis=${jarvisText.take(500)}"
        )
    }

    fun assertNoForbidden(entries: List<ChatEntry>, forbidden: List<String>) {
        val jarvisText = entries.filter { it.sender == "Jarvis" }
            .joinToString("\n") { it.message }
        for (word in forbidden) {
            check(!jarvisText.contains(word, ignoreCase = true)) {
                "Forbidden chat text '$word' appeared: $jarvisText"
            }
        }
    }

    fun assertNoStartAck(entries: List<ChatEntry>) {
        assertNoForbidden(
            entries,
            listOf(
                "ho raha hai",
                "haan bhai, ho",
                "main soch raha",
                "plan ban raha",
                "kaam shuru kar raha",
                "process chal raha"
            )
        )
    }

    fun capture(name: String): Pair<String, String> {
        val safe = name.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-").trim('-')
            .ifBlank { "capture" }
        val shot = File(artifactDir, "$safe.png")
        val hier = File(artifactDir, "$safe.xml")
        runCatching { device.takeScreenshot(shot) }
        runCatching {
            FileOutputStream(hier).use { device.dumpWindowHierarchy(it) }
        }
        runCatching {
            File(artifactDir, "$safe-chat.json")
                .writeText(chatSnapshotJson().toString(2))
        }
        return shot.name to hier.name
    }

    fun chatSnapshotJson(): JSONObject {
        val arr = JSONArray()
        for (entry in JarvisStateRepository.chatHistory.value) {
            arr.put(
                JSONObject()
                    .put("sender", entry.sender)
                    .put("message", entry.message)
                    .put("tsMs", entry.tsMs)
                    .put("sectionId", entry.sectionId)
            )
        }
        val sections = JSONArray()
        for (section in JarvisStateRepository.chatSections.value) {
            sections.put(
                JSONObject()
                    .put("id", section.id)
                    .put("title", section.title)
                    .put("createdAtMs", section.createdAtMs)
            )
        }
        return JSONObject()
            .put("agentState", JarvisStateRepository.agentState.value.name)
            .put("chat", arr)
            .put("sections", sections)
            .put("browserTabs", browserTabsJson())
    }

    fun browserTabsJson(): JSONArray {
        val arr = JSONArray()
        var states: List<com.jarvis.autonomous.data.BrowserTabState> = emptyList()
        runCatching {
            instrumentation.runOnMainSync {
                states = JarvisBackgroundBrowser.listTabStates()
            }
        }
        for (tab in states) {
            arr.put(
                JSONObject()
                    .put("tabId", tab.tabId)
                    .put("kind", tab.kind.name)
                    .put("url", tab.url)
                    .put("title", tab.title)
                    .put("purpose", tab.purpose)
            )
        }
        return arr
    }

    /** Insert one synthetic image so the real gallery picker has a photo. */
    fun createSyntheticImage(): Uri {
        val bitmap = Bitmap.createBitmap(900, 560, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(236, 211, 181))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(126, 16, 29)
            textSize = 72f
            isFakeBoldText = true
        }
        canvas.drawText("VIRTUAL TEST", 90f, 250f, paint)
        paint.textSize = 44f
        canvas.drawText("Jarvis See & Ask", 90f, 340f, paint)

        val name = "jarvis-virtual-test-${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/JarvisVirtualTest")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = targetContext.contentResolver
            .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not insert synthetic gallery image")
        targetContext.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: error("Could not write synthetic gallery image")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            targetContext.contentResolver.update(uri, values, null, null)
        }
        bitmap.recycle()
        return uri
    }

    /**
     * Run one check, record pass/fail, capture evidence either
     * way, and continue with later checks. The test method fails
     * at the end if any recorded check failed.
     */
    fun runCheck(
        id: String,
        checkIds: List<String>,
        name: String,
        block: () -> String
    ): Boolean {
        val start = SystemClock.uptimeMillis()
        var passed = false
        var detail = ""
        try {
            detail = block()
            passed = true
        } catch (t: Throwable) {
            detail = "${t.javaClass.simpleName}: ${t.message ?: "no message"}"
        }
        val (shot, hier) = capture(id)
        results += VirtualCheckResult(
            id = id,
            checkIds = checkIds,
            name = name,
            passed = passed,
            detail = detail.take(2_000),
            durationMs = SystemClock.uptimeMillis() - start,
            screenshot = shot,
            hierarchy = hier
        )
        writeResults()
        return passed
    }

    fun writeResults(): File {
        val checks = JSONArray()
        for (result in results) {
            checks.put(
                JSONObject()
                    .put("id", result.id)
                    .put("checkIds", JSONArray(result.checkIds))
                    .put("name", result.name)
                    .put("passed", result.passed)
                    .put("detail", result.detail)
                    .put("durationMs", result.durationMs)
                    .put("screenshot", result.screenshot)
                    .put("hierarchy", result.hierarchy)
            )
        }
        val root = JSONObject()
            .put("startedAtMs", startedAtMs)
            .put("finishedAtMs", System.currentTimeMillis())
            .put("packageName", targetContext.packageName)
            .put("versionName", BuildConfig.VERSION_NAME)
            .put("versionCode", BuildConfig.VERSION_CODE)
            .put("virtualTestBuild", BuildConfig.VIRTUAL_TEST)
            .put("deviceSdk", Build.VERSION.SDK_INT)
            .put("deviceModel", Build.MODEL)
            .put("passed", results.count { it.passed })
            .put("failed", results.count { !it.passed })
            .put("checks", checks)
            .put("chatSnapshot", chatSnapshotJson())
        val jsonFile = File(artifactDir, "results.json")
        jsonFile.writeText(root.toString(2))

        val summary = buildString {
            appendLine("Jarvis virtual-mobile first batch")
            appendLine("passed=${results.count { it.passed }} failed=${results.count { !it.passed }}")
            for (result in results) {
                appendLine(
                    "${if (result.passed) "PASS" else "FAIL"} ${result.id} " +
                        "[${result.checkIds.joinToString(",")}] ${result.name} — ${result.detail}"
                )
            }
        }
        File(artifactDir, "summary.txt").writeText(summary)
        return jsonFile
    }
}
