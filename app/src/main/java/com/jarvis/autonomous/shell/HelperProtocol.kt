package com.jarvis.autonomous.shell

import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 1.65.0-PRO (vc 130) — Mika §5.1: the helper IPC protocol.
 *
 * The app talks to the shell-UID helper over a length-prefixed
 * JSON protocol on a local socket. The op set is an ALLOWLIST,
 * not a free shell: any op outside it is refused. The model
 * NEVER issues raw shell strings; the helper never receives
 * API keys, credentials, or chat text.
 *
 * Framing: 4-byte big-endian length + UTF-8 JSON. Max message
 * 4 MiB (Mika's bound). Pure framing + validation — the socket
 * itself lives in HelperProcess.
 *
 * Pure Kotlin (org.json only) — unit-tested with fake sockets.
 */
object HelperProtocol {

    /** Max IPC message (Mika's 4 MiB bound). */
    const val MAX_MESSAGE_BYTES = 4 * 1024 * 1024

    /** The allowlisted ops (§5.1.4). Anything else is refused. */
    val ALLOWED_OPS: Set<String> = setOf(
        "create_display",
        "destroy_display",
        "launch_on_display",
        "dump_tree",
        "screenshot",
        "input_tap",
        "input_swipe",
        "input_text",
        "input_key",
        "grant_watchdog",
        "set_wireless_debugging",
        "ping",
        "status"
    )

    /** The ops that move input or launch apps (never allowed from an untrusted caller). */
    val INPUT_OPS: Set<String> = setOf(
        "launch_on_display", "input_tap", "input_swipe", "input_text", "input_key"
    )

    data class Request(val op: String, val params: JSONObject = JSONObject()) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("op", op)
            put("params", params)
        }
    }

    data class Response(val ok: Boolean, val data: JSONObject = JSONObject(), val error: String = "") {
        fun toJson(): JSONObject = JSONObject().apply {
            put("ok", ok)
            put("data", data)
            put("error", error)
        }
    }

    /** Encode a message: 4-byte big-endian length + UTF-8 JSON. */
    fun encode(obj: JSONObject): ByteArray {
        val bytes = obj.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_MESSAGE_BYTES) { "IPC message too large: ${bytes.size} bytes" }
        val out = ByteArrayOutputStream(4 + bytes.size)
        out.write((bytes.size ushr 24) and 0xFF)
        out.write((bytes.size ushr 16) and 0xFF)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
        return out.toByteArray()
    }

    /** Decode one length-prefixed message from [readFully] (which reads exactly n bytes or throws). */
    fun decode(readFully: (Int) -> ByteArray): JSONObject {
        val lenBytes = readFully(4)
        val len = ((lenBytes[0].toInt() and 0xFF) shl 24) or
            ((lenBytes[1].toInt() and 0xFF) shl 16) or
            ((lenBytes[2].toInt() and 0xFF) shl 8) or
            (lenBytes[3].toInt() and 0xFF)
        require(len in 1..MAX_MESSAGE_BYTES) { "IPC length out of range: $len" }
        val bytes = readFully(len)
        return JSONObject(String(bytes, Charsets.UTF_8))
    }

    /** Validate an incoming request: allowlisted op + no forbidden params. */
    fun validateRequest(obj: JSONObject): Request? {
        val op = obj.optString("op", "")
        if (op !in ALLOWED_OPS) return null
        val params = obj.optJSONObject("params") ?: JSONObject()
        // The helper never receives keys, credentials, or chat text — refuse any param that smells like one.
        val raw = params.toString().lowercase()
        val forbidden = listOf("api_key", "apikey", "password", "secret", "token", "chat_text", "credential")
        for (key in forbidden) {
            if (raw.contains("\"$key\"")) return null
        }
        // No raw shell strings, ever.
        if (params.has("shell") || params.has("command") || params.has("exec")) return null
        return Request(op, params)
    }

    /** Validate an outgoing response (the helper's side). */
    fun validateResponse(obj: JSONObject): Response? {
        if (!obj.has("ok")) return null
        val ok = obj.optBoolean("ok", false)
        val data = obj.optJSONObject("data") ?: JSONObject()
        val error = obj.optString("error", "")
        return Response(ok, data, error)
    }
}
