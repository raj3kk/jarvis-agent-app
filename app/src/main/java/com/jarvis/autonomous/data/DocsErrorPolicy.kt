package com.jarvis.autonomous.data

/**
 * 1.43.0 (HUB-12) — signed docs-routes error mapping (FULL_AUDIT_2026-12-06
 * §4). Pure Kotlin — ZERO Android imports — so this file unit-tests
 * on a plain JVM.
 *
 * The hub already returns a DISTINCT `stale_timestamp` error on the
 * signed docs calls (docs.ts returns `{ok:false,
 * error:"stale_timestamp"}`) — the app must map it instead of showing
 * the raw code. This is app-side ONLY: no hub change, do not fake one.
 * The mapping applies to the signed docs routes only
 * (`/api/docs/extract`, `/api/docs/confirm`); other signed clients
 * hit different auth and are out of scope.
 */
object DocsErrorPolicy {

    /**
     * Plain-words line for a docs error code, or null when the code
     * has no mapping (the caller keeps the existing "fail: <error>"
     * shape).
     */
    fun userLineFor(error: String): String? = when (error) {
        "stale_timestamp" ->
            "Phone ki ghadi galat hai — phone ka time Automatic pe set karo, phir dobara try karo."
        "bad_signature" ->
            "Pairing check karo — phone aur hub ka pairing dobara karo, phir dobara try karo."
        else -> null
    }

    /** `loadExtract` failure line for a hub error code. */
    fun extractErrorLine(error: String): String =
        userLineFor(error) ?: "Extract fail: $error"

    /** `confirmDoc` failure line for a hub error code. */
    fun confirmErrorLine(error: String): String =
        userLineFor(error) ?: "Confirm fail: $error"
}
