package com.jarvis.autonomous.data

/**
 * 2.0.0-PRO (vc165) — selling launch surface (pure, unit-tested).
 *
 * User faisla 2026-12-12: "Jarvis bechna hai." Ye object app-side
 * sach ka ek source hai: plan daam, 7-din Pro trial, UPI payment
 * ka saaf state, support raasta, first-run naam/awaaz/pehla-goal.
 * Asli signup/trial/billing hub par hai (passwordless email code);
 * app sirf sahi page kholta hai aur jhootha vaada kabhi nahi karta.
 * Paisa/PIN hamesha user (SL-1) — app payment nahi karta.
 */
object SellingPolicy2000 {

    const val HUB_URL = "https://omnijarvis-hub.rajraj3kk.workers.dev"
    const val SIGNUP_URL = "$HUB_URL/licence"
    const val DASHBOARD_URL = "$HUB_URL/licence/dashboard"
    const val PRICING_URL = "$HUB_URL/pricing"
    const val SUPPORT_URL = "$HUB_URL/support"
    const val DOWNLOAD_URL = "$HUB_URL/download"

    // 2.4.5 B hub-mel (2026-12-21 live /pricing jaanch):
    // Free 45, Pro/Business poori library 84. App me asal
    // registry hub catalog hai (SkillsClient count) — ye
    // ginti hub pricing se mel hai, purani 82 hata di.
    // Hub ginti badle to yahi do number badlo.
    const val FREE_SKILLS = 45
    const val TOTAL_SKILLS = 84

    const val TRIAL_DAYS = 7
    const val GRACE_DAYS = 3

    data class PlanCard(
        val tier: String,
        val name: String,
        val priceLine: String,
        val lines: List<String>
    )

    val PLANS: List<PlanCard> = listOf(
        PlanCard(
            "free", "Free", "₹0 — hamesha muft",
            listOf(
                "100 AI replies / mahina",
                "1 device · $FREE_SKILLS skills, apne aap taiyaar",
                "Apni Gemini key (BYOK) — kharcha tumhare control me"
            )
        ),
        PlanCard(
            "pro", "Pro", "₹999 / mahina · ₹10,989 / saal",
            listOf(
                "2,500 AI replies / mahina",
                "3 device · saari $TOTAL_SKILLS skills, apne aap taiyaar",
                "Pehle 7 din muft trial — card nahi chahiye"
            )
        ),
        PlanCard(
            "business", "Business", "₹2,999 / mahina · ₹32,989 / saal",
            listOf(
                "7,500 AI replies / mahina",
                "10 device · saari $TOTAL_SKILLS skills",
                "Support hub ticket se, jawab wahi page par"
            )
        )
    )

    /** Signup ka sachcha raasta — password nahi, email code hai. */
    val SIGNUP_LINES: List<String> = listOf(
        "Naya account khud banao: hub par email likho, 6-digit code aayega, code daalte hi licence apne aap ban jayegi.",
        "Password yaad rakhne ka jhanjhat nahi — har baar email code se login hota hai.",
        "Licence key ek baar poori dikhti hai — copy karke yahan paste kar do. Ek licence ek phone se judti hai.",
        "Galat code ya expire code par naya code manga sakte ho; pehle se account hai to wahi email se login karo, dusra account nahi banta."
    )

    val TRIAL_LINES: List<String> = listOf(
        "Pro ka 7-din muft trial: card nahi, paisa nahi. Ek email par trial sirf ek baar milta hai.",
        "Trial khatam ho to plan apne aap Free par aa jata hai — koi auto-charge nahi hota.",
        "Trial dashboard se shuru hota hai: login karke \"7-din Pro trial shuru karo\" dabao."
    )

    /**
     * Payment state ki imaandaar line. VPA set na ho to paisa bhejne
     * ko kabhi mat bolo — fake success is product me nahi hai.
     */
    fun paymentLine(vpaConfigured: Boolean): String =
        if (vpaConfigured) {
            "Payment UPI se hota hai: plan chuno, UPI app se paisa bhejo, 12-digit UTR submit karo — admin approve kare tab plan chalu hota hai. Paisa aur PIN hamesha tum khud doge."
        } else {
            "UPI payment jald chalu hoga — abhi paisa kahin mat bhejo. Tab tak Free plan aur 7-din Pro trial poora chalu hai."
        }

    /**
     * 2.4.5 confirmation jad: LicenceScreen vpaConfigured=false
     * hardcode tha, hub par UPI chalu hote hue app "paisa mat
     * bhejo" bolta tha. Ab tri-state: hub ready-state se sach,
     * jawab na mile to unknown sach — jhoothi band line nahi,
     * bina confirm paisa bhejne ko bhi nahi.
     */
    fun paymentLine245(vpaConfigured: Boolean?): String =
        when (vpaConfigured) {
            true -> paymentLine(true)
            false -> paymentLine(false)
            null -> "Payment ki haalat hub se abhi confirm " +
                "nahi hui bhai — paisa bhejne se pehle hub " +
                "dashboard par UPI/UTR rasta khud confirm " +
                "karo. Free plan aur 7-din Pro trial chalu hai."
        }

    /** 2.4.6: poora gate (VPA+activation+launch), sirf VPA nahi.
     * VPA set par gated ho to UTR line jhooth hoti — sach gated line. */
    fun paymentLine246(
        b: GmailDriveActivity.BillingReady?
    ): String = when {
        b == null -> paymentLine245(null)
        GmailDriveActivity.canActivate(b) -> paymentLine(true)
        !b.vpaConfigured -> paymentLine(false)
        else -> "UPI set hai par payment abhi gated hai bhai — " +
            "paisa mat bhejo, dashboard par haalat dekho. " +
            "Free plan aur 7-din Pro trial chalu hai."
    }

    val REFUND_LINE: String =
        "Refund: payment ke 7 din ke andar maango to UPI refund manual milta hai (admin approve karke bhejta hai). Duplicate payment poora wapas."

    val SUPPORT_LINES: List<String> = listOf(
        "Madad chahiye to hub support page par ticket banao — jawab wahi page par 'Mere ticket' me milega, email par jawab ka vaada nahi hai. App ke andar Share se bheje sandesh ka jawab app me nahi aata (app-jod backend abhi nahi hai).",
        "Ticket me licence key, OTP, PIN ya password kabhi mat likho — Jarvis team ye kabhi nahi maangti.",
        "Plan khatam hone par $GRACE_DAYS din ka grace milta hai, phir plan Free par aa jata hai — data nahi udta."
    )

    /** First-run: naam, awaaz, pehla goal — zabardasti kuch nahi. */
    val FIRST_RUN_LINES: List<String> = listOf(
        "Apna naam bata do to Jarvis tumhe naam se bulayega — na batao to bhi sab chalta hai.",
        "Awaaz Gemini Live (Achernar) primary hai; Swara sirf fallback hai. Mic dabakar bolo ya likh kar batao — dono chalta hai.",
        "Pehla goal ek chhota kaam rakho, jaise \"kal subah 7 baje reminder lagao\" — Jarvis karke dikhayega.",
        "Update hamesha purane version ke upar install karo, app uninstall mat karna."
    )

    /** Server plan-state ko user ki bhasha me. Unknown = sach bolo. */
    fun planStateLine(state: String, expiresAt: String?): String = when (state) {
        "trial" -> "Abhi 7-din Pro trial chalu hai" +
            (expiresAt?.let { " — $it tak" } ?: "") +
            ". Khatam hone par Free plan apne aap lag jayega, paisa nahi katega."
        "active" -> "Paid plan chalu hai" + (expiresAt?.let { " — $it tak" } ?: "") + "."
        "grace" -> "Plan khatam ho gaya hai, $GRACE_DAYS din ke grace me ho — renew kar lo warna Free plan lag jayega."
        "free" -> "Abhi Free plan par ho. Chaaho to 7-din Pro trial muft shuru kar sakte ho."
        else -> "Plan ki jaankari abhi nahi mil paayi — dashboard par login karke dekho."
    }

    /** UTR shape check (12 digit) — asli jaanch admin karta hai. */
    fun looksLikeUtr(raw: String): Boolean = raw.trim().matches(Regex("\\d{12}"))
}
