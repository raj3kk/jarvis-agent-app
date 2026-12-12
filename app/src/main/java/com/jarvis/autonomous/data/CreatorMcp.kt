package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

/**
 * 1.88.0-PRO (vc153) — Creator + suggestions + MCP + audio
 * briefing + vscreen patterns.
 *
 * A7 creator caption pipeline: hook/title/caption Hinglish,
 * SRT cues, safe-zone check, upload hamesha approval-gated.
 * B17 suggested routines: on-device pattern aggregates se
 * capped proposals, dismiss respect, approve tabhi bane.
 * B18 MCP server: opt-in (default BAND), local-only
 * (127.0.0.1) default, token auth (hash hi store), write
 * tool par approval gate, per-agent permission table,
 * app block / read-only list. Skill-as-node schema.
 * C14 audio briefing: script + AI disclosure, TTS chunks.
 * vscreen patterns (MIT, apna implementation — code copy
 * nahi; AGPL icon detector kabhi nahi): floating live
 * mini-view, ownership colour, long-press takeover/stop,
 * password/code handoff main screen par, timeline/replay.
 *
 * SL-1..17 + speaking rules: paisa/PIN/OTP/captcha auto
 * kabhi nahi; bolna sirf result/sawal/blocker/confirm.
 */
object CreatorMcp {

    // ---------- A7: creator caption pipeline ----------

    data class CreatorDraft(
        val topic: String,
        val hook: String,
        val title: String,
        val caption: String,
        val hashtags: List<String>
    )

    /** Deterministic Hinglish draft; Gemini polish alag se. */
    fun generateDraft(topicRaw: String): CreatorDraft? {
        val topic = topicRaw.trim().take(120)
        if (topic.isEmpty()) return null
        val hook = "Ruko bhai — $topic ka asli sach ye hai!"
        val title = "$topic | Hinglish me pura samjho"
        val caption = "$topic par ye chhoti si video dekho, " +
            "kaam ki baat seedhi bhasha me. Pasand aaye to " +
            "save kar lo, dost ko bhej do."
        val tags = topic.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .distinct()
            .take(4)
            .map { "#$it" } + listOf("#hinglish", "#jarvis")
        return CreatorDraft(topic, hook, title, caption, tags.distinct())
    }

    data class CaptionCue(val startMs: Long, val endMs: Long, val text: String)

    /** Script lines ko barabar cues me baanto (SRT ke liye). */
    fun captionCues(script: String, totalMs: Long): List<CaptionCue> {
        val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || totalMs <= 0) return emptyList()
        val each = max(800L, totalMs / lines.size)
        return lines.mapIndexed { i, line ->
            val start = i * each
            CaptionCue(start, min(totalMs, start + each), line.take(84))
        }
    }

    private fun srtTime(ms: Long): String {
        val s = ms / 1000
        return "%02d:%02d:%02d,%03d".format(s / 3600, (s / 60) % 60, s % 60, ms % 1000)
    }

    fun toSrt(cues: List<CaptionCue>): String =
        cues.mapIndexed { i, c ->
            "${i + 1}\n${srtTime(c.startMs)} --> ${srtTime(c.endMs)}\n${c.text}\n"
        }.joinToString("\n")

    /**
     * Safe zone: hook upar se kam se kam 10% neeche, caption
     * 78% height se upar (neeche ka hissa app UI dhakta hai).
     */
    fun safeZoneOk(hookTopFraction: Double, captionBottomFraction: Double): Boolean =
        hookTopFraction >= 0.10 && captionBottomFraction <= 0.78 &&
            hookTopFraction < captionBottomFraction

    enum class UploadDecision { READY, BLOCKED_NO_APPROVAL, BLOCKED_NO_DRAFT }

    /** Upload kabhi auto nahi — user approval lazmi hai. */
    fun uploadDecision(draft: CreatorDraft?, userApproved: Boolean): UploadDecision =
        when {
            draft == null -> UploadDecision.BLOCKED_NO_DRAFT
            !userApproved -> UploadDecision.BLOCKED_NO_APPROVAL
            else -> UploadDecision.READY
        }

    // ---------- B17: suggested routines ----------

    data class PatternAggregate(
        val actionKey: String,
        val count: Int,
        val lastAtMs: Long
    )

    data class RoutineProposal(
        val actionKey: String,
        val reason: String,
        val suggestedSchedule: String
    )

    const val MAX_PROPOSALS_PER_WEEK = 3
    const val MIN_PATTERN_COUNT = 3
    const val DISMISS_COOLDOWN_MS = 30L * 24 * 3600 * 1000

    /**
     * Capped proposals: hafte me zyada se zyada 3, kam se kam
     * 3 baar ka pattern, dismiss kiya hua 30 din tak dobara
     * nahi. Proposal sirf hai — approve tabhi routine bane.
     */
    fun suggestRoutines(
        patterns: List<PatternAggregate>,
        dismissedAtMs: Map<String, Long>,
        alreadyProposedThisWeek: Int,
        nowMs: Long
    ): List<RoutineProposal> {
        val cap = MAX_PROPOSALS_PER_WEEK - max(0, alreadyProposedThisWeek)
        if (cap <= 0) return emptyList()
        return patterns
            .filter { it.count >= MIN_PATTERN_COUNT }
            .filter { p ->
                val d = dismissedAtMs[p.actionKey]
                d == null || nowMs - d >= DISMISS_COOLDOWN_MS
            }
            .sortedByDescending { it.count }
            .take(cap)
            .map {
                RoutineProposal(
                    actionKey = it.actionKey,
                    reason = "Ye kaam tumne ${it.count} baar kiya hai — " +
                        "routine bana dun to khud ho jayega.",
                    suggestedSchedule = "roz, tumhare chune time par"
                )
            }
    }

    // ---------- B18: MCP server (opt-in, local-only) ----------

    data class McpSettings(
        val enabled: Boolean = false,
        val localOnly: Boolean = true,
        val port: Int = 18765
    ) {
        fun normalized(): McpSettings = copy(port = port.coerceIn(1024, 65535))
    }

    data class AgentPermission(
        val agentId: String,
        val canRead: Boolean = true,
        val canWrite: Boolean = false,
        val blockedApps: Set<String> = emptySet(),
        val readOnlyApps: Set<String> = emptySet()
    )

    enum class McpDecision {
        ALLOWED, APPROVAL_REQUIRED, DENIED_DISABLED, DENIED_AUTH,
        DENIED_PERMISSION, DENIED_BLOCKED_APP, DENIED_READ_ONLY,
        DENIED_SAFETY
    }

    /** SL lines: ye tool MCP se kabhi nahi chalenge. */
    private val safetyBlockedTools = setOf(
        "pay", "payment", "upi_pay", "enter_pin", "enter_otp",
        "solve_captcha", "read_password"
    )

    fun hashToken(token: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun newToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun tokenOk(presented: String?, storedHash: String?): Boolean {
        if (presented.isNullOrEmpty() || storedHash.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            hashToken(presented).toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Ek MCP tool call ka faisla. Write = approval gate;
     * blocked app = mana; read-only app me write = mana;
     * paisa/PIN/OTP/captcha = hamesha mana (SL-1..17).
     */
    fun mcpDecision(
        settings: McpSettings,
        permission: AgentPermission?,
        presentedToken: String?,
        storedTokenHash: String?,
        tool: String,
        isWrite: Boolean,
        targetApp: String?,
        userApproved: Boolean
    ): McpDecision {
        if (!settings.enabled) return McpDecision.DENIED_DISABLED
        if (!tokenOk(presentedToken, storedTokenHash)) return McpDecision.DENIED_AUTH
        if (permission == null) return McpDecision.DENIED_PERMISSION
        if (tool.lowercase() in safetyBlockedTools) return McpDecision.DENIED_SAFETY
        if (targetApp != null && targetApp in permission.blockedApps) {
            return McpDecision.DENIED_BLOCKED_APP
        }
        if (isWrite && targetApp != null && targetApp in permission.readOnlyApps) {
            return McpDecision.DENIED_READ_ONLY
        }
        if (isWrite && !permission.canWrite) return McpDecision.DENIED_PERMISSION
        if (!isWrite && !permission.canRead) return McpDecision.DENIED_PERMISSION
        if (isWrite && !userApproved) return McpDecision.APPROVAL_REQUIRED
        return McpDecision.ALLOWED
    }

    /** Skill-as-node: skill ek typed node ki tarah dikhe. */
    fun skillNode(skillId: String, name: String, isWrite: Boolean): JSONObject =
        JSONObject()
            .put("id", skillId)
            .put("name", name)
            .put("type", if (isWrite) "write" else "read")
            .put("approval_required", isWrite)

    /**
     * JSON-RPC MCP handler (tools/list + tools/call).
     * Call ka asal execution phone par approval ke baad hi —
     * yahan sirf faisla hota hai, side-effect nahi.
     */
    fun handleMcpJson(
        body: String,
        settings: McpSettings,
        permission: AgentPermission?,
        storedTokenHash: String?,
        userApproved: Boolean = false
    ): String {
        val req = runCatching { JSONObject(body) }.getOrNull()
            ?: return """{"jsonrpc":"2.0","error":{"code":-32700,"message":"parse error"}}"""
        val id = req.opt("id") ?: JSONObject.NULL
        val method = req.optString("method")
        val params = req.optJSONObject("params") ?: JSONObject()
        val token = params.optString("token").ifEmpty { null }
        fun reply(result: JSONObject): String =
            JSONObject().put("jsonrpc", "2.0").put("id", id)
                .put("result", result).toString()
        return when (method) {
            "tools/list" -> {
                val d = mcpDecision(
                    settings, permission, token, storedTokenHash,
                    "tools/list", false, null, userApproved
                )
                if (d != McpDecision.ALLOWED) {
                    reply(JSONObject().put("decision", d.name))
                } else {
                    reply(
                        JSONObject().put(
                            "tools",
                            JSONArray()
                                .put(skillNode("jarvis_status", "Jarvis status", false))
                                .put(skillNode("run_routine", "Routine chalao", true))
                                .put(skillNode("run_skill", "Skill chalao", true))
                        )
                    )
                }
            }
            "tools/call" -> {
                val tool = params.optString("name")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                val isWrite = tool != "jarvis_status"
                val d = mcpDecision(
                    settings, permission, token, storedTokenHash,
                    tool, isWrite,
                    args.optString("app").ifEmpty { null },
                    userApproved
                )
                reply(
                    JSONObject().put("decision", d.name)
                        .put("tool", tool)
                        .put(
                            "note",
                            when (d) {
                                McpDecision.APPROVAL_REQUIRED ->
                                    "Phone par approval chahiye, phir chalega."
                                McpDecision.ALLOWED -> "Manzoor hai."
                                else -> "Mana hai."
                            }
                        )
                )
            }
            else -> JSONObject().put("jsonrpc", "2.0").put("id", id)
                .put(
                    "error",
                    JSONObject().put("code", -32601).put("message", "method nahi hai")
                ).toString()
        }
    }

    /**
     * Asli local MCP server: sirf 127.0.0.1 par bandha socket,
     * opt-in chalu karne par hi khulta hai. Bahar se (LAN/
     * internet) pahunch mumkin nahi jab localOnly hai.
     */
    class McpLocalServer(
        private val settings: McpSettings,
        private val permission: AgentPermission,
        private val storedTokenHash: String
    ) {
        @Volatile
        private var running = false
        private var socket: ServerSocket? = null

        val isRunning: Boolean get() = running

        fun start(): Boolean {
            if (!settings.enabled || running) return false
            val bind = if (settings.localOnly) {
                InetAddress.getByName("127.0.0.1")
            } else {
                InetAddress.getByName("127.0.0.1")
            }
            val server = runCatching {
                ServerSocket(settings.normalized().port, 4, bind)
            }.getOrNull() ?: return false
            socket = server
            running = true
            thread(name = "jarvis-mcp-local", isDaemon = true) {
                while (running) {
                    val client = runCatching { server.accept() }.getOrNull()
                        ?: break
                    runCatching {
                        client.use { c ->
                            val reader = BufferedReader(
                                InputStreamReader(c.getInputStream(), Charsets.UTF_8)
                            )
                            var length = 0
                            var line = reader.readLine()
                            while (!line.isNullOrEmpty()) {
                                if (line.startsWith("Content-Length:", true)) {
                                    length = line.substringAfter(":")
                                        .trim().toIntOrNull() ?: 0
                                }
                                line = reader.readLine()
                            }
                            val buf = CharArray(length.coerceIn(0, 65536))
                            var read = 0
                            while (read < buf.size) {
                                val n = reader.read(buf, read, buf.size - read)
                                if (n < 0) break
                                read += n
                            }
                            val out = handleMcpJson(
                                String(buf, 0, read), settings, permission,
                                storedTokenHash, userApproved = false
                            )
                            val bytes = out.toByteArray(Charsets.UTF_8)
                            val head = "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: application/json\r\n" +
                                "Content-Length: ${bytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            c.getOutputStream().write(head.toByteArray(Charsets.UTF_8))
                            c.getOutputStream().write(bytes)
                            c.getOutputStream().flush()
                        }
                    }
                }
            }
            return true
        }

        fun stop() {
            running = false
            runCatching { socket?.close() }
            socket = null
        }
    }

    // ---------- C14: audio briefing ----------

    const val AI_DISCLOSURE =
        "Ye audio briefing AI ne banayi hai, Jarvis ki awaaz me sunai ja rahi hai."

    /** Brief lines se sunne layak script; disclosure lazmi. */
    fun audioBriefingScript(title: String, lines: List<String>): String {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }.take(20)
        val body = if (clean.isEmpty()) {
            "Aaj koi khaas update nahi hai."
        } else {
            clean.joinToString(" ")
        }
        return "$AI_DISCLOSURE ${title.trim()}. $body"
    }

    /** TTS ke liye chhote chunks (Swara ek saans me bole). */
    fun ttsChunks(script: String, maxChars: Int = 220): List<String> {
        val cap = maxChars.coerceIn(60, 500)
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (word in script.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            if (current.length + word.length + 1 > cap && current.isNotEmpty()) {
                chunks.add(current.toString().trim())
                current = StringBuilder()
            }
            current.append(word).append(' ')
        }
        if (current.isNotBlank()) chunks.add(current.toString().trim())
        return chunks
    }

    // ---------- vscreen patterns (apna implementation) ----------

    enum class Owner { USER, JARVIS, EXTERNAL_AGENT }

    /** Ownership colour: kis ka kaam chal raha hai, rang se pata. */
    fun ownerColour(owner: Owner): String = when (owner) {
        Owner.USER -> "#1e7b34"
        Owner.JARVIS -> "#7c2d12"
        Owner.EXTERNAL_AGENT -> "#1d4ed8"
    }

    data class MiniViewState(
        val owner: Owner,
        val live: Boolean,
        val label: String
    ) {
        val colour: String get() = ownerColour(owner)
    }

    enum class LongPressAction { TAKEOVER, STOP, NONE }

    /** Long-press par takeover/stop; user ka kaam roka nahi jayega. */
    fun longPressAction(state: MiniViewState): LongPressAction =
        if (!state.live || state.owner == Owner.USER) {
            LongPressAction.NONE
        } else {
            LongPressAction.TAKEOVER
        }

    enum class Handoff { MAIN_SCREEN, MINI_VIEW }

    /**
     * Password/code hamesha main screen par (handoff) —
     * mini-view me kabhi nahi dikhega, kabhi type nahi hoga.
     */
    fun handoffFor(fieldKind: String): Handoff =
        if (fieldKind.lowercase() in setOf("password", "otp", "pin", "code")) {
            Handoff.MAIN_SCREEN
        } else {
            Handoff.MINI_VIEW
        }

    data class TimelineEvent(
        val atMs: Long,
        val owner: Owner,
        val what: String
    )

    /** Timeline me secret kabhi nahi — pehle redact karo. */
    fun redact(text: String): String =
        text.replace(Regex("(?i)(otp|pin|password|token)\\s*[:=]?\\s*\\S+"), "$1: [chhupaya]")
            .replace(Regex("\\b\\d{4,8}\\b"), "[ank chhupaye]")

    fun timelineEvent(atMs: Long, owner: Owner, what: String): TimelineEvent =
        TimelineEvent(atMs, owner, redact(what).take(160))

    /** Replay: samay ke kram me, capped. */
    fun replay(events: List<TimelineEvent>, cap: Int = 200): List<TimelineEvent> =
        events.sortedBy { it.atMs }.takeLast(cap.coerceIn(1, 1000))

    // ---------- storage (phone par hi) ----------

    private const val PREFS = "jarvis_creator_mcp"

    fun loadSettings(context: Context): McpSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return McpSettings(
            enabled = p.getBoolean("mcp_enabled", false),
            localOnly = p.getBoolean("mcp_local_only", true),
            port = p.getInt("mcp_port", 18765)
        ).normalized()
    }

    fun saveSettings(context: Context, settings: McpSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("mcp_enabled", settings.enabled)
            .putBoolean("mcp_local_only", true)
            .putInt("mcp_port", settings.normalized().port)
            .apply()
    }

    /** Token ka hash hi store hota hai, token khud nahi. */
    fun saveTokenHash(context: Context, token: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("mcp_token_hash", hashToken(token)).apply()
    }

    fun loadTokenHash(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("mcp_token_hash", null)

    fun loadPatterns(context: Context): List<PatternAggregate> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("patterns", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PatternAggregate(
                o.optString("key"), o.optInt("count"), o.optLong("last")
            )
        }.filter { it.actionKey.isNotEmpty() }
    }

    fun notePattern(context: Context, actionKey: String, nowMs: Long) {
        val key = actionKey.trim().take(80)
        if (key.isEmpty()) return
        val list = loadPatterns(context).toMutableList()
        val idx = list.indexOfFirst { it.actionKey == key }
        if (idx >= 0) {
            list[idx] = list[idx].copy(count = list[idx].count + 1, lastAtMs = nowMs)
        } else {
            list.add(PatternAggregate(key, 1, nowMs))
        }
        val arr = JSONArray()
        list.takeLast(100).forEach {
            arr.put(
                JSONObject().put("key", it.actionKey)
                    .put("count", it.count).put("last", it.lastAtMs)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("patterns", arr.toString()).apply()
    }

    fun loadDismissed(context: Context): Map<String, Long> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("dismissed", "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return obj.keys().asSequence().associateWith { obj.optLong(it) }
    }

    fun dismissProposal(context: Context, actionKey: String, nowMs: Long) {
        val map = loadDismissed(context).toMutableMap()
        map[actionKey] = nowMs
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("dismissed", obj.toString()).apply()
    }

    fun loadTimeline(context: Context): List<TimelineEvent> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("timeline", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val owner = runCatching {
                Owner.valueOf(o.optString("owner"))
            }.getOrDefault(Owner.JARVIS)
            TimelineEvent(o.optLong("at"), owner, o.optString("what"))
        }
    }

    fun addTimeline(context: Context, event: TimelineEvent) {
        val list = replay(loadTimeline(context) + event)
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("at", it.atMs)
                    .put("owner", it.owner.name).put("what", it.what)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("timeline", arr.toString()).apply()
    }
}
