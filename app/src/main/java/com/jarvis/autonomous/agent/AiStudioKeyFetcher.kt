package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 2.0.5-PRO (vc170) — signin ke BAAD Google AI Studio se API key
 * khud ban ke set. Guardrail pakka:
 * - Signin/OTP/captcha user khud karega (Brain login button); ye
 *   code password kabhi nahi bharta, captcha kabhi solve nahi karta.
 * - Key sirf phone par: browser job ka id khaali hai (extract disk
 *   par save nahi hota), key log/chat/hub me kabhi nahi jati,
 *   result line me key kabhi nahi aati.
 * - Guest API key asal me banti hi nahi (account bina) — saaf sach,
 *   jhootha daava kabhi nahi. Atke to AI Mode guest helper (selfHelp)
 *   salah dega, allowlist click sirf Create/Get API key.
 * - Fail par saaf wajah + haath se key daalne ka rasta hamesha.
 */
class AiStudioKeyFetcher(
    private val context: Context,
    private val prefs: JarvisPreferences
) {
    sealed interface Result {
        data class Saved(val line: String) : Result
        data class Failed(val line: String) : Result
    }

    // 2.2.0: apni login lane (wahi session jisme signin hua) —
    // alag browser me key page khulta to signin nahi milta tha.
    private suspend fun runProbe(clickText: String?): String {
        val wv = OwnLaneEngine.lane("aistudio", "login")
            ?: return "SIGNIN:lane-nahi"
        OwnLaneEngine.loadAndWait(wv, AiStudioKeyPolicy.APIKEY_URL, 3500)
        if (clickText != null) {
            OwnLaneEngine.eval(wv, """
                (function(){var els=[...document.querySelectorAll('button,a')];
                for(var e of els){if((e.innerText||'').trim().toLowerCase()===
                  ${org.json.JSONObject.quote(clickText.lowercase())}){
                  e.click();return 'ok';}}return 'no';})()
            """.trimIndent())
            delay(3500)
        }
        val code = """
            (function(){
              var vals=[];
              document.querySelectorAll('input,textarea').forEach(function(e){ if(e.value) vals.push(e.value); });
              var hay = vals.join(' ') + ' ' + (document.body ? document.body.innerText : '');
              var m = hay.match(/(AIza[0-9A-Za-z_\-]{30,}|AQ\.[0-9A-Za-z_\-]{20,})/);
              if (m) return 'KEY:' + m[1];
              var t = hay.toLowerCase();
              var signin = location.href.indexOf('accounts.google.com') >= 0 ||
                t.indexOf('sign in to continue') >= 0 ||
                (t.indexOf('sign in') >= 0 && t.indexOf('create api key') < 0);
              if (signin) return 'SIGNIN:' + location.href;
              if (t.indexOf('create api key') >= 0) return 'CREATE:Create API key';
              if (t.indexOf('get api key') >= 0) return 'CREATE:Get API key';
              if (t.indexOf('create key') >= 0) return 'CREATE:Create key';
              return 'UNKNOWN:' + location.href;
            })()
        """.trimIndent()
        val raw = OwnLaneEngine.eval(wv, code)
        return runCatching {
            org.json.JSONObject("{\"v\":$raw}").optString("v", "")
        }.getOrDefault("")
    }

    /** Key asal hai ya nahi — sirf HTTP status, key kahin likhi nahi jati. */
    private suspend fun verifyKey(key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
            val body = JSONObject().put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "hi")))
            )).toString().toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/" +
                    AiProvider.GEMINI.defaultModel + ":generateContent")
                .addHeader("x-goog-api-key", key)
                .post(body)
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private suspend fun saveVerified(key: String): Result {
        if (!verifyKey(key)) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                "key mili par Google ne use kabul nahi kiya (verify fail), isliye save nahi ki."
            ))
        }
        prefs.byokProvider = AiProvider.GEMINI
        prefs.apiKey = key
        if (prefs.provider != AiProvider.BRAIN) prefs.provider = AiProvider.GEMINI
        JarvisStateRepository.addDiagnostic(
            "brain", "AISTUDIO_KEY_SET", "AI Studio key set ho gayi (value log me nahi)"
        )
        return Result.Saved(AiStudioKeyPolicy.successLine())
    }

    /** 2.3.1: purani key pehle verify — sahi ho to wahi rakho
     *  (line sach: purani verify), galat ho to nayi banao. */
    suspend fun verifyExistingOrFetch(): Pair<Result, Boolean> {
        val existing = prefs.apiKey
        if (existing.isNotBlank() && verifyKey(existing)) {
            return Result.Saved(
                "Pehle wali API key check karke sahi mili bhai.") to false
        }
        return fetchAndSave() to true
    }

    suspend fun fetchAndSave(): Result {
        return try {
            var state = runProbe(null)
            if (state.startsWith("SIGNIN:")) {
                return Result.Failed(AiStudioKeyPolicy.signInNeededLine())
            }
            if (state.startsWith("KEY:")) {
                val key = AiStudioKeyPolicy.extractKey(state.removePrefix("KEY:"))
                    ?: return Result.Failed(AiStudioKeyPolicy.failLine("key aadhi mili."))
                return saveVerified(key)
            }
            if (state.startsWith("CREATE:")) {
                state = runProbe(state.removePrefix("CREATE:").trim())
            } else {
                // Atka: Brain guest helper se salah, allowlist click hi chalega.
                val help = JarvisBrain.adapter(prefs).selfHelp(
                    "Google AI Studio API key page par naya API key banane ke liye " +
                        "kaun sa button dabau? Sirf CLICK: <button naam> bolo."
                )
                val suggested = (help as? BrainOutcome.Success)?.text.orEmpty()
                val click = listOf("Create API key", "Get API key", "Create key")
                    .firstOrNull { suggested.contains(it, ignoreCase = true) }
                if (click == null) {
                    return Result.Failed(AiStudioKeyPolicy.failLine(
                        "AI Studio page par Create API key button nahi mila " +
                            "(page badal gaya hoga ya signin aadha hai)."
                    ))
                }
                state = runProbe(click)
            }
            when {
                state.startsWith("KEY:") -> {
                    val key = AiStudioKeyPolicy.extractKey(state.removePrefix("KEY:"))
                        ?: return Result.Failed(AiStudioKeyPolicy.failLine("key aadhi mili."))
                    saveVerified(key)
                }
                state.startsWith("SIGNIN:") ->
                    Result.Failed(AiStudioKeyPolicy.signInNeededLine())
                else -> Result.Failed(AiStudioKeyPolicy.failLine(
                    "button dabane ke baad bhi key page par nahi dikhi " +
                        "(project chunna ya shartein manna baki ho sakta hai — " +
                        "Browser tab me AI Studio khol kar wo kadam khud pura karo)."
                ))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val msg = (e.message ?: "").lowercase()
            when {
                msg.contains("captcha") -> Result.Failed(AiStudioKeyPolicy.failLine(
                    "page par captcha aaya — wo tum khud solve karoge, automation nahi karega."
                ))
                msg.contains("assert_text") || msg.contains("click_text") ->
                    Result.Failed(AiStudioKeyPolicy.failLine(
                        "AI Studio page ummeed jaisa nahi khula (signin ya page badla hoga)."
                    ))
                else -> Result.Failed(AiStudioKeyPolicy.failLine(
                    "browser kaam ruk gaya (${(e.message ?: "unknown").take(120)})."
                ))
            }
        }
    }

    /** Guest helper key: sach saaf — guest se key banti hi nahi. */
    fun guestKeyAttempt(): Result = Result.Failed(AiStudioKeyPolicy.guestKeySachLine())
}
