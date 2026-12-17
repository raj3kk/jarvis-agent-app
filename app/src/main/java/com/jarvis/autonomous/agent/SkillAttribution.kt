package com.jarvis.autonomous.agent

/**
 * 1.36.14 (F1/F4): which hub skill a planner action belongs to.
 * Pure Kotlin — zero Android imports — so it unit-tests on a plain JVM.
 *
 * The catalog has 61 skills but the planner can emit only 56 actions
 * (DecisionSchema.kt) — 1.52.0: +3 (AUTOMATION, FLOW_VIDEO, POST_SOCIAL).
 * Most skills have no dedicated action and reach the agent only as
 * prompt guidance — 1.36.16 (D1/S3-2) adds the
 * generic EXECUTE_SKILL action for those (it is deliberately NOT in
 * this map: it belongs to no single skill, and the progress line for
 * it uses the decision's skillId directly). This map is the single
 * source of truth for the actions that DO have a skill behind them:
 *  - F1: the Talker shows "Skill: <name>" while such an action runs
 *    (progress chat line + Talker card), so the user SEES the skill.
 *  - F4: SkillsClient.promptLineForSkill tells the LLM the exact
 *    action to emit for a matched skill, instead of leaving it to
 *    improvise with a generic action.
 * A null means "no skill behind this action" — the progress line and
 * the card show no skill, never a guessed one.
 */
data class SkillRef(val id: String, val name: String)

object SkillAttribution {

    private val ACTION_TO_SKILL: Map<String, SkillRef> = mapOf(
        "HEALTH_READ" to SkillRef("cat-health-connect", "Health Connect"),
        "UPI_HELPER" to SkillRef("cat-upi-helper", "UPI Helper"),
        "CHAT_EXPORT" to SkillRef("cat-chat-export", "Chat Export"),
        "BROWSER_AGENT" to SkillRef("cat-browser-driving", "Browser Driving"),
        "OPEN_BROWSER" to SkillRef("cat-browser-driving", "Browser Driving"),
        "OPEN_URL" to SkillRef("cat-browser-driving", "Browser Driving"),
        "BROWSER_CLICK" to SkillRef("cat-browser-driving", "Browser Driving"),
        "TAP_NODE" to SkillRef("cat-browser-driving", "Browser Driving"),
        "TAP_XY" to SkillRef("cat-browser-driving", "Browser Driving"),
        "LONG_PRESS_XY" to SkillRef("cat-browser-driving", "Browser Driving"),
        "TYPE_TEXT" to SkillRef("cat-browser-driving", "Browser Driving"),
        "SCROLL" to SkillRef("cat-browser-driving", "Browser Driving"),
        "NAVIGATE" to SkillRef("cat-browser-driving", "Browser Driving"),
        "RESUME_TASK" to SkillRef("cat-task-control", "Task Control"),
        "CALL" to SkillRef("cat-calls", "Calls"),
        "WHATSAPP_SEND" to SkillRef("cat-whatsapp-messaging", "WhatsApp Messaging"),
        "REPLY_NOTIFICATION" to SkillRef("cat-notification-triage", "Notification Triage"),
        "CREATE_PROJECT" to SkillRef("cat-coding-builder", "Coding Builder"),
        "WRITE_PROJECT_FILE" to SkillRef("cat-coding-builder", "Coding Builder"),
        "SAVE_MEMORY" to SkillRef("cat-trained-memory", "Trained Memory"),
        "SET_ALARM" to SkillRef("cat-reminders", "Reminders"),
        "COPY_CLIPBOARD" to SkillRef("cat-browser-clipboard", "Browser Clipboard"),
        "PASTE_CLIPBOARD" to SkillRef("cat-browser-clipboard", "Browser Clipboard"),
        "OPEN_APP" to SkillRef("cat-device-control", "Device Control"),
        "FLASHLIGHT" to SkillRef("cat-device-control", "Device Control"),
        "VOLUME" to SkillRef("cat-device-control", "Device Control"),
        "MEDIA_CONTROL" to SkillRef("cat-device-control", "Device Control"),
        // 1.36.16 (Audit 1 D3 + Audit 3 S3-5): the live-screen read.
        "SHOW_SCREEN" to SkillRef("cat-live-screen", "Live Screen"),
        // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the files-on-device
        // actions. EXECUTE_SKILL is NOT here on purpose — it is
        // generic, not one skill's action.
        "FILE_LIST" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_READ" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_WRITE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_COPY" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_MOVE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_DELETE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_SEARCH" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_INSTALL_APK" to SkillRef("cat-files-on-device", "Files on Device"),
        // 1.36.18 (Unrestricted U2/U10): the learn-a-capability
        // action — the planner emits LEARN_SKILL (with skillArgs)
        // instead of refusing, and the learn-skill catalog skill
        // runs it via the SkillStepExecutor override.
        "LEARN_SKILL" to SkillRef("cat-learn-skill", "Learn Skill"),
        // 1.36.18 (P0, N1 weather-news): the weather + headlines
        // action — the planner emits WEATHER_NEWS (with skillArgs
        // = city) instead of improvising, and the weather-news
        // catalog skill runs it via the SkillStepExecutor override.
        "WEATHER_NEWS" to SkillRef("cat-weather-news", "Weather News"),
        // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): the five new
        // dedicated actions. ROUTINE upgrades cat-saved-routines
        // in place (same catalog id — the old playbook skill
        // becomes the real trigger system); the other four are
        // new catalog skills (server migration 0037).
        "ROUTINE" to SkillRef("cat-saved-routines", "Saved Routines"),
        "NAVIGATE_MAPS" to SkillRef("cat-navigation", "Navigation"),
        "GENERATE_IMAGE" to SkillRef("cat-image-generation", "Image Generation"),
        "TRANSLATE" to SkillRef("cat-translation", "Translation"),
        "SMART_HOME" to SkillRef("cat-smart-home", "Smart Home"),
        // 1.48.0 (P2, N8/N9/N10): the expense ledger, the CSV
        // analyser and the contacts skill — each with a dedicated
        // planner action, so the progress card + prompt line name
        // them (same pattern as WEATHER_NEWS above).
        "EXPENSE_TRACKER" to SkillRef("cat-expense-tracker", "Expense Tracker"),
        "ANALYSE_DATA" to SkillRef("cat-data-analysis", "Data Analysis"),
        "CONTACTS" to SkillRef("cat-contacts-relationships", "Contacts"),
        // 1.49.0 (P3, N11 package-tracking): the parcel action —
        // the planner emits PACKAGE_TRACKING (with skillArgs =
        // AWB, or blank = scan shipment SMS) and the
        // package-tracking catalog skill runs it via the
        // SkillStepExecutor override.
        "PACKAGE_TRACKING" to SkillRef("cat-package-tracking", "Package Tracking"),
        // 1.49.0 (P3, N12 podcasts-audiobooks): the podcast
        // action — the planner emits PODCAST_PLAY (with skillArgs
        // = show name, or blank = resume the last podcast) and
        // the podcasts catalog skill runs it via the
        // SkillStepExecutor override.
        "PODCAST_PLAY" to SkillRef("cat-podcasts-audiobooks", "Podcasts & Audiobooks"),
        // 1.52.0 (Automation + Flow→post): AUTOMATION manages the
        // durable Automation entity — its schedule half is the
        // cat-cron-jobs skill (the hub cron + local scheduler the
        // entity fires through).
        // 2.1.2 (D77/D78): hub catalogue ab 84 hai —
        // cat-flow-video / cat-social-post jud gaye, isliye
        // FLOW_VIDEO / POST_SOCIAL attribution bhi asal hai
        // (dono ke dedicated planner action + engine gate hain).
        "AUTOMATION" to SkillRef("cat-cron-jobs", "Cron Jobs"),
        "FLOW_VIDEO" to SkillRef("cat-flow-video", "Flow Video"),
        "POST_SOCIAL" to SkillRef("cat-social-post", "Social Post")
    )

    /**
     * 2.1.2 ginati sach (D78): catalogue 84 = 53 deterministic
     * (server step / STEP_OVERRIDES / dedicated planner action
     * asal code rasta) + 31 playbook (instruction-only, LLM
     * loop). 51/82 audit-2026-12-16 par tha; naye 2
     * (cat-flow-video/cat-social-post) dedicated action wale
     * hain, isliye 53/84. Ginati daava hai, phone-proof nahi.
     */
    const val CATALOG_TOTAL: Int = 84
    const val DETERMINISTIC_COUNT: Int = 53
    const val PLAYBOOK_COUNT: Int = 31

    /** The skill behind a planner action, or null when it has none. */
    fun skillForAction(action: String): SkillRef? = ACTION_TO_SKILL[action]

    /**
     * Reverse map for F4: the planner action a matched skill wants.
     * A skill with several actions returns its primary one (the first
     * in map order — BROWSER_AGENT for Browser Driving, OPEN_APP for
     * Device Control, CREATE_PROJECT for Coding Builder). Null when
     * the skill has no dedicated action at all.
     */
    fun actionForSkill(skillId: String): String? =
        ACTION_TO_SKILL.entries.firstOrNull { it.value.id == skillId }?.key

    /**
     * 1.36.14 (F1): the skill behind a PLAN step's tool (ToolRegistry
     * name, uppercased by the plan parser — LlmClient.kt:600), so a
     * plan step's progress line can name its skill too. Only the
     * mappings that match the hub catalog (skills-audit-0031) by
     * tool purpose + skill name are listed; a tool with no clear
     * skill (VERCEL_DEPLOY, HTTP_CHECK, NOTIFY) returns null —
     * the line shows no skill, never a guessed one.
     */
    private val TOOL_TO_SKILL: Map<String, SkillRef> = mapOf(
        "GMAIL_SEND" to SkillRef("cat-email-management", "Email Management"),
        "GMAIL_READ" to SkillRef("cat-email-management", "Email Management"),
        "SUPABASE_TABLES" to SkillRef("cat-supabase-tables", "Supabase Tables"),
        "DRIVE_READ" to SkillRef("cat-documents", "Documents"),
        "DRIVE_UPLOAD" to SkillRef("cat-documents", "Documents"),
        "CALENDAR_LIST" to SkillRef("cat-scheduling", "Scheduling"),
        "CALENDAR_CREATE" to SkillRef("cat-scheduling", "Scheduling"),
        "SCHEDULE_CREATE" to SkillRef("cat-cron-jobs", "Cron Jobs"),
        "SCHEDULE_LIST" to SkillRef("cat-cron-jobs", "Cron Jobs"),
        "BROWSER_JOB" to SkillRef("cat-browser-driving", "Browser Driving"),
        "SHELL_TAP" to SkillRef("cat-device-control", "Device Control"),
        "SHELL_TYPE" to SkillRef("cat-device-control", "Device Control"),
        "SHELL_SCREENSHOT" to SkillRef("cat-device-control", "Device Control"),
        "SHELL_APP" to SkillRef("cat-device-control", "Device Control"),
        "SHELL_SETTING" to SkillRef("cat-device-control", "Device Control"),
        "BUILD" to SkillRef("cat-coding-builder", "Coding Builder"),
        "GITHUB_PUSH" to SkillRef("cat-coding-builder", "Coding Builder"),
        // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the FILE_* plan
        // tools — the plan-tool half of the files-on-device set
        // (the planner-action half is in ACTION_TO_SKILL above).
        "FILE_LIST" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_READ" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_WRITE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_COPY" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_MOVE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_DELETE" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_SEARCH" to SkillRef("cat-files-on-device", "Files on Device"),
        "FILE_INSTALL_APK" to SkillRef("cat-files-on-device", "Files on Device")
    )

    /** The skill behind a plan step's tool, or null when it has none. */
    fun skillForTool(tool: String): SkillRef? = TOOL_TO_SKILL[tool.uppercase()]
}
