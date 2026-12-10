package com.jarvis.autonomous.browser

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1.51.0 (P1-1/P1-2/P1-3) — credential-vault + auto-login policy.
 * Pure Kotlin, zero Android imports — unit-tested in the local JVM
 * harness (CredentialVaultPolicyTest / AutoLoginDriverTest).
 *
 * SL-15 (LIVE_3D_PLAN Part 4): the user explicitly ordered
 * credential storage, which OVERRIDES the old "Never store or
 * repeat a password" line in the browser-driving skill manifest
 * (work/skills-full-draft/browser-driving/SKILL.md:23) — for
 * STORAGE only. The "never repeat" half stays: a credential value
 * is never spoken, never logged, never put in diagnostics, never
 * synced to the hub, never shown in any UI. The vault is encrypted
 * on-device (EncryptedSharedPreferences, the LicenceKeyStore
 * pattern), per-site, user-deletable. See [CredentialVault].
 *
 * This file holds ONLY the testable decisions. The Android halves
 * are [CredentialVault] (encrypted store), [BrowserLoginCapture]
 * (the save offer) and [AutoLoginRunner] (the WebView driver).
 * Nothing in this file ever sees a live credential value except
 * [buildFillScript] / [serializeRecord], which build strings —
 * neither logs anything, and callers must never log their results.
 */
object CredentialVaultPolicy {

    /** EncryptedSharedPreferences file (see CredentialVault). */
    const val VAULT_FILE = "jarvis_credential_vault"

    /** Key prefix inside the vault file; the host is not a secret. */
    const val KEY_PREFIX = "site:"

    /** Sanity cap on saved sites — a vault is not a password manager. */
    const val MAX_SITES = 100

    /** Where an auto-login may run for a host. */
    enum class LoginRoute {
        /** Non-Google site — the WebView fill+submit driver. */
        WEBVIEW,
        /** Gmail / Drive / Calendar — the hub OAuth path already
         *  exists (GoogleClient GMAIL_READ / driveRead); no WebView
         *  login is attempted for these. */
        HUB_OAUTH,
        /** Any other Google host (accounts.google.com, google.com,
         *  youtube.com, …) — no auto-login in v1. The WebView
         *  sign-in path is Google-policy-blocked (K4; G1 FAILED on
         *  vc 99, retest on vc 100 still owed) and the hub has no
         *  scope for these services. Honest limit, not a silent
         *  skip: the driver reports it. */
        GOOGLE_BLOCKED
    }

    /** What the fill script reported (status codes only, never values). */
    enum class FillResult {
        /** form.submit() / requestSubmit() ran. */
        SUBMITTED,
        /** No form — a submit button was clicked instead. */
        CLICKED,
        /** No username or no password field on the page. */
        NOFORM,
        /** Fields filled, but neither a form nor a submit button. */
        NOFILL,
        /** The script itself threw. */
        ERROR,
        /** Anything else (empty / unparseable eval result). */
        UNKNOWN
    }

    /** What the landing probe found (presence flags only, never content). */
    enum class LoginBlocker { NONE, OTP, CAPTCHA }

    /**
     * One saved login. Values exist in memory only while the
     * driver/save flow holds the record. [toString] deliberately
     * shows the host ONLY — a data-class toString would print the
     * username and password into any log that prints the record.
     */
    data class VaultRecord(
        val host: String,
        val username: String,
        val password: String,
        val savedAtMs: Long,
        val lastUsedAtMs: Long,
        val autoLogin: Boolean
    ) {
        override fun toString(): String = "VaultRecord(host=$host)"
    }

    /** List-row view: host + dates + flag. No credential values. */
    data class SavedSiteInfo(
        val host: String,
        val savedAtMs: Long,
        val lastUsedAtMs: Long,
        val autoLogin: Boolean
    )

    /** Presence flags from the landing probe — booleans, never content. */
    data class ProbeFlags(
        val otp: Boolean,
        val captcha: Boolean,
        val hasText: Boolean,
        val error: Boolean
    )

    /**
     * Normalises a URL or bare host to a vault host: lowercase,
     * leading "www." stripped, trailing dot stripped, port dropped
     * (the host is the identity, not the port). Null when the input
     * has no usable host. Accepts IPs and localhost (dev sites).
     */
    fun normalizeHost(rawUrlOrHost: String?): String? {
        val raw = rawUrlOrHost?.trim().orEmpty()
        if (raw.isEmpty() || raw.contains(' ') || raw.contains('\t')) return null
        val withScheme = if (raw.contains("://")) raw else "https://$raw"
        val host = runCatching { java.net.URI(withScheme).host }
            .getOrNull()?.lowercase()?.trim().orEmpty()
        if (host.isEmpty()) return null
        val stripped = host.removePrefix("www.").trimEnd('.')
        return stripped.takeIf { it.isNotEmpty() }
    }

    /** Storage key for a host. The host itself is not a secret. */
    fun siteKey(host: String): String = KEY_PREFIX + host

    /** True for any Google host (google.com / google.co.in / gmail.com). */
    fun isGoogleHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim().orEmpty()
        if (h.isEmpty()) return false
        return h == "google.com" || h.endsWith(".google.com") ||
            h == "google.co.in" || h.endsWith(".google.co.in") ||
            h == "gmail.com" || h.endsWith(".gmail.com") ||
            h == "youtube.com" || h.endsWith(".youtube.com")
    }

    /**
     * Which auto-login path a host uses. Gmail / Drive / Calendar
     * go through the hub OAuth that already exists; every other
     * Google host is blocked in v1 (see [LoginRoute.GOOGLE_BLOCKED]);
     * everything else uses the WebView driver.
     */
    fun routeForHost(host: String?): LoginRoute {
        val h = normalizeHost(host) ?: return LoginRoute.WEBVIEW
        return when (h) {
            "mail.google.com", "gmail.com", "drive.google.com",
            "calendar.google.com" -> LoginRoute.HUB_OAUTH
            else -> if (isGoogleHost(h)) LoginRoute.GOOGLE_BLOCKED
            else LoginRoute.WEBVIEW
        }
    }

    /** Path segments that mark an OTP / verification / reset page. */
    private val SENSITIVE_SEGMENTS = setOf(
        "otp", "verify", "verification", "2fa", "two-factor", "totp",
        "challenge", "reset", "reset-password", "forgot",
        "forgot-password", "password-reset",
        "confirm-code", "enter-code"
    )

    /**
     * True when the URL's path is an OTP / verification / reset
     * page. The vault never captures on these pages and the driver
     * never fills on them (SL-3: OTP stays human-only).
     */
    fun isSensitivePath(rawUrl: String?): Boolean {
        val path = runCatching { java.net.URI(rawUrl?.trim() ?: "").path }
            .getOrNull()?.lowercase().orEmpty()
        if (path.isEmpty()) return false
        val segments = path.split('/').filter { it.isNotBlank() }
        return segments.any { it in SENSITIVE_SEGMENTS }
    }

    /**
     * P1-2 offer gate (the F5c hook in BrowserScreen): offer to
     * save ONLY when a login just landed (left a login path for a
     * non-login page) with a live session, the site is not already
     * saved, it was not already offered this session, the route is
     * the WebView driver (Google hosts never get an offer — the
     * vault cannot log into them), and neither URL is a
     * sensitive (OTP/reset) page.
     */
    fun shouldOfferSave(
        loginUrl: String?,
        landedUrl: String?,
        hasSession: Boolean,
        alreadySaved: Boolean,
        offeredThisSession: Boolean
    ): Boolean {
        if (!hasSession || alreadySaved || offeredThisSession) return false
        if (loginUrl.isNullOrBlank() || landedUrl.isNullOrBlank()) return false
        if (!BrowserSignInPolicy.isLoginPath(loginUrl)) return false
        if (BrowserSignInPolicy.isLoginPath(landedUrl)) return false
        if (isSensitivePath(loginUrl) || isSensitivePath(landedUrl)) return false
        val host = normalizeHost(landedUrl) ?: return false
        return routeForHost(host) == LoginRoute.WEBVIEW
    }

    /**
     * Escapes a value for embedding as a JSON string literal
     * (without the surrounding quotes). Backslash, quote, control
     * characters and U+2028/U+2029 are escaped; everything else
     * passes through unchanged, so any password round-trips.
     */
    fun escapeJsString(value: String): String {
        val out = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\u2028' -> out.append("\\u2028")
                '\u2029' -> out.append("\\u2029")
                else -> {
                    if (ch.code < 0x20) out.append("\\u%04x".format(ch.code))
                    else out.append(ch)
                }
            }
        }
        return out.toString()
    }

    /**
     * The fill+submit script. The username/password travel ONLY
     * inside this string, as JSON-escaped literals, straight into
     * the page's own form fields via the native value setter (so
     * React-controlled inputs see the change) + input/change
     * events. Returns a status code only ('SUBMITTED' / 'CLICKED'
     * / 'NOFORM' / 'NOFILL' / 'ERR') — never a value. Callers
     * MUST NEVER log this string (it contains the password).
     */
    fun buildFillScript(username: String, password: String): String {
        val userJson = "\"" + escapeJsString(username) + "\""
        val passJson = "\"" + escapeJsString(password) + "\""
        return "(function(){try{" +
            "function pickUser(){var s=['input[type=\"email\"]','input[name*=\"user\" i]','input[name*=\"email\" i]','input[name*=\"login\" i]','input[type=\"tel\"]','input[type=\"text\"]'];" +
            "for(var i=0;i<s.length;i++){try{var el=document.querySelector(s[i]);if(el)return el;}catch(e){}}return null;}" +
            "var u=pickUser();" +
            "var p=document.querySelector('input[type=\"password\"]');" +
            "if(!u||!p)return 'NOFORM';" +
            "var setter=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;" +
            "setter.call(u,$userJson);u.dispatchEvent(new Event('input',{bubbles:true}));u.dispatchEvent(new Event('change',{bubbles:true}));" +
            "setter.call(p,$passJson);p.dispatchEvent(new Event('input',{bubbles:true}));p.dispatchEvent(new Event('change',{bubbles:true}));" +
            "var f=p.form;" +
            "if(f){try{if(f.requestSubmit){f.requestSubmit();}else{f.submit();}}catch(e){try{f.submit();}catch(e2){return 'NOFILL';}}return 'SUBMITTED';}" +
            "var b=document.querySelector('button[type=\"submit\"],input[type=\"submit\"]');" +
            "if(b){b.click();return 'CLICKED';}" +
            "return 'NOFILL';}catch(e){return 'ERR';}})()"
    }

    /** Decodes one evaluateJavascript result into a [FillResult]. */
    fun parseFillResult(raw: String?): FillResult {
        val value = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
        return when (value) {
            "SUBMITTED" -> FillResult.SUBMITTED
            "CLICKED" -> FillResult.CLICKED
            "NOFORM" -> FillResult.NOFORM
            "NOFILL" -> FillResult.NOFILL
            "ERR" -> FillResult.ERROR
            else -> FillResult.UNKNOWN
        }
    }

    /**
     * Landing probe: presence flags ONLY — whether an OTP field is
     * in the DOM, whether a captcha marker is in the DOM, whether
     * the page has any visible text. No page content, no field
     * value, no URL ever leaves the page except these three flags.
     * Returns 'OTP|CAPTCHA|TEXT', 'NONE|NONE|NOTEXT', or 'ERR'.
     */
    const val PROBE_JS: String =
        "(function(){try{var d=document;" +
            "function q(s){try{return !!d.querySelector(s)}catch(e){return false}}" +
            "var otp=q('input[autocomplete=\"one-time-code\"],input[name*=\"otp\" i],input[id*=\"otp\" i],input[name*=\"verification\" i],input[inputmode=\"numeric\"][maxlength=\"6\"]');" +
            "var cap=q('iframe[src*=\"challenges.cloudflare.com\"],[class*=\"cf-turnstile\"],iframe[src*=\"recaptcha\"],.g-recaptcha,iframe[src*=\"hcaptcha\"],.h-captcha,img[src*=\"captcha\"],input[name*=\"captcha\" i],[data-sitekey]');" +
            "var txt=(d.documentElement.innerText||'').length>0;" +
            "return (otp?'OTP':'NONE')+'|'+(cap?'CAPTCHA':'NONE')+'|'+(txt?'TEXT':'NOTEXT');" +
            "}catch(e){return 'ERR';}})()"

    /** Parses a [PROBE_JS] result into presence flags. */
    fun parseProbeResult(raw: String?): ProbeFlags {
        val value = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
        if (value == "ERR" || value.isEmpty()) {
            return ProbeFlags(otp = false, captcha = false, hasText = false, error = true)
        }
        val parts = value.split("|")
        if (parts.size != 3) {
            return ProbeFlags(otp = false, captcha = false, hasText = false, error = true)
        }
        return ProbeFlags(
            otp = parts[0] == "OTP",
            captcha = parts[1] == "CAPTCHA",
            hasText = parts[2] == "TEXT",
            error = false
        )
    }

    /** Which blocker (if any) the probe found. OTP wins over captcha. */
    fun blockerOf(probe: ProbeFlags): LoginBlocker = when {
        probe.error -> LoginBlocker.NONE
        probe.otp -> LoginBlocker.OTP
        probe.captcha -> LoginBlocker.CAPTCHA
        else -> LoginBlocker.NONE
    }

    // -- Record serialisation (hand-rolled JSON; no org.json dep) ------
    // The vault stores one JSON string per host. The escaper and the
    // parser are inverses — any username/password round-trips,
    // including quotes, backslashes, newlines and unicode.

    /** Serialises a record for storage. Never log the result. */
    fun serializeRecord(record: VaultRecord): String {
        val auto = if (record.autoLogin) 1 else 0
        return "{\"u\":\"" + escapeJsString(record.username) + "\"," +
            "\"p\":\"" + escapeJsString(record.password) + "\"," +
            "\"s\":" + record.savedAtMs + "," +
            "\"l\":" + record.lastUsedAtMs + "," +
            "\"a\":" + auto + "}"
    }

    /** Parses a stored record. Null when the JSON is corrupt. */
    fun parseRecord(host: String, json: String?): VaultRecord? {
        if (json.isNullOrBlank()) return null
        val username = extractJsonString(json, "u") ?: return null
        val password = extractJsonString(json, "p") ?: return null
        val savedAt = extractJsonLong(json, "s") ?: return null
        val lastUsed = extractJsonLong(json, "l") ?: return null
        val auto = extractJsonLong(json, "a") ?: return null
        if (username.isEmpty() || password.isEmpty()) return null
        return VaultRecord(
            host = host,
            username = username,
            password = password,
            savedAtMs = savedAt,
            lastUsedAtMs = lastUsed,
            autoLogin = auto != 0L
        )
    }

    /** Extracts a JSON string field, honouring backslash escapes. */
    fun extractJsonString(json: String, key: String): String? {
        val marker = "\"$key\":\""
        val start = json.indexOf(marker)
        if (start < 0) return null
        var i = start + marker.length
        val out = StringBuilder()
        while (i < json.length) {
            val ch = json[i]
            if (ch == '"') return out.toString()
            if (ch == '\\' && i + 1 < json.length) {
                val esc = json[i + 1]
                when (esc) {
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    '/' -> out.append('/')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'u' -> {
                        if (i + 5 < json.length) {
                            val hex = json.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16) ?: return null
                            out.append(code.toChar())
                            i += 4
                        } else return null
                    }
                    else -> return null
                }
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return null
    }

    /** Extracts a JSON integer field. Null when absent / malformed. */
    fun extractJsonLong(json: String, key: String): Long? {
        val marker = "\"$key\":"
        val start = json.indexOf(marker)
        if (start < 0) return null
        var i = start + marker.length
        while (i < json.length && json[i] == ' ') i++
        var j = i
        if (j < json.length && json[j] == '-') j++
        while (j < json.length && json[j].isDigit()) j++
        if (j == i) return null
        return json.substring(i, j).toLongOrNull()
    }

    /** Display line for a saved site: host + date only, never values. */
    fun describeSite(info: SavedSiteInfo): String {
        val date = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(info.savedAtMs))
        }.getOrDefault("?")
        return "${info.host} — saved $date"
    }
}
