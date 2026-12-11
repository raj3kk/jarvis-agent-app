package com.jarvis.autonomous.browser

import com.jarvis.autonomous.agent.CapabilityClassifier
import com.jarvis.autonomous.agent.ResearchCandidate
import com.jarvis.autonomous.agent.SkillKind
import com.jarvis.autonomous.agent.SkillStep
import com.jarvis.autonomous.data.FieldFillPolicy
import com.jarvis.autonomous.data.PatternRedactionPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (b): task → skill for
 * browser flows (Mika-pattern, LEARN_SKILL-shaped).
 *
 * A finished autonomous browser flow becomes a reusable skill —
 * NOT by replaying literal JobEngine steps, and NOT by silent
 * local install. Both are blocked by design, and this file records
 * why instead of working around it:
 *
 * 1. Literal replay is unsafe: a recorded `goto` + click + type
 *    replays stale coordinates/selectors against a changed page
 *    (the grounding failure P0's SoM fixes at sense time), and
 *    replays a submit after a kill (the W9 rule exists precisely
 *    so a kill mid-submit never double-submits). A flow skill is
 *    therefore a PLAYBOOK skill: manifest steps ["BROWSER_AGENT"]
 *    (a known planner action — SkillStepExecutor runs it via
 *    EXECUTE_SKILL) + instructions carrying the recorded flow in
 *    plain words + the site URL. The next run re-derives the steps
 *    live — with the Screen Map warm, so it is faster — instead of
 *    replaying dead coordinates.
 * 2. No silent install: the self-extension classifier's frozen
 *    KNOWN_ACTIONS (CapabilityClassifier) do not include
 *    BROWSER_AGENT, so a browser-flow candidate classifies CODE →
 *    APPROVAL (C4), never AUTO. Samajhdar P5: that approval is
 *    the user's one confirm ask ("Ye tareeka yaad rakh lun?") —
 *    on yes the playbook installs LOCALLY as TRIAL
 *    ([localInstallRefusal] still refuses secret steps and
 *    classifier REJECT); the hub proposal is optional sharing,
 *    not a gate to local use. InstallGate (E1) is not bypassed:
 *    nothing installs without the confirm.
 *
 * Privacy: form values and typed text are USER DATA — they are
 * parameterised to `{{param:<slug>}}` in the playbook AND in the
 * recorded steps JSON the proposal carries. The proposal never
 * contains a typed value, a password, an OTP, or a credential.
 * Page labels, link text, selectors and URLs are flow constants
 * and are kept (a URL may carry a search query the user typed —
 * that is the flow's own address, documented here).
 *
 * Eligibility ([isEligible]): the flow ended `done`, ran ≥ 2
 * recorded steps, every step is a DOM action (no upload /
 * download / js / cookies_clear / vision-coordinate action —
 * those cannot be a playbook), and the run never hit a gate
 * (payment / destructive / OTP) or a captcha (a flow that needed
 * the user mid-way is not a clean reusable skill).
 */
object BrowserFlowSkillPolicy {

    /** Min recorded steps for a flow to become a skill (a 1-step flow is a bookmark, not a skill). */
    const val MIN_FLOW_STEPS = 2

    /** Max recorded steps kept in the playbook (the executor caps manifest steps at 20; the playbook is text). */
    const val MAX_FLOW_STEPS = 12

    /** JobEngine actions that may be recorded into a playbook (DOM actions only — see the file doc). */
    val PLAYBOOK_ACTIONS = setOf(
        "goto", "click_link", "click_text", "click_selector", "type",
        "fill_form", "extract", "select", "check", "scroll",
        "wait_text", "assert_text", "cookies_count"
    )

    /** One executed job step, as the driver recorded it (job JSON string). */
    data class FlowStepRecord(val action: String, val jobJson: String)

    /** A flow skill, ready to file as a proposal. */
    data class FlowSkill(
        val skillId: String,
        val name: String,
        val description: String,
        /** The manifest steps: ["BROWSER_AGENT"] — runnable via EXECUTE_SKILL once installed. */
        val manifestSteps: List<String>,
        /** The playbook: the recorded flow in plain words (values parameterised). */
        val instructions: String,
        /** The parameterised recorded steps (proposal evidence — what the flow did, no user data). */
        val stepsJson: String,
        /** Params the next run fills from the user's words ({{param:<slug>}}). */
        val params: List<String>
    )

    /** Slugify for ids/params: lowercase, non-alphanumerics → '-', capped. Pure. */
    fun slugify(text: String, maxLen: Int): String {
        val slug = text.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        return slug.take(maxLen).trimEnd('-').ifBlank { "x" }
    }

    /** True when this completed flow may become a skill. */
    fun isEligible(
        done: Boolean,
        steps: List<FlowStepRecord>,
        hadGatedStep: Boolean,
        hadCaptcha: Boolean
    ): Boolean {
        if (!done) return false
        if (hadGatedStep || hadCaptcha) return false
        if (steps.size < MIN_FLOW_STEPS) return false
        return steps.all { it.action in PLAYBOOK_ACTIONS }
    }

    /**
     * Convert a completed flow into a [FlowSkill]. Values in
     * fill_form / type become `{{param:<slug>}}`; everything else
     * is kept verbatim. Never throws — a malformed recorded step
     * is dropped from the playbook (and the flow is ineligible
     * when fewer than [MIN_FLOW_STEPS] survive).
     */
    fun toSkill(
        goal: String,
        site: String,
        startUrl: String,
        doneResult: String,
        steps: List<FlowStepRecord>,
        knownPersonalValues: List<String> = emptyList()
    ): FlowSkill? {
        // Samajhdar P5 correction: pattern only, no personal
        // details — goal/result/URL and every recorded step are
        // redacted (known FieldStore values + structured ids +
        // long numbers) before anything is saved or proposed.
        val safeGoal = PatternRedactionPolicy.redactPattern(goal, knownPersonalValues)
        val safeDone = PatternRedactionPolicy.redactPattern(doneResult, knownPersonalValues)
        val safeStart = PatternRedactionPolicy.redactPattern(startUrl, knownPersonalValues)
        val kept = steps.take(MAX_FLOW_STEPS)
        val params = ArrayList<String>()
        val playbook = StringBuilder()
        val stepsArr = JSONArray()
        for ((i, rec) in kept.withIndex()) {
            val obj = runCatching { JSONObject(rec.jobJson) }.getOrNull() ?: continue
            val converted = parameteriseStep(obj, params) ?: continue
            val safeStep = JSONObject(
                PatternRedactionPolicy.redactPattern(
                    converted.toString(), knownPersonalValues
                )
            )
            stepsArr.put(safeStep)
            playbook.appendLine("${i + 1}. ${describePlaybookStep(safeStep)}")
        }
        if (stepsArr.length() < MIN_FLOW_STEPS) return null
        val siteSlug = slugify(site.ifBlank { "site" }, 24)
        val goalSlug = slugify(safeGoal, 32)
        val skillId = "browser-flow-$siteSlug-$goalSlug".take(64).trimEnd('-')
        val name = "Browser: ${safeGoal.take(60)}".take(80)
        val description = "Browser flow — $safeGoal on $site. ${safeDone.take(100)}".take(200)
        val instructions = buildString {
            appendLine("Browser flow (pehle $site par poora hua — dobara isi tareeke se karo):")
            appendLine("Site: $site")
            appendLine("Shuru: $safeStart")
            appendLine("Goal: $safeGoal")
            append(playbook.toString())
            if (params.isNotEmpty()) {
                appendLine("Params (user se lo, guess mat karo): ${params.joinToString(", ") { "{{param:$it}}" }}")
            }
            appendLine("Agar page badla ho to dobara sense karo — purane coordinates/selectors par bharosa mat karo.")
        }
        return FlowSkill(
            skillId = skillId,
            name = name,
            description = description,
            manifestSteps = listOf("BROWSER_AGENT"),
            instructions = instructions,
            stepsJson = stepsArr.toString(),
            params = params
        )
    }

    /**
     * The proposal candidate for a [FlowSkill]: kind CODE (the
     * classifier routes BROWSER_AGENT to APPROVAL via C4 — the
     * action is not in its frozen KNOWN_ACTIONS — so this is
     * filed, never auto-installed). Licence "CC0-1.0": the flow
     * is the user's OWN recorded procedure (no third-party code,
     * no copied text beyond page labels) — the classifier's closed
     * licence vocabulary has no "own work" value, and CC0 is its
     * "no restriction" member. costUsd is the classifier's literal
     * "$0" (a bare "0" trips C3 paid_or_card_required).
     */
    fun candidateFor(skill: FlowSkill, siteUrl: String): ResearchCandidate = ResearchCandidate(
        name = skill.name,
        sourceUrl = siteUrl,
        licence = "CC0-1.0",
        costUsd = "\$0",
        needsCard = false,
        needsAccount = false,
        needsNetwork = true,
        kind = SkillKind.CODE,
        evidence = listOf("Recorded browser flow: ${skill.stepsJson.take(2000)}"),
        signalsComplete = true,
        suggestedSteps = listOf(
            SkillStep(action = "BROWSER_AGENT", target = siteUrl, input = skill.instructions)
        )
    )

    /**
     * The classification a flow candidate is expected to get:
     * APPROVAL (C6 network_or_exfil_risk fires first — the flow
     * touches the network — or C4/C13 on the CODE path; the exact
     * row depends on the playbook words, the VALUE is APPROVAL
     * either way). Pure helper for tests + the loop seam (the loop
     * still calls the real classifier — this is never a substitute
     * for it). The scanner is NOT consulted here (null scanHit):
     * a flow's steps carry URLs by construction, and the scanner's
     * remote_url hit is moot — C6 short-circuits before C11.
     */
    fun expectedClassification(skill: FlowSkill, siteUrl: String): String {
        val candidate = candidateFor(skill, siteUrl)
        val verdict = CapabilityClassifier.classify(
            candidate, candidate.suggestedSteps, scanHit = null
        )
        return verdict.value.name
    }

    /**
     * Samajhdar P5 — local-install safety refusal, or null when
     * the playbook may install locally as TRIAL after the user's
     * one confirm. Refuses when: any fill/type/select label is a
     * secret label (password/OTP/PIN/CVV — a playbook must never
     * carry a secret step), or the safety classifier says REJECT
     * (SL-12). APPROVAL is the expected verdict for a browser
     * flow; the user's confirm ask IS that approval for local
     * use — the hub proposal stays optional sharing, not a gate.
     */
    fun localInstallRefusal(skill: FlowSkill, siteUrl: String): String? {
        val secretParam = skill.params.firstOrNull { FieldFillPolicy.isSecretLabel(it) }
        if (secretParam != null) {
            return "secret field ($secretParam) — playbook me secret step nahi rakhta"
        }
        val steps = runCatching { JSONArray(skill.stepsJson) }.getOrNull()
        if (steps != null) {
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                val fields = step.optJSONArray("fields")
                if (fields != null) {
                    for (j in 0 until fields.length()) {
                        val match = fields.optJSONObject(j)?.optString("match", "").orEmpty()
                        if (FieldFillPolicy.isSecretLabel(match)) {
                            return "secret field ($match) — playbook me secret step nahi rakhta"
                        }
                    }
                }
                val selector = step.optString("selector", "")
                if (selector.isNotBlank() && FieldFillPolicy.isSecretLabel(selector)) {
                    return "secret field ($selector) — playbook me secret step nahi rakhta"
                }
            }
        }
        if (expectedClassification(skill, siteUrl) == "REJECT") {
            return "safety classifier REJECT"
        }
        // Pattern-only guard: anything personal still visible
        // after redaction refuses the save (never half-redacted).
        if (PatternRedactionPolicy.containsPersonalDetail(skill.instructions) ||
            PatternRedactionPolicy.containsPersonalDetail(skill.stepsJson) ||
            PatternRedactionPolicy.containsPersonalDetail(skill.description)
        ) {
            return "personal detail pattern me reh gaya — save refused"
        }
        return null
    }

    /** A filed flow skill, as persisted in the Store (audit trail — the full playbook survives filing). */
    data class StoredFlowSkill(
        val skill: FlowSkill,
        val proposalId: String,
        val filedAtMs: Long = System.currentTimeMillis()
    )

    /** Max filed flow skills kept (LRU by filed time). */
    const val MAX_STORED_FLOW_SKILLS = 20

    /** Encode filed flow skills for the Store section ("" when empty). Pure. */
    fun storedFlowSkillsToJson(stored: List<StoredFlowSkill>): String {
        if (stored.isEmpty()) return ""
        return JSONObject().apply {
            put("skills", JSONArray().apply {
                for (s in stored.take(MAX_STORED_FLOW_SKILLS)) {
                    put(JSONObject().apply {
                        put("id", s.skill.skillId)
                        put("name", s.skill.name)
                        put("description", s.skill.description)
                        put("steps", JSONArray(s.skill.manifestSteps))
                        put("instructions", s.skill.instructions)
                        put("stepsJson", s.skill.stepsJson)
                        put("params", JSONArray(s.skill.params))
                        put("proposalId", s.proposalId)
                        put("filedAt", s.filedAtMs)
                    })
                }
            })
        }.toString()
    }

    /** Decode the Store section back (empty list on blank/malformed — never throws). Pure. */
    fun storedFlowSkillsFromJson(json: String?): List<StoredFlowSkill> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONObject(json).optJSONArray("skills") ?: return emptyList()
            val out = ArrayList<StoredFlowSkill>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.isBlank()) continue
                val steps = ArrayList<String>()
                val stepsArr = o.optJSONArray("steps")
                if (stepsArr != null) for (j in 0 until stepsArr.length()) steps.add(stepsArr.optString(j, ""))
                val params = ArrayList<String>()
                val paramsArr = o.optJSONArray("params")
                if (paramsArr != null) for (j in 0 until paramsArr.length()) params.add(paramsArr.optString(j, ""))
                out.add(
                    StoredFlowSkill(
                        skill = FlowSkill(
                            skillId = id,
                            name = o.optString("name", ""),
                            description = o.optString("description", ""),
                            manifestSteps = steps,
                            instructions = o.optString("instructions", ""),
                            stepsJson = o.optString("stepsJson", ""),
                            params = params
                        ),
                        proposalId = o.optString("proposalId", ""),
                        filedAtMs = o.optLong("filedAt", 0L)
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    // ---- internals -------------------------------------------------

    /** Parameterise one recorded job step: fill_form values + type text → {{param:<slug>}}. Null = unusable step. */
    private fun parameteriseStep(obj: JSONObject, params: MutableList<String>): JSONObject? {
        return when (obj.optString("action")) {
            "fill_form" -> {
                val fields = obj.optJSONArray("fields") ?: return null
                val out = JSONObject().apply {
                    put("action", "fill_form")
                    put("fields", JSONArray().apply {
                        for (i in 0 until fields.length()) {
                            val f = fields.optJSONObject(i) ?: return null
                            val match = f.optString("match", "")
                            if (match.isBlank()) return null
                            val slug = slugify(match, 24)
                            if (slug !in params) params.add(slug)
                            put(JSONObject().apply {
                                put("match", match)
                                put("value", "{{param:$slug}}")
                            })
                        }
                    })
                    if (obj.has("submit")) put("submit", obj.optBoolean("submit", false))
                }
                out
            }
            "type" -> {
                val selector = obj.optString("selector", "")
                if (selector.isBlank() || !obj.has("text")) return null
                val slug = slugify(selector, 24)
                if (slug !in params) params.add(slug)
                JSONObject().apply {
                    put("action", "type")
                    put("selector", selector)
                    put("text", "{{param:$slug}}")
                }
            }
            // Samajhdar P5: a select value is user data too —
            // parameterise it like fill_form/type.
            "select" -> {
                val selector = obj.optString("selector", "")
                if (selector.isBlank()) return null
                val slug = slugify(selector, 24)
                if (slug !in params) params.add(slug)
                JSONObject().apply {
                    put("action", "select")
                    put("selector", selector)
                    put("value", "{{param:$slug}}")
                }
            }
            // Verbatim actions (no user data in them): goto, clicks,
            // extract, check, scroll, waits, cookies_count.
            "goto", "click_link", "click_text", "click_selector", "extract",
            "check", "scroll", "wait_text", "assert_text", "cookies_count" -> JSONObject(obj.toString())
            else -> null
        }
    }

    /** One playbook line for a (parameterised) step — plain words, never a URL dump. */
    private fun describePlaybookStep(obj: JSONObject): String {
        return when (obj.optString("action")) {
            "goto" -> "Kholo ${obj.optString("url", "")}"
            "click_link" -> {
                val text = obj.optString("text", "")
                if (text.isNotBlank()) "Link click karo: '$text'"
                else "Link click karo (index ${obj.optInt("index", -1)})"
            }
            "click_text" -> "Text click karo: '${obj.optString("text", "")}'"
            "click_selector" -> "Click karo: ${obj.optString("selector", "")}"
            "type" -> "Type karo ${obj.optString("selector", "")} me: ${obj.optString("text", "")}"
            "fill_form" -> {
                val fields = obj.optJSONArray("fields")
                val names = (0 until (fields?.length() ?: 0)).mapNotNull {
                    fields?.optJSONObject(it)?.optString("match", "")
                }.filter { it.isNotBlank() }
                "Form bharo (${names.joinToString(", ")})" +
                    if (obj.optBoolean("submit", false)) " aur submit karo" else ""
            }
            "extract" -> "Data nikalo (${obj.optString("key", "")})"
            "select" -> "Select karo ${obj.optString("selector", "")} = ${obj.optString("value", "")}"
            "check" -> "Check karo ${obj.optString("selector", "")}"
            "scroll" -> "Scroll karo"
            "wait_text", "assert_text" -> "Intezar karo: '${obj.optString("text", "")}' dikhe"
            "cookies_count" -> "Cookies gino: ${obj.optString("url", "")}"
            else -> obj.optString("action", "")
        }
    }
}
