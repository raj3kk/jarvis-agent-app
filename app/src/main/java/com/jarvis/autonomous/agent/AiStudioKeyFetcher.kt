package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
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
    // 2.3.2 B10: dialog kadam loop — probe har haalat pehchane
    // (create / naya project / project chunna / shartein / key),
    // click allowlist se hi (KeyDialog232). Page reload sirf
    // pehli baar; dialog ke beech reload kadam mita dega.
    // B12: password field ka value kabhi nahi padha jata.
    private suspend fun probePage(
        clickLabel: String?,
        reload: Boolean
    ): String {
        val wv = OwnLaneEngine.lane("aistudio", "login")
            ?: return "SIGNIN:lane-nahi"
        if (reload) {
            OwnLaneEngine.loadAndWait(wv, AiStudioKeyPolicy.APIKEY_URL, 3500)
        }
        if (clickLabel != null) {
            OwnLaneEngine.eval(wv, """
                (function(){var want=${org.json.JSONObject.quote(clickLabel.lowercase())};
                var els=[...document.querySelectorAll('button,a,[role=button],[role=option],[role=menuitem]')]
                  .filter(function(e){var r=e.getBoundingClientRect();
                    return r.width>0&&r.height>0&&
                      getComputedStyle(e).display!=='none';});
                for(var e of els){var t=(e.innerText||'').trim().toLowerCase();
                  if(t===want || (want.length>=4 && t.indexOf(want)>=0 && t.length<80)){
                  e.click();return 'ok';}}return 'no';})()
            """.trimIndent())
            delay(3000)
        }
        val code = """
            (function(){
              var vals=[];
              document.querySelectorAll('input,textarea').forEach(function(e){
                if(e.type==='password') return;
                if(e.value) vals.push(e.value); });
              var hay = vals.join(' ') + ' ' + (document.body ? document.body.innerText : '');
              var m = hay.match(/(AIza[0-9A-Za-z_\-]{30,}|AQ\.[0-9A-Za-z_\-]{20,})/);
              if (m) return 'KEY:' + m[1];
              var t = hay.toLowerCase();
              var signin = location.href.indexOf('accounts.google.com') >= 0 ||
                t.indexOf('sign in to continue') >= 0 ||
                (t.indexOf('sign in') >= 0 && t.indexOf('create api key') < 0);
              if (signin) return 'SIGNIN:' + location.href;
              var btns=[...document.querySelectorAll('button,a,[role=button]')]
                .map(function(e){return (e.innerText||'').trim();})
                .filter(function(x){return x.length>0 && x.length<80;});
              for(var b of btns){var bl=b.toLowerCase();
                if(bl.indexOf('i agree')>=0 || bl==='agree' ||
                   bl.indexOf('accept')>=0) return 'TERMS:' + b;}
              for(var b of btns){var bl=b.toLowerCase();
                if(bl.indexOf('new project')>=0) return 'DIALOG:' + b;}
              if(t.indexOf('select a project')>=0 ||
                 t.indexOf('choose a project')>=0 ||
                 t.indexOf('select project')>=0){
                for(var b of btns){var bl=b.toLowerCase();
                  if(bl.indexOf('create')<0 && bl.indexOf('cancel')<0)
                    return 'PROJECT:' + b;}
                return 'DIALOG:Create API key in new project';
              }
              if (t.indexOf('create api key') >= 0) return 'CREATE:Create API key';
              if (t.indexOf('get api key') >= 0) return 'CREATE:Get API key';
              if (t.indexOf('create key') >= 0) return 'CREATE:Create key';
              for(var b of btns){var bl=b.toLowerCase();
                if(bl==='continue') return 'DIALOG:' + b;}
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

    /**
     * 2.4.3 L3: gate save ki jagah par — consentSource
     * sahi aistudio wala na ho to save REFUSE, caller ki
     * marzi par nahi. Save+readback safal ke baad hi
     * consent record banta hai.
     */
    private suspend fun saveVerified(
        key: String,
        consentSource: String?
    ): Result {
        if (!AiStudioConsent243.saveChale(consentSource)) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                AiStudioConsent243.rokLine()))
        }
        if (!verifyKey(key)) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                "key mili par Google ne use kabul nahi kiya (verify fail), isliye save nahi ki."
            ))
        }
        prefs.apiKey = key
        // Readback jaanch: vault me wahi key na mile to
        // safalta daava jhooth hoga — fail sach.
        if (prefs.apiKey != key) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                "key vault me save nahi ho payi (readback " +
                    "mila nahi), isliye set nahi ki."))
        }
        prefs.byokProvider = AiProvider.GEMINI
        if (prefs.provider != AiProvider.BRAIN) prefs.provider = AiProvider.GEMINI
        val recordOk = ApiKeyConsentRecord243.recordBanega(
            consentDiya = true, saveSafal = true,
            readbackOk = true, source = consentSource) &&
            prefs.recordApiKeyConsent(consentSource!!)
        JarvisStateRepository.addDiagnostic(
            "brain", "AISTUDIO_KEY_SET", "AI Studio key set ho gayi (value log me nahi)"
        )
        return Result.Saved(
            AiStudioKeyPolicy.successLine() +
                if (recordOk) ""
                else " Par consent record nahi ban paya " +
                    "bhai — AI Brain settings me tick karke " +
                    "Save kar do, tab record banega.")
    }

    /** 2.3.1: purani key pehle verify — sahi ho to wahi rakho
     *  (line sach: purani verify), galat ho to nayi banao. */
    suspend fun verifyExistingOrFetch(
        consentSource: String?
    ): Pair<Result, Boolean> {
        // 2.4.4 P10: purani-key verify bhi consent gate
        // ke BAAD — bina haan purani key network par
        // verify bhi nahi hogi, Saved line bhi nahi.
        if (!AiStudioConsent243.verifyChale(consentSource)) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                AiStudioConsent243.rokLine())) to false
        }
        val existing = prefs.apiKey
        if (existing.isNotBlank() && verifyKey(existing)) {
            // Purani key sahi — nayi haan hui hi nahi,
            // naya consent record NAHI banta (backfill
            // jhooth kabhi nahi).
            return Result.Saved(
                "Pehle wali API key check karke sahi mili bhai.") to false
        }
        return fetchAndSave(consentSource) to true
    }

    suspend fun fetchAndSave(consentSource: String?): Result {
        // Consent bina key banane ka kaam bhi shuru nahi —
        // gate save se pehle, save par bhi (saveVerified).
        if (!AiStudioConsent243.saveChale(consentSource)) {
            return Result.Failed(AiStudioKeyPolicy.failLine(
                AiStudioConsent243.rokLine()))
        }
        return try {
            var state = probePage(null, reload = true)
            var kadam = 0
            while (kadam < KeyDialog232.MAX_STEPS) {
                kadam++
                when (KeyDialog232.nextStep(state)) {
                    KeyDialog232.Step.DONE_KEY -> {
                        val key = AiStudioKeyPolicy.extractKey(
                            state.removePrefix("KEY:"))
                            ?: return Result.Failed(
                                AiStudioKeyPolicy.failLine("key aadhi mili."))
                        return saveVerified(key, consentSource)
                    }
                    KeyDialog232.Step.SIGNIN ->
                        return Result.Failed(
                            AiStudioKeyPolicy.signInNeededLine())
                    KeyDialog232.Step.HUMAN_TERMS -> {
                        // 2.3.5 (Audit A Jad 8): terms lane SAAMNE
                        // dikhao, user khud agree kare, watcher
                        // aage badhe — chhupi lane par seedha fail
                        // band. Khud agree kabhi nahi.
                        OwnLaneEngine.showProviderLane("aistudio")
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", KeyDialog232.termsLine())
                        var waited = 0
                        var badla = false
                        while (waited < 60) {
                            delay(2000); waited += 2
                            val naya = probePage(null, reload = false)
                            if (KeyDialog232.nextStep(naya) !=
                                KeyDialog232.Step.HUMAN_TERMS) {
                                state = naya; badla = true; break
                            }
                        }
                        if (!badla) {
                            return Result.Failed(
                                AiStudioKeyPolicy.failLine(
                                    KeyDialog232.termsLine()))
                        }
                    }
                    KeyDialog232.Step.CLICK_CREATE,
                    KeyDialog232.Step.CLICK_NEW_PROJECT,
                    KeyDialog232.Step.CLICK_PROJECT -> {
                        val label = state.substringAfter(':', "").trim()
                        if (label.isBlank()) break
                        state = probePage(label, reload = false)
                    }
                    KeyDialog232.Step.FAIL -> break
                }
            }
            // Atka: Brain guest helper se salah, allowlist click hi.
            if (state.startsWith("UNKNOWN:")) {
                val help = JarvisBrain.adapter(prefs).selfHelp(
                    "Google AI Studio API key page par naya API key banane ke liye " +
                        "kaun sa button dabau? Sirf CLICK: <button naam> bolo."
                )
                val suggested = (help as? BrainOutcome.Success)?.text.orEmpty()
                val click = listOf("Create API key", "Get API key", "Create key")
                    .firstOrNull { suggested.contains(it, ignoreCase = true) }
                if (click != null) {
                    state = probePage(click, reload = false)
                    if (state.startsWith("KEY:")) {
                        val key = AiStudioKeyPolicy.extractKey(
                            state.removePrefix("KEY:"))
                        if (key != null) return saveVerified(key, consentSource)
                    }
                }
            }
            Result.Failed(AiStudioKeyPolicy.failLine(
                "key page par nahi dikhi (page badal gaya hoga ya " +
                    "signin aadha hai — Browser me AI Studio khol " +
                    "kar haath se key bana kar Settings me daal do)."))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val msg = (e.message ?: "").lowercase()
            when {
                msg.contains("captcha") -> Result.Failed(AiStudioKeyPolicy.failLine(
                    "page par captcha aaya — wo tum khud solve karoge, automation nahi karega."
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

/**
 * 2.4.3 L3 — AiStudio consent gate ka pure sach.
 * consentSource bina/ajnabi ho to save refuse; wajah
 * line yahi, caller aur save dono yahi bolte hain.
 */
object AiStudioConsent243 {

    fun saveChale(consentSource: String?): Boolean =
        ApiKeyConsentRecord243.aiStudioSaveChale(consentSource)

    /** 2.4.4 P10: purani-key verify ka gate wahi consent
     *  gate hai — verifyExistingOrFetch asal caller. Pure. */
    fun verifyChale(consentSource: String?): Boolean =
        saveChale(consentSource)

    fun rokLine(): String =
        "consent haan record nahi mili bhai — chetaavni " +
            "padh kar tick karo, bina haan key khud ban " +
            "ke set nahi karunga."
}
