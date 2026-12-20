package com.jarvis.autonomous.ui

/**
 * 1.41.0-PRO (vc 106) — UI contracts: the machine-readable interface
 * of every tab/section, so the agent can operate it.
 *
 * The user order is: Jarvis must SEE the whole app — every tab,
 * section and option — and understand the FULL PATTERN of a UI, not
 * just tap coordinates. A contract is the pattern, written down:
 * what the tab is, what the agent can do on it, where that action's
 * state lives, and whether the action needs the user (confirm) or
 * the user/system to finish it (grant, payment, call).
 *
 * The agent reads the contract for a tab before acting on it. The
 * contract does NOT execute anything — the action itself runs
 * through the existing state/API named in [UiAction.stateSource]
 * (the planner, the engines, the state repository). A contract is a
 * promise: the named action exists and the named state source is
 * where it runs.
 *
 * RELEASE GATE — "no contract, no merge" from 1.41.0 on: every tab
 * 0..17 has a contract here. A PR that adds a tab must add its
 * contract (and extend the expected range in [UiContractsTest]) or
 * the harness fails. [validate] is the check.
 *
 * Tab 17 (Jarvis Home) is new in the 1.68.0 amendment: Command
 * (tab 0) is chat-only, and the permanent non-chat blocks moved
 * to tab 17. Transient urgent cards (Talker approval, captcha,
 * doc-confirm, bounce/breaker, mic-fatal, overlay grant) stay in
 * Command ONLY while active.
 *
 * Tab 15 (Automation) had NO contract at the 1.54.0 tip — the
 * 1.65.0 release retrofits it (spec §10 tip-vs-plan correction
 * C1). Tab 16 (Phone Control) is new in 1.65.0.
 *
 * Tab 14 (Live) is in 1.37.0 (PR #44, not merged yet — version
 * order). Its contract lands with this release, written from the
 * 1.37.0 spec, so the tab is operable the day it merges.
 *
 * Pure Kotlin — no Android, no Compose — so it compiles and runs in
 * the local harness as well as in CI.
 */
data class UiAction(
    /** Machine name, e.g. "resumeTask". */
    val name: String,
    /** Plain words: what it does. */
    val description: String,
    /** Where the action runs / whose state it reads, e.g. "TaskRegistry". */
    val stateSource: String,
    /** True when the user must confirm first (money, delete, send, call, live). */
    val gated: Boolean = false,
    /** True when the user/system must finish it (a grant, a PIN, a key). */
    val needsUser: Boolean = false
)

data class UiContract(
    /** Tab id in MainActivity's drawer (0..17). */
    val tabId: Int,
    /** Tab label as the user sees it. */
    val tabName: String,
    /** The screen file that renders it. */
    val screenFile: String,
    /** The actions the agent can perform on this tab. */
    val actions: List<UiAction>,
    /** The state this tab reads. */
    val stateSources: List<String>,
    /** Notes for the agent (limits, gotchas). */
    val notes: String = ""
)

object UiContracts {

    /** Tabs 0..17 live in this tree (15 Automation, 16 Phone Control — 1.65.0; 17 Jarvis Home — 1.68.0 amendment). */
    // 2.3.9 checker minor: tab 30 (Brain Test alag section)
    // gaya — BrainTest AI Brain (tab 2) ke andar mila hai,
    // isliye expected 0..29 aur purana contract saaf.
    // 2.4.2: tab 31 Phone Test (30 reserved, section nahi).
    val EXPECTED_TAB_IDS: List<Int> =
        (0..29).toList() + 31

    val ALL: List<UiContract> = listOf(
        UiContract(
            tabId = 0, tabName = "Command", screenFile = "ui/MainActivity.kt (CommandCenterScreen)",
            actions = listOf(
                UiAction("sendTextCommand", "Send a text command to Jarvis (chat).", "JarvisStateRepository"),
                UiAction("startVoice", "Start the microphone / voice input.", "MainActivity mic state"),
                UiAction("stopVoice", "Stop the microphone.", "MainActivity mic state"),
                UiAction("stopTask", "Stop the current task.", "JarvisAgentEngine"),
                // See & Ask (demand-audit top slice, D7): photo +
                // question → Gemini vision answer, spoken + shown.
                // The photo goes ONLY to the user's own BYOK Gemini
                // endpoint, never to memory (see SeeAskEngine).
                UiAction("takeSeeAskPhoto", "Take a photo with the camera and ask Jarvis about it (See & Ask sheet).", "SeeAskEngine via JarvisForegroundService.ACTION_SEE_ASK"),
                UiAction("pickSeeAskPhoto", "Pick a photo from the gallery and ask Jarvis about it (See & Ask sheet).", "SeeAskEngine via JarvisForegroundService.ACTION_SEE_ASK"),
                UiAction("askAboutPhoto", "Ask the question about the pending photo (typed, spoken, or the default question).", "SeeAskEngine via JarvisForegroundService.ACTION_SEE_ASK"),
                UiAction("openPermissions", "Go to the Permissions tab.", "MainActivity selectedTab"),
                UiAction("openBrowser", "Go to the Browser tab.", "MainActivity selectedTab"),
                UiAction("tabOpen", "Open/reuse a purpose-named browser tab (TAB_OPEN).", "JarvisBackgroundBrowser"),
                UiAction("tabSwitch", "Switch to a tab by purpose/host/id (TAB_SWITCH).", "JarvisBackgroundBrowser"),
                UiAction("tabClose", "Close a tab by purpose/host/id; foreground/mid-task gated (TAB_CLOSE).", "JarvisBackgroundBrowser", gated = true),
                UiAction("tabList", "List open tabs with purpose/host (TAB_LIST).", "JarvisBackgroundBrowser"),
                UiAction("renameSection", "Rename a chat section.", "ChatSectionStore"),
                UiAction("moveSection", "Move a message to another chat section.", "ChatSectionStore"),
                UiAction("exportChat", "Export the chat as PDF / Text / Markdown / JSON (on-device only).", "Chat export"),
                // 1.68.0 (vc 133): 3D character + chat side panel +
                // auto-scroll + bottom bar + hold-to-talk + screen
                // frame. Every new capability gets its contract
                // ("no contract, no merge").
                UiAction("openChatPanel", "Open the chat side panel (all chats, latest first, search, rename/delete on long-press).", "ChatSidePanel"),
                UiAction("createChat", "Create a new chat (section) and switch to it.", "JarvisStateRepository"),
                UiAction("deleteChat", "Delete a chat (section + its messages + archive). Confirms first; the migration section cannot be deleted.", "JarvisStateRepository", gated = true),
                UiAction("jumpToLatest", "Jump to the latest message (\"Neeche jao ↓\" — shown after a manual scroll-up).", "CommandCenterScreen scroll state"),
                UiAction("uploadDocument", "Upload a document to Trained memory (PDF/text → ingestion + \"Memory me save ho gaya\" chat line).", "TrainedIngestion"),
                UiAction("uploadImage", "Upload an image to Trained memory (on-device OCR → ingestion + chat line).", "TrainedIngestion"),
                UiAction("takePhoto", "Take a photo (camera, FileProvider cache URI) → Trained memory. Deny → picker fallback.", "TrainedIngestion"),
                UiAction("holdToTalk", "Press-and-hold the mic: Jarvis listens (live partials in the field), release sends the transcript as text. Short tap starts the always-on loop instead.", "MicArbiter"),
                UiAction("showScreen", "Read the screen (\"Screen dikhao\") — OCR text line + the retained screen-frame image under it (excluded screens: text refusal only, never an image).", "JarvisStateRepository.screenFrame")
            ),
            stateSources = listOf("JarvisStateRepository", "ChatSectionStore", "MicArbiter", "TrainedIngestion"),
            notes = "Command is ONLY chat (1.75.0 VOICE_FIX): flat transcript + slim Chats/Export row naming the current chat + See & Ask row + bottom bar, plus urgent cards PINNED above the scroll ONLY while active (Talker approval, captcha, doc-confirm, overlay grant, mic-fatal/reconnecting with Retry). Persona/3D box and bounce/breaker root-cause cards live on Jarvis Home (tab 17). No section chip filter, no day/section grouping headers, no quick-prompt chips, no title. Side panel keeps sections/search/rename/delete/create/merge. Export is on-device only. Hold-to-talk is the only press-and-hold; the mic has one owner at a time (MicArbiter). See & Ask: photos go only to the user's own BYOK Gemini endpoint — never to memory, never synced."
        ),
        UiContract(
            tabId = 1, tabName = "Permissions", screenFile = "ui/MainActivity.kt (PermissionsChecklistScreen)",
            actions = listOf(
                UiAction("checkPermissions", "Read which permissions are granted and which are missing.", "Permission checks"),
                UiAction("openAccessibilitySettings", "Open the Accessibility settings so the user can enable Jarvis.", "Android Settings", needsUser = true),
                UiAction("openOverlaySettings", "Open the draw-over-apps settings for the HUD.", "Android Settings", needsUser = true),
                UiAction("openBatterySettings", "Open the unrestricted-battery settings.", "Android Settings", needsUser = true),
                UiAction("openNotificationSettings", "Open the notification-reader settings.", "Android Settings", needsUser = true),
                UiAction("requestMic", "Request the microphone permission.", "Android runtime permission", needsUser = true),
                // 1.67.0 (S4): Vivo keep-alive checklist — the four
                // manual ticks are the user's word ("maine khud
                // check karke tick kiya"), never a system read;
                // the battery + Restricted Settings items are the
                // existing live cards, referenced not rebuilt.
                UiAction("confirmAutostartDone", "Confirm Vivo autostart is ON (manual tick — the user's word, not a system read).", "JarvisPreferences"),
                UiAction("confirmRecentsLockDone", "Confirm Jarvis is locked in Recents (manual tick — the user's word, not a system read).", "JarvisPreferences"),
                UiAction("confirmNoCleanerDone", "Confirm iManager background cleanup is OFF for Jarvis (manual tick — the user's word, not a system read).", "JarvisPreferences"),
                UiAction("confirmNoPowerSavingDone", "Confirm power saving does not kill Jarvis (manual tick — the user's word, not a system read).", "JarvisPreferences"),
                UiAction("openAppDetailsForChecklist", "Open the app-details page for the autostart step (no public Vivo autostart intent exists).", "Android Settings", needsUser = true),
                UiAction("showForceStopRule", "Show the never-Force-Stop rule (Force Stop is terminal — nothing revives the app until the user reopens it).", "PermissionsChecklistScreen"),
                // 1.67.0 (S1.2): watchdog grant wizard + status.
                UiAction("runWatchdogGrant", "Run the one-time watchdog grant step (WRITE_SECURE_SETTINGS + ACCESS_RESTRICTED_SETTINGS allow, via Shizuku; verifies by read-back).", "WatchdogBootstrap", needsUser = true),
                UiAction("showWatchdogStatus", "Show the watchdog state (grant held / last re-apply / paused until / attempts this episode).", "JarvisPreferences"),
                UiAction("toggleWatchdog", "Turn the watchdog on/off (turning it OFF removes Accessibility self-healing).", "JarvisPreferences", gated = true)
            ),
            stateSources = listOf("Permission checks", "ShizukuGuard", "JarvisPreferences"),
            notes = "The agent reads this tab to say honestly what is missing. Grants are always the user's tap — the agent never grants for the user. Vivo checklist ticks are the user's word, never a system read."
        ),
        UiContract(
            tabId = 2, tabName = "AI Brain", screenFile = "ui/MainActivity.kt (AiBrainSettingsScreen)",
            actions = listOf(
                UiAction("readSettings", "Read the current provider, model, voice and safety settings.", "JarvisPreferences"),
                UiAction("setProvider", "Change the active LLM provider (Gemini / Groq).", "JarvisPreferences"),
                UiAction("setVoice", "Change the voice (Swara only by default).", "JarvisPreferences"),
                UiAction("toggleSafeMode", "Turn Safe Mode (payment & delete guard) on or off.", "JarvisPreferences"),
                UiAction("toggleSpeakEveryUpdate", "Speak every update (slower) or only final results (fast).", "JarvisPreferences"),
                UiAction("toggleLiveMode", "Turn Gemini Live real-time conversation on or off.", "JarvisPreferences"),
                UiAction("toggleWakeWord", "Turn the 'Hey Jarvis' wake word on or off.", "JarvisPreferences"),
                UiAction("brainTestSend", "Brain chat/image/file test, teeno signin status, live asal browser preview (2.3.9: AI Brain ke andar mila, alag tab 30 gaya).", "BrainAdapter")
            ),
            stateSources = listOf("JarvisPreferences"),
            notes = "Settings are the user's preferences — the agent reads them, and changes only what the user asked for."
        ),
        UiContract(
            tabId = 3, tabName = "Memory & Logs", screenFile = "ui/MainActivity.kt (MemoryRoutinesLogsScreen)",
            actions = listOf(
                UiAction("readMemory", "Read the stored memories (keyword search).", "Jarvis Store"),
                UiAction("runRoutineNow", "Run a routine now (sends its prompt to the Command tab).", "Routine store"),
                UiAction("readLogs", "Read the agent logs and diagnostics.", "JarvisStateRepository diagnostics"),
                UiAction("openSkillsTab", "Go to the Skills tab.", "MainActivity selectedTab"),
                UiAction("runPhoneHealthProbe", "Run the Phone Health probe (M0).", "PhoneHealthCard")
            ),
            stateSources = listOf("Jarvis Store", "JarvisStateRepository", "Routine store"),
            notes = "Semantic memory (M1, 1.40.0) adds vector recall on top of this tab's keyword search."
        ),
        UiContract(
            tabId = 4, tabName = "Projects", screenFile = "ui/ProjectsScreen.kt",
            actions = listOf(
                UiAction("listProjects", "List the user's projects.", "ProjectsScreen state"),
                UiAction("openProject", "Open a project in the browser host.", "Browser host")
            ),
            stateSources = listOf("ProjectsScreen state"),
            notes = "Projects open in the in-app browser — the browser agent can then work inside them."
        ),
        UiContract(
            tabId = 5, tabName = "Browser", screenFile = "ui/BrowserScreen.kt",
            actions = listOf(
                UiAction("navigate", "Go to a URL in a background tab.", "JarvisBackgroundBrowser"),
                UiAction("readPage", "Read the current page (inventory + text).", "BrowserPageInventory"),
                UiAction("seePage", "See the current page (vision still).", "BrowserVision"),
                UiAction("tapElement", "Tap a numbered element on the page (SoM).", "BrowserVision + JarvisJobEngine"),
                UiAction("listElements", "List the page's numbered elements.", "BrowserVision"),
                UiAction("fillForm", "Fill a form field.", "JarvisJobEngine"),
                UiAction("readCookies", "Read cookie counts/status (never values).", "Cookie store"),
                UiAction("openTab", "Open a browser tab.", "JarvisBackgroundBrowser"),
                UiAction("closeTab", "Close a browser tab (foreground/mid-task gated for the agent).", "JarvisBackgroundBrowser", gated = true),
                UiAction("switchTab", "Switch to a tab by purpose/host/id.", "JarvisBackgroundBrowser"),
                UiAction("listTabs", "List tabs (id, purpose, host, active/background).", "JarvisBackgroundBrowser"),
                UiAction("setTabPurpose", "Name what a tab is for (persisted purpose label).", "JarvisBackgroundBrowser"),
                UiAction("savedLogins", "Saved-login hosts + auto-login consent (values never shown).", "CredentialVault", needsUser = true)
            ),
            stateSources = listOf("JarvisBackgroundBrowser", "BrowserPageInventory", "BrowserVision", "Cookie store", "CredentialVault"),
            notes = "The browser agent's home. Tabs carry a persisted purpose; the planner manages them with TAB_OPEN/TAB_SWITCH/TAB_CLOSE/TAB_LIST and never closes the user's foreground or a mid-task tab without a gate. Cookies are permanent; cookie VALUES are never read, shown or synced. Sign-in inside the WebView is the 1.36.18 blank-page investigation."
        ),
        UiContract(
            tabId = 6, tabName = "Licence", screenFile = "ui/LicenceScreen.kt",
            actions = listOf(
                UiAction("readLicence", "Read the licence status and plan (Free / Pro / Business).", "Licence state"),
                UiAction("readPairing", "Read the device pairing status.", "Licence state"),
                UiAction("openAdminConsole", "Open the owner admin console (owner only).", "Hub /admin", needsUser = true)
            ),
            stateSources = listOf("Licence state"),
            notes = "The admin console is owner-only (flipify.com@gmail.com). Nobody else sees it."
        ),
        UiContract(
            tabId = 7, tabName = "Whiteboard", screenFile = "ui/WhiteboardScreen.kt",
            actions = listOf(
                UiAction("draw", "Draw on the whiteboard.", "WhiteboardView state"),
                UiAction("clearBoard", "Clear the whiteboard.", "WhiteboardView state", gated = true),
                UiAction("saveBoard", "Save the whiteboard.", "WhiteboardView state")
            ),
            stateSources = listOf("WhiteboardView state"),
            notes = "Clear is gated — it destroys the user's drawing."
        ),
        UiContract(
            tabId = 8, tabName = "Terminal", screenFile = "ui/TerminalScreen.kt",
            actions = listOf(
                UiAction("runCommand", "Run a shell command in the in-app terminal (denylist applies).", "ProcessBuilder sh"),
                UiAction("readTerminal", "Read the terminal output.", "TerminalScreen state")
            ),
            stateSources = listOf("TerminalScreen state"),
            notes = "SL-11: the terminal denylist / sandbox applies. Destructive system actions need confirmation."
        ),
        UiContract(
            tabId = 9, tabName = "Trained", screenFile = "ui/TrainedJarvisScreen.kt",
            actions = listOf(
                UiAction("ingestDocument", "Ingest a document / PDF / photo / link / voice into memory.", "TrainedIngestion"),
                UiAction("searchTrained", "Search the trained documents.", "Jarvis Store"),
                UiAction("listTrained", "List the trained documents.", "Jarvis Store")
            ),
            stateSources = listOf("Jarvis Store", "TrainedIngestion"),
            notes = "F4: trained-document content is redacted before any hub sync. Ingested text becomes memory the agent can fill in later without looking again."
        ),
        UiContract(
            tabId = 10, tabName = "Skills", screenFile = "ui/SkillsScreen.kt",
            actions = listOf(
                UiAction("listSkills", "List taiyaar/pending skills and honest X/total status (sync-on-open).", "SkillsClient"),
                UiAction("toggleSkill", "Chalu/Band (enable/disable) a catalog skill — the only user control.", "InstalledSkills"),
                UiAction("readSkill", "Read a skill's instructions.", "InstalledSkills")
            ),
            stateSources = listOf("SkillsClient", "InstalledSkills"),
            notes = "Zero-install: all in-tier skills install+update automatically (free 24, Pro/Business 61); no Install/Update/Uninstall UI. Prerequisite setup-chahiye badges + one-time downgrade notice."
        ),
        UiContract(
            tabId = 11, tabName = "Files", screenFile = "ui/FilesScreen.kt",
            actions = listOf(
                UiAction("listFiles", "List files under /sdcard, Android/data, obb (via the Shizuku shell).", "Shizuku shell"),
                UiAction("readFile", "Read a file's contents.", "Shizuku shell"),
                UiAction("deleteFile", "Delete a file (moves to trash where supported).", "Shizuku shell", gated = true)
            ),
            stateSources = listOf("Shizuku shell"),
            notes = "Files are read through the Shizuku shell (UID 2000). Delete is gated and prefers a recoverable delete."
        ),
        UiContract(
            tabId = 12, tabName = "Calls", screenFile = "ui/CallsScreen.kt",
            actions = listOf(
                UiAction("dial", "Dial a number / contact.", "Telecom companion service", gated = true),
                UiAction("readCallHistory", "Read the call history.", "Telecom companion service"),
                UiAction("endCall", "End the current call.", "Telecom companion service")
            ),
            stateSources = listOf("Telecom companion service"),
            notes = "SL-5: calling a real person needs confirmation first. The call announcement is generic only — no caller-ID or call-log reading."
        ),
        UiContract(
            tabId = 13, tabName = "Work", screenFile = "ui/WorkScreen.kt",
            actions = listOf(
                UiAction("listTasks", "List ACTIVE and DONE tasks.", "TaskRegistry"),
                UiAction("resumeTask", "Resume a parked / stopped task.", "TaskRegistry"),
                UiAction("restartTask", "Restart a task from the beginning.", "TaskRegistry"),
                UiAction("discardTask", "Discard a task.", "TaskRegistry", gated = true),
                UiAction("setTaskInstruction", "Set a per-task instruction.", "TaskRegistry"),
                // 1.65.0 (OPU loop): the hidden-run actions — the
                // Work tab shows a run's surface (foreground /
                // hidden), its origin, and its outbox. Stopping a
                // hidden run is the same HUD STOP as on the
                // overlay; the run's stop summary is shown here.
                UiAction("showHiddenRun", "Show a run that is executing on the hidden display (surface + progress).", "TaskRegistry + PhoneControlStore"),
                UiAction("stopHiddenRun", "Stop a hidden-display run (HUD STOP — the stop summary is shown).", "JarvisAgentEngine"),
                UiAction("showRunOrigin", "Show a run's origin (UI / channel / trigger / child) and attendance.", "TaskJournal"),
                UiAction("showOutbox", "Show the delivery ledger (what was sent, what is uncertain).", "OutboxStore")
            ),
            stateSources = listOf("TaskRegistry", "TaskJournal", "OutboxStore"),
            notes = "The Work tab is the task list. Resume is the durable-continuation path (1.36.19). Hidden runs show their surface + origin here; the outbox is the delivery proof."
        ),
        UiContract(
            tabId = 14, tabName = "Live", screenFile = "ui/LiveScreen.kt (1.37.0, PR #44)",
            actions = listOf(
                UiAction("goLive", "Go live on YouTube (confirm-gate first).", "LiveStreamService", gated = true),
                UiAction("stopLive", "Stop the live stream.", "LiveStreamService"),
                UiAction("readLiveStatus", "Read the live status, elapsed time, bitrate, reconnect state.", "LiveStreamService"),
                UiAction("setStreamKey", "Set the YouTube stream key (write-only, encrypted vault).", "Encrypted stream-key vault", needsUser = true),
                UiAction("toggle1080p", "Toggle 1080p streaming.", "LiveStreamService")
            ),
            stateSources = listOf("LiveStreamService", "Encrypted stream-key vault"),
            notes = "SL-13: a live broadcast is a public act — per-action approval. SL-14: the stream key is a secret (never logged, printed or spoken). SL-17: live pauses/blurs on private content. The tab itself merges with 1.37.0 (PR #44)."
        ),
        // 1.65.0 (C1 — retrofit): Automation had NO contract at
        // the 1.54.0 tip although it is tab 15 in the drawer. The
        // contract is written from the 1.52.0 Automation behaviour
        // (durable Automation entity + scheduler + pending posts).
        UiContract(
            tabId = 15, tabName = "Automation", screenFile = "ui/AutomationScreen.kt",
            actions = listOf(
                UiAction("listAutomations", "List the durable automations (enabled / disabled).", "AutomationStore"),
                UiAction("createAutomation", "Create an automation (name + schedule + command).", "AutomationStore"),
                UiAction("enableAutomation", "Enable an automation.", "AutomationStore"),
                UiAction("disableAutomation", "Disable an automation.", "AutomationStore"),
                UiAction("deleteAutomation", "Delete an automation.", "AutomationStore", gated = true),
                UiAction("runAutomationNow", "Run an automation now.", "AutomationScheduler"),
                UiAction("listRuns", "List an automation's past runs (history).", "AutomationStore"),
                UiAction("listPendingPosts", "List pending posts (Flow video → post, parked until Approve).", "AutomationStore"),
                UiAction("approvePendingPost", "Approve a pending post (per-action approval, SL-13).", "AutomationStore", gated = true),
                UiAction("rejectPendingPost", "Reject a pending post.", "AutomationStore")
            ),
            stateSources = listOf("AutomationStore", "AutomationScheduler"),
            notes = "Per-action approval is ON by default; per-platform 'Allow all time' grants live here. A Flow→post chain parks as a pending post until Approve — it never posts silently."
        ),
        // 1.65.0 (Phone Control — the new tab 16): the wizard,
        // the 9-line self-check, the helper + watchdog state,
        // the seat queue, the triage whitelist, and the global
        // pause. Every action that touches the phone's security
        // posture is gated or needs the user.
        UiContract(
            tabId = 16, tabName = "Phone Control", screenFile = "ui/PhoneControlScreen.kt",
            actions = listOf(
                UiAction("runWizard", "Run the one-time pairing wizard (Shizuku wireless-debugging pairing + watchdog grant).", "PhoneControlStore + WatchdogBootstrap", needsUser = true),
                UiAction("runSelfCheck", "Run the 9-line compatibility self-check and show PASS / FAIL per line.", "PhoneControlSelfCheck"),
                UiAction("restartHelper", "Restart the helper process (re-pairs from the stored pairing).", "HelperProcess", gated = true),
                UiAction("stopHelper", "Stop the helper process (hidden-display runs stop).", "HelperProcess", gated = true),
                UiAction("readHelperStatus", "Read the helper status (alive / display id / trusted or degraded).", "PhoneControlStore"),
                UiAction("grantWatchdog", "Grant WRITE_SECURE_SETTINGS + the restricted-settings app-op (wizard step, verified by read-back).", "WatchdogBootstrap", needsUser = true),
                UiAction("readSeatQueue", "Read the Phone Seat queue (1 seat — who holds it, who waits).", "PhoneSeats"),
                UiAction("readTriageWhitelist", "Read the notification-triage whitelist (default: WhatsApp only).", "JarvisPreferences"),
                UiAction("setTriageWhitelist", "Change the triage whitelist (WhatsApp / Instagram / Telegram / SMS).", "JarvisPreferences", gated = true),
                UiAction("pauseAll", "Pause everything (global pause — new starts stop, running work halts, helper stops).", "PauseControl", gated = true),
                UiAction("resumeAll", "Resume after a pause (helper restarts, automations re-arm).", "PauseControl")
            ),
            stateSources = listOf("PhoneControlStore", "PhoneControlSelfCheck", "WatchdogBootstrap", "PhoneSeats", "PauseControl"),
            notes = "Not paired = foreground only, and the tab says so honestly. The watchdog grant is verified by read-back before the tab claims it. Direct in-app ADB pairing is NOT available in 1.65.0 (SPAKE2 needs native BoringSSL) — pairing runs in the Shizuku app."
        ),
        // 1.68.0 amendment (Jarvis Home — the new tab 17): the
        // permanent non-chat blocks moved out of Command. Every
        // action names the same state source it had in Command;
        // nothing was duplicated, only relocated.
        UiContract(
            tabId = 17, tabName = "Jarvis Home", screenFile = "ui/JarvisHomeScreen.kt",
            actions = listOf(
                UiAction("view3dCharacter", "See the 3D Jarvis character (Filament GLB, Idle/Blink/Speak/Wave/Bow) with the 2D persona as fallback; tap starts voice (or Permissions when voice disabled), tap while busy stops the task.", "Jarvis3DCharacter"),
                UiAction("readBounceReport", "Read/copy the bounce + greeting-breaker root-cause cards (moved from Command 1.75.0).", "JarvisStateRepository.bounceReport"),
                UiAction("readStatus", "Read the live status / goal / step line (Live Telemetry card).", "JarvisStateRepository"),
                UiAction("stopTask", "Stop the current task (telemetry STOP, shown while not IDLE).", "JarvisAgentEngine"),
                UiAction("readPlan", "Read the plan card (goal + current activity; shown when IDLE).", "JarvisStateRepository.planState"),
                UiAction("openPermissions", "Accessibility badge tap — go to the Permissions tab.", "MainActivity selectedTab"),
                UiAction("stopMic", "Turn the mic loop off (normal Mic off control, loop running with no mic fault).", "MainActivity mic state"),
                UiAction("openWhiteboard", "Open the floating whiteboard (overlay permission is never bypassed — without it the system grant screen opens).", "JarvisWhiteboardService", needsUser = true),
                UiAction("extractDocument", "Documents (test): doc job id + field names -> extract -> confirm card.", "DocConfirmClient"),
                UiAction("confirmDocument", "Confirm extracted document fields (also saved on-device, source doc-confirm). The same card shows transiently in Command while pending.", "DocConfirmClient + DocumentMemoryStore"),
                UiAction("saveOnDeviceDoc", "Phone par yaad rakho: paste document text, saved on-device only (never uploaded).", "DocumentMemoryStore"),
                UiAction("listOnDeviceDocs", "List the on-device saved documents (title, date, chars, source, pinned).", "DocumentMemoryStore"),
                UiAction("pinOnDeviceDoc", "Pin / unpin a saved document (a pinned doc is never evicted).", "DocumentMemoryStore"),
                UiAction("deleteOnDeviceDoc", "Delete a saved document (its semantic vectors go too). Delete semantics unchanged from Command.", "DocumentMemoryStore + SemanticMemoryCoordinator", gated = true)
            ),
            stateSources = listOf("JarvisStateRepository", "DocConfirmClient", "DocumentMemoryStore", "SemanticMemoryCoordinator"),
            notes = "Jarvis Home holds what Command used to show above the chat; Command (tab 0) is chat-only. Delete here is the same delete as before (no new confirmation was added or removed — gated in the contract because it destroys a saved document). The TrustStrip and Automation (phone) cards are informational (no actions)."
        ),
        // Cafe 1 (tab 18): CSC-on-phone. Consent per person+service,
        // masked identifiers, human-only OTP/captcha/payment/submit.
        UiContract(
            tabId = 18, tabName = "Cafe", screenFile = "ui/CafeScreen.kt",
            actions = listOf(
                UiAction("listServices", "List Cafe services (certificates, NSP, Bihar PMS, MedhaSoft, generic form).", "CafeServices"),
                UiAction("startIntake", "Start a consent-bound case for a person + service (person present, explicit consent).", "CafeEngine + CafeCaseStore", gated = true, needsUser = true),
                UiAction("listCases", "List cases with status, ack number, parked step (identifiers masked).", "CafeCaseStore"),
                UiAction("caseStatus", "Read one case status and next-check date.", "CafeCaseStore"),
                UiAction("resumeCase", "Resume a parked case at its exact step after the person finished OTP/captcha/payment/declaration.", "CafeEngine", needsUser = true),
                UiAction("deletePersonData", "Erase one person's cases + attachment files, with counts.", "CafeCaseStore", gated = true)
            ),
            stateSources = listOf("CafeServices", "CafeEngine", "CafeCaseStore", "CafePortalPolicy"),
            notes = "Jarvis is not a CSC/VLE and never claims to be. Certificates/scholarships are free on the portal; fee demands warn/block. Other persons' Aadhaar/PAN are not stored by default (TTL purge), never hub-synced, shown masked only."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 19, tabName = "Goals & Watch", screenFile = "ui/SurfacesScreen.kt",
            actions = listOf(
                UiAction("viewGoals", "Goals/tracking/watch/brief dekho.", "SurfacesStore"),
                UiAction("openTab19", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("SurfacesStore"),
            notes = "2.1.0 contract; asal screen ui/SurfacesScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 20, tabName = "Meri Yaad", screenFile = "ui/MemoryUiScreen.kt",
            actions = listOf(
                UiAction("editMemory", "Yaad dekho/edit/delete/forget.", "MemoryIndex"),
                UiAction("openTab20", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("MemoryIndex"),
            notes = "2.1.0 contract; asal screen ui/MemoryUiScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 21, tabName = "Triage & Trust", screenFile = "ui/TriageTrustScreen.kt",
            actions = listOf(
                UiAction("viewTriage", "Notification triage + approval mode.", "NotificationTriage"),
                UiAction("openTab21", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("NotificationTriage"),
            notes = "2.1.0 contract; asal screen ui/TriageTrustScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 22, tabName = "Share & Surface", screenFile = "ui/ShareSurfaceScreen.kt",
            actions = listOf(
                UiAction("viewShare", "Share/webhook/library surface.", "ShareSurfaceStore"),
                UiAction("openTab22", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("ShareSurfaceStore"),
            notes = "2.1.0 contract; asal screen ui/ShareSurfaceScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 23, tabName = "Voice & Research", screenFile = "ui/VoiceResearchScreen.kt",
            actions = listOf(
                UiAction("deepResearch", "Voice latency + cited research dispatch.", "VoiceResearchPolicy"),
                UiAction("openTab23", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("VoiceResearchPolicy"),
            notes = "2.1.0 contract; asal screen ui/VoiceResearchScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 24, tabName = "Lite & People", screenFile = "ui/LitePeopleScreen.kt",
            actions = listOf(
                UiAction("viewPeople", "Lite mode + people/groups.", "LitePeopleStore"),
                UiAction("openTab24", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("LitePeopleStore"),
            notes = "2.1.0 contract; asal screen ui/LitePeopleScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 25, tabName = "Creator & MCP", screenFile = "ui/CreatorMcpScreen.kt",
            actions = listOf(
                UiAction("creatorDraft", "Caption/routine/MCP/audio briefing.", "CreatorMcpPolicy"),
                UiAction("openTab25", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("CreatorMcpPolicy"),
            notes = "2.1.0 contract; asal screen ui/CreatorMcpScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 26, tabName = "Spaces & Connectors", screenFile = "ui/SpacesConnectorsScreen.kt",
            actions = listOf(
                UiAction("viewSpaces", "Space template + connector generator.", "SpacesPolicy"),
                UiAction("openTab26", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("SpacesPolicy"),
            notes = "2.1.0 contract; asal screen ui/SpacesConnectorsScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 27, tabName = "Gmail, Drive & Activity", screenFile = "ui/GmailDriveActivityScreen.kt",
            actions = listOf(
                UiAction("searchMailDrive", "Gmail/Drive search user session se.", "GmailDrivePolicy"),
                UiAction("openTab27", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("GmailDrivePolicy"),
            notes = "2.1.0 contract; asal screen ui/GmailDriveActivityScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 28, tabName = "Subagent Team", screenFile = "ui/SubagentTeamScreen.kt",
            actions = listOf(
                UiAction("runTeam", "12-role team chalao, run history dekho.", "SubagentSystem"),
                UiAction("openTab28", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("SubagentSystem"),
            notes = "2.1.0 contract; asal screen ui/SubagentTeamScreen.kt hai."
        ),
        // 2.1.0 F-02: contract 19-30 (gate 0-18 par atka tha).
        UiContract(
            tabId = 29, tabName = "Logs", screenFile = "ui/LogsScreen.kt",
            actions = listOf(
                UiAction("exportLogs", "Range select karke log PDF export/share.", "LogBook1980"),
                UiAction("openTab29", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("LogBook1980"),
            notes = "2.1.0 contract; asal screen ui/LogsScreen.kt hai."
        ),
        UiContract(
            tabId = 31, tabName = "Phone Test",
            screenFile = "ui/PhoneTestScreen242.kt",
            actions = listOf(
                UiAction("phoneTestTick", "Phone-test checklist tick hisaab dekho/copy karo.", "PhoneTest242"),
                UiAction("openTab31", "Drawer se ye section kholo.", "MainActivity selectedTab")
            ),
            stateSources = listOf("PhoneTest242"),
            notes = "2.4.2 contract; asal screen ui/PhoneTestScreen242.kt hai."
        ),
    )

    /** The contract for a tab, or null when the tab has none (a gate failure). */
    fun contractFor(tabId: Int): UiContract? = ALL.firstOrNull { it.tabId == tabId }

    /** The actions the agent can perform on a tab (empty when no contract). */
    fun agentActions(tabId: Int): List<UiAction> = contractFor(tabId)?.actions.orEmpty()

    /** Tab ids that have a contract. */
    fun tabIds(): List<Int> = ALL.map { it.tabId }.sorted()

    /**
     * The release gate. Returns the list of violations — empty means
     * every tab has a well-formed contract. A violation is a plain
     * string so the harness can print it.
     */
    fun validate(): List<String> {
        val violations = ArrayList<String>()
        val ids = ALL.map { it.tabId }
        if (ids.size != ids.distinct().size) violations.add("duplicate tab ids")
        for (expected in EXPECTED_TAB_IDS) {
            if (expected !in ids) violations.add("tab $expected has no contract")
        }
        for (extra in ids) {
            if (extra !in EXPECTED_TAB_IDS) violations.add("tab $extra has a contract but is not in the expected range")
        }
        for (contract in ALL) {
            if (contract.tabName.isBlank()) violations.add("tab ${contract.tabId}: blank tab name")
            if (contract.screenFile.isBlank()) violations.add("tab ${contract.tabId}: blank screen file")
            if (contract.actions.isEmpty()) violations.add("tab ${contract.tabId} (${contract.tabName}): no actions")
            if (contract.stateSources.isEmpty()) violations.add("tab ${contract.tabId} (${contract.tabName}): no state sources")
            val names = contract.actions.map { it.name }
            if (names.size != names.distinct().size) {
                violations.add("tab ${contract.tabId} (${contract.tabName}): duplicate action names")
            }
            for (action in contract.actions) {
                if (action.name.isBlank()) violations.add("tab ${contract.tabId}: blank action name")
                if (action.description.isBlank()) violations.add("tab ${contract.tabId}: action '${action.name}' has no description")
                if (action.stateSource.isBlank()) violations.add("tab ${contract.tabId}: action '${action.name}' has no state source")
            }
        }
        return violations
    }
}
