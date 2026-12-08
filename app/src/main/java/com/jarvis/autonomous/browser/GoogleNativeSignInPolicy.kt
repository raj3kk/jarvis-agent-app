package com.jarvis.autonomous.browser

/**
 * Pure policy for native Google Sign-In (1.36.4) — no Android
 * imports, so it runs in the kotlinc+JUnit harness.
 *
 * Why this file exists: Google blocks OAuth in an embedded WebView
 * (disallowed_useragent, since 2021-09-30). WhopClip gets Gmail
 * sign-in working in its WebView by stripping the "; wv" token from
 * the User-Agent (LoginActivity.kt:79, MainActivity.kt:188) — that is
 * detection defeat, and Jarvis does NOT replicate it. The compliant
 * in-app sign-in is Credential Manager (account sheet + ID token)
 * followed by the Authorization API (server auth code for the hub).
 * This file holds the parts of that flow that are pure string logic:
 * the scope list (byte-identical to the hub's GOOGLE_SCOPES,
 * google.ts:51), the Web client ID parser, and the failure → line
 * map. The Android half lives in data/GoogleNativeSignIn.kt.
 */
object GoogleNativeSignInPolicy {

    /**
     * The 6 scopes the hub requests in the web flow (google.ts:51).
     * The Authorization API request asks for exactly these — no
     * more, no less — so a native connect grants the same access a
     * web connect does (Gmail read/send, Drive read + app-created
     * files, Calendar events, email).
     */
    val SCOPES: List<String> = listOf(
        "https://www.googleapis.com/auth/gmail.readonly",
        "https://www.googleapis.com/auth/gmail.send",
        "https://www.googleapis.com/auth/drive.readonly",
        "https://www.googleapis.com/auth/drive.file",
        "https://www.googleapis.com/auth/calendar.events",
        "email"
    )

    /** Every way the native flow can fail, as the UI reports it. */
    enum class NativeSignInFailure {
        /** No Activity to present the Google sheets from. */
        NO_ACTIVITY,
        /** The hub consent URL had no usable client_id param. */
        NO_CLIENT_ID,
        /** No Google account on the phone, or the GCP Android OAuth
         * client is not registered yet (both surface identically). */
        NO_ACCOUNT,
        /** The user cancelled a Google sheet. */
        CANCELLED,
        /** Network failure talking to Google / the hub. */
        NETWORK,
        /** The hub does not have POST /api/google/native-code yet. */
        HUB_PENDING,
        /** The hub answered with a Google-side error. */
        HUB_ERROR,
        /** Anything else (detail, when known, is appended). */
        UNKNOWN
    }

    /**
     * Parse the Web client ID out of the hub consent URL
     * (`GoogleClient.getStartUrl` — `buildAuthUrl`, google.ts puts
     * `client_id` in the query string). Returns null when there is
     * no `client_id` param, it is blank, or it does not look like a
     * Google Web client ID (they always end in
     * `.apps.googleusercontent.com` — a value without the suffix is
     * a truncated or rewritten URL, not a client ID).
     */
    fun webClientIdFromConsentUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (param in query.split('&')) {
            val eq = param.indexOf('=')
            if (eq <= 0) continue
            if (param.substring(0, eq) != "client_id") continue
            val raw = param.substring(eq + 1)
            if (raw.isBlank()) return null
            val decoded = runCatching {
                java.net.URLDecoder.decode(raw, "UTF-8")
            }.getOrNull() ?: raw
            val id = decoded.trim()
            val suffix = ".apps.googleusercontent.com"
            return if (id.endsWith(suffix) && id.length > suffix.length) id else null
        }
        return null
    }

    /**
     * The hub answers `{error: "not_found"}` (HTTP 404) for a route
     * that does not exist yet (hub.ts:403). A `not_found` from
     * `/api/google/native-code` means the hub update is pending —
     * never a user error, never a fake success.
     */
    fun isNativeEndpointMissing(error: String?): Boolean = error == "not_found"

    /** Hinglish line for a failure. `detail` (when known) is short. */
    fun lineFor(failure: NativeSignInFailure, detail: String? = null): String {
        return when (failure) {
            NativeSignInFailure.NO_ACTIVITY ->
                "App activity nahi mili — dobara koshish karo."
            NativeSignInFailure.NO_CLIENT_ID ->
                "Consent URL se client ID nahi mila — hub status check karo."
            NativeSignInFailure.NO_ACCOUNT ->
                "Phone me koi Google account nahi mila (ya GCP Android client setup baaki hai) — phone me Google account add karke dobara koshish karo."
            NativeSignInFailure.CANCELLED ->
                "Sign-in cancel kar diya — kuch connect nahi hua."
            NativeSignInFailure.NETWORK ->
                "Network fail hua — connection check karke dobara koshish karo."
            NativeSignInFailure.HUB_PENDING ->
                "Hub update baaki hai — server par native sign-in endpoint abhi live nahi hua (hub v38). Browser se connect karo."
            NativeSignInFailure.HUB_ERROR ->
                detail?.takeIf { it.isNotBlank() }
                    ?: "Google connect fail hua — dobara koshish karo."
            NativeSignInFailure.UNKNOWN -> {
                val d = detail?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                if (d != null) "Sign-in fail hua — $d" else "Sign-in fail hua — dobara koshish karo."
            }
        }
    }
}
