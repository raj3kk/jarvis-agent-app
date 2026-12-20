package com.jarvis.autonomous.live

import android.app.Activity
import android.content.IntentSender
import androidx.activity.result.ActivityResult
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 2.3.6 L1: Google Authorization API se on-device access token.
 * requestOfflineAccess NAHI — koi client secret APK me nahi, koi
 * refresh token store nahi, hub beech me nahi. Android OAuth
 * client ki pehchan package + signing SHA-1 se hoti hai (GCP me
 * user banayega). Token kabhi log/show nahi.
 */
class YouTubeAuthSession {
    private var resolutionDeferred = CompletableDeferred<ActivityResult>()

    fun completeResolution(result: ActivityResult) {
        if (!resolutionDeferred.isCompleted) resolutionDeferred.complete(result)
    }

    sealed class Result {
        data class Ok(val scopes: Set<String>) : Result()
        data class Fail(val sach: String) : Result()
    }

    /** Consent UI chahiye to [launchResolution] chalega. */
    suspend fun authorize(
        activity: Activity,
        scopes: List<String>,
        launchResolution: (IntentSender) -> Unit,
    ): Result {
        // Har authorize naya deferred: Kadam A ke baad Kadam B /
        // cancel ke baad retry purana result na uthaye (checker A).
        resolutionDeferred = CompletableDeferred()
        val client = Identity.getAuthorizationClient(activity)
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(scopes.map { Scope(it) })
            .build()
        val first = try {
            client.authorize(request).await()
        } catch (e: ApiException) {
            return Result.Fail(failSach(e))
        }
        first.accessToken?.takeIf { it.isNotBlank() }?.let { token ->
            save(activity, token, first.grantedScopes.toSet())
            return Result.Ok(first.grantedScopes.toSet())
        }
        val pending = first.pendingIntent
        if (!first.hasResolution() || pending == null) {
            return Result.Fail(
                "Google se YouTube access nahi mila — GCP me YouTube Data API v3 enable + " +
                    "Android OAuth client (package + SHA-1) + test user check karo."
            )
        }
        launchResolution(pending.intentSender)
        val ar = withTimeoutOrNull(120_000L) { resolutionDeferred.await() }
            ?: return Result.Fail("Consent ka jawab nahi aaya — dobara koshish karo.")
        val data = ar.data
        if (ar.resultCode != Activity.RESULT_OK || data == null) {
            return Result.Fail("YouTube connect cancel ho gaya — koi access nahi diya gaya.")
        }
        val resolved = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (e: ApiException) {
            return Result.Fail(failSach(e))
        }
        val token = resolved.accessToken?.takeIf { it.isNotBlank() }
            ?: return Result.Fail("Google se token nahi mila — GCP setup kadam dobara check karo.")
        save(activity, token, resolved.grantedScopes.toSet())
        return Result.Ok(resolved.grantedScopes.toSet())
    }

    /** Beech-live silent refresh: resolution aaye to fail-sach,
     * UI kabhi nahi khulegi. Grant pehle se ho to naya token. */
    suspend fun silentRefresh(activity: Activity, scopes: List<String>): Boolean {
        val client = Identity.getAuthorizationClient(activity)
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(scopes.map { Scope(it) }).build()
        val result = runCatching { client.authorize(request).await() }.getOrNull()
            ?: return false
        val token = result.accessToken?.takeIf { it.isNotBlank() } ?: return false
        save(activity, token, result.grantedScopes.toSet())
        return true
    }

    private fun save(activity: Activity, token: String, scopes: Set<String>) {
        val email = YouTubeTokenStore.meta(activity).email
        YouTubeTokenStore.put(
            activity, token,
            System.currentTimeMillis() + YouTubeOAuthPolicy.TOKEN_LIFE_MS,
            scopes, email,
        )
        LiveChatCoordinator.wireTokenProvider(activity.applicationContext)
    }

    private fun failSach(e: ApiException): String =
        "Google connect fail (${e.statusCode}) — GCP me API enable + Android client + " +
            "test user check karo. Stream key wala live phir bhi chalega."
}
