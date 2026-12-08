package com.jarvis.autonomous.data

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.IntentSender
import androidx.activity.result.ActivityResult
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.jarvis.autonomous.browser.GoogleNativeSignInPolicy
import com.jarvis.autonomous.browser.GoogleNativeSignInPolicy.NativeSignInFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Native Google Sign-In (1.36.4) — the compliant in-app sign-in.
 *
 * Google blocks OAuth in an embedded WebView (disallowed_useragent).
 * WhopClip defeats that check by stripping "; wv" from the
 * User-Agent — Jarvis does NOT replicate that. This flow uses
 * Google's own APIs, entirely inside the app: Chrome never opens,
 * no WebView is involved.
 *
 * Steps (see BUILD_NOTES §3):
 *  1. Credential Manager `GetSignInWithGoogleOption` (serverClientId
 *     = the hub's Web client ID, parsed from the consent URL) —
 *     native account sheet, returns a Google ID token. The token is
 *     DISPLAY-ONLY: its email is shown in the card; the token value
 *     is never sent to the hub, never stored, never logged. The hub
 *     verifies identity via userinfo with the exchanged access token
 *     (same as the web flow), so no nonce is needed here.
 *  2. Authorization API `requestOfflineAccess(serverClientId, true)`
 *     with the hub's 6 scopes — returns a single-use server auth
 *     code. `forceCodeForRefreshToken = true`: Google only returns a
 *     refresh token on the first grant unless forced, and the hub's
 *     exchange throws `google_no_refresh_token` without one — a
 *     re-connect after Disconnect would otherwise silently yield no
 *     refresh token (same reason the web flow uses prompt=consent).
 *     The account from step 1 is passed via `setAccount`, so the
 *     user picks the account once, not twice. If the consent UI is
 *     needed, the result carries a PendingIntent — the caller
 *     launches it via `launchResolution` and the card's
 *     ActivityResultLauncher completes this session with the result.
 *  3. `GoogleClient.postNativeCode` POSTs the code to the hub, which
 *     exchanges it (no `redirect_uri` — Android-issued codes) and
 *     stores the tokens. The app never holds Google tokens.
 *
 * One [GoogleNativeSignInSession] per attempt: the card creates it,
 * keeps it where the launcher callback can find it, and calls
 * [GoogleNativeSignInSession.run]. Every failure becomes
 * [NativeSignInResult.Failed] with a Hinglish line — never an
 * exception escaping to the UI, never a fake success.
 */
sealed interface NativeSignInResult {
    data class Connected(val email: String) : NativeSignInResult
    data class Failed(val line: String) : NativeSignInResult
}

class GoogleNativeSignInSession {

    companion object {
        /** Consent round-trip: the user gets 2 minutes on the Google
         * consent screen before the attempt reports a timeout. */
        const val RESOLUTION_TIMEOUT_MS = 120_000L
    }

    private val resolutionDeferred = CompletableDeferred<ActivityResult?>()

    /** Called by the card's resolution launcher with its result. */
    fun completeResolution(result: ActivityResult) {
        resolutionDeferred.complete(result)
    }

    /**
     * Runs steps 1–3. May be called from any dispatcher: the
     * UI-presenting steps switch to Main internally, the hub POST
     * runs on IO. `launchResolution` is invoked on Main.
     */
    suspend fun run(
        activity: Activity,
        context: Context,
        serverClientId: String,
        launchResolution: (IntentSender) -> Unit
    ): NativeSignInResult {
        return try {
            val email = withContext(Dispatchers.Main) {
                signInEmail(activity, serverClientId)
            }
            val code = withContext(Dispatchers.Main) {
                requestAuthCode(activity, serverClientId, email, launchResolution)
            }
            when (val posted = GoogleClient.postNativeCode(context, code)) {
                is GoogleClient.NativeCodeResult.Ok ->
                    NativeSignInResult.Connected(posted.email ?: email)
                is GoogleClient.NativeCodeResult.Err ->
                    NativeSignInResult.Failed(posted.message)
            }
        } catch (e: NativeFailure) {
            NativeSignInResult.Failed(
                GoogleNativeSignInPolicy.lineFor(e.failure, e.detail)
            )
        } catch (e: Exception) {
            NativeSignInResult.Failed(
                GoogleNativeSignInPolicy.lineFor(
                    NativeSignInFailure.UNKNOWN, shortDetail(e)
                )
            )
        }
    }

    /** Internal failure carrying the policy enum (+ short detail). */
    private class NativeFailure(
        val failure: NativeSignInFailure,
        val detail: String? = null
    ) : Exception()

    private fun shortDetail(e: Exception): String? =
        e.message?.trim()?.takeIf { it.isNotBlank() }?.take(120)

    /** Step 1 — Credential Manager sign-in; returns the account email. */
    private suspend fun signInEmail(activity: Activity, serverClientId: String): String {
        val manager = CredentialManager.create(activity)
        val option = GetSignInWithGoogleOption.Builder(serverClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val response = try {
            // 1.6.0 has no Activity overload — the Activity is passed
            // as the Context so the account sheet can be shown.
            manager.getCredential(context = activity, request = request)
        } catch (e: NoCredentialException) {
            throw NativeFailure(NativeSignInFailure.NO_ACCOUNT)
        } catch (e: GetCredentialCancellationException) {
            throw NativeFailure(NativeSignInFailure.CANCELLED)
        } catch (e: GetCredentialException) {
            throw NativeFailure(NativeSignInFailure.UNKNOWN, shortDetail(e))
        }
        val credential = response.credential
        // GetSignInWithGoogleOption returns the SIWG subtype; the
        // plain GoogleIdOption returns the other one. Accept both —
        // createFrom parses either Bundle shape.
        if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL &&
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL
        ) {
            throw NativeFailure(
                NativeSignInFailure.UNKNOWN, "Galat credential type mila."
            )
        }
        val idCredential = runCatching {
            GoogleIdTokenCredential.createFrom(credential.data)
        }.getOrNull() ?: throw NativeFailure(
            NativeSignInFailure.UNKNOWN, "Google credential padh nahi paya."
        )
        return idCredential.email?.takeIf { it.isNotBlank() }
            ?: idCredential.id.takeIf { it.isNotBlank() }
            ?: throw NativeFailure(
                NativeSignInFailure.UNKNOWN, "Google account ka email nahi mila."
            )
    }

    /**
     * Step 2 — Authorization API; returns the server auth code.
     * When the consent UI is needed, the PendingIntent is launched
     * via [launchResolution] and the card's launcher result is
     * awaited (with timeout) and resolved with
     * `getAuthorizationResultFromIntent`.
     */
    private suspend fun requestAuthCode(
        activity: Activity,
        serverClientId: String,
        email: String,
        launchResolution: (IntentSender) -> Unit
    ): String {
        val client = Identity.getAuthorizationClient(activity)
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(GoogleNativeSignInPolicy.SCOPES.map { Scope(it) })
            .setAccount(Account(email, "com.google"))
            .requestOfflineAccess(serverClientId, true)
            .build()
        val result = try {
            client.authorize(request).await()
        } catch (e: ApiException) {
            throw NativeFailure(mapApiException(e), shortDetail(e))
        }
        result.serverAuthCode?.takeIf { it.isNotBlank() }?.let { return it }
        val pending = result.pendingIntent
        if (result.hasResolution() && pending != null) {
            launchResolution(pending.intentSender)
            val ar = withTimeoutOrNull(RESOLUTION_TIMEOUT_MS) {
                resolutionDeferred.await()
            } ?: throw NativeFailure(
                NativeSignInFailure.UNKNOWN,
                "Sign-in ka jawab nahi aaya — dobara koshish karo."
            )
            val data = ar.data
            if (ar.resultCode != Activity.RESULT_OK || data == null) {
                throw NativeFailure(NativeSignInFailure.CANCELLED)
            }
            val resolved = try {
                client.getAuthorizationResultFromIntent(data)
            } catch (e: ApiException) {
                throw NativeFailure(mapApiException(e), shortDetail(e))
            }
            return resolved.serverAuthCode?.takeIf { it.isNotBlank() }
                ?: throw NativeFailure(
                    NativeSignInFailure.UNKNOWN, "Google se auth code nahi mila."
                )
        }
        throw NativeFailure(
            NativeSignInFailure.UNKNOWN, "Google se auth code nahi mila."
        )
    }

    private fun mapApiException(e: ApiException): NativeSignInFailure {
        return when (e.statusCode) {
            CommonStatusCodes.CANCELED -> NativeSignInFailure.CANCELLED
            CommonStatusCodes.NETWORK_ERROR -> NativeSignInFailure.NETWORK
            CommonStatusCodes.SIGN_IN_REQUIRED -> NativeSignInFailure.NO_ACCOUNT
            else -> NativeSignInFailure.UNKNOWN
        }
    }
}
