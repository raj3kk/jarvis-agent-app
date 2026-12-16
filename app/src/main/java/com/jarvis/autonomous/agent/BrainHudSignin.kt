package com.jarvis.autonomous.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * 2.0.6 HUD popup signin — SDK author ka naya niyam (2026-12-15),
 * guide R1 se takraav APP_NOTES me saaf darj hai.
 * - HUD popup me email-password, user bhare, Jarvis background signin.
 * - Password/OTP SAVE KABHI NAHI: one-time CharArray, use ke baad
 *   mitao; log/memory/disk/chat kahin nahi; FLAG_SECURE popup.
 * - Bharna sirf accounts.google.com origin verify karke.
 * - OTP HUD popup me; captcha visible screen par hi, solve kabhi nahi.
 * - Ek signin se teeno automatic verify; Brain.login fallback hamesha.
 */
class BrainHudSignin(
    private val context: Context,
    private val prefs: JarvisPreferences
) {
    sealed interface Result {
        // 2.0.8: verified = teeno me se jo verify hue (Brain Test
        // section me teeno status live dikhane ke liye). Naam hi
        // hai, credential kabhi nahi.
        data class Success(val line: String,
            val verified: List<String> = emptyList()) : Result
        data class Failed(val line: String) : Result
        data class NeedVisible(val line: String,
            val verified: List<String> = emptyList()) : Result
        data object Cancelled : Result
    }

    private class Creds(val email: CharArray, val password: CharArray)

    suspend fun run(activity: Activity?): Result {
        if (BrainSdk.loggedIn()) {
            val pending = PendingBrainTask.runAfterLogin(prefs, context)
            return Result.Success(BrainSigninPolicy.successLine(pending))
        }
        val creds = showCredentials(activity) ?: return Result.Cancelled
        try {
            return backgroundSignin(activity, creds)
        } finally {
            BrainSigninPolicy.wipe(creds.email)
            BrainSigninPolicy.wipe(creds.password)
        }
    }

    // ---------- HUD popup (overlay; na ho to in-app dialog) ----------

    private suspend fun showCredentials(activity: Activity?): Creds? {
        val deferred = CompletableDeferred<Creds?>()
        withContext(Dispatchers.Main) {
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 40, 48, 40)
                setBackgroundColor(0xFFF7F0E1.toInt())
            }
            layout.addView(TextView(context).apply {
                text = "Teeno login — ek baar signin"
                textSize = 18f
            })
            layout.addView(TextView(context).apply {
                text = BrainSigninPolicy.consentLine()
                textSize = 13f
            })
            val emailField = EditText(context).apply {
                hint = "Email"
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isLongClickable = false
            }
            val passField = EditText(context).apply {
                hint = "Password (save nahi hoga)"
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                transformationMethod = PasswordTransformationMethod.getInstance()
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isLongClickable = false
            }
            layout.addView(emailField)
            layout.addView(passField)
            var dismiss: () -> Unit = {}
            layout.addView(Button(context).apply {
                text = "Signin karo — teeno automatic"
                setOnClickListener {
                    val email = emailField.text.toString().trim().toCharArray()
                    val pass = passField.text.toString().toCharArray()
                    emailField.setText("")
                    passField.setText("")
                    dismiss()
                    if (email.isEmpty() || pass.isEmpty()) {
                        BrainSigninPolicy.wipe(email); BrainSigninPolicy.wipe(pass)
                        deferred.complete(null)
                    } else deferred.complete(Creds(email, pass))
                }
            })
            layout.addView(Button(context).apply {
                text = "Google page par khud dalunga"
                setOnClickListener {
                    passField.setText("")
                    dismiss()
                    deferred.complete(null)
                    if (activity != null) {
                        BrainSdk.login(activity, object : BrainCallback {
                            override fun onResult(result: Map<String, Any?>) {}
                        })
                    }
                }
            })
            layout.addView(Button(context).apply {
                text = "Band karo"
                setOnClickListener {
                    passField.setText("")
                    dismiss()
                    deferred.complete(null)
                }
            })
            dismiss = showSecure(layout, activity) { deferred.complete(null) }
        }
        return withTimeoutOrNull(180_000L) { deferred.await() }
    }

    private suspend fun showOtp(activity: Activity?): CharArray? {
        val deferred = CompletableDeferred<CharArray?>()
        withContext(Dispatchers.Main) {
            val layout = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 40, 48, 40)
                setBackgroundColor(0xFFF7F0E1.toInt())
            }
            layout.addView(TextView(context).apply {
                text = BrainSigninPolicy.otpLine(); textSize = 14f
            })
            val otpField = EditText(context).apply {
                hint = "OTP"
                inputType = InputType.TYPE_CLASS_NUMBER
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                isLongClickable = false
            }
            layout.addView(otpField)
            var dismiss: () -> Unit = {}
            layout.addView(Button(context).apply {
                text = "OTP dalo"
                setOnClickListener {
                    val otp = otpField.text.toString().trim().toCharArray()
                    otpField.setText("")
                    dismiss()
                    deferred.complete(if (otp.isEmpty()) null else otp)
                }
            })
            layout.addView(Button(context).apply {
                text = "Band karo"
                setOnClickListener {
                    otpField.setText(""); dismiss(); deferred.complete(null)
                }
            })
            dismiss = showSecure(layout, activity) { deferred.complete(null) }
        }
        return withTimeoutOrNull(180_000L) { deferred.await() }
    }

    /**
     * 2.0.7 J4: popup pakka dikhe. Activity ho to pehle in-app
     * dialog (FLAG_SECURE, keyboard pakka — overlay EditText par
     * Vivo focus/keyboard bharosemand nahi); overlay sirf activity
     * na ho tab. Koi rasta fail ho to dusra try + diagnostic —
     * chup-chaap cancel kabhi nahi (pehle wahi hota tha).
     */
    private fun showSecure(
        layout: LinearLayout, activity: Activity?, onDismiss: () -> Unit
    ): () -> Unit {
        val host = activity ?: unwrapActivity(context)
        if (host != null && !host.isFinishing && !host.isDestroyed) {
            val shown = runCatching {
                val dialog = AlertDialog.Builder(host)
                    .setView(layout)
                    .setOnCancelListener { onDismiss() }
                    .create()
                dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                dialog.show()
                dialog
            }
            shown.onSuccess { dialog ->
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_POPUP_SHOWN", "dialog")
                return { runCatching { dialog.dismiss() } }
            }.onFailure {
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_POPUP_DIALOG_FAIL", it.javaClass.simpleName)
            }
        }
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(context)
        if (canOverlay) {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_SECURE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE
            ).apply { gravity = Gravity.CENTER }
            var removed = false
            val added = runCatching { wm.addView(layout, params) }
            if (added.isSuccess) {
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_POPUP_SHOWN", "overlay")
                return {
                    if (!removed) {
                        removed = true
                        runCatching { wm.removeView(layout) }
                    }
                }
            }
            JarvisStateRepository.addDiagnostic(
                "brain", "HUD_POPUP_OVERLAY_FAIL",
                added.exceptionOrNull()?.javaClass?.simpleName ?: "?")
        } else {
            JarvisStateRepository.addDiagnostic(
                "brain", "HUD_POPUP_NO_OVERLAY", "overlay permission nahi")
        }
        onDismiss()
        return {}
    }

    companion object {
        /** Compose context wrapped ho sakta hai — Activity dhoondho. */
        fun unwrapActivity(context: Context?): Activity? {
            var c = context
            while (c is android.content.ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            return c as? Activity
        }
        private val PROBE_JS = """
            (function(){
              var t=(document.body?document.body.innerText:'').toLowerCase();
              var has=function(s){return !!document.querySelector(s);};
              return JSON.stringify({
                host: location.hostname,
                email: has('input[type=email]')||has('#identifierId'),
                password: has('input[type=password]'),
                otp: has("input[autocomplete='one-time-code']")||
                     t.indexOf('2-step verification')>=0||
                     t.indexOf('enter the code')>=0,
                captcha: has('iframe[src*=recaptcha]')||t.indexOf("i'm not a robot")>=0,
                secureBlock: t.indexOf('disallowed_useragent')>=0||
                     t.indexOf("couldn't sign you in")>=0||
                     t.indexOf('this browser or app may not be secure')>=0,
                wrongPassword: t.indexOf('wrong password')>=0||
                     t.indexOf('incorrect password')>=0,
                accountTiles: has('[data-identifier]'),
                signedIn: has('textarea')||has('[contenteditable=true]')||
                     t.indexOf('new chat')>=0||t.indexOf('sign out')>=0
              });
            })()
        """.trimIndent()
    }

    // ---------- Background signin (hidden WebView, session cookies) ----------

    private suspend fun backgroundSignin(activity: Activity?, creds: Creds): Result {
        val webView = withContext(Dispatchers.Main) {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = WebViewClient()
            }
        }
        try {
            load(webView, "https://accounts.google.com/ServiceLogin" +
                "?continue=https://gemini.google.com/app")
            var emailFilled = false
            var passFilled = false
            var otpTries = 0
            var state = BrainSigninPolicy.PageState.UNKNOWN
            for (step in 0 until 40) {
                delay(1500)
                val probe = probe(webView)
                val host = probe.optString("host", "")
                val flags = mapOf(
                    "email" to probe.optBoolean("email"),
                    "password" to probe.optBoolean("password"),
                    "otp" to probe.optBoolean("otp"),
                    "captcha" to probe.optBoolean("captcha"),
                    "secureBlock" to probe.optBoolean("secureBlock"),
                    "wrongPassword" to probe.optBoolean("wrongPassword"),
                    "accountTiles" to probe.optBoolean("accountTiles"),
                    "signedIn" to probe.optBoolean("signedIn")
                )
                state = BrainSigninPolicy.classify(flags, host)
                JarvisStateRepository.addDiagnostic(
                    "brain", "HUD_SIGNIN_STATE", "state=$state host=$host")
                when (state) {
                    BrainSigninPolicy.PageState.CAPTCHA ->
                        return Result.NeedVisible(BrainSigninPolicy.captchaLine())
                    BrainSigninPolicy.PageState.SECURE_BLOCK ->
                        return Result.NeedVisible(BrainSigninPolicy.secureBlockLine())
                    BrainSigninPolicy.PageState.WRONG_PASSWORD ->
                        return Result.Failed(BrainSigninPolicy.wrongPasswordLine())
                    BrainSigninPolicy.PageState.EMAIL -> {
                        if (!BrainSigninPolicy.originAllowed(host)) {
                            return Result.NeedVisible(BrainSigninPolicy.secureBlockLine())
                        }
                        if (!emailFilled) {
                            fill(webView, "input[type=email],#identifierId", creds.email)
                            emailFilled = true
                        }
                        clickNext(webView)
                    }
                    BrainSigninPolicy.PageState.PASSWORD -> {
                        if (!BrainSigninPolicy.originAllowed(host)) {
                            return Result.NeedVisible(BrainSigninPolicy.secureBlockLine())
                        }
                        if (!passFilled) {
                            fill(webView, "input[type=password]", creds.password)
                            passFilled = true
                        }
                        clickNext(webView)
                    }
                    BrainSigninPolicy.PageState.OTP -> {
                        if (++otpTries > 3) {
                            return Result.NeedVisible(BrainSigninPolicy.secureBlockLine())
                        }
                        val otp = showOtp(activity)
                            ?: return Result.Cancelled
                        try {
                            if (!BrainSigninPolicy.originAllowed(host)) {
                                return Result.NeedVisible(BrainSigninPolicy.secureBlockLine())
                            }
                            fill(webView,
                                "input[autocomplete='one-time-code'],input[type=tel],input[name=totpPin]",
                                otp)
                            clickNext(webView)
                        } finally {
                            BrainSigninPolicy.wipe(otp)
                        }
                    }
                    BrainSigninPolicy.PageState.ACCOUNT_CHOOSER -> {
                        // Sirf wahi account jo user ne HUD me diya.
                        clickAccountTile(webView, creds.email)
                    }
                    BrainSigninPolicy.PageState.SIGNED_IN -> break
                    BrainSigninPolicy.PageState.UNKNOWN -> {
                        if (host.contains("gemini.google.com") ||
                            host.contains("myaccount.google.com")) break
                    }
                }
            }
            val done = verifyTeeno(webView)
            CookieManager.getInstance().flush()
            return if (BrainSdk.loggedIn() || done.size >= 2) {
                val pending = PendingBrainTask.runAfterLogin(prefs, context)
                Result.Success(BrainSigninPolicy.successLine(pending), done)
            } else if (done.isNotEmpty()) {
                Result.NeedVisible(BrainSigninPolicy.partialLine(done), done)
            } else {
                Result.NeedVisible(BrainSigninPolicy.secureBlockLine(), done)
            }
        } finally {
            withContext(Dispatchers.Main) {
                runCatching { webView.stopLoading(); webView.destroy() }
            }
        }
    }

    /** Ek signin ke baad teeno automatic verify (SDK kadam-kram). */
    private suspend fun verifyTeeno(webView: WebView): List<String> {
        val done = mutableListOf<String>()
        val stops = listOf(
            Triple("Gemini", "https://gemini.google.com/app", listOf("Sign in")),
            Triple("Flow", "https://labs.google/fx/tools/flow",
                listOf("Sign in with Google", "Sign in")),
            Triple("ChatGPT", "https://chatgpt.com",
                listOf("Continue with Google", "Log in", "Sign in"))
        )
        for ((name, url, clicks) in stops) {
            load(webView, url)
            delay(3500)
            var probe = probe(webView)
            if (!probe.optBoolean("signedIn")) {
                for (text in clicks) {
                    if (clickText(webView, text)) { delay(3000); break }
                }
                probe = probe(webView)
            }
            if (probe.optBoolean("signedIn") || BrainSdk.loggedIn()) done.add(name)
            JarvisStateRepository.addDiagnostic(
                "brain", "HUD_SIGNIN_VERIFY", "$name=${name in done}")
        }
        return done
    }

    private suspend fun load(webView: WebView, url: String) {
        withContext(Dispatchers.Main) { webView.loadUrl(url) }
        delay(2500)
    }

    private suspend fun eval(webView: WebView, script: String): String =
        withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<String>()
            webView.evaluateJavascript(script) { value ->
                deferred.complete(value ?: "null")
            }
            withTimeoutOrNull(8000L) { deferred.await() } ?: "null"
        }

    private suspend fun probe(webView: WebView): JSONObject {
        val raw = eval(webView, PROBE_JS)
        val unquoted = runCatching {
            JSONObject("{\"v\":$raw}").optString("v", "{}")
        }.getOrDefault("{}")
        return runCatching { JSONObject(unquoted) }.getOrDefault(JSONObject())
    }

    private suspend fun fill(webView: WebView, selector: String, value: CharArray) {
        // Value sirf script me, kabhi log/disk me nahi.
        val quoted = JSONObject.quote(String(value))
        eval(webView, """
            (function(){var el=document.querySelector(${JSONObject.quote(selector)});
            if(!el)return 'no-el';el.focus();
            var setter=Object.getOwnPropertyDescriptor(
              window.HTMLInputElement.prototype,'value').set;
            setter.call(el,$quoted);
            el.dispatchEvent(new Event('input',{bubbles:true}));
            el.dispatchEvent(new Event('change',{bubbles:true}));
            return 'ok';})()
        """.trimIndent())
    }

    private suspend fun clickNext(webView: WebView) {
        eval(webView, """
            (function(){var b=document.querySelector('#identifierNext button,#passwordNext button');
            if(b){b.click();return 'ok';}
            var els=[...document.querySelectorAll('button')];
            for(var e of els){var t=(e.innerText||'').trim().toLowerCase();
              if(t==='next'||t==='aage'||t==='verify'){e.click();return 'ok';}}
            return 'no';})()
        """.trimIndent())
    }

    private suspend fun clickText(webView: WebView, text: String): Boolean {
        val r = eval(webView, """
            (function(){var els=[...document.querySelectorAll('button,a,[role=button]')];
            for(var e of els){if((e.innerText||'').trim().toLowerCase()===
              ${JSONObject.quote(text.lowercase())}){e.click();return 'ok';}}
            return 'no';})()
        """.trimIndent())
        return r.contains("ok")
    }

    private suspend fun clickAccountTile(webView: WebView, email: CharArray) {
        val quoted = JSONObject.quote(String(email).lowercase())
        eval(webView, """
            (function(){var els=[...document.querySelectorAll('[data-identifier],li,div[role=link]')];
            for(var e of els){var id=(e.getAttribute('data-identifier')||'').toLowerCase();
              var t=(e.innerText||'').toLowerCase();
              if(id===$quoted||t.indexOf($quoted)>=0){e.click();return 'ok';}}
            return 'no';})()
        """.trimIndent())
    }
}
