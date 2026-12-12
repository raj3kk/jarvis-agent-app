package com.jarvis.autonomous.skills.commonservices

import java.util.Locale

/**
 * Common-services slice 3 (1.97.0) — shopping + daily-money.
 *
 * Shopping: search/compare card -> user picks -> checkout
 * taiyaari -> PARK at the payment gate. Daily-money: UPI link
 * only from a user-stated VPA + amount, bank-SMS debit summary,
 * bill/recharge prepare. Payment is always the user's own step
 * in his own app/site (SL-1: Jarvis never pays, never enters a
 * PIN/card); OTP human-only (SL-3); captcha human-assist only
 * (SL-4, auto-solve kabhi nahi). No price/amount/availability
 * is ever invented here — numbers come from the page/app the
 * user sees, with landed-price (price + delivery + COD fee +
 * installation, offer conditions) honesty.
 *
 * Pure Kotlin — JVM unit-testable.
 */
object ShopDaily1970 {

    // ---- Shopping entities -------------------------------------------

    data class ShopEntities(
        val product: String? = null,
        val budgetRupees: Double? = null,
        val platform: String? = null,
        val wantsCod: Boolean = false,
        val orderId: String? = null
    )

    private val PLATFORMS = listOf(
        "amazon" to "Amazon", "flipkart" to "Flipkart",
        "meesho" to "Meesho", "myntra" to "Myntra",
        "ajio" to "Ajio", "croma" to "Croma",
        "vijay sales" to "Vijay Sales",
        "reliance digital" to "Reliance Digital",
        "tata neu" to "Tata Neu", "jiomart" to "JioMart",
        "blinkit" to "Blinkit", "zepto" to "Zepto",
        "bigbasket" to "BigBasket", "snapdeal" to "Snapdeal"
    )

    fun extractPlatform(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return PLATFORMS.firstOrNull { lower.contains(it.first) }?.second
    }

    /** Budget: "15000 ke andar", "under 20000", "₹10,000 tak", "budget 5000". */
    fun extractBudget(text: String): Double? {
        val lower = text.lowercase(Locale.ROOT)
        val patterns = listOf(
            Regex("""(?:under|below|budget|andar|tak|max)\s*(?:₹|rs\.?)?\s*([0-9][0-9,]*)"""),
            Regex("""(?:₹|rs\.?)\s*([0-9][0-9,]*)\s*(?:ke andar|tak|under|below)"""),
            Regex("""([0-9][0-9,]*)\s*(?:rupaye|rupees)?\s*(?:ke andar|tak ka|tak ki)""")
        )
        for (p in patterns) {
            p.find(lower)?.groupValues?.get(1)?.replace(",", "")
                ?.toDoubleOrNull()?.takeIf { it > 0 }?.let { return it }
        }
        return null
    }

    private val SHOP_STOP = setOf(
        "mujhe", "mera", "meri", "chahiye", "kharidna", "kharidni",
        "kharido", "kharid", "buy", "order", "karna", "karo", "kar",
        "hai", "sasta", "sasti", "sabse", "best", "achha", "accha",
        "online", "par", "pe", "me", "mein", "ka", "ki", "ke",
        "andar", "tak", "under", "below", "budget", "price",
        "dikhao", "batao", "search", "compare", "tulna", "wala",
        "wali", "ek", "koi", "kuch", "kya", "jo", "bhi", "milega",
        "milegi", "offer", "daam", "please", "bhai", "jarvis", "cod",
        "cash", "delivery", "rupaye", "rupees", "rs"
    )

    /**
     * Product words left after removing shopping verbs, platform
     * names and budget numbers. Null when nothing real remains —
     * the caller asks one honest question instead of searching
     * the raw utterance.
     */
    fun extractProduct(text: String): String? {
        var lower = text.lowercase(Locale.ROOT)
        for ((word, _) in PLATFORMS) lower = lower.replace(word, " ")
        lower = lower.replace(Regex("""[0-9][0-9,]*"""), " ")
        val words = lower.replace(Regex("""[^a-z ]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 && it !in SHOP_STOP }
        if (words.isEmpty()) return null
        return words.take(6).joinToString(" ")
    }

    /** Order id capture after the user orders (alnum id with context). */
    fun extractOrderId(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        if (!listOf(
                "order ho gaya", "order kar diya", "order id",
                "order number", "kharid liya", "mangwa liya"
            ).any { lower.contains(it) }
        ) return null
        return Regex("""\b[A-Z0-9][A-Z0-9-]{7,24}\b""")
            .find(text.uppercase(Locale.ROOT))?.value
            ?.takeIf { it.any { c -> c.isDigit() } }
    }

    fun isShoppingIntent(lower: String): Boolean {
        if (listOf(
                "kharidna", "kharidni", "kharido", "buy kar", "order kar",
                "mangwana", "mangwao", "shopping", "order ho gaya",
                "order id", "order kar diya", "kharid liya"
            ).any { lower.contains(it) }
        ) return true
        val platform = extractPlatform(lower) != null
        return platform && listOf(
            "price", "daam", "sasta", "sasti", "offer", "dikhao",
            "chahiye", "milega", "milegi"
        ).any { lower.contains(it) }
    }

    /** Compare sources (user's platform first, honest fee note). */
    fun compareSources(platform: String?): List<String> {
        val base = listOf("Amazon", "Flipkart", "Meesho", "Croma / Vijay Sales (electronics)")
        return if (platform != null && base.none { it.startsWith(platform) }) {
            listOf(platform) + base
        } else if (platform != null) {
            listOf(platform) + base.filter { !it.startsWith(platform) }
        } else base
    }

    /** Entity-built search query — product/budget words only, never ids. */
    fun searchQuery(e: ShopEntities): String? {
        val product = e.product ?: return null
        val budget = e.budgetRupees?.let { " under ${it.toLong()}" } ?: ""
        val platform = e.platform?.let { " $it" } ?: " Amazon Flipkart"
        return "$product$budget$platform price delivery charge return"
            .replace(Regex("""\s+"""), " ").trim()
    }

    fun landedPriceLine(): String =
        "Kul kharcha = price + delivery charge + COD fee (agar hai) + " +
            "installation. Bank/exchange offer shart ke saath hota hai, aur " +
            "MRP par bada discount aksar dikhawa hota hai — kul mila kar tulna karna."

    fun paymentGateLine(): String =
        "Checkout par ruk gaya hun — paisa aap khud apne app/site me doge. " +
            "Main kabhi payment, UPI PIN, card ya OTP nahi daalta. " +
            "Order dabane se pehle kul price, delivery date aur return policy ek baar padh lena."

    fun fraudGuardLine(): String =
        "Dhyaan: hadd se sasta daam, anjaan seller ko advance payment, ya " +
            "WhatsApp par order link — ye fraud ke nishan hain. Hamesha official " +
            "app/site se order karo, naam ki spelling check karo (lookalike site)."

    fun prepareCardLines(e: ShopEntities): List<String> {
        val lines = ArrayList<String>()
        var head = e.product ?: "Shopping"
        e.budgetRupees?.let { head += " · ₹${it.toLong()} ke andar" }
        if (e.wantsCod) head += " · COD"
        lines.add(head)
        lines.add("Tulna: " + compareSources(e.platform).joinToString(" · "))
        lines.add(landedPriceLine())
        lines.add(
            "Pasand chun lo, cart/checkout taiyaar kar dunga, phir payment " +
                "gate par rukunga. Address aur payment aapka step hai."
        )
        lines.add(paymentGateLine())
        lines.add(fraudGuardLine())
        lines.add(
            "Order ho jaye to order id bata dena — yahin note karke delivery " +
                "par nazar rakhunga."
        )
        return lines
    }

    fun missingQuestion(e: ShopEntities): String? =
        if (e.product == null) {
            "Kya kharidna hai, aur budget kitna hai? Jaise: phone 15000 ke andar."
        } else null

    // ---- Daily-money ---------------------------------------------------

    enum class MoneyKind { UPI_PAY, SPENDING, BILL_RECHARGE }

    data class MoneyEntities(
        val kind: MoneyKind,
        val vpa: String? = null,
        val amountRupees: Double? = null,
        val period: String = "month"
    )

    private val VPA_REGEX = Regex("""\b[A-Za-z0-9._\-]{2,}@[A-Za-z]{2,}\b""")

    fun extractVpa(text: String): String? {
        // An email has a dot-TLD; a VPA never does. The regex
        // stops at the dot, so the character right after the
        // match decides: "dost@gmail.com" is an email, reject.
        val m = VPA_REGEX.find(text) ?: return null
        val next = text.getOrNull(m.range.last + 1)
        if (next == '.') return null
        return m.value
    }

    fun spendingPeriod(lower: String): String = when {
        lower.contains("aaj") || lower.contains("today") -> "today"
        lower.contains("hafte") || lower.contains("week") ||
            lower.contains("7 din") -> "week"
        else -> "month"
    }

    fun isSpendingIntent(lower: String): Boolean =
        listOf(
            "kharcha kitna", "kitna kharcha", "kharch kitna",
            "spending", "paisa kahan gaya", "paise kahan gaye"
        ).any { lower.contains(it) }

    fun isUpiPayIntent(lower: String): Boolean =
        (lower.contains("upi") || extractVpa(lower) != null) &&
            listOf("bhejo", "bhej", "pay", "payment", "de do", "transfer")
                .any { lower.contains(it) }

    fun upiGateLine(): String =
        "UPI app khol dunga rakam ke saath — PIN daal ke payment aapko karna hai. " +
            "Main kabhi PIN nahi daalta, aur naam se UPI id guess nahi karta."

    fun upiFraudLine(): String =
        "Yaad rakho: paisa PAANE ke liye PIN kabhi nahi lagta. Collect request " +
            "ya QR scan par PIN manga jaye to wo fraud hai — turant band karo."

    fun rechargeHonestyLine(): String =
        "Plan tulna me validity ke din, roz ka data aur bundle (OTT aadi) ki " +
            "shart saath dekho — sasta plan aksar kam validity ka hota hai. " +
            "Live plan operator ke app par hi pakka hoga."

    fun billGateLine(): String =
        "Bill/recharge taiyaar kar dunga, payment gate par rukunga — paisa " +
            "aapke UPI app se, PIN aapka. Live amount biller ke app me hi " +
            "dikhega, main andaze se amount nahi bataunga."
}
