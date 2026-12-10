package com.jarvis.autonomous.browser

import android.content.Context
import com.jarvis.autonomous.data.CredentialVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 1.51.0 (P1-2) — the login-capture offer bridge.
 *
 * The F5c login detector lives in the background browser engine
 * (BrowserScreen's shared WebViewClient), while the offer dialog
 * lives in the Browser tab composable. This singleton is the
 * bridge between them: a [StateFlow] the composable collects, plus
 * the in-memory "already offered this session" set so a site is
 * offered at most ONCE per app session (a decline is respected
 * until the next session; deleting the site's record re-arms the
 * offer via [clearOffered]).
 *
 * Host names only — never a credential value — pass through here.
 * The offer itself asks the user to type the username/password
 * once into a masked dialog (see CredentialVaultScreen):
 * the app deliberately does NOT scrape password fields out of the
 * page via JS (that would read password values out of every login
 * page into app memory, and post-login the fields are gone
 * anyway — the F5c hook fires AFTER the navigation landed).
 * DOM-scraping capture is a recorded deferred enhancement, not a
 * silent omission; see BUILD_NOTES §P1-2.
 */
object BrowserLoginCapture {

    private val _pendingOfferHost = MutableStateFlow<String?>(null)

    /** The host an offer dialog should show, or null (no offer pending). */
    val pendingOfferHost: StateFlow<String?> = _pendingOfferHost

    /** Hosts already offered this session (in-memory only). */
    private val offeredThisSession = mutableSetOf<String>()

    /**
     * The F5c hook: a login just landed ([loginUrl] was the login
     * page, [landedUrl] is where it landed). Offers to save ONLY
     * when [CredentialVaultPolicy.shouldOfferSave] says so. Returns
     * true when an offer was raised.
     */
    fun offerIfNew(context: Context, loginUrl: String?, landedUrl: String?): Boolean {
        val landedHost = CredentialVaultPolicy.normalizeHost(landedUrl) ?: return false
        val alreadySaved = CredentialVault.has(context, landedHost)
        val offered = synchronized(offeredThisSession) { landedHost in offeredThisSession }
        // The session check is the F5c condition itself (the caller
        // only calls this when the cookie jar has session cookies),
        // so hasSession=true here by construction.
        val shouldOffer = CredentialVaultPolicy.shouldOfferSave(
            loginUrl = loginUrl,
            landedUrl = landedUrl,
            hasSession = true,
            alreadySaved = alreadySaved,
            offeredThisSession = offered
        )
        if (!shouldOffer) return false
        synchronized(offeredThisSession) { offeredThisSession.add(landedHost) }
        _pendingOfferHost.value = landedHost
        return true
    }

    /** Dismisses the pending offer (decline or after save). The host stays offered-this-session. */
    fun dismissOffer() {
        _pendingOfferHost.value = null
    }

    /** Re-arms the offer for a host (called when its record is deleted). */
    fun clearOffered(host: String) {
        val h = CredentialVaultPolicy.normalizeHost(host) ?: return
        synchronized(offeredThisSession) { offeredThisSession.remove(h) }
        if (_pendingOfferHost.value == h) _pendingOfferHost.value = null
    }

    /** Test/support hook: was this host already offered this session? */
    fun wasOffered(host: String): Boolean {
        val h = CredentialVaultPolicy.normalizeHost(host) ?: return false
        return synchronized(offeredThisSession) { h in offeredThisSession }
    }
}
