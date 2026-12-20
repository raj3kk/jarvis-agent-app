package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.21.0-PRO — unit tests for the SkillsClient's pure parts: the
 * /api/skills/catalog response parser, the install response parser
 * (success / deduped / tier 403 / cap 403 / errors), and the frozen
 * signed-payload builders. No network, no pairing — the device-signed
 * request itself is covered by the live hub probes, not by this test.
 */
class SkillsClientTest {

    private val catalogJson = JSONObject(
        """
        {
          "ok": true,
          "plan_tier": "pro",
          "count": 3,
          "skills": [
            {"id": "email-management", "name": "Email Management", "description": "Inbox triage aur draft", "category": "productivity", "tier": "free", "installed": true},
            {"id": "documents", "name": "Documents", "description": "Docs padho aur likho", "category": "productivity", "tier": "pro", "installed": false},
            {"id": "shopping", "name": "Shopping", "description": "Products dhoondo aur compare karo", "category": "commerce", "tier": "pro", "installed": false}
          ]
        }
        """.trimIndent()
    )

    @Test
    fun parseCatalogJsonReadsSkillsTiersAndInstalled() {
        val result = SkillsClient.parseCatalogJson(catalogJson)
        assertEquals("pro", result.planTier)
        assertEquals(3, result.count)
        assertEquals(3, result.skills.size)
        assertEquals("email-management", result.skills[0].id)
        assertEquals("Email Management", result.skills[0].name)
        assertEquals("free", result.skills[0].tier)
        assertTrue(result.skills[0].installed)
        assertEquals("documents", result.skills[1].id)
        assertEquals("pro", result.skills[1].tier)
        assertFalse(result.skills[1].installed)
        assertEquals("commerce", result.skills[2].category)
    }

    @Test
    fun parseCatalogJsonToleratesMissingSkillsArray() {
        val result = SkillsClient.parseCatalogJson(JSONObject("""{"ok":true,"plan_tier":"free"}"""))
        assertTrue(result.skills.isEmpty())
        assertEquals("free", result.planTier)
        assertEquals(0, result.count)
    }

    @Test
    fun parseCatalogJsonSkipsRowsWithoutId() {
        val json = JSONObject(
            """{"ok":true,"plan_tier":"pro","skills":[{"name":"No id here"},{"id":"scheduling","name":"Scheduling","tier":"free","installed":false}]}"""
        )
        val result = SkillsClient.parseCatalogJson(json)
        assertEquals(1, result.skills.size)
        assertEquals("scheduling", result.skills[0].id)
    }

    // ---- 1.30.0 (S3): full-manifest parse ----

    private val fullManifestJson = JSONObject(
        """
        {
          "ok": true, "plan_tier": "pro", "count": 1,
          "skills": [{
            "id": "cat-email-management", "name": "email-management",
            "description": "Read, search, draft and send email.",
            "category": "communication", "tier": "free", "installed": true,
            "manifest": {
              "format": "anthropic", "name": "email-management",
              "description": "Read, search, draft and send email.",
              "version": "1.0.0", "trigger": "email",
              "steps": [{"action": "follow-skill-instructions"}],
              "allowed_tools": ["gmail-messages", "gmail-send"],
              "instructions": "Email management playbook. Search first, draft, then send only after approval.",
              "args": {"type": "object", "properties": {
                "action": {"type": "string", "enum": ["search", "draft", "send", "summarize"]},
                "query": {"type": "string"},
                "to": {"type": "string"},
                "subject": {"type": "string"}
              }},
              "gate": "approval"
            }
          }]
        }
        """.trimIndent()
    )

    @Test
    fun parseCatalogJsonReadsFullManifest() {
        val result = SkillsClient.parseCatalogJson(fullManifestJson)
        assertEquals(1, result.skills.size)
        val skill = result.skills[0]
        assertEquals("cat-email-management", skill.id)
        assertEquals("email", skill.trigger)
        assertEquals("approval", skill.gate)
        assertEquals("1.0.0", skill.version)
        assertTrue(skill.instructions.startsWith("Email management playbook"))
        assertEquals(listOf("gmail-messages", "gmail-send"), skill.allowedTools)
        assertEquals(listOf("follow-skill-instructions"), skill.steps)
        assertTrue(skill.installed)
        // Args survive as raw JSON; the property names are what the UI shows.
        // Sorted (not schema order) — org.json does not preserve key order.
        assertEquals(
            listOf("action", "query", "subject", "to"),
            SkillsClient.argNames(skill)
        )
    }

    @Test
    fun parseCatalogJsonGateUnknownApprovalFailClosed() {
        val json = JSONObject(
            """{"ok":true,"plan_tier":"pro","skills":[{
              "id": "x", "name": "x", "installed": true,
              "manifest": {"trigger": "x", "gate": "something-new", "version": "2.0.0"}
            }]}"""
        )
        val skill = SkillsClient.parseCatalogJson(json).skills[0]
        assertEquals("approval", skill.gate)
        assertEquals("2.0.0", skill.version)
        assertEquals("x", skill.trigger)
    }

    @Test
    fun parseCatalogJsonMissingManifestKeepsFlatFields() {
        // A row with no manifest at all still parses (old shape):
        // manifest fields default, flat fields survive.
        val skill = SkillsClient.parseCatalogJson(catalogJson).skills[0]
        assertEquals("", skill.trigger)
        assertEquals("approval", skill.gate)
        assertEquals("1.0.0", skill.version)
        assertTrue(skill.allowedTools.isEmpty())
        assertTrue(skill.instructions.isEmpty())
        assertTrue(SkillsClient.argNames(skill).isEmpty())
    }

    @Test
    fun normalizeGateFailClosedGarbageApproval() {
        // 2.4.4: khaali/garbage = approval (fail-closed),
        // explicit none hi none hai.
        assertEquals("approval", SkillsClient.normalizeGate(""))
        assertEquals("none", SkillsClient.normalizeGate("NONE"))
        assertEquals("confirm", SkillsClient.normalizeGate("confirm"))
        assertEquals("confirm", SkillsClient.normalizeGate(" Confirm "))
        assertEquals("approval", SkillsClient.normalizeGate("APPROVAL"))
        assertEquals("approval",
            SkillsClient.normalizeGate("admin-only"))
    }

    @Test
    fun parseInstallJsonCarriesFullManifest() {
        val json = JSONObject(
            """
            {
              "ok": true, "skill_id": "cat-email-management", "deduped": false,
              "skill": {
                "id": "cat-email-management", "name": "email-management",
                "description": "Read, search, draft and send email.",
                "category": "communication", "tier": "free", "installed": true,
                "manifest": {
                  "version": "1.0.0", "trigger": "email",
                  "steps": [{"action": "follow-skill-instructions"}],
                  "allowed_tools": ["gmail-messages", "gmail-send"],
                  "instructions": "Email management playbook.",
                  "args": {"type": "object", "properties": {"action": {"type": "string"}}},
                  "gate": "approval"
                }
              }
            }
            """.trimIndent()
        )
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Ok)
        val skill = (out as SkillsClient.InstallOutcome.Ok).skill
        assertEquals("email", skill.trigger)
        assertEquals("approval", skill.gate)
        assertEquals(listOf("gmail-messages", "gmail-send"), skill.allowedTools)
        assertEquals(listOf("action"), SkillsClient.argNames(skill))
    }

    @Test
    fun parseInstallJsonSuccess() {
        val json = JSONObject(
            """
            {
              "ok": true, "skill_id": "documents", "deduped": false,
              "skill": {"id": "documents", "name": "Documents", "description": "Docs padho aur likho", "category": "productivity", "tier": "pro", "installed": true}
            }
            """.trimIndent()
        )
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Ok)
        val ok = out as SkillsClient.InstallOutcome.Ok
        assertFalse(ok.deduped)
        assertEquals("documents", ok.skill.id)
        assertTrue(ok.skill.installed)
    }

    @Test
    fun parseInstallJsonDedupedRepeatIsOkNotError() {
        val json = JSONObject(
            """
            {
              "ok": true, "skill_id": "email-management", "deduped": true,
              "skill": {"id": "email-management", "name": "Email Management", "tier": "free", "installed": true}
            }
            """.trimIndent()
        )
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Ok)
        assertTrue((out as SkillsClient.InstallOutcome.Ok).deduped)
    }

    @Test
    fun parseInstallJsonTier403() {
        val json = JSONObject(
            """{"ok":false,"error":"skill_tier_required","required_tier":"pro","plan_tier":"free"}"""
        )
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.TierRequired)
        val tier = out as SkillsClient.InstallOutcome.TierRequired
        assertEquals("pro", tier.requiredTier)
        assertEquals("free", tier.planTier)
    }

    @Test
    fun parseInstallJsonCap403() {
        val json = JSONObject(
            """{"ok":false,"error":"skills_install_cap","plan_tier":"free","installed":1,"cap":1}"""
        )
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.CapReached)
        val cap = out as SkillsClient.InstallOutcome.CapReached
        assertEquals("free", cap.planTier)
        assertEquals(1, cap.installed)
        assertEquals(1, cap.cap)
    }

    @Test
    fun parseInstallJsonNotFoundIsErr() {
        val json = JSONObject("""{"ok":false,"error":"skill_not_found"}""")
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Err)
        assertTrue((out as SkillsClient.InstallOutcome.Err).message.contains("nahi mili"))
    }

    @Test
    fun parseInstallJsonUnknownErrorIsErr() {
        val json = JSONObject("""{"ok":false,"error":"bad_request"}""")
        val out = SkillsClient.parseInstallJson(json)
        assertTrue(out is SkillsClient.InstallOutcome.Err)
    }

    @Test
    fun payloadRawMatchesTheServerShape() {
        // Must be byte-identical to hub.ts:
        // `catalog:${tenantId}` and
        // `catalog-install:${tenantId}:${skillId}`.
        assertEquals("catalog:", SkillsClient.catalogPayloadRaw(""))
        assertEquals("catalog:lic-abc", SkillsClient.catalogPayloadRaw("lic-abc"))
        assertEquals(
            "catalog-install:lic-abc:documents",
            SkillsClient.installPayloadRaw("lic-abc", "documents")
        )
    }
}
