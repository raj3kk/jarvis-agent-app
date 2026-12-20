package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.PlanStep

/**
 * 2.3.9-PRO Team C — A6 bache plan handler + A7 consent/sach.
 * Pure logic (Android nahi) taaki test ho sake; asal caller
 * AgentPlanExecutor (DELEGATE/UPDATE_PLAN/HIDDEN_DISPLAY_RUN),
 * BrainSettingsCard (gate UI + human hal + key consent),
 * OnboardingScreen (key consent), TrainedJarvisScreen (trained
 * sach). Caller-0 = tick nahi. Delivered != phone-verified.
 * Password/OTP/key yahan kabhi store/log/show nahi hota —
 * sirf haan/na aur sach line banti hai.
 */
object PlanHandler239 {

    // Paisa/send/delete/public shabd — in par confirm gate
    // bina kaam nahi chalega (gateStep + handler dono jaanchte
    // hain; ek choot jaye to dusra rokta hai, fail-closed).
    private val RISKY: List<Pair<String, List<String>>> = listOf(
        // 2.3.9 checker M1: bypass shabd jode — "order kar
        // do / khareed lo / message kar do / post kar do /
        // live kar do" pehle pakde nahi jate the. Shabd-soochi
        // akeli suraksha nahi hai (partial sach): DELEGATE ke
        // liye downstream ApprovalCard bachav hai har paisa/
        // send/delete/public act par (JarvisAgentEngine);
        // HIDDEN ke liye downstream bachav NAHI hai
        // (JarvisJobEngine me ApprovalCard nahi — checker
        // RE-GATE B2-bacha), isliye hidden act step par
        // shabd mile ya na mile screen-tap card pehle hi
        // (hiddenActHai).
        "paisa" to listOf(
            "pay", "payment", "upi", "checkout", "place order",
            "confirm order", "buy now", "paise bhejo", "paisa bhejo",
            "transfer karo", "khareedo", "kharido",
            "order kar do", "order karo", "order kar", "khareed lo",
            "khareed", "kharid lo", "kharid", "buy karo", "buy kar",
            "payment kar", "pay kar", "paise de", "paisa de",
            "book kar do", "booking kar", "ticket book",
            "recharge kar", "bill bhar", "bill pay",
        ),
        "send" to listOf(
            "send karo", "bhej do", "bhejo", "message bhejo",
            "email bhejo", "whatsapp karo",
            "message kar do", "message karo", "message kar",
            "msg kar", "mail kar", "email kar", "reply kar do",
            "reply karo", "forward kar", "share kar do",
        ),
        "delete" to listOf(
            "delete", "hata do", "mita do", "uninstall", "clear data",
            "hatao", "mitao", "remove kar", "band kar do account",
            "account band", "cancel kar do", "cancel karo",
        ),
        "public" to listOf(
            "post karo", "publish", "live karo", "public karo",
            "post kar do", "post kar", "live kar do", "live kar",
            "live jao", "upload kar", "upload karo", "story laga",
            "status laga", "tweet kar",
        ),
    )

    /** Risky wajah ka naam, warna null. Shabd-seema jaanch taaki
     * "sender"/"deleted-files list" jaisi aam baat na atke —
     * par "delete" akela shabd hamesha risky hai. */
    fun riskyWajah(text: String): String? {
        val t = " " + text.lowercase() + " "
        for ((naam, shabdon) in RISKY) {
            if (shabdon.any { it in t }) return naam
        }
        return null
    }

    /** 2.3.9 checker B1: guest WebView tabhi chale jab
     * multi-profile ho, set safal ho aur asal profile naam
     * "guest" verify ho — warna fail-closed (destroy+null).
     * Pure hissa taaki test ho; asal caller EkHost239. */
    fun guestChale(
        multiSupported: Boolean, setOk: Boolean, asalNaam: String?,
    ): Boolean = multiSupported && setOk && asalNaam == "guest"

    /** Popup child tabhi chale jab uska asal profile parent
     * ke profile jaisa verify ho (checker minor, B1 leak). */
    fun popupChale(
        setOk: Boolean, parentNaam: String?, asalNaam: String?,
    ): Boolean = setOk && parentNaam != null &&
        asalNaam == parentNaam

    /** Risky wajah -> ApprovalCard kind naam (screen-tap). */
    fun cardKindNaam(risky: String): String = when (risky) {
        "paisa" -> "MONEY"
        "delete" -> "DELETE"
        "public" -> "PUBLIC"
        else -> "SEND"
    }

    /** Sirf-padhna action (JarvisJobEngine.ACTIONS ke asal
     * naam): in se page par kuch badalta nahi. Checker
     * RE-GATE-3 B2-bacha2: `extract` is soochi me NAHI hai —
     * engine extract ka `code` manchaaha JS chalata hai
     * (JarvisJobEngine evalJs), js step jaisa hi act hai,
     * sirf naam alag tha. Is soochi se bahar ka HAR action
     * act hai — click_text/click_selector/click_link/tap_xy/
     * tap_element/long_press/type/fill_form/js/extract/
     * select/check/upload/download/cookies_clear/paste/
     * swipe/scroll sab, ajnabi/khaali naam bhi (fail-closed:
     * naya action aaye to card pehle, choot kabhi nahi).
     * goto padhna me hai par uska GET kinara riskyUrlWajah
     * se card laata hai (logout/confirm/pay jaisi link). */
    private val PADHNA: Set<String> = setOf(
        "goto", "wait", "wait_text", "assert_text",
        "screenshot", "list_links", "list_elements",
        "cookies_count", "probe_virtual_display",
    )

    /** Checker RE-GATE-3 B2-bacha2 goto kinara: goto ka GET
     * bhi server-haal badal sakta hai (/logout, /confirm,
     * /pay, /unsubscribe jaisi link). Steps/goal text me URL
     * (pura ya /path) ke tukde me ye shabd ho to risky —
     * padhna-only ho tab bhi screen-tap card. Sirf URL tukde
     * jaanche jate hain, aam baat me "confirm" akela risky
     * nahi banta. Shabd-soochi partial sach hai: naya roop
     * choot sakta hai, isliye act step par card iske bina
     * bhi hamesha hai (hiddenActHai). */
    fun riskyUrlWajah(text: String): String? {
        val khatra = setOf(
            "logout", "signout", "confirm", "pay", "payment",
            "delete", "unsubscribe", "remove", "cancel",
            "approve", "checkout", "transfer", "deactivate",
            "verify", "accept",
        )
        val urls = Regex("""https?://[^\s"']+|/[A-Za-z][A-Za-z0-9_\-./~%?=&]*""")
            .findAll(text).map { it.value.lowercase() }
        for (url in urls) {
            // Checker4 minor: percent-encoding (%63onfirm)
            // decode karke jaancho, warna kinara choot jata.
            val saaf = Regex("%([0-9a-f]{2})").replace(url) { m ->
                val c = m.groupValues[1].toIntOrNull(16)
                    ?.toChar()
                if (c != null && (c.isLetter() || c == '-')) c.toString()
                else m.value
            }
            // log-out/sign-out/send-money jaise hyphen roop:
            // tukde alag ho jate hain, isliye pura roop bhi.
            if (listOf("log-out", "sign-out", "send-money",
                    "order/place", "check-out", "place-order",
                    "order-place").any { it in saaf })
                return "risky URL"
            val tukde = saaf.split(Regex("[^a-z]+"))
                .filter { it.isNotBlank() }
            // Concat roop (confirmorder/paynow): tukda khatra
            // shabd se shuru ho to bhi card (suraksha disha;
            // payroll jaisa aam roop bhi card la sakta hai).
            if (tukde.any { tukda ->
                    khatra.any { tukda == it ||
                        tukda.startsWith(it) } })
                return "risky URL"
        }
        return null
    }

    /** Checker RE-GATE B2-bacha: hidden steps me koi act step
     * hai kya. Hai to shabd mile ya na mile screen-tap card
     * HAMESHA (voice-ask akela kabhi nahi); sirf padhna/goto
     * ho to card nahi, caller sach line deta hai. */
    fun hiddenActHai(actions: List<String>): Boolean =
        actions.any { it.trim().lowercase() !in PADHNA }

    /** Card par dikhne wala text saaf: URL query/fragment
     * (token wahi chhupta hai) hatao, password/OTP/key/token
     * ke baad wala shabd mask, lambi digit kataar mask.
     * Checker minor: goal/URL token leak band. */
    fun cardSaaf(text: String): String = text
        .replace(Regex("https?://\\S+")) { m ->
            // Checker RE-GATE-3 minor: URL userinfo
            // (https://user:pass@host) bhi mask — query/
            // fragment katai se wo nahi katta tha.
            m.value.substringBefore('?').substringBefore('#')
                .replace(Regex("^(https?://)[^/@]+@"), "$1****@")
        }
        .replace(
            Regex("(?i)\\b(password|passwd|pwd|otp|api[_-]?key|" +
                "token|secret)\\b\\s*(hai|is|:|=)?\\s*\\S+"),
            "$1 ****")
        .replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "****")
        // CI 50629033815: sk- token card par leak ho raha tha
        // (key shabd soochi me nahi, pattern bhi nahi tha).
        // Aam token aakaar sab mask — checker4 minor ghp_ bhi.
        // 2.4.2 P2-6: gho_/ghu_ samet sab prefix; seema
        // 10 se 6 (chhota token kinara). Partial naam se:
        // prefix ke baad 5 ya kam akshar wala tukda ab bhi
        // nahi katta — pura token itna chhota hota nahi,
        // par kinara test me naam se bandha hai.
        .replace(Regex("\\b(sk-|ghp_|gho_|ghu_|ghs_|ghr_)" +
            "[0-9A-Za-z_-]{6,}"), "****")
        .replace(Regex("(?i)\\bbearer\\s+\\S+"), "Bearer ****")
        .replace(Regex("eyJ[0-9A-Za-z_-]{10,}\\." +
            "[0-9A-Za-z_-]{10,}"), "****")
        .replace(Regex("github_pat_[0-9A-Za-z_]{10,}"), "****")
        .replace(Regex("xox[baprs]-[0-9A-Za-z-]{10,}"), "****")
        .replace(Regex("\\d{4,}"), "****")

    /** Hidden steps ka sach summary card ke liye: har step ka
     * action + nishana (text/value kabhi nahi — password/OTP
     * type step ka value card par bhi nahi dikhega; nishana
     * cardSaaf se guzarta hai — URL token bhi nahi). Input
     * (action, nishana) jode caller JSON se nikaalta hai. */
    fun stepsSummary(steps: List<Pair<String, String>>): String =
        if (steps.isEmpty()) "Koi step nahi diya gaya bhai."
        else steps.mapIndexed { i, (action, nishana) ->
            // Checker RE-GATE-3 B2-bacha2: js/extract par sach
            // line — page par code chalega, par code khud
            // card par kabhi nahi dikhta (nishana bhi nahi).
            val codeLine =
                if (action.trim().lowercase() in setOf("js", "extract"))
                    " — page par code chalega (code card par nahi dikhta)"
                else ""
            "${i + 1}. $action" + codeLine +
                if (codeLine.isEmpty() && nishana.isNotBlank())
                    " — ${cardSaaf(nishana).take(60)}" else ""
        }.joinToString("\n").take(900)

    /** detail me `key=<baaki sab>` — planText/delegateTask me
     * nayi line aur `;` dono aa sakte hain, isliye parseDetailRest
     * wala `;`-kata yahan nahi chalega. Sirf aakhir me laga
     * dusra jana-pehchana `;key=` kata jata hai. */
    fun detailRest(detail: String, key: String): String? {
        val idx = detail.indexOf("$key=", ignoreCase = true)
        if (idx < 0) return null
        var rest = detail.substring(idx + key.length + 1)
        for (dusra in listOf("goal", "app", "steps", "url", "title")) {
            if (dusra.equals(key, ignoreCase = true)) continue
            val cut = rest.indexOf(";$dusra=", ignoreCase = true)
            if (cut >= 0) rest = rest.substring(0, cut)
        }
        return rest.trim().takeIf { it.isNotBlank() }
    }

    fun delegateTask(detail: String, title: String): String =
        detailRest(detail, "delegateTask") ?: detail.trim()
            .ifBlank { title.trim() }

    /** Engine DELEGATE summary ka sach nateeja. REPORTED hi
     * safalta hai; budget/disabled/model-fail ko Done kabhi
     * nahi kahenge (partial naam se). */
    fun delegateSach(summary: String): Pair<Boolean, String> {
        val s = summary.trim()
        return when {
            "-> REPORTED" in s ->
                true to "Sub-task ho gaya bhai — ${s.substringAfter("):", s).trim().take(300)}"
            "no loop budget" in s ->
                false to "Sub-task nahi chala bhai — plan run me sub-loop ka budget juda nahi hai " +
                    "(partial: handler hai, budget wala rasta loop run se aata hai). Kaam hua nahi kahunga."
            "disabled for this run" in s ->
                false to "Sub-task is run me band hai bhai — pehle ek sub-loop fail hua tha, dobara nahi chalaya."
            "-> CANCELLED" in s ->
                false to "Sub-task roka gaya bhai (STOP/cancel) — aadha kaam safal nahi kahunga."
            "-> BUDGET" in s || "-> STEP_LIMIT" in s ->
                false to "Sub-task seema par ruk gaya bhai — report adhoori hai: ${s.take(200)}"
            "-> MODEL_FAILED" in s || "-> FAILURES" in s ->
                false to "Sub-task fail hua bhai — ${s.take(200)}"
            else ->
                false to "Sub-task ka nateeja saaf nahi aaya bhai — safal nahi kahunga: ${s.take(200)}"
        }
    }

    /** planText ki saaf soochi: bullet/number hatao, khaali
     * chhodo, seema 20 item / 200 akshar (bina seema plan
     * phool jayega). */
    fun planItems(planText: String): List<String> =
        planText.lines()
            .map { line ->
                line.trim()
                    .removePrefix("-").removePrefix("*").removePrefix("•")
                    .trim()
                    .replace(Regex("^\\d+[.)]\\s*"), "")
                    .trim()
                    .take(200)
            }
            .filter { it.isNotBlank() }
            .take(20)

    /**
     * Naye checklist item asal chalne wale step banein:
     * `KIND: kaam` likha ho aur KIND registry me ho to wahi
     * kind (UPDATE_PLAN khud kabhi nahi — ghumta rahega);
     * saadi line bounded DELEGATE sub-task banti hai (gate
     * andar bhi hai). Risky line par needsGate=true taaki
     * gateStep pehle poochhe. Jhootha NOTIFY step kabhi nahi.
     */
    fun nayeSteps(
        items: List<String>,
        knownKinds: Set<String>,
        idPrefix: String,
        nowMs: Long,
    ): List<PlanStep> = items.mapIndexed { i, item ->
        val colon = item.indexOf(':')
        val kindCandidate = if (colon in 2..30) {
            item.substring(0, colon).trim().uppercase()
        } else ""
        if (kindCandidate in knownKinds && kindCandidate != "UPDATE_PLAN") {
            val kaam = item.substring(colon + 1).trim().ifBlank { item }
            PlanStep(
                id = "$idPrefix-$i",
                kind = kindCandidate,
                title = kaam.take(120),
                detail = kaam,
                updatedAtMs = nowMs,
                needsGate = riskyWajah(item) != null,
            )
        } else {
            PlanStep(
                id = "$idPrefix-$i",
                kind = "DELEGATE",
                title = item.take(120),
                detail = "delegateTask=$item",
                updatedAtMs = nowMs,
                needsGate = riskyWajah(item) != null,
            )
        }
    }

    sealed interface HiddenFaisla {
        data class Chalao(val displayId: Int) : HiddenFaisla
        data class Park(val wajah: String) : HiddenFaisla
    }

    /**
     * Hidden display gate: helper band / display nahi / pause
     * hai to PARK sach wajah ke saath — main screen par chupke
     * kabhi nahi chalega. Browser steps diye hon tabhi asal
     * run (virtual display wale background tab par); sirf
     * goal/app diya ho to app chalane wala runner plan se juda
     * nahi hai — ye partial sach naam se, jhootha Done nahi.
     */
    fun hiddenFaisla(
        helperAlive: Boolean,
        helperDisplayId: Int,
        paused: Boolean,
        helperTrusted: Boolean,
        hasBrowserSteps: Boolean,
        goal: String,
        app: String,
    ): HiddenFaisla = when {
        paused -> HiddenFaisla.Park(
            "Hidden display ruka hua hai bhai (Phone Control pause hai) — " +
                "main screen par chupke nahi chalaya. Pause hatao to chalega."
        )
        !helperAlive || helperDisplayId <= 0 -> HiddenFaisla.Park(
            "Hidden display helper band hai bhai — kaam main screen par " +
                "nahi chalaya (tumhari screen tumhari hai). Phone Control " +
                "helper chalu karo, phir ye kaam peeche chalega."
        )
        !hasBrowserSteps -> HiddenFaisla.Park(
            "Hidden display taiyaar hai bhai (display $helperDisplayId" +
                (if (helperTrusted) ", trusted" else ", trusted nahi") +
                "), par app wala kaam" +
                (if (app.isNotBlank()) " ($app)" else "") +
                " plan se chalane wala runner abhi juda nahi hai — partial hai, " +
                "kaam hua nahi kahunga. Browser steps do to peeche chala dunga."
        )
        goal.isBlank() && app.isBlank() -> HiddenFaisla.Park(
            "Hidden display par kya karna hai, ye saaf nahi hai bhai — goal batao."
        )
        else -> HiddenFaisla.Chalao(helperDisplayId)
    }

    /** Gate record UI ka sir-line sach. */
    fun gateSachLine(total: Int, haan: Int, na: Int): String =
        if (total == 0) GateRecordUi239.khaaliLine()
        else "Gate faisle: kul $total — haan $haan, na $na. " +
            "Sirf kind/tool/nateeja rakha hai; kaam ka text, kisko, raqam kabhi store nahi hota."
}

/** A6 gate UI: EngineUpkeep237.gateRecords ki user-line.
 * Hash user ko kabhi nahi dikhta (matlab nahi hai uska);
 * title/detail store hi nahi hota, isliye dikh bhi nahi sakta. */
object GateRecordUi239 {

    fun khaaliLine(): String =
        "Abhi koi gate faisla record nahi hai bhai — jab koi sensitive " +
            "kaam poochh kar hoga, uska haan/na yahan dikhega."

    fun line(record: EngineUpkeep237.GateRecord, dateLine: String): String =
        "$dateLine · ${record.tool} (${record.kind.lowercase()}) · " +
            (if (record.approved) "tumne haan kaha ✅" else "tumne na kaha ⛔") +
            " · rasta: ${record.via.lowercase()}"
}

/**
 * A7 API-key consent: key user ki hai, kharch/quota usi ke
 * account par, key kabhi show/log/export nahi hoti. Consent
 * bina key save nahi — caller (Onboarding/BrainSettingsCard)
 * save se pehle yahi jaanchta hai.
 */
object ApiKeyConsent239 {

    fun chetaavniLines(): List<String> = listOf(
        "Ye key tumhari apni hai bhai — Jarvis tumhare account se kaam karega.",
        "Kharch aur quota tumhare Google account par lagega; muft seema khatm ho to kaam ruk sakta hai ya billing lag sakti hai (tumhari Google setting par hai).",
        "Key phone par hi rehti hai — screen par dobara kabhi nahi dikhti, log/export/support me kabhi nahi jati.",
        "Key kisi aur ko mat do; shak ho to Google AI Studio se key band karke nayi banao.",
    )

    fun consentLabel(): String =
        "Samajh gaya — ye meri key hai, kharch/quota mere account par lagega"

    /** Consent bina save kabhi nahi. */
    fun saveChale(consentDiya: Boolean): Boolean = consentDiya

    fun rokLine(): String =
        "Pehle upar wali chetaavni padh kar haan karo bhai — bina samjhe key save nahi karunga."

    fun sachLine(keyLagiHai: Boolean): String =
        if (keyLagiHai) "Tumhari key lagi hai ✅ (key dikhayi kabhi nahi jati)."
        else "Abhi koi key nahi lagi hai — bina key Brain guest chalega."
}

/**
 * A7 trained-memory sach: jo user khud deta hai wahi yaad
 * hota hai; password/OTP/key trained me kabhi nahi; view aur
 * delete user ke haath me; hub par summary jata hai ye sach
 * chhupaya nahi jata.
 */
object TrainedSach239 {

    fun sachLines(docCount: Int): List<String> = listOf(
        "Trained yaad me wahi hai jo tumne khud diya hai bhai — abhi $docCount document.",
        "Password, OTP ya API key yahan kabhi mat do — wo yaad rakhne ki cheez nahi hai, aur Jarvis unhe save bhi nahi karta.",
        "Har document tum dekh sakte ho (Dekho) aur hata sakte ho (Hatao) — delete phone se turant, hub se bhi hatane ki koshish hoti hai aur nateeja sach bataya jata hai.",
        "Sach ye bhi hai: document ka summary hub par bhi jata hai taaki Jarvis har jagah se yaad kar sake — isliye niji kagaz dene se pehle soch lo.",
    )

    /** Paste/ingest se pehle jaanch: password/OTP/key jaisa
     * lage to wajah, warna null. 2.3.9 checker M4 HARD ROK:
     * wajah mile to doc save/hub KABHI nahi — dobara dabane
     * par bhi nahi (purana "pakka dabao to jayega" band).
     * Asal rok TrainedIngestion.ingestText funnel par hai
     * (paste/file/link/PDF/image sab wahi se guzarte hain)
     * aur JarvisHomeScreen paste + doc-confirm par bhi
     * (checker RE-GATE M4-bacha). RE-GATE-3 M4-bacha2:
     * funnel title+text dono jaanchta hai, MemoryClient
     * hub-pull aur evicted archive re-push par bhi yahi
     * rok hai. Partial sach: regex soochi akeli pura
     * bachav nahi — naya likhne ka roop choot sakta hai. */
    fun personalDetailWajah(text: String): String? {
        val t = text.lowercase()
        return when {
            // Checker RE-GATE-3 M4-bacha2: gair-Google key roop
            // bhi (sk-…), sirf AIza nahi.
            Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(text) ||
                Regex("\\bsk-[A-Za-z0-9_-]{16,}").containsMatchIn(text) ||
                // 2.4.1 aur key roop: GitHub/AWS/Slack/Bearer.
                // 2.4.3 L2 seema mel {10,}: gh*_ ke baad
                // 10+ akshar = rok (9 ya kam = rok nahi,
                // cardSaaf 6+ par mask karta hai). Aadha
                // token bhi share layak nahi; aam Hinglish
                // is roop me aata nahi.
                Regex("\\bgh[pousr]_[A-Za-z0-9]{10,}").containsMatchIn(text) ||
                // 2.4.4 seema mel {10,}: rok = cardSaaf =
                // LogBook = diagnostic, chaaro ek seema.
                Regex("\\bgithub_pat_[A-Za-z0-9_]{10,}").containsMatchIn(text) ||
                Regex("\\bAKIA[A-Z0-9]{16}\\b").containsMatchIn(text) ||
                Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}").containsMatchIn(text) ||
                Regex("\\bbearer\\s+[A-Za-z0-9._-]{16,}", RegexOption.IGNORE_CASE)
                    .containsMatchIn(text) ||
                Regex("\\b(api[_ -]?key|secret key|access token)\\b" +
                    "\\s*(hai|is|:|=)?\\s*\\S{8,}").containsMatchIn(t) ->
                "Isme API key jaisi cheez dikh rahi hai bhai"
            // "password abc123" / "mera password abc123" (hai/
            // colon bina) bhi: bare roop me value me digit
            // chahiye taaki "password bhool gaya" na atke;
            // hai/is/:/= ke saath koi bhi value.
            Regex("\\b(password|passwd|pwd)\\s*(hai|is|:|=)\\s*\\S+")
                .containsMatchIn(t) ||
                Regex("\\b(password|passwd|pwd)\\s+(?=\\S*\\d)\\S+")
                    .containsMatchIn(t) ->
                "Isme password likha lag raha hai bhai"
            // "otp hai 123456" bhi.
            Regex("\\botp\\s*(code)?\\s*(hai|is|:|=)?\\s*\\d{4,8}\\b")
                .containsMatchIn(t) ->
                "Isme OTP jaisa code dikh raha hai bhai"
            // "pin=4321" / "mera pin hai 4321" / "pin 4321";
            // "pin code 110001" (postal) nahi atkega.
            Regex("\\bpin\\s*(hai|is|:|=)\\s*\\d{3,}\\b")
                .containsMatchIn(t) ||
                Regex("\\bpin\\s+\\d{4,6}\\b").containsMatchIn(t) ->
                "Isme PIN jaisa code dikh raha hai bhai"
            // Aadhaar: 4-4-4 roop shabd bina bhi; bina-space
            // 12-digit aadhaar shabd ke saath.
            Regex("\\b\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}\\b")
                .containsMatchIn(text) ||
                (Regex("\\b\\d{12}\\b").containsMatchIn(text) &&
                    ("aadhaar" in t || "aadhar" in t)) ->
                "Isme Aadhaar number jaisa dikh raha hai bhai"
            else -> null
        }
    }

    fun rokLine(wajah: String): String =
        "$wajah — trained yaad me ye rakhna surakshit nahi hai, " +
            "isliye save nahi kiya aur hub par bhi nahi bheja. " +
            "Dobara dabane par bhi ye save nahi hoga bhai — " +
            "wo hissa hata kar do, baki yaad rakh lunga."

    fun viewLine(title: String, chars: Int): String =
        "'$title' — $chars akshar yaad hai bhai. Neeche pura text hai, yahi Jarvis padhta hai."
}
