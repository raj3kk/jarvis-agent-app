package com.jarvis.autonomous.cafe

import android.content.Context
import com.jarvis.autonomous.browser.JarvisCookieLogin
import com.jarvis.autonomous.data.LocalScheduler
import java.util.UUID

/**
 * Cafe 1 facade — intake, tracker, park/resume, ack capture,
 * per-person delete. Browser work itself rides the existing
 * browser agent; this facade owns the case spine and guardrails
 * around it. Every op re-checks consent before touching a portal.
 */
object CafeEngine {

    const val STATUS_MARKER = "__CAFE_STATUS__:"

    data class Result(
        val ok: Boolean,
        val lineHinglish: String,
        val caseId: String = "",
        /** Official portal URL the caller should open, if any. */
        val openUrl: String = ""
    )

    private fun parseArgs(args: String): Map<String, String> =
        args.split(';').mapNotNull { part ->
            val kv = part.split('=', limit = 2)
            if (kv.size == 2) kv[0].trim().lowercase() to kv[1].trim() else null
        }.toMap()

    /**
     * Dispatch one CAFE planner action.
     * op: services|intake|list|status|open|park|resume|ack|delete-person
     * args: key=value;key=value (variant, district, consent, ack, kind, url…)
     */
    fun dispatch(
        context: Context,
        op: String,
        personName: String,
        serviceId: String,
        args: String,
        nowMs: Long = System.currentTimeMillis()
    ): Result {
        CafeCaseStore.purgeExpiredIdentifiers(context, nowMs)
        val a = parseArgs(args)
        return when (op.lowercase()) {
            "services" -> Result(
                true,
                "Cafe services: " + CafeServices.ALL.joinToString("; ") {
                    "${it.titleHinglish} (${it.serviceId})"
                }
            )
            "intake" -> intake(context, personName, serviceId, a, nowMs)
            "list" -> listCases(context)
            "status" -> statusOf(context, a["case"].orEmpty(), personName)
            "open" -> openPortal(context, a["case"].orEmpty(), nowMs)
            "park" -> park(context, a["case"].orEmpty(), a, nowMs)
            "resume" -> resume(context, a["case"].orEmpty(), nowMs)
            "ack" -> captureAck(context, a["case"].orEmpty(), a["ack"].orEmpty(), nowMs)
            "fill-plan" -> fillPlan(context, a["case"].orEmpty(), personName, nowMs)
            "delete-person" -> deletePerson(context, a["person"].orEmpty(), personName)
            else -> Result(false, "Cafe op samajh nahi aaya: $op")
        }
    }

    private fun intake(
        context: Context,
        personName: String,
        serviceId: String,
        a: Map<String, String>,
        nowMs: Long
    ): Result {
        val def = CafeServices.byId(serviceId)
            ?: return Result(false, "Ye service Cafe list me nahi hai: $serviceId")
        val name = personName.trim()
        if (name.isBlank()) return Result(false, "Kiske liye hai, naam batao.")
        val relation = when (a["relation"]?.lowercase()) {
            "self", "mera", "khud" -> CafeRelation.SELF
            "family", "parivar" -> CafeRelation.FAMILY
            else -> CafeRelation.OTHER
        }
        // Consent gate: the person must be present and agree. The
        // planner may only pass consent=yes after the person said
        // yes in this conversation / tapped in the Cafe section.
        if (a["consent"]?.lowercase() != "yes") {
            return Result(
                false,
                "$name ko saamne bithakar anumati lo — bina anumati ke main " +
                    "koi detail nahi lunga aur portal nahi kholunga. Anumati mile " +
                    "to bolo: \"$name ki anumati hai, ${def.titleHinglish} shuru karo\"."
            )
        }
        val personId = if (relation == CafeRelation.SELF) "self"
        else "person-" + UUID.randomUUID().toString().take(12)
        val (host, url) = when {
            def.serviceId == "rtps-certificates" ->
                CafeServices.certificatePortal(a["district"].orEmpty())
            def.serviceId == "state-certificates" -> {
                // All-India pattern: verified registry first,
                // else candidate host by pattern — unverified
                // until live check + user confirm (guard warns).
                val state = a["state"].orEmpty()
                val verified = CafeStatePortals.verifiedFor(state)
                if (verified != null) verified.host to verified.startUrl
                else if (a["url"].orEmpty().isNotBlank()) {
                    (CafePortalPolicy.hostOf(a["url"].orEmpty()) ?: "") to
                        a["url"].orEmpty()
                } else {
                    val candidate = CafeStatePortals.candidateHostFor(state)
                    candidate to "https://$candidate/"
                }
            }
            def.serviceId == "generic-form" && a["url"].orEmpty().isNotBlank() ->
                (CafePortalPolicy.hostOf(a["url"].orEmpty()) ?: "") to
                    a["url"].orEmpty()
            else -> (CafePortalPolicy.hostOf(def.startUrl) ?: "") to def.startUrl
        }
        // Fake-portal guard at intake: lookalike/unknown hosts
        // never get a case with detail entry.
        val hostVerdict = CafePortalPolicy.verdictForHost(host)
        if (hostVerdict == CafePortalPolicy.HostVerdict.LOOKALIKE ||
            hostVerdict == CafePortalPolicy.HostVerdict.FORBIDDEN ||
            hostVerdict == CafePortalPolicy.HostVerdict.UNKNOWN
        ) {
            return Result(
                false,
                CafePortalPolicy.warningHinglish(hostVerdict, host)
            )
        }
        val cafeCase = CafeCase(
            caseId = "cafe-" + UUID.randomUUID().toString().take(12),
            personId = personId,
            personDisplayName = name,
            relation = relation,
            serviceId = def.serviceId,
            variant = a["variant"].orEmpty(),
            portalHost = host,
            status = CafeStatus.DOCS_NEEDED,
            consent = CafeConsentPolicy.newConsent(
                personId, def.serviceId, nowMs,
                rememberDetails = a["remember"]?.lowercase() == "yes"
            ),
            documents = def.requiredDocuments.associateWith { "missing" },
            feeExpectedInr = def.feeExpectedInr,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        ).withAudit("intake created for ${def.serviceId}", nowMs)
        if (!CafeCaseStore.upsert(context, cafeCase)) {
            return Result(false, "Case save nahi ho paya — encrypted store khul nahi raha.")
        }
        val feeLine = when {
            def.feeExpectedInr == 0 -> "Sarkari fee muft hai — koi paisa maange to dhokha samjho."
            def.feeExpectedInr < 0 -> "Fee portal par jo dikhe wahi — dene se pehle confirm karna."
            else -> "Sarkari fee ₹${def.feeExpectedInr} hai."
        }
        val pattern = CafePatterns.forWorkType(
            CafePatterns.workTypeForService(def.serviceId)
        )
        return Result(
            true,
            "$name ke liye ${def.titleHinglish} ka case ban gaya " +
                "(${pattern.titleHinglish} pattern). Documents chahiye: " +
                def.requiredDocuments.joinToString("; ") + ". $feeLine " +
                def.notesHinglish +
                (if (def.serviceId == "nsp-scholarship") {
                    " " + CafeCentral1940.nspLine(nowMs)
                } else "") +
                (CafeCentral1940.byService(def.serviceId)?.let {
                    " " + it.feeTruthHinglish
                } ?: "") +
                (CafePassportLicence1990.byService(def.serviceId)?.let {
                    " " + CafePassportLicence1990.checklistLine(
                        def.serviceId, a["variant"].orEmpty()
                    )
                } ?: ""),
            caseId = cafeCase.caseId,
            openUrl = url
        )
    }

    /**
     * Cafe 2 fill plan for a consented case: central-family
     * readiness (missing detail + human-only identifier steps).
     * Consent re-checked; values never leave the case.
     */
    private fun fillPlan(
        context: Context, caseId: String, personName: String, nowMs: Long
    ): Result {
        val cases = CafeCaseStore.list(context)
        val c = cases.firstOrNull { it.caseId == caseId }
            ?: cases.lastOrNull {
                personName.isNotBlank() &&
                    it.personDisplayName.equals(personName.trim(), ignoreCase = true)
            }
            ?: return Result(false, "Aisa koi case nahi mila — pehle anumati ke saath case banao.")
        when (val v = CafeConsentPolicy.check(c.consent, c.personId, c.serviceId, nowMs)) {
            is CafeConsentPolicy.Verdict.Refused -> return Result(false, v.reasonHinglish)
            CafeConsentPolicy.Verdict.Allowed -> Unit
        }
        val map = CafeCentral1940.byService(c.serviceId)
            ?: CafePassportLicence1990.byService(c.serviceId)
            ?: return Result(
                true,
                "Is service ka fill plan pattern se chalega — document checklist " +
                    "case me hai, OTP/captcha/submit vyakti khud karega.",
                caseId = c.caseId
            )
        val readiness = CafeCentral1940.readiness(map, c.fields)
        var line = "${c.personDisplayName} ke liye " +
            CafeCentral1940.readinessLine(map, readiness)
        if (c.serviceId == "nsp-scholarship") {
            line += " " + CafeCentral1940.nspLine(nowMs)
        }
        CafePassportLicence1990.byService(c.serviceId)?.let {
            line += " " + CafePassportLicence1990.checklistLine(c.serviceId, c.variant)
        }
        return Result(true, line, caseId = c.caseId)
    }

    private fun listCases(context: Context): Result {
        val cases = CafeCaseStore.list(context)
        if (cases.isEmpty()) return Result(true, "Abhi koi Cafe case nahi hai.")
        val lines = cases.joinToString("\n") { c ->
            "${c.personDisplayName} — ${c.serviceId} — ${c.status}" +
                (if (c.ackNumber.isNotBlank()) " — ack ${c.ackNumber}" else "") +
                (c.pendingStep?.let { " — ruka hai: ${it.detail}" } ?: "")
        }
        return Result(true, lines)
    }

    private fun statusOf(context: Context, caseId: String, personName: String): Result {
        val cases = CafeCaseStore.list(context)
        val c = cases.firstOrNull { it.caseId == caseId }
            ?: cases.lastOrNull {
                personName.isNotBlank() &&
                    it.personDisplayName.equals(personName.trim(), ignoreCase = true)
            }
            ?: return Result(false, "Aisa koi case nahi mila.")
        val def = CafeServices.byId(c.serviceId)
        val next = if (c.nextCheckAtMs > 0L) {
            " Agli status jaanch: ${java.util.Date(c.nextCheckAtMs)}."
        } else ""
        return Result(
            true,
            "${c.personDisplayName} ka ${def?.titleHinglish ?: c.serviceId} case: " +
                "${c.status}." +
                (if (c.ackNumber.isNotBlank()) " Ack number ${c.ackNumber}." else "") +
                (c.pendingStep?.let { " Ruka hai: ${it.detail}." } ?: "") + next,
            caseId = c.caseId
        )
    }

    private fun openPortal(context: Context, caseId: String, nowMs: Long): Result {
        val c = CafeCaseStore.byId(context, caseId)
            ?: return Result(false, "Case nahi mila.")
        when (val v = CafeConsentPolicy.check(c.consent, c.personId, c.serviceId, nowMs)) {
            is CafeConsentPolicy.Verdict.Refused -> return Result(false, v.reasonHinglish)
            CafeConsentPolicy.Verdict.Allowed -> Unit
        }
        val def = CafeServices.byId(c.serviceId)
        val url = c.pendingStep?.resumeUrl?.takeIf { it.isNotBlank() }
            ?: def?.startUrl.orEmpty()
        val verdict = CafePortalPolicy.verdictForUrl(url)
        if (verdict == CafePortalPolicy.HostVerdict.LOOKALIKE ||
            verdict == CafePortalPolicy.HostVerdict.FORBIDDEN ||
            verdict == CafePortalPolicy.HostVerdict.UNKNOWN
        ) {
            return Result(
                false,
                CafePortalPolicy.warningHinglish(verdict, CafePortalPolicy.hostOf(url))
            )
        }
        val govWarn = if (verdict == CafePortalPolicy.HostVerdict.GOV_UNLISTED) {
            " " + CafePortalPolicy.warningHinglish(
                verdict, CafePortalPolicy.hostOf(url)
            ) + " Detail bharne se pehle site sarkari hai, ye pakka kar lo."
        } else ""
        // One active case per portal host: another person's case on
        // the same host means sessions could mix — clear cookies.
        val conflict = CafeCaseStore.list(context).any {
            it.caseId != c.caseId && it.portalHost == c.portalHost &&
                it.status !in setOf(CafeStatus.DONE, CafeStatus.CLOSED)
        }
        var warn = ""
        if (conflict) {
            JarvisCookieLogin.clearSiteCookies(url)
            warn = " Isi portal par doosra case bhi hai — purana login saaf kar diya " +
                "taaki galat vyakti ke account me form na jaye."
        }
        val updated = c.copy(status = CafeStatus.FILLING)
            .withAudit("portal opened ${c.portalHost}", nowMs)
        CafeCaseStore.upsert(context, updated)
        return Result(
            true,
            "${c.personDisplayName} ke liye ${c.portalHost} khol raha hoon.$warn$govWarn " +
                "OTP/captcha/declaration/submit vyakti khud karega — wahan ruk kar bulaunga.",
            caseId = c.caseId,
            openUrl = url
        )
    }

    private fun park(
        context: Context,
        caseId: String,
        a: Map<String, String>,
        nowMs: Long
    ): Result {
        val c = CafeCaseStore.byId(context, caseId)
            ?: return Result(false, "Case nahi mila.")
        val kind = runCatching {
            CafeParkKind.valueOf((a["kind"] ?: "DOCS").uppercase())
        }.getOrDefault(CafeParkKind.DOCS)
        val detail = a["detail"].orEmpty().ifBlank {
            when (kind) {
                CafeParkKind.OTP -> "OTP daalna hai — phone wala vyakti saamne chahiye"
                CafeParkKind.CAPTCHA -> "Captcha bharna hai"
                CafeParkKind.PAYMENT -> "Payment karna hai — vyakti khud pay karega"
                CafeParkKind.DECLARATION -> "Ghoshna padh kar submit click karna hai"
                CafeParkKind.FACE_AUTH -> "Face authentication app me karna hai"
                CafeParkKind.LOGIN -> "Login karna hai"
                CafeParkKind.DOCS -> "Document chahiye"
            }
        }
        if (kind == CafeParkKind.PAYMENT) {
            val demanded = a["amount"]?.toIntOrNull() ?: -1
            if (demanded >= 0) {
                when (val fee = CafePortalPolicy.checkFee(
                    c.serviceId, c.feeExpectedInr, demanded,
                    viaCsc = a["via"]?.lowercase() == "csc"
                )) {
                    is CafePortalPolicy.FeeVerdict.Block ->
                        return Result(false, fee.reasonHinglish)
                    is CafePortalPolicy.FeeVerdict.Warn ->
                        return Result(false, fee.reasonHinglish)
                    CafePortalPolicy.FeeVerdict.Ok -> Unit
                }
            }
            if (!CafePortalPolicy.mayPay(c.portalHost)) {
                return Result(
                    false,
                    CafePortalPolicy.warningHinglish(
                        CafePortalPolicy.verdictForHost(c.portalHost), c.portalHost
                    )
                )
            }
        }
        val status = when (kind) {
            CafeParkKind.OTP -> CafeStatus.PARKED_OTP
            CafeParkKind.CAPTCHA -> CafeStatus.PARKED_CAPTCHA
            CafeParkKind.PAYMENT -> CafeStatus.PARKED_PAYMENT
            CafeParkKind.DECLARATION -> CafeStatus.PARKED_DECLARATION
            CafeParkKind.FACE_AUTH -> CafeStatus.PARKED_FACE_AUTH
            CafeParkKind.LOGIN -> CafeStatus.PARKED_LOGIN
            CafeParkKind.DOCS -> CafeStatus.DOCS_NEEDED
        }
        val updated = c.copy(
            status = status,
            pendingStep = CafePendingStep(
                kind = kind, personId = c.personId,
                portalHost = c.portalHost, detail = detail,
                sinceMs = nowMs, resumeUrl = a["url"].orEmpty()
            )
        ).withAudit("parked $kind", nowMs)
        CafeCaseStore.upsert(context, updated)
        return Result(
            true,
            "${c.personDisplayName} ka kaam yahan ruka hai: $detail. " +
                "Ho jaye to bolo \"aage badho\" — wahin se jaari karunga.",
            caseId = c.caseId
        )
    }

    private fun resume(context: Context, caseId: String, nowMs: Long): Result {
        val c = CafeCaseStore.byId(context, caseId)
            ?: return Result(false, "Case nahi mila.")
        val step = c.pendingStep
            ?: return Result(true, "${c.personDisplayName} ka case ruka hua nahi hai.", c.caseId)
        if (step.personId != c.personId) {
            return Result(false, "Ruka hua step kisi aur vyakti ka hai — aage nahi badhunga.")
        }
        val cleared = c.copy(status = CafeStatus.FILLING, pendingStep = null)
            .withAudit("resumed after ${step.kind}", nowMs)
        CafeCaseStore.upsert(context, cleared)
        return openPortal(context, caseId, nowMs)
    }

    private fun captureAck(
        context: Context,
        caseId: String,
        ack: String,
        nowMs: Long
    ): Result {
        val c = CafeCaseStore.byId(context, caseId)
            ?: return Result(false, "Case nahi mila.")
        if (ack.isBlank()) return Result(false, "Acknowledgement number batao.")
        val def = CafeServices.byId(c.serviceId)
        val sla = def?.slaWorkingDays ?: 0
        val updated = c.copy(
            status = CafeStatus.SUBMITTED,
            ackNumber = ack.trim(),
            appliedAtMs = nowMs,
            nextCheckAtMs = CafeServices.nextCheckMs(nowMs, sla, nowMs),
            pendingStep = null
        ).withAudit("submitted, ack captured", nowMs)
        CafeCaseStore.upsert(context, updated)
        LocalScheduler.createOneShot(
            context,
            STATUS_MARKER + c.caseId,
            updated.nextCheckAtMs,
            "Cafe status: ${c.personDisplayName} ${c.serviceId}"
        )
        // 2.0.3 dead-code wiring: CafeReceiptPdf asal me
        // chalta hai — ack milte hi print-ready slip PDF banti
        // hai (identifier nahi, CafeRedaction scrub andar hai).
        val receiptFile = java.io.File(
            context.filesDir, "cafe-receipts/${c.caseId}.pdf")
        val receiptOk = CafeReceiptPdf.write(updated, receiptFile)
        val appeal = if (sla > 0) {
            " Status na badle to appeal ki aakhri tareekh lagbhag " +
                "${java.util.Date(CafeServices.appealByMs(nowMs, sla))} hai."
        } else ""
        return Result(
            true,
            "${c.personDisplayName} ka form jama ho gaya, ack number ${ack.trim()} " +
                "note kar liya. Status jaanch ka reminder laga diya.$appeal" +
                if (receiptOk) " Receipt slip PDF ban gayi hai " +
                    "(cafe-receipts/${c.caseId}.pdf)." else "",
            caseId = c.caseId
        )
    }

    private fun deletePerson(
        context: Context,
        personId: String,
        personName: String
    ): Result {
        val cases = CafeCaseStore.list(context)
        val targetId = personId.ifBlank {
            cases.firstOrNull {
                it.personDisplayName.equals(personName.trim(), ignoreCase = true)
            }?.personId.orEmpty()
        }
        if (targetId.isBlank() || targetId == "self") {
            return Result(false, "Kis vyakti ka data mitana hai, saaf batao.")
        }
        val report = CafeCaseStore.deletePerson(context, targetId)
        return Result(
            report.ok,
            if (report.ok) {
                "Mita diya: ${report.casesDeleted} case aur " +
                    "${report.attachmentFilesDeleted} file. Us vyakti ka koi " +
                    "detail ab phone me nahi bacha."
            } else "Mitane me dikkat aayi — dobara koshish karo."
        )
    }

    /**
     * Scheduled status check fired. Never background OTP/captcha:
     * it only reminds, and re-arms daily until done/closed/30 days.
     * Returns the line to post/speak, or null for a silent no-op.
     */
    fun handleStatusDue(
        context: Context,
        caseId: String,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        val c = CafeCaseStore.byId(context, caseId) ?: return null
        if (c.status in setOf(CafeStatus.DONE, CafeStatus.CLOSED, CafeStatus.REJECTED)) {
            return null
        }
        val ageDays = (nowMs - c.appliedAtMs) / (24L * 60 * 60 * 1000)
        if (c.appliedAtMs > 0L && ageDays < 30) {
            LocalScheduler.createOneShot(
                context, STATUS_MARKER + c.caseId,
                nowMs + 24L * 60 * 60 * 1000,
                "Cafe status: ${c.personDisplayName} ${c.serviceId}"
            )
        }
        val def = CafeServices.byId(c.serviceId)
        return "${c.personDisplayName} ke ${def?.titleHinglish ?: c.serviceId} ka " +
            "status dekhne ka samay ho gaya (ack ${c.ackNumber}). Bolo to portal " +
            "khol kar status check karun — OTP/captcha aaya to aapko bharna hoga."
    }
}
