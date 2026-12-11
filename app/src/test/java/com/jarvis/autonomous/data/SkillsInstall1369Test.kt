package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.9 — unit tests for the install-bug fix: the Forbidden
 * outcome (stale stored tenant → hub 403 `forbidden`), the hub
 * uninstall parser + frozen payload, and the arg detail helper
 * the skill detail dialog shows. Pure, no network, no pairing —
 * the stale-tenant self-heal retry itself is a network path and is
 * covered by the live hub probes, not by this test.
 *
 * The bug this pins down (user report 2026-12-08 ~10:32 IST):
 * tapping Install showed "Install ho raha hai…" and never
 * installed — the app mapped the hub's 403 `forbidden` to a
 * generic Err("Fail: forbidden") and the button reverted to
 * "Install" with no usable message. The fix: `forbidden` is its
 * own outcome with a plain-Hinglish, actionable message
 * (re-pair), shown on the card where the user tapped.
 */
class SkillsInstall1369Test {

    @Test
    fun parseInstallJsonForbiddenIsItsOwnOutcome() {
        val json = JSONObject("""{"ok":false,"error":"forbidden"}""")
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Forbidden)
        assertEquals(SkillsClient.InstallOutcome.Forbidden, out)
    }

    @Test
    fun forbiddenMessageIsActionableNotCryptic() {
        // Never "Fail: forbidden" again — it must name the fix.
        val msg = SkillsClient.FORBIDDEN_MESSAGE
        assertTrue(msg.contains("dobara pair"))
        assertTrue(msg.contains("automatic")) // zero-install wording
        assertTrue(!msg.contains("forbidden"))
        assertTrue(!msg.contains("Fail:"))
    }

    @Test
    fun parseUninstallJsonOkRemoved() {
        val json = JSONObject(
            """{"ok":true,"skill_id":"documents","removed":true,"deduped":false}"""
        )
        val out = SkillsClient.parseUninstallJson(json)
        assertTrue(out is SkillsClient.UninstallOutcome.Ok)
        val ok = out as SkillsClient.UninstallOutcome.Ok
        assertTrue(ok.removed)
        assertTrue(!ok.deduped)
    }

    @Test
    fun parseUninstallJsonDedupedRepeatIsOkNotError() {
        val json = JSONObject(
            """{"ok":true,"skill_id":"documents","removed":false,"deduped":true}"""
        )
        val out = SkillsClient.parseUninstallJson(json)
        assertTrue(out is SkillsClient.UninstallOutcome.Ok)
        val ok = out as SkillsClient.UninstallOutcome.Ok
        assertTrue(ok.deduped)
        assertTrue(!ok.removed)
    }

    @Test
    fun parseUninstallJsonForbiddenIsItsOwnOutcome() {
        val json = JSONObject("""{"ok":false,"error":"forbidden"}""")
        val out = SkillsClient.parseUninstallJson(json)
        assertTrue(out is SkillsClient.UninstallOutcome.Forbidden)
    }

    @Test
    fun parseUninstallJsonNotFoundIsErr() {
        val json = JSONObject("""{"ok":false,"error":"skill_not_found"}""")
        val out = SkillsClient.parseUninstallJson(json)
        assertTrue(out is SkillsClient.UninstallOutcome.Err)
        assertTrue((out as SkillsClient.UninstallOutcome.Err).message.contains("nahi mili"))
    }

    @Test
    fun parseUninstallJsonUnknownErrorIsErr() {
        val json = JSONObject("""{"ok":false,"error":"bad_request"}""")
        val out = SkillsClient.parseUninstallJson(json)
        assertTrue(out is SkillsClient.UninstallOutcome.Err)
    }

    @Test
    fun uninstallPayloadRawMatchesTheServerShape() {
        // Must be byte-identical to hub.ts (HUB-5, hub v36):
        // `catalog-uninstall:${tenantId}:${skillId}` — with empty
        // ids both separators survive: "catalog-uninstall::".
        assertEquals("catalog-uninstall::", SkillsClient.uninstallPayloadRaw("", ""))
        assertEquals(
            "catalog-uninstall:lic-abc:documents",
            SkillsClient.uninstallPayloadRaw("lic-abc", "documents")
        )
    }

    @Test
    fun hubUninstallIsAvailable() {
        // The hub v36 route is live AND the client call exists, so
        // uninstall goes through the hub — the old local-only path
        // (hub install row survives) must not run any more.
        assertTrue(SkillsClient.HUB_UNINSTALL_AVAILABLE)
    }

    @Test
    fun argDetailsReadsNameTypeAndEnum() {
        val skill = SkillsClient.CatalogSkill(
            id = "cat-email-management",
            name = "email-management",
            description = "Read, search, draft and send email.",
            category = "communication",
            tier = "free",
            installed = true,
            argsJson = """
                {"type":"object","properties":{
                  "action": {"type": "string", "enum": ["search", "draft", "send", "summarize"]},
                  "query": {"type": "string"},
                  "to": {"type": "string"}
                }}
            """.trimIndent()
        )
        val details = SkillsClient.argDetails(skill)
        // Sorted by name (org.json does not preserve key order).
        assertEquals(listOf("action", "query", "to"), details.map { it.name })
        val action = details[0]
        assertEquals("string", action.type)
        assertEquals(listOf("search", "draft", "send", "summarize"), action.enumValues)
        assertEquals("string", details[1].type)
        assertTrue(details[1].enumValues.isEmpty())
    }

    @Test
    fun argDetailsEmptyWhenNoArgsSchema() {
        val skill = SkillsClient.CatalogSkill(
            id = "x", name = "x", description = "", category = "",
            tier = "free", installed = false
        )
        assertTrue(SkillsClient.argDetails(skill).isEmpty())
        assertTrue(SkillsClient.argNames(skill).isEmpty())
    }
}
