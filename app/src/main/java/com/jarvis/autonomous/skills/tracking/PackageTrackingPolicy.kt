package com.jarvis.autonomous.skills.tracking

/**
 * 1.49.0 (P3, N11 package-tracking) — pure parcel parsing.
 *
 * The SMS-parse path works with zero setup (READ_SMS is already
 * granted for the UPI helper): shipment SMS name the carrier +
 * AWB + latest status, and this policy extracts them. No carrier
 * API is called in v1 (carrier tracking APIs need keys/accounts)
 * — the last SMS status IS the answer, and the carrier's tracking
 * page opens only when the user explicitly asks to see it.
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM. SMS bodies are never logged here; the caller speaks
 * only the AWB + carrier + status line.
 */
object PackageTrackingPolicy {

    /** Canonical shipment status, derived from SMS keywords. */
    enum class ParcelStatus {
        DELIVERED, OUT_FOR_DELIVERY, IN_TRANSIT, SHIPPED, PICKED_UP, DELAYED, RETURNED, UNKNOWN
    }

    /** How sure the carrier guess is (HIGH = S10 / TBA / sender, MEDIUM = digit-length guess). */
    enum class Confidence { HIGH, MEDIUM }

    data class CarrierInfo(
        val id: String,
        val name: String,
        /** Carrier tracking homepage (never a deep link — no invented AWB URLs). */
        val trackingUrl: String
    )

    data class ShipmentHit(
        val awb: String,
        val carrier: CarrierInfo,
        val confidence: Confidence,
        val status: ParcelStatus,
        /** The status phrase as written in the SMS (trimmed, ≤120 chars). */
        val statusText: String,
        val smsDateMs: Long
    )

    val CARRIERS: List<CarrierInfo> = listOf(
        CarrierInfo("india-post", "India Post", "https://www.indiapost.gov.in/"),
        CarrierInfo("delhivery", "Delhivery", "https://www.delhivery.com/"),
        CarrierInfo("amazon", "Amazon", "https://www.amazon.in/"),
        CarrierInfo("flipkart", "Flipkart", "https://www.flipkart.com/"),
        CarrierInfo("bluedart", "Blue Dart", "https://www.bluedart.com/"),
        CarrierInfo("dtdc", "DTDC", "https://www.dtdc.in/"),
        CarrierInfo("ecom-express", "Ecom Express", "https://ecomexpress.in/"),
        CarrierInfo("xpressbees", "XpressBees", "https://www.xpressbees.com/")
    )

    private val BY_ID: Map<String, CarrierInfo> = CARRIERS.associateBy { it.id }

    fun carrierById(id: String): CarrierInfo? = BY_ID[id]

    /** India Post / UPU S10: 2 letters + 9 digits + 2 letters (e.g. EE123456789IN). */
    private val S10_REGEX = Regex("\\b[A-Z]{2}[0-9]{9}[A-Z]{2}\\b")

    /** Amazon tracking id: TBA + 10-14 digits. */
    private val AMAZON_REGEX = Regex("\\bTBA[0-9]{10,14}\\b")

    /** Flipkart order id: FMPC/FMP + digits, or OD + 10+ digits. */
    private val FLIPKART_REGEX = Regex("\\b(?:FMPC|FMP|OD)[0-9]{8,}\\b")

    /** DTDC: a letter + 8-10 digits (e.g. D12345678, K123456789). */
    private val DTDC_REGEX = Regex("\\b[A-Z][0-9]{8,10}\\b")

    /** Bare digit runs (11 or 14 digits) — carrier by length, MEDIUM confidence. */
    private val DIGITS_14_REGEX = Regex("\\b[0-9]{14}\\b")
    private val DIGITS_11_REGEX = Regex("\\b[0-9]{11}\\b")

    /** Sender-id hints (AD-DELHIV, VM-AMAZON, BP-FLPKRT, …). */
    private val SENDER_HINTS: List<Pair<Regex, String>> = listOf(
        Regex("DELHIV") to "delhivery",
        Regex("AMAZON|AMZON") to "amazon",
        Regex("FLIPKART|FLPKRT|FLPKT") to "flipkart",
        Regex("BLUEDART|BLUEDT|BLUDRT") to "bluedart",
        Regex("DTDC") to "dtdc",
        Regex("ECOM|EXPRS") to "ecom-express",
        Regex("XPRESS|XPRSB") to "xpressbees",
        Regex("INDPOST|IPOST|INDIA.?POST") to "india-post"
    )

    /** A body is shipment-related when it names a shipment keyword or a carrier sender. */
    private val SHIPMENT_KEYWORDS: List<Regex> = listOf(
        Regex("out for delivery", RegexOption.IGNORE_CASE),
        Regex("delivered", RegexOption.IGNORE_CASE),
        Regex("dispatched|shipped|pick ?ed ?up|in transit|arriving|on the way", RegexOption.IGNORE_CASE),
        Regex("parcel|courier|shipment|consignment", RegexOption.IGNORE_CASE),
        Regex("\\bAWB\\b|tracking id|track(ing)? (your|the)? ?(order|parcel|shipment)", RegexOption.IGNORE_CASE)
    )

    /**
     * Carrier from an AWB alone. S10 / TBA / Flipkart order ids are
     * HIGH confidence; digit-length guesses are MEDIUM (a 14-digit
     * run is usually Delhivery, an 11-digit run usually Blue Dart —
     * the caller says "lag raha hai" for MEDIUM, never a certainty).
     * Returns null when nothing matches (the caller asks the user
     * which carrier instead of guessing).
     */
    fun detectCarrier(awb: String): Pair<CarrierInfo, Confidence>? {
        val clean = awb.trim().uppercase()
        if (clean.isBlank()) return null
        if (S10_REGEX.matches(clean)) return BY_ID.getValue("india-post") to Confidence.HIGH
        if (AMAZON_REGEX.matches(clean)) return BY_ID.getValue("amazon") to Confidence.HIGH
        if (FLIPKART_REGEX.matches(clean)) return BY_ID.getValue("flipkart") to Confidence.HIGH
        if (DTDC_REGEX.matches(clean)) return BY_ID.getValue("dtdc") to Confidence.MEDIUM
        if (DIGITS_14_REGEX.matches(clean)) return BY_ID.getValue("delhivery") to Confidence.MEDIUM
        if (DIGITS_11_REGEX.matches(clean)) return BY_ID.getValue("bluedart") to Confidence.MEDIUM
        return null
    }

    /** Carrier hint from the SMS sender id, or null. */
    fun carrierFromSender(sender: String): CarrierInfo? {
        val upper = sender.uppercase()
        for ((regex, id) in SENDER_HINTS) {
            if (regex.containsMatchIn(upper)) return BY_ID[id]
        }
        return null
    }

    /**
     * The first AWB-shaped token inside free text ("EE123456789IN
     * kahan hai" → "EE123456789IN"), or null. Tokens are tried
     * whole (punctuation stripped) against [detectCarrier] — a
     * bare phone number (10 digits) never matches, so it cannot
     * become a parcel.
     */
    fun extractAwb(input: String): String? {
        val tokens = input.split(Regex("[\\s,;]+"))
            .map { it.trim().trim('.', ')', '(', '"', '\'', ':') }
            .filter { it.isNotBlank() }
        for (token in tokens) {
            val clean = token.uppercase()
            if (detectCarrier(clean) != null) return clean
        }
        return null
    }
    /** Canonical status from the SMS body (checked most-specific first). */
    fun statusFromBody(body: String): ParcelStatus {
        val lower = body.lowercase()
        return when {
            Regex("delivered|delivery completed|successfully delivered").containsMatchIn(lower) ->
                ParcelStatus.DELIVERED
            Regex("out for delivery|out for despatch|reached (the )?delivery|arriving today").containsMatchIn(lower) ->
                ParcelStatus.OUT_FOR_DELIVERY
            Regex("delayed|held|on hold|delivery (attempt|failed)|could not (be )?deliver|rescheduled").containsMatchIn(lower) ->
                ParcelStatus.DELAYED
            Regex("return(ed|ing)?|rto|sent back").containsMatchIn(lower) ->
                ParcelStatus.RETURNED
            Regex("picked ?up|pickup (done|completed)|collected").containsMatchIn(lower) ->
                ParcelStatus.PICKED_UP
            Regex("in transit|in-transit|reached (a )?hub|departed|arrived at").containsMatchIn(lower) ->
                ParcelStatus.IN_TRANSIT
            Regex("shipped|dispatched|booked").containsMatchIn(lower) ->
                ParcelStatus.SHIPPED
            else -> ParcelStatus.UNKNOWN
        }
    }

    /** One Hinglish line per status (the caller speaks this, never the raw SMS). */
    fun statusLine(status: ParcelStatus): String = when (status) {
        ParcelStatus.DELIVERED -> "deliver ho gaya hai"
        ParcelStatus.OUT_FOR_DELIVERY -> "aaj delivery ke liye nikla hua hai"
        ParcelStatus.IN_TRANSIT -> "raste me hai"
        ParcelStatus.SHIPPED -> "bhej diya gaya hai"
        ParcelStatus.PICKED_UP -> "pickup ho gaya hai"
        ParcelStatus.DELAYED -> "ruk gaya hai / delay hai"
        ParcelStatus.RETURNED -> "wapas ja raha hai"
        ParcelStatus.UNKNOWN -> "status SMS me saaf nahi hai"
    }

    /**
     * All shipment hits in one SMS (usually one). A hit needs an
     * AWB-shaped token AND (a shipment keyword in the body OR a
     * carrier sender hint) — a bare 14-digit run in a bank SMS
     * must never become a parcel. The sender hint upgrades the
     * carrier to HIGH confidence when the AWB guess was MEDIUM.
     */
    fun parseShipmentSms(body: String, dateMs: Long, sender: String): List<ShipmentHit> {
        if (body.isBlank()) return emptyList()
        val senderCarrier = carrierFromSender(sender)
        val looksShipment = SHIPMENT_KEYWORDS.any { it.containsMatchIn(body) } || senderCarrier != null
        if (!looksShipment) return emptyList()
        val upper = body.uppercase()
        // Collect AWB-shaped tokens, longest first, skipping any
        // match that overlaps an already-kept one — without this
        // the DTDC pattern ([A-Z][0-9]{8,10}) also matches the
        // tail of an S10 code ("E123456789" inside "EE123456789IN")
        // and one parcel becomes two hits.
        val kept = ArrayList<Pair<IntRange, String>>()
        val ordered = ArrayList<Triple<Int, Int, String>>()
        for (regex in listOf(S10_REGEX, AMAZON_REGEX, FLIPKART_REGEX, DTDC_REGEX, DIGITS_14_REGEX, DIGITS_11_REGEX)) {
            regex.findAll(upper).forEach { ordered += Triple(it.range.first, it.range.last, it.value) }
        }
        ordered.sortWith(compareByDescending<Triple<Int, Int, String>> { it.third.length }.thenBy { it.first })
        for ((start, end, token) in ordered) {
            if (kept.any { start <= it.first.last && end >= it.first.first }) continue
            kept += (start..end) to token
        }
        val candidates = kept.map { it.second }
        if (candidates.isEmpty()) return emptyList()
        val status = statusFromBody(body)
        val statusText = body.trim().replace(Regex("\\s+"), " ").take(120)
        val out = ArrayList<ShipmentHit>()
        for (awb in candidates) {
            val detected = detectCarrier(awb)
            val (carrier, confidence) = when {
                detected != null && senderCarrier != null && detected.first.id == senderCarrier.id ->
                    senderCarrier to Confidence.HIGH
                detected != null && senderCarrier != null && detected.second == Confidence.MEDIUM ->
                    senderCarrier to Confidence.HIGH
                detected != null -> detected
                senderCarrier != null -> senderCarrier to Confidence.MEDIUM
                else -> continue
            }
            out += ShipmentHit(awb, carrier, confidence, status, statusText, dateMs)
        }
        return out
    }

    /** "AWB 123… (Delhivery) — aaj delivery ke liye nikla hua hai" — one line per parcel. */
    fun formatParcel(awb: String, carrierName: String, status: ParcelStatus, mediumConfidence: Boolean): String {
        val maybe = if (mediumConfidence) " (lag raha hai)" else ""
        return "AWB $awb ($carrierName$maybe) — ${statusLine(status)}"
    }
}
