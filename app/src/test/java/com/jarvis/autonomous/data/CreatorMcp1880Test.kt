package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.88.0-PRO (vc153) — Creator + MCP + vscreen patterns:
 * A7 caption pipeline approval-gated upload, B17 suggested
 * routines capped + dismiss respect, B18 MCP opt-in
 * local-only token auth + approval gate + per-agent
 * permission + app block/read-only, C14 audio briefing,
 * vscreen mini-view ownership colour + long-press
 * takeover/stop + handoff + timeline/replay. Pure JVM.
 */
class CreatorMcp1880Test {

    private val now = 1_765_238_400_000L
    private val settings = CreatorMcp.McpSettings(enabled = true)
    private val permission = CreatorMcp.AgentPermission(
        agentId = "local-agent",
        canRead = true,
        canWrite = true,
        blockedApps = setOf("com.bank.app"),
        readOnlyApps = setOf("com.mail.app")
    )
    private val token = "test-token-1880"
    private val hash = CreatorMcp.hashToken(token)

    @Test
    fun creatorDraftHinglishAndUploadApprovalGated() {
        val draft = CreatorMcp.generateDraft("train ticket booking")
        assertNotNull(draft)
        assertTrue(draft!!.hook.contains("train ticket booking"))
        assertTrue(draft.title.contains("Hinglish"))
        assertTrue(draft.hashtags.contains("#hinglish"))
        assertNull(CreatorMcp.generateDraft("   "))
        assertEquals(
            CreatorMcp.UploadDecision.BLOCKED_NO_APPROVAL,
            CreatorMcp.uploadDecision(draft, false)
        )
        assertEquals(
            CreatorMcp.UploadDecision.READY,
            CreatorMcp.uploadDecision(draft, true)
        )
        assertEquals(
            CreatorMcp.UploadDecision.BLOCKED_NO_DRAFT,
            CreatorMcp.uploadDecision(null, true)
        )
    }

    @Test
    fun captionCuesSrtAndSafeZone() {
        val cues = CreatorMcp.captionCues("pehli line\ndusri line", 10_000)
        assertEquals(2, cues.size)
        val srt = CreatorMcp.toSrt(cues)
        assertTrue(srt.contains("00:00:00,000 -->"))
        assertTrue(srt.contains("pehli line"))
        assertTrue(CreatorMcp.safeZoneOk(0.12, 0.75))
        assertFalse(CreatorMcp.safeZoneOk(0.05, 0.75))
        assertFalse(CreatorMcp.safeZoneOk(0.12, 0.90))
    }

    @Test
    fun suggestedRoutinesCappedAndDismissRespected() {
        val patterns = (1..6).map {
            CreatorMcp.PatternAggregate("kaam$it", 10 - it, now)
        } + CreatorMcp.PatternAggregate("kam", 2, now)
        val proposals = CreatorMcp.suggestRoutines(patterns, emptyMap(), 0, now)
        assertEquals(CreatorMcp.MAX_PROPOSALS_PER_WEEK, proposals.size)
        assertTrue(proposals.none { it.actionKey == "kam" })
        val dismissed = mapOf(proposals[0].actionKey to now)
        val after = CreatorMcp.suggestRoutines(patterns, dismissed, 0, now)
        assertTrue(after.none { it.actionKey == proposals[0].actionKey })
        // Hafta cap pura ho to koi naya proposal nahi (spam nahi).
        assertTrue(
            CreatorMcp.suggestRoutines(patterns, emptyMap(), 3, now).isEmpty()
        )
        // 30 din baad dismiss khatam, dobara aa sakta hai.
        val later = CreatorMcp.suggestRoutines(
            patterns, dismissed, 0, now + CreatorMcp.DISMISS_COOLDOWN_MS + 1
        )
        assertTrue(later.any { it.actionKey == proposals[0].actionKey })
    }

    @Test
    fun mcpDefaultOffAndTokenAuth() {
        assertFalse(CreatorMcp.McpSettings().enabled)
        assertTrue(CreatorMcp.McpSettings().localOnly)
        assertEquals(
            CreatorMcp.McpDecision.DENIED_DISABLED,
            CreatorMcp.mcpDecision(
                CreatorMcp.McpSettings(), permission, token, hash,
                "jarvis_status", false, null, false
            )
        )
        assertEquals(
            CreatorMcp.McpDecision.DENIED_AUTH,
            CreatorMcp.mcpDecision(
                settings, permission, "galat", hash,
                "jarvis_status", false, null, false
            )
        )
        assertTrue(CreatorMcp.tokenOk(token, hash))
        assertFalse(CreatorMcp.tokenOk(null, hash))
    }

    @Test
    fun mcpWriteNeedsApprovalAndSafetyAlwaysDenied() {
        assertEquals(
            CreatorMcp.McpDecision.APPROVAL_REQUIRED,
            CreatorMcp.mcpDecision(
                settings, permission, token, hash,
                "run_routine", true, null, false
            )
        )
        assertEquals(
            CreatorMcp.McpDecision.ALLOWED,
            CreatorMcp.mcpDecision(
                settings, permission, token, hash,
                "run_routine", true, null, true
            )
        )
        for (tool in listOf("pay", "enter_otp", "enter_pin", "solve_captcha")) {
            assertEquals(
                CreatorMcp.McpDecision.DENIED_SAFETY,
                CreatorMcp.mcpDecision(
                    settings, permission, token, hash,
                    tool, true, null, true
                )
            )
        }
    }

    @Test
    fun mcpPerAgentPermissionAppBlockAndReadOnly() {
        assertEquals(
            CreatorMcp.McpDecision.DENIED_BLOCKED_APP,
            CreatorMcp.mcpDecision(
                settings, permission, token, hash,
                "run_skill", true, "com.bank.app", true
            )
        )
        assertEquals(
            CreatorMcp.McpDecision.DENIED_READ_ONLY,
            CreatorMcp.mcpDecision(
                settings, permission, token, hash,
                "run_skill", true, "com.mail.app", true
            )
        )
        assertEquals(
            CreatorMcp.McpDecision.ALLOWED,
            CreatorMcp.mcpDecision(
                settings, permission, token, hash,
                "jarvis_status", false, "com.mail.app", false
            )
        )
        val readOnlyAgent = permission.copy(canWrite = false)
        assertEquals(
            CreatorMcp.McpDecision.DENIED_PERMISSION,
            CreatorMcp.mcpDecision(
                settings, readOnlyAgent, token, hash,
                "run_routine", true, null, true
            )
        )
    }

    @Test
    fun mcpJsonRpcToolsListAndCallGate() {
        val list = CreatorMcp.handleMcpJson(
            """{"jsonrpc":"2.0","id":1,"method":"tools/list",""" +
                """"params":{"token":"$token"}}""",
            settings, permission, hash
        )
        assertTrue(list.contains("run_routine"))
        val call = CreatorMcp.handleMcpJson(
            """{"jsonrpc":"2.0","id":2,"method":"tools/call",""" +
                """"params":{"token":"$token","name":"run_routine",""" +
                """"arguments":{}}}""",
            settings, permission, hash
        )
        assertTrue(call.contains("APPROVAL_REQUIRED"))
        val node = CreatorMcp.skillNode("run_routine", "Routine chalao", true)
        assertTrue(node.getBoolean("approval_required"))
    }

    @Test
    fun audioBriefingDisclosureAndChunks() {
        val script = CreatorMcp.audioBriefingScript(
            "Aaj ki brief",
            listOf("Train samay par hai.", "Scholarship ki aakhri tareekh kal hai.")
        )
        assertTrue(script.startsWith(CreatorMcp.AI_DISCLOSURE))
        assertTrue(script.contains("Train samay par hai."))
        val chunks = CreatorMcp.ttsChunks(script, 80)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 100 })
        assertTrue(
            CreatorMcp.audioBriefingScript("Brief", emptyList())
                .contains("koi khaas update nahi")
        )
    }

    @Test
    fun vscreenOwnershipLongPressHandoffTimeline() {
        val jarvis = CreatorMcp.MiniViewState(
            CreatorMcp.Owner.JARVIS, true, "kaam chal raha hai"
        )
        val user = CreatorMcp.MiniViewState(
            CreatorMcp.Owner.USER, true, "tum chala rahe ho"
        )
        assertTrue(jarvis.colour != user.colour)
        assertEquals(
            CreatorMcp.LongPressAction.TAKEOVER,
            CreatorMcp.longPressAction(jarvis)
        )
        assertEquals(
            CreatorMcp.LongPressAction.NONE,
            CreatorMcp.longPressAction(user)
        )
        assertEquals(
            CreatorMcp.Handoff.MAIN_SCREEN, CreatorMcp.handoffFor("password")
        )
        assertEquals(
            CreatorMcp.Handoff.MAIN_SCREEN, CreatorMcp.handoffFor("otp")
        )
        assertEquals(
            CreatorMcp.Handoff.MINI_VIEW, CreatorMcp.handoffFor("search")
        )
        val event = CreatorMcp.timelineEvent(
            now, CreatorMcp.Owner.JARVIS, "otp: 123456 bhara"
        )
        assertFalse(event.what.contains("123456"))
        val replay = CreatorMcp.replay(
            listOf(
                CreatorMcp.timelineEvent(now + 2, CreatorMcp.Owner.USER, "dusra"),
                CreatorMcp.timelineEvent(now + 1, CreatorMcp.Owner.JARVIS, "pehla")
            )
        )
        assertEquals("pehla", replay[0].what)
    }
}
