package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.30.0 (S2) — unit tests for the skills prompt-context code.
 * Pure JVM tests: the matcher + line builder need no Android runtime,
 * no network, no stored snapshot (rankSkillsForGoal + promptLineForSkill
 * are pure functions on InstalledSkill lists).
 */
class SkillsPromptContextTest {

    private fun skill(
        id: String,
        name: String,
        trigger: String,
        description: String,
        instructions: String = "",
        tools: List<String> = emptyList(),
        gate: String = "none"
    ) = InstalledSkill(
        id = id,
        name = name,
        trigger = trigger,
        description = description,
        instructions = instructions,
        allowedTools = tools,
        gate = gate
    )

    private val whatsapp = skill(
        id = "cat-whatsapp-messaging",
        name = "WhatsApp Messaging",
        trigger = "whatsapp message bhejo",
        description = "Send a WhatsApp message to a contact",
        instructions = "Confirm the recipient, then send.",
        tools = listOf("WHATSAPP_SEND"),
        gate = "approval"
    )

    private val reminders = skill(
        id = "cat-reminders",
        name = "Reminders",
        trigger = "yaad dilao reminder lagao",
        description = "Set a reminder for a time",
        instructions = "Ask the time, then schedule.",
        tools = listOf("SCHEDULE_CREATE"),
        gate = "confirm"
    )

    private val briefing = skill(
        id = "cat-morning-briefing",
        name = "Morning Briefing",
        trigger = "subah ki khabar briefing",
        description = "Morning news and weather briefing",
        instructions = "Read the news, then speak it.",
        tools = listOf("GMAIL_READ"),
        gate = "none"
    )

    @Test
    fun `matching skill ranks first by overlap`() {
        val ranked = SkillsClient.rankSkillsForGoal(
            "mere dost ko whatsapp message bhejo",
            listOf(briefing, reminders, whatsapp)
        )
        assertEquals(listOf(whatsapp), ranked)
    }

    @Test
    fun `higher overlap wins over single-word match`() {
        val ranked = SkillsClient.rankSkillsForGoal(
            "kal subah yaad dilao",
            listOf(briefing, reminders, whatsapp)
        )
        // "yaad" + "dilao" hit Reminders (2); "subah" hits Briefing (1).
        assertEquals(reminders, ranked.first())
        assertEquals(briefing, ranked[1])
    }

    @Test
    fun `no match returns empty`() {
        val ranked = SkillsClient.rankSkillsForGoal(
            "ek website banao",
            listOf(briefing, reminders, whatsapp)
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `short goal words are ignored`() {
        // "do" / "ek" are < 3 chars — they must not match anything.
        val ranked = SkillsClient.rankSkillsForGoal(
            "do ek",
            listOf(briefing, reminders, whatsapp)
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `empty goal returns all in hub order`() {
        val ranked = SkillsClient.rankSkillsForGoal(
            "",
            listOf(whatsapp, reminders, briefing)
        )
        assertEquals(listOf(whatsapp, reminders, briefing), ranked)
    }

    @Test
    fun `prompt line carries name trigger tools gate`() {
        val line = SkillsClient.promptLineForSkill(whatsapp)
        // 1.65.0 (§4.2): the skill index line carries id + name.
        assertTrue(line.startsWith("- cat-whatsapp-messaging (WhatsApp Messaging): whatsapp message bhejo."))
        assertTrue(line.contains("Tools: WHATSAPP_SEND."))
        assertTrue(line.contains("Gate: approval."))
        assertTrue(line.contains("Instructions: Confirm the recipient, then send."))
    }

    @Test
    fun `prompt line falls back to description when trigger blank`() {
        val line = SkillsClient.promptLineForSkill(
            skill("x", "No Trigger", "", "Do the thing")
        )
        assertTrue(line.contains("Do the thing."))
        assertTrue(line.contains("Tools: any."))
        assertTrue(line.contains("Gate: none."))
    }
}
