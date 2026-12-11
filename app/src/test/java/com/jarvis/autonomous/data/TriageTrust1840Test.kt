package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.84.0-PRO (vc149) — Triage + trust: A4 triage/draft-confirm,
 * B3 expense parse, B7 variables/constraints, B8 AI node,
 * B12 dry-run, B15 approval modes (Never hardcoded),
 * B19 cost guard, C3 Feed cited, C5 Ideas capped,
 * C6 proactivity, C10 Sentinel scopes, C11 model-blind vault,
 * C12 hooks debounce. Pure JVM.
 */
class TriageTrust1840Test {

    private val dayStart = 1_765_238_400_000L

    @Test
    fun triageSummaryCountsAndMasksOtp() {
        val entries = listOf(
            TriageTrust.TriageEntry("com.whatsapp", "Ramesh", "urgent, call karo", dayStart + 1000),
            TriageTrust.TriageEntry("com.whatsapp", "Sita", "kaise ho", dayStart + 2000),
            TriageTrust.TriageEntry(
                "com.google.android.apps.messaging", "VM-BANK",
                "Rs.500 debited from account. OTP 482913 do not share", dayStart + 3000
            ),
            TriageTrust.TriageEntry("com.whatsapp", "Old", "purana", dayStart - 5000)
        )
        val summary = TriageTrust.composeTriageSummary(entries, dayStart)
        assertTrue(summary.contains("kul 3"))
        assertTrue(summary.contains("WhatsApp: 2"))
        assertTrue(summary.contains("1 zaroori"))
        assertTrue(summary.contains("debit ₹500"))
        assertFalse("OTP summary me kabhi nahi", summary.contains("482913"))
        assertTrue(summary.contains("OTP wale 1"))
    }

    @Test
    fun draftNeedsConfirmBeforeSend() {
        val draft = TriageTrust.Draft("d1", "com.whatsapp", "Ramesh", "Theek hai", dayStart)
        assertFalse(TriageTrust.canSendDraft(draft))
        assertTrue(TriageTrust.canSendDraft(draft.copy(confirmed = true)))
        assertEquals("", TriageTrust.draftReply("Bank", "Your OTP is 123456"))
        assertTrue(TriageTrust.draftReply("Ramesh", "kab aaoge?").isNotBlank())
    }

    @Test
    fun expenseParseDebitCredit() {
        val debit = TriageTrust.parseExpense("INR 1,250.50 debited from A/c XX1234")
        assertNotNull(debit)
        assertEquals(1250.50, debit!!.amountRupees, 0.001)
        assertEquals("debit", debit.direction)
        val credit = TriageTrust.parseExpense("Rs 2000 credited to your account")
        assertEquals("credit", credit!!.direction)
        assertNull(TriageTrust.parseExpense("hello dost"))
    }

    @Test
    fun variablesSubstituteAndConstraint() {
        val vars = listOf(
            TriageTrust.Variable("battery", TriageTrust.VarType.NUMBER, "15"),
            TriageTrust.Variable("ghar", TriageTrust.VarType.BOOL, "true"),
            TriageTrust.Variable("naam", TriageTrust.VarType.TEXT, "Priyadarshi")
        )
        assertEquals(
            "Namaste Priyadarshi, battery 15%",
            TriageTrust.substitute("Namaste {{naam}}, battery {{battery}}%", vars)
        )
        assertEquals("{{anjaan}}", TriageTrust.substitute("{{anjaan}}", vars))
        assertTrue(TriageTrust.evaluateConstraint("battery < 20 AND ghar == true", vars).first)
        assertTrue(TriageTrust.evaluateConstraint("battery < 20 aur ghar == true", vars).first)
        assertFalse(TriageTrust.evaluateConstraint("battery > 50 AND ghar == true", vars).first)
        assertTrue(TriageTrust.evaluateConstraint("battery > 50 OR ghar == true", vars).first)
        assertFalse(TriageTrust.evaluateConstraint("anjaan < 5", vars).first)
        assertFalse(TriageTrust.evaluateConstraint("battery < 20; rm -rf", vars).first)
        assertNotNull(TriageTrust.validateVariable("1galat", TriageTrust.VarType.TEXT, "x"))
        assertNotNull(TriageTrust.validateVariable("theek", TriageTrust.VarType.NUMBER, "abc"))
    }

    @Test
    fun aiStepClassifiesAndRoutes() {
        val paisa = TriageTrust.aiStep("Rs.750 debited from account", "VM-BANK")
        assertEquals(TriageTrust.AiCategory.PAISA, paisa.category)
        assertEquals(750.0, paisa.amountRupees!!, 0.001)
        assertEquals("kharcha-note", paisa.route)
        val otp = TriageTrust.aiStep("Your OTP is 998877", "VM-BANK")
        assertEquals(TriageTrust.AiCategory.OTP, otp.category)
        assertFalse(otp.summary.contains("998877"))
        assertTrue(otp.route.contains("kabhi-nahi"))
        val promo = TriageTrust.aiStep("50% off sale, unsubscribe", "")
        assertEquals(TriageTrust.AiCategory.PROMO, promo.category)
        assertTrue(paisa.toJsonString().contains("\"category\":\"paisa\""))
    }

    @Test
    fun dryRunNeverSends() {
        val send = TriageTrust.dryRun("Ramesh ko message bhej do")
        assertTrue(send.any { it.contains("bheja NAHI gaya") })
        assertTrue(send.any { it.contains("Proof: dry-run me kuch bheja/delete/call nahi gaya") })
        val pay = TriageTrust.dryRun("payment kar do 500 rupees")
        assertTrue(pay.any { it.contains("Would NOT do") })
        val del = TriageTrust.dryRun("purani file delete kar do")
        assertTrue(del.any { it.contains("delete NAHI hua") })
    }

    @Test
    fun approvalNeverHardcoded() {
        for (category in TriageTrust.NEVER_AUTO) {
            for (mode in TriageTrust.ApprovalMode.entries) {
                assertEquals(
                    "$category $mode par bhi Never",
                    TriageTrust.ApprovalDecision.NEVER,
                    TriageTrust.approvalDecision(category, mode)
                )
            }
        }
        assertEquals(
            TriageTrust.ApprovalDecision.ALLOW,
            TriageTrust.approvalDecision(
                TriageTrust.ActionCategory.READ, TriageTrust.ApprovalMode.ASK_WRITES
            )
        )
        assertEquals(
            TriageTrust.ApprovalDecision.ASK,
            TriageTrust.approvalDecision(
                TriageTrust.ActionCategory.SEND, TriageTrust.ApprovalMode.ASK_WRITES
            )
        )
        assertEquals(TriageTrust.ActionCategory.OTP, TriageTrust.categorize("otp daal do"))
        assertEquals(TriageTrust.ActionCategory.PAY, TriageTrust.categorize("paisa bhej do"))
    }

    @Test
    fun costGuardCaps() {
        assertTrue(TriageTrust.costCheck(100, 50, 20000).allowed)
        assertFalse(TriageTrust.costCheck(19990, 50, 20000).allowed)
        assertFalse(TriageTrust.costCheck(0, 1, 0).allowed)
        assertEquals(25, TriageTrust.estimateTokens("x".repeat(100)))
    }

    @Test
    fun feedNeedsCitation() {
        val uncited = TriageTrust.FeedPost("f1", "Title", "Summary", "", "", dayStart)
        assertNotNull(TriageTrust.validateFeedPost(uncited))
        val noLink = uncited.copy(sourceName = "Paper")
        assertNotNull(TriageTrust.validateFeedPost(noLink))
        val cited = noLink.copy(sourceUrl = "https://example.com/news")
        assertNull(TriageTrust.validateFeedPost(cited))
        assertTrue(TriageTrust.feedPostLine(cited).contains("Source: Paper"))
    }

    @Test
    fun ideasCappedAndDismissed() {
        val ideas = TriageTrust.generateIdeas(
            listOf("Goal A", "Goal B", "Goal C"),
            listOf("padhai", "kheti", "safar", "ghar"),
            emptySet()
        )
        assertEquals(TriageTrust.IDEAS_WEEKLY_CAP, ideas.size)
        val afterDismiss = TriageTrust.generateIdeas(
            emptyList(), listOf("padhai"), setOf("idea-padhai")
        )
        assertTrue(afterDismiss.isEmpty())
    }

    @Test
    fun proactivityQuietHoursAndCap() {
        val settings = TriageTrust.ProactivitySettings()
        // Raat 11 baje quiet hours: aam khabar nahi, zaroori haan.
        assertFalse(TriageTrust.shouldNotify(settings, false, 23 * 60, 0).send)
        assertTrue(TriageTrust.shouldNotify(settings, true, 23 * 60, 0).send)
        // Din me aam khabar important-mode me nahi jaati.
        assertFalse(TriageTrust.shouldNotify(settings, false, 12 * 60, 0).send)
        assertTrue(TriageTrust.shouldNotify(settings, true, 12 * 60, 0).send)
        // Roz cap poora.
        assertFalse(TriageTrust.shouldNotify(settings, true, 12 * 60, 10).send)
        val off = settings.copy(level = TriageTrust.ProactivityLevel.OFF)
        assertFalse(TriageTrust.shouldNotify(off, true, 12 * 60, 0).send)
        assertTrue(
            TriageTrust.shouldNotify(settings, true, 12 * 60, 0).reason.contains("zaroori")
        )
    }

    @Test
    fun sentinelScopes() {
        val now = dayStart
        val siteGrant = TriageTrust.SentinelGrant(
            "open-page", "example.com", "", TriageTrust.SentinelScope.SITE,
            now, now + 3_600_000
        )
        assertTrue(
            TriageTrust.sentinelAllows(
                listOf(siteGrant), "open-page", "example.com", "",
                TriageTrust.ActionCategory.READ, now + 1000
            )
        )
        assertFalse(
            TriageTrust.sentinelAllows(
                listOf(siteGrant), "open-page", "dusri.com", "",
                TriageTrust.ActionCategory.READ, now + 1000
            )
        )
        // Always-allow sirf low-risk read; SEND par nahi.
        val always = siteGrant.copy(scope = TriageTrust.SentinelScope.ALWAYS, site = "")
        assertTrue(
            TriageTrust.sentinelAllows(
                listOf(always), "open-page", "x.com", "",
                TriageTrust.ActionCategory.READ, now + 1000
            )
        )
        assertFalse(
            TriageTrust.sentinelAllows(
                listOf(always), "open-page", "x.com", "",
                TriageTrust.ActionCategory.SEND, now + 1000
            )
        )
        // Pay par koi grant kaam nahi karta.
        assertFalse(
            TriageTrust.sentinelAllows(
                listOf(always), "open-page", "x.com", "",
                TriageTrust.ActionCategory.PAY, now + 1000
            )
        )
        // Expired grant nahi chalta.
        assertFalse(
            TriageTrust.sentinelAllows(
                listOf(siteGrant), "open-page", "example.com", "",
                TriageTrust.ActionCategory.READ, now + 7_200_000
            )
        )
    }

    @Test
    fun vaultModelBlind() {
        val plan = TriageTrust.injectionPlan("Example.COM", "password")
        assertFalse(plan.promptSafeLine().contains("vault:"))
        assertTrue(plan.vaultRef.startsWith("vault:site:"))
        val secret = "mera-gupt-password-123"
        val scrubbed = TriageTrust.scrubSecrets("prompt me $secret hai", listOf(secret))
        assertFalse(scrubbed.contains(secret))
        assertTrue(TriageTrust.assertNoSecret("saaf prompt", listOf(secret)))
        assertFalse(TriageTrust.assertNoSecret("prompt $secret", listOf(secret)))
    }

    @Test
    fun hooksDebounceAndRateLimit() {
        val hook = TriageTrust.Hook("h1", "notification", "delivered")
        val now = dayStart
        assertTrue(TriageTrust.shouldFireHook(hook, "Parcel delivered", now, null, emptyList()).fire)
        assertFalse(TriageTrust.shouldFireHook(hook, "Parcel delivered", now + 10_000, now, listOf(now)).fire)
        assertFalse(TriageTrust.shouldFireHook(hook, "kuch aur", now, null, emptyList()).fire)
        val many = (0 until 5).map { now - it * 60_000L }
        assertFalse(
            TriageTrust.shouldFireHook(hook, "delivered", now + 120_000, now - 300_000, many).fire
        )
    }

    @Test
    fun newContextKindsDescribe() {
        val app = AutomationNeev.describe("app khulte hi \"com.whatsapp\" aaj ka brief batao")
        assertEquals(AutomationNeev.ContextKind.APP_FOREGROUND, app.contextSpec?.kind)
        assertEquals("com.whatsapp", app.contextSpec?.match)
        val notif = AutomationNeev.describe("notification aate hi \"delivered\" tracking update karo")
        assertEquals(AutomationNeev.ContextKind.NOTIFICATION, notif.contextSpec?.kind)
        val meeting = AutomationNeev.describe("meeting shuru hote hi DND lagao")
        assertEquals(AutomationNeev.ContextKind.CALENDAR_START, meeting.contextSpec?.kind)
        val bank = AutomationNeev.describe("bank sms aate hi kharcha note karo")
        assertEquals(AutomationNeev.ContextKind.SMS_NOTIFICATION, bank.contextSpec?.kind)
    }
}
