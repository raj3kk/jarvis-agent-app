package com.jarvis.autonomous.browser

/**
 * 2.1.0 — popup samajh ke band (user 20:14 IST). JS alert/
 * confirm/prompt andha cancel nahi: message padho, prakar
 * pehchano, surakshit ho to confirm, khatarnak ho to cancel
 * + user se pucho, har haal me log line. DOM modal/cookie
 * banner: Reject pehle, phir Close. SDK lane ke andar ke
 * popup AAR me hain (source nahi) — ye app parat ki policy
 * hai, SDK upgrade ka app-hissa; lane popup human_required
 * se HUD par aata hai.
 * Captcha boundary: silent auto-solve KABHI nahi.
 */
object PopupPolicy2100 {

    enum class Decision { CONFIRM, CANCEL, CANCEL_ASK }

    data class Verdict(val decision: Decision, val logLine: String)

    private val KHATRA = listOf(
        "delete", "remove", "hata", "payment", "pay ", "pay?", "paisa",
        "checkout", "buy", "purchase", "cancel order", "close account",
        "logout", "sign out", "unsubscribe", "discard", "erase",
        "permanent", "otp", "password"
    )
    private val SURAKSHIT = listOf(
        "submit", "continue", "proceed", "aage", "save", "confirm",
        "pakka", "sure", "apply", "send", "bhejun", "bhejo", "ok?",
        "leave", "reload", "resend", "verify", "accept"
    )

    fun decideConfirm(message: String?): Verdict {
        val m = (message ?: "").trim()
        val lower = m.lowercase()
        return when {
            KHATRA.any { it in lower } -> Verdict(
                Decision.CANCEL_ASK,
                "Popup confirm roka (khatarnak laga): \"${m.take(160)}\" — user se puchna hoga")
            SURAKSHIT.any { it in lower } -> Verdict(
                Decision.CONFIRM,
                "Popup confirm samajh ke Yes: \"${m.take(160)}\"")
            else -> Verdict(
                Decision.CANCEL_ASK,
                "Popup confirm samajh nahi aaya, No karke roka: \"${m.take(160)}\" — user se puchna hoga")
        }
    }

    fun decideAlert(message: String?): Verdict {
        val m = (message ?: "").trim()
        return Verdict(
            Decision.CONFIRM,
            "Site ka alert padha: \"${m.take(200)}\"")
    }

    fun decidePrompt(message: String?): Verdict {
        val m = (message ?: "").trim()
        return Verdict(
            Decision.CANCEL_ASK,
            "Site ne popup me kuch manga: \"${m.take(160)}\" — khud nahi bhara, user se puchna hoga")
    }

    /** Modal button chunav: cookie Reject pehle, phir Close/No thanks. */
    fun modalChoice(buttonTexts: List<String>): String? {
        val lower = buttonTexts.map { it.trim().lowercase() }
        fun has(vararg words: String) = lower.any { t -> words.any { it in t } }
        return when {
            has("reject", "decline", "only necessary", "necessary only") -> "reject"
            has("close", "dismiss", "no thanks", "not now", "later", "skip", "×", "✕") -> "close"
            has("accept", "agree", "allow all", "got it", "ok") -> "accept"
            else -> null
        }
    }

    /** DOM modal/cookie banner band karne ka JS (page par chalega). */
    fun dismissModalJs(): String = """
        (function(){
          var wordsReject=['reject','decline','only necessary','necessary only'];
          var wordsClose=['close','dismiss','no thanks','not now','later','skip'];
          var wordsAccept=['accept','agree','allow all','got it'];
          function pick(words){
            var els=document.querySelectorAll('button,a,[role=button],input[type=button],input[type=submit]');
            for(var i=0;i<els.length;i++){
              var t=(els[i].innerText||els[i].value||els[i].getAttribute('aria-label')||'').trim().toLowerCase();
              for(var j=0;j<words.length;j++){ if(t.indexOf(words[j])>=0) return els[i]; }
            }
            return null;
          }
          var modal=document.querySelector('[role=dialog],[aria-modal=true],.cookie-banner,#cookie-banner,.modal,.popup');
          var el=pick(wordsReject);
          if(el){ el.click(); return 'reject'; }
          el=pick(wordsClose);
          if(el){ el.click(); return 'close'; }
          if(modal){ el=pick(wordsAccept); if(el){ el.click(); return 'accept'; } }
          return 'none';
        })()
    """.trimIndent()

    /**
     * 2.1.2 captcha hard boundary: auto-solve KABHI nahi —
     * opt-in ho ya na ho, silent ho ya dikhta. Purana opt-in
     * rasta pura hata diya gaya; captcha visible HUD/card me
     * user khud solve karega. Browser agent hamesha park.
     */
    fun captchaAutoSolveAllowed(optIn: Boolean, silent: Boolean): Boolean =
        false
}
