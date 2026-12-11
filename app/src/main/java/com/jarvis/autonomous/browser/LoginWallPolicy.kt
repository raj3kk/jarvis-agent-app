package com.jarvis.autonomous.browser

/**
 * Samajhdar P2 — deterministic login-wall detection for the
 * browser-agent sense round.
 *
 * Before this, a login form (email + password) triggered nothing
 * deterministic: the LLM had to notice, and its only moves were
 * need_info (park + ask) or a fill_form with a password it does
 * not have. The vault existed but the agent was never offered it.
 * Now the sense round asks this policy first — beside the OTP
 * gate — and the driver tries the vault auto-login (one attempt
 * per task+host) or parks with a specific ask.
 *
 * A login wall is: a visible password field, OR a login path
 * ([BrowserSignInPolicy.isLoginPath]) with a visible username /
 * email field (the two-step login shape — password comes next).
 * Hidden fields never count (CSRF/session tokens are not a wall).
 * An OTP field is NOT a login wall here — the OTP gate owns it
 * and runs first.
 *
 * Pure Kotlin — zero Android imports — JVM-tested
 * (LoginWallPolicyTest).
 */
object LoginWallPolicy {

    private val USERNAME_HINTS = listOf(
        "email", "username", "user name", "login", "mobile", "phone",
        "e-mail", "mail id", "user id", "userid"
    )

    private fun haystack(field: InventoryField): String =
        (field.label + " " + field.name + " " + field.placeholder +
            " " + field.id + " " + field.type).lowercase()

    /** True when a visible password field is on the page. */
    fun hasPasswordField(inventory: PageInventory): Boolean =
        inventory.forms.any { form ->
            form.fields.any { field ->
                !field.hidden && (
                    field.type.equals("password", ignoreCase = true) ||
                        haystack(field).contains("password")
                    )
            }
        }

    /** True when a visible username/email field is on the page. */
    fun hasUsernameField(inventory: PageInventory): Boolean =
        inventory.forms.any { form ->
            form.fields.any { field ->
                !field.hidden &&
                    field.type.lowercase() in setOf("text", "email", "tel", "") &&
                    USERNAME_HINTS.any { haystack(field).contains(it) }
            }
        }

    /**
     * True when this page is a login wall the vault should try:
     * password field present, or login path + username field.
     * [url] is the page's current URL (inventory.url fallback is
     * the caller's job).
     */
    fun isLoginWall(inventory: PageInventory, url: String): Boolean {
        if (hasPasswordField(inventory)) return true
        return BrowserSignInPolicy.isLoginPath(url) &&
            hasUsernameField(inventory)
    }

    /**
     * The specific park ask when auto-login cannot run. Names the
     * host, offers both real routes (save once in the Browser tab,
     * or tell Jarvis here and it saves to the vault after one
     * confirm) — never a generic "login karo". No values, ever.
     */
    fun parkAskLine(host: String, autoLoginOff: Boolean): String =
        if (autoLoginOff) {
            "$host ka login save hai par auto-login band hai — " +
                "Saved logins me on kar do, ya yahin bolo to main try karun. " +
                "Tab tak kaam yahin ruka hai."
        } else {
            "$host ka login save nahi hai — Browser tab me ek baar " +
                "login karke save kar do, ya yahin username-password bata do, " +
                "main vault me save karke khud login kar lunga. " +
                "Tab tak kaam yahin ruka hai."
        }
}
