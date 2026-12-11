package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.FieldFillPolicy

/**
 * Samajhdar P2 — deterministic capture of details the user gives
 * in chat ("mera email X hai", "phone: 98...", "flow99.in ka
 * password Y hai").
 *
 * Before this, a detail given in chat lived only in conversation
 * context: next task, next day, Jarvis asked again. Worse, a
 * password typed as a need_info answer rode in the goal text into
 * every later LLM prompt. This policy is the deterministic
 * detector the engine runs BEFORE the LLM:
 * - a non-secret detail (label + value, or an email with context)
 *   is saved confirmed to the FieldStore;
 * - a password is NEVER a field and never silent-saved: it is
 *   routed to the vault behind one explicit confirm, and the
 *   caller scrubs it from chat/goal text ([scrubbed]).
 *
 * Conservative by design: a question ("mera email kya hai?"),
 * a send instruction ("Rahul ko email bhejo x@y.z par"), or a bare
 * value with no label/context captures NOTHING. The detector only
 * fires on the user STATING his own detail.
 *
 * Pure Kotlin — zero Android imports — JVM-tested
 * (ChatDetailCapturePolicyTest).
 */
object ChatDetailCapturePolicy {

    sealed interface Capture {
        /** A non-secret detail to save confirmed. [pureTurn] = the
         *  turn is only the detail (ack + stop); otherwise save
         *  and let the turn continue as work. */
        data class Detail(
            val name: String,
            val value: String,
            val pureTurn: Boolean
        ) : Capture

        /** A password stated in chat. [host] / [username] are
         *  whatever the same message named ("" = ask). The
         *  password value itself must never be echoed, logged,
         *  persisted in chat, or put in a prompt — vault only,
         *  after one confirm. */
        data class Password(
            val host: String,
            val username: String,
            val password: String
        ) : Capture
    }

    private val EMAIL_REGEX =
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    private val DOMAIN_REGEX = Regex(
        """\b((?:[a-z0-9-]+\.)+(?:com|in|org|net|co\.in|io|app|dev|me|info))\b""",
        RegexOption.IGNORE_CASE
    )

    private val PASSWORD_LABEL = Regex(
        """\b(password|passwd|pwd|passcode)\b""", RegexOption.IGNORE_CASE
    )

    /** Words that make a turn a question or an instruction to
     *  someone else — never a detail statement. */
    private val NON_STATEMENT_HINTS = listOf(
        "kya hai", "kya h", "batao", "bhejo", "bhej do", "send",
        "ko mail", "ko email", "par mail", "par email", "?"
    )

    /** "mera/meri/my <label> ... <value>" / "<label> hai <value>" /
     *  "<label>: <value>" / "<label> = <value>". */
    private val LABEL_VALUE_HAI = Regex(
        """(?i)^(?:mera|meri|my)\s+([a-z][a-z ]{1,30}?)\s+(\S+(?:\s+\S+){0,6}?)\s+hai$"""
    )

    private val LABEL_VALUE = Regex(
        """(?i)\b(mera|meri|my)?\s*([a-z][a-z ]{1,30}?)\s*(?:hai|is|:|=)\s+(\S+(?:\s+\S+){0,6})$"""
    )

    /**
     * Detect a stated detail in one chat turn. Null = nothing to
     * capture (the normal planner path owns the turn).
     */
    fun detect(rawText: String): Capture? {
        val text = rawText.trim()
        if (text.length < 5 || text.length > 500) return null
        val lower = text.lowercase()

        // Password first — it must never fall through to the
        // detail path (FieldStore refuses secret labels anyway,
        // but the scrub/confirm routing is the point).
        detectPassword(text, lower)?.let { return it }

        if (NON_STATEMENT_HINTS.any { lower.contains(it) }) return null

        // Email with context: "mera email x@y.z hai", "email id
        // x@y.z", "my email is x@y.z". A bare email with no
        // email-word context is not captured.
        val email = EMAIL_REGEX.find(text)?.value
        if (email != null && (lower.contains("email") || lower.contains("e-mail") ||
                lower.contains("mail id"))
        ) {
            val pure = text.split(Regex("\\s+")).size <= 8
            return Capture.Detail("email", email, pure)
        }

        // Label + value for canonical fields. Hinglish puts the
        // copula last ("mera phone 9876543210 hai") — try that
        // shape too.
        val match = LABEL_VALUE.find(text)
            ?: LABEL_VALUE_HAI.find(text) ?: return null
        val haiShape = match.groupValues.size == 3
        val label = match.groupValues[if (haiShape) 1 else 2].trim()
        val canonical = FieldFillPolicy.canonicalName(label) ?: return null
        if (FieldFillPolicy.isSecretLabel(label)) return null
        var value = match.groupValues[if (haiShape) 2 else 3].trim()
            .removeSuffix("hai").trim().trim('.', ',', ';')
        // A value that is itself a command tail ("... hai, login
        // karo") is not a pure detail — keep only the first
        // clause and let the turn continue as work.
        val pure = !value.contains(',')
        if (!pure) value = value.substringBefore(',').trim()
        if (!FieldFillPolicy.isValidFieldValue(value)) return null
        // Phone values must look like a phone; email handled above.
        if (canonical == "phone" && value.count { it.isDigit() } < 7) return null
        if (canonical == "email" && !EMAIL_REGEX.matches(value)) return null
        return Capture.Detail(canonical, value, pure)
    }

    private fun detectPassword(text: String, lower: String): Capture.Password? {
        val label = PASSWORD_LABEL.find(text) ?: return null
        // "password bhool gaya / reset karo / kya hai" is not a
        // stated password.
        if (lower.contains("bhool") || lower.contains("reset") ||
            lower.contains("kya hai") || lower.contains("change")
        ) return null
        val after = text.substring(label.range.last + 1).trim()
            .removePrefix("hai").removePrefix("is")
            .removePrefix(":").removePrefix("=").trim()
        // The password is the first token after the label (a
        // password with spaces must be quoted — handled below).
        val quoted = Regex("""^["']([^"']{4,})["']""").find(after)
        val password = quoted?.groupValues?.get(1)
            ?: after.split(Regex("\\s+")).firstOrNull()
                ?.trim('.', ',', ';', '"', '\'')
            ?: return null
        if (password.length < 4) return null
        if (password.lowercase() in setOf("hai", "kya", "batao", "bhool")) return null
        val host = DOMAIN_REGEX.find(text)?.groupValues?.get(1)
            ?.lowercase().orEmpty()
        val username = EMAIL_REGEX.find(text)?.value.orEmpty()
        return Capture.Password(host = host, username = username, password = password)
    }

    /**
     * True when a need_info ANSWER is password-shaped: the parked
     * question asked for a password and the answer is not a
     * yes/no, or the answer itself carries a password label.
     * Such an answer goes to the vault-confirm route and is
     * scrubbed from goal/chat — never appended to the goal text.
     */
    fun isPasswordAnswer(question: String, answer: String): Boolean {
        val clean = answer.trim()
        if (clean.length < 4) return false
        if (detect(clean) is Capture.Password) return true
        if (!PASSWORD_LABEL.containsMatchIn(question)) return false
        val lower = clean.lowercase()
        if (lower in setOf("haan", "yes", "ok", "nahi", "no", "kro", "karo")) {
            return false
        }
        return true
    }

    /** The password inside a need_info answer (labelled or bare). */
    fun passwordFromAnswer(answer: String): String {
        val capture = detect(answer.trim()) as? Capture.Password
        if (capture != null) return capture.password
        return answer.trim().trim('"', '\'')
    }

    /**
     * Chat-safe form of a turn that carried a password: the value
     * is replaced, everything else stays readable. The original
     * must never reach chat persistence, the goal text, a prompt,
     * or a log.
     */
    fun scrubbed(text: String, password: String): String =
        if (password.isBlank()) text
        else text.replace(password, "••••••")

    /**
     * The offer inventory for planner/agent prompts: saved-login
     * HOSTS (with auto-login consent state) + remembered field
     * NAMES. Values never appear — hosts and names only, so the
     * model can plan "login mere paas hai" without ever seeing a
     * credential. "" when nothing is saved.
     */
    fun offerInventoryText(
        savedLoginHosts: List<Pair<String, Boolean>>,
        fieldNames: List<String>
    ): String {
        if (savedLoginHosts.isEmpty() && fieldNames.isEmpty()) return ""
        return buildString {
            if (savedLoginHosts.isNotEmpty()) {
                val hosts = savedLoginHosts.take(12).joinToString(", ") { (host, auto) ->
                    if (auto) host else "$host (auto-login band)"
                }
                appendLine("Saved logins (vault, auto-login consent ke saath): $hosts")
            }
            if (fieldNames.isNotEmpty()) {
                appendLine(
                    "Yaad rakhi details (sirf naam — values Jarvis khud " +
                        "bharta hai, kabhi guess mat karo): " +
                        fieldNames.distinct().take(20).joinToString(", ")
                )
            }
        }.trimEnd()
    }
}
