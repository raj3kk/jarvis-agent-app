package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.85.0-PRO (vc150) — Share + surface: B5 webhook/share/email
 * triggers auth-gated, B9 sub-automation/error policy, B11
 * import/export secrets-strip + permission preview, B14
 * permission health, B16 AI-fix/versions revert, A8 SKILL.md/
 * MCP round-trip, A9 reliability matrix, C7 Library sandbox,
 * C8 native approval deterministic. Pure JVM.
 */
class ShareSurface1850Test {

    private val now = 1_765_238_400_000L

    @Test
    fun webhookSecretHashOnlyAndAuthGate() {
        val secret = ShareSurface.generateWebhookSecret()
        val config = ShareSurface.newWebhookConfig(secret, "Form kaam", "{{command}}", now)
        assertFalse("secret store nahi hota", config.secretHash.contains(secret))
        assertTrue(ShareSurface.verifyWebhook(config, secret))
        assertFalse(ShareSurface.verifyWebhook(config, "galat-secret"))
        assertFalse(ShareSurface.verifyWebhook(config, ""))
        assertFalse("band webhook reject", ShareSurface.verifyWebhook(config.copy(enabled = false), secret))
    }

    @Test
    fun webhookPayloadCapsAndOtpReject() {
        val event = ShareSurface.parseWebhookPayload("""{"command":"kal ka brief banao","source":"form"}""", now)
        assertNotNull(event)
        assertEquals("kal ka brief banao", event!!.command)
        assertNull(ShareSurface.parseWebhookPayload("""{"command":"OTP 482913 bhar do"}""", now))
        assertNull(ShareSurface.parseWebhookPayload("""{"command":"${"x".repeat(501)}"}""", now))
        assertNull(ShareSurface.parseWebhookPayload("not json", now))
        assertNull(ShareSurface.parseWebhookPayload("""{}""", now))
    }

    @Test
    fun shareParseLinkAndText() {
        val link = ShareSurface.parseSharedText("Train status", "Dekho https://example.com/train?id=1.", now)
        assertNotNull(link)
        assertEquals("link", link!!.kind)
        assertEquals("https://example.com/train?id=1", link.url)
        assertTrue(ShareSurface.sharedItemActions(link).any { it.first.contains("Summary") })
        val text = ShareSurface.parseSharedText(null, "kal 10 baje meeting hai", now)
        assertEquals("text", text!!.kind)
        assertNull(ShareSurface.parseSharedText(null, "  ", now))
    }

    @Test
    fun emailForwardAllowlistOnly() {
        val ok = ShareSurface.parseEmailForward(
            "boss@example.com", "Fwd: report banao", "body",
            listOf("boss@example.com"), now
        )
        assertEquals("report banao", ok!!.command)
        assertNull(
            ShareSurface.parseEmailForward(
                "stranger@example.com", "report banao", "",
                listOf("boss@example.com"), now
            )
        )
    }

    @Test
    fun errorPolicySendNeverAutoRetry() {
        assertEquals(
            ShareSurface.ErrorAction.ASK_USER,
            ShareSurface.decideOnError("send", ShareSurface.ErrorPolicy.RETRY, 0)
        )
        assertEquals(
            ShareSurface.ErrorAction.ASK_USER,
            ShareSurface.decideOnError("pay", ShareSurface.ErrorPolicy.SKIP, 0)
        )
        assertEquals(
            ShareSurface.ErrorAction.RETRY_STEP,
            ShareSurface.decideOnError("read", ShareSurface.ErrorPolicy.RETRY, 0)
        )
        assertEquals(
            ShareSurface.ErrorAction.STOP_RUN,
            ShareSurface.decideOnError("read", ShareSurface.ErrorPolicy.RETRY, 2)
        )
        assertEquals(
            ShareSurface.ErrorAction.ROLLBACK_RUN,
            ShareSurface.decideOnError("read", ShareSurface.ErrorPolicy.ROLLBACK, 0)
        )
    }

    @Test
    fun subAutomationCycleAndDepthRejected() {
        val ok = ShareSurface.resolveCallChain("A", mapOf("A" to listOf("B"), "B" to listOf("C")))
        assertTrue(ok.ok)
        assertEquals(listOf("A", "B", "C"), ok.chain)
        val cycle = ShareSurface.resolveCallChain("A", mapOf("A" to listOf("B"), "B" to listOf("A")))
        assertFalse(cycle.ok)
        assertTrue(cycle.problem.contains("Cycle"))
        val deep = ShareSurface.resolveCallChain(
            "A", mapOf("A" to listOf("B"), "B" to listOf("C"), "C" to listOf("D"), "D" to listOf("E"))
        )
        assertFalse(deep.ok)
    }

    @Test
    fun runGateCooldownCapConcurrency() {
        assertTrue(ShareSurface.runGate(null, now, 30, 0, 5, 0, 2).allowed)
        assertFalse(ShareSurface.runGate(now - 60_000, now, 30, 0, 5, 0, 2).allowed)
        assertFalse(ShareSurface.runGate(null, now, 0, 5, 5, 0, 2).allowed)
        assertFalse(ShareSurface.runGate(null, now, 0, 0, 5, 2, 2).allowed)
    }

    @Test
    fun exportStripsSecretsRecursively() {
        val auto = JSONObject().apply {
            put("name", "Subah brief")
            put("command", "brief banao")
            put("api_key", "sk-secret-value")
            put("nested", JSONObject().apply {
                put("password", "hunter2")
                put("note", "theek hai")
            })
            put("steps", JSONArray(listOf("brief banao", "message bhejo")))
        }
        val exported = ShareSurface.exportAutomation(auto)
        assertFalse(exported.contains("sk-secret-value"))
        assertFalse(exported.contains("hunter2"))
        assertFalse(exported.contains("api_key"))
        assertTrue(exported.contains("Subah brief"))
    }

    @Test
    fun importPreviewSensitiveAndPermissions() {
        val exported = ShareSurface.exportAutomation(JSONObject().apply {
            put("name", "Report")
            put("triggerKind", "calendar")
            put("steps", JSONArray(listOf("calendar dekho", "report message bhejo", "purani file delete karo")))
        })
        val preview = ShareSurface.previewImport(exported)
        assertTrue(preview.ok)
        assertEquals("Report", preview.name)
        assertEquals(2, preview.sensitiveSteps.size)
        assertTrue(preview.permissions.contains("Calendar"))
        assertFalse(ShareSurface.previewImport("""{"schema":"galat"}""").ok)
        assertFalse(ShareSurface.previewImport("kuch bhi").ok)
    }

    @Test
    fun permissionHealthMissingFirst() {
        val required = ShareSurface.requiredPermissions(listOf("calendar dekho", "app kholo tap karo"), "time")
        assertTrue(required.contains("Calendar"))
        assertTrue(required.contains("Accessibility"))
        val health = ShareSurface.permissionHealth(required, setOf("Calendar"))
        assertFalse(health.healthy)
        assertTrue(health.missing.contains("Accessibility"))
        assertTrue(ShareSurface.permissionHealth(required, required.toSet()).healthy)
    }

    @Test
    fun versionsAndRevert() {
        val versions = listOf(
            ShareSurface.AutomationVersion("Brief", 1, "{}", now, "pehla"),
            ShareSurface.AutomationVersion("Brief", 2, "{}", now, "dusra")
        )
        assertEquals(3, ShareSurface.nextVersion(versions, "Brief"))
        assertEquals(1, ShareSurface.nextVersion(versions, "Nayi"))
        assertEquals("pehla", ShareSurface.revertTarget(versions, "Brief", 1)!!.note)
        assertNull(ShareSurface.revertTarget(versions, "Brief", 9))
    }

    @Test
    fun explainFailureAndAiFixNeverAutoApply() {
        assertTrue(ShareSurface.explainFailure(null, 0, false).contains("band"))
        assertTrue(ShareSurface.explainFailure("permission denied", 1, true).contains("Permission"))
        assertTrue(ShareSurface.explainFailure("login expired", 2, true).contains("Login"))
        val prompt = ShareSurface.aiFixPrompt(
            JSONObject().apply { put("name", "X"); put("token", "abc123") },
            "fail hua code 482913 par"
        )
        assertFalse(prompt.contains("abc123"))
        assertFalse(prompt.contains("482913"))
        val proposal = ShareSurface.parseAiFixProposal(
            """{"changes":["cooldown badhao"],"reason":"spam ho raha tha"}"""
        )
        assertNotNull(proposal)
        assertFalse("AI fix auto-apply kabhi nahi", proposal!!.autoApply)
        assertNull(ShareSurface.parseAiFixProposal("""{"changes":[]}"""))
    }

    @Test
    fun skillMdRoundTripAndMcpExport() {
        val doc = ShareSurface.SkillDoc(
            "train-status", "Train ka status batao", "1.2.0",
            "PNR lo, status dekho, Hinglish me batao."
        )
        val md = ShareSurface.exportSkillMd(doc)
        val back = ShareSurface.importSkillMd(md)
        assertNotNull(back)
        assertEquals(doc.name, back!!.name)
        assertEquals(doc.description, back.description)
        assertEquals(doc.version, back.version)
        assertEquals(doc.body, back.body)
        assertNull(ShareSurface.importSkillMd("bina frontmatter"))
        val mcp = JSONObject(ShareSurface.exportMcpTool(doc))
        assertEquals("train-status", mcp.getString("name"))
        assertTrue(mcp.getJSONObject("annotations").getBoolean("requiresApproval"))
    }

    @Test
    fun reliabilityMatrixHonestAndUpdates() {
        val matrix = ShareSurface.defaultReliabilityMatrix()
        assertEquals(10, matrix.size)
        val phonepe = matrix.first { it.app == "PhonePe" }
        assertEquals(ShareSurface.AppStatus.BLOCKED, phonepe.status)
        assertTrue(matrix.any { it.status == ShareSurface.AppStatus.UNTESTED })
        val updated = ShareSurface.recordAppResult(matrix, "com.google.android.apps.maps", ok = true)
        assertEquals(
            ShareSurface.AppStatus.TESTED_OK,
            updated.first { it.packageName == "com.google.android.apps.maps" }.status
        )
        val stillBlocked = ShareSurface.recordAppResult(matrix, "com.phonepe.app", ok = true)
        assertEquals(
            ShareSurface.AppStatus.BLOCKED,
            stillBlocked.first { it.app == "PhonePe" }.status
        )
        assertTrue(ShareSurface.handoverLine("IRCTC", "payment").contains("haath se"))
    }

    @Test
    fun libraryShelvesAndHtmlSandbox() {
        val artifacts = listOf(
            ShareSurface.newArtifact(ShareSurface.ArtifactKind.NOTE, "Purana", "x", now),
            ShareSurface.newArtifact(ShareSurface.ArtifactKind.NOTE, "Naya", "y", now + 1000),
            ShareSurface.newArtifact(ShareSurface.ArtifactKind.DOC, "Report", "z", now + 500)
        )
        val shelves = ShareSurface.shelves(artifacts)
        assertEquals("Naya", shelves[ShareSurface.ArtifactKind.NOTE]!!.first().title)
        assertTrue(ShareSurface.htmlSandboxViolations("<h1>Report</h1><p>kul 5</p>").isEmpty())
        assertTrue(ShareSurface.htmlSandboxViolations("<script>alert(1)</script>").isNotEmpty())
        assertTrue(ShareSurface.htmlSandboxViolations("<img src=\"https://x.example/a.png\">").isNotEmpty())
        assertTrue(ShareSurface.htmlSandboxViolations("<form action=\"/pay\"></form>").isNotEmpty())
    }

    @Test
    fun nativeWidgetsAndApprovalDeterministic() {
        assertTrue(ShareSurface.OptionsWidget("Kab?", listOf("7 baje", "9 baje")).valid)
        assertFalse(ShareSurface.OptionsWidget("Kab?", listOf("sirf ek")).valid)
        val chart = ShareSurface.ChartWidget("Run", listOf("a", "b"), listOf(2.0, 4.0))
        assertTrue(chart.valid)
        assertEquals(listOf(0.5, 1.0), chart.barFractions())
        val approval = ShareSurface.ApprovalWidget("Message bhejo", "Ramesh ko kal milte hain")
        assertTrue(approval.valid)
        assertTrue(ShareSurface.approvalMatches(approval, approval.hash))
        val changed = approval.copy(detail = "Ramesh ko paisa bhejo")
        assertFalse("kaam badla to purani approval nahi lagegi",
            ShareSurface.approvalMatches(changed, approval.hash))
        val llmCard = ShareSurface.ApprovalWidget("Message bhejo", "x", source = "llm-html")
        assertFalse("LLM HTML approval card nahi ban sakta", llmCard.valid)
    }
}
