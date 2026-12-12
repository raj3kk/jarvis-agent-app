package com.jarvis.autonomous.skills.commonservices

import com.jarvis.autonomous.skills.tracking.PackageTrackingPolicy
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Common-services TOP SLICE — deterministic intent + entity
 * extraction for the COMMON_SERVICE planner action.
 *
 * The planner emits COMMON_SERVICE with the user's words in
 * skillArgs; THIS policy decides which ServicePattern runs and
 * which entities it carries. That split is deliberate (samajhdar
 * lesson, 2026-12-11): the raw utterance is never searched
 * verbatim, a PNR/plate/consumer-id never enters a search query,
 * and a missing entity produces one honest question instead of a
 * guessed lookup.
 *
 * Pure Kotlin — zero Android imports — JVM unit-testable.
 */
object CommonServicePolicy {

    /** Entities pulled from the user's words (all optional). */
    data class Entities(
        val pnr: String? = null,
        val trainNumber: String? = null,
        val plate: String? = null,
        val flightNumber: String? = null,
        val awb: String? = null,
        val city: String? = null,
        val crop: String? = null,
        val biller: String? = null,
        val consumerId: String? = null,
        val amountRupees: Double? = null,
        val currencyFrom: String? = null,
        val currencyTo: String? = null,
        val dateMs: Long? = null,
        val booking: BookingPrepare1940.BookingEntities? = null,
        val shop: ShopDaily1970.ShopEntities? = null,
        val money: ShopDaily1970.MoneyEntities? = null,
        val slice4: ResultsJobsNearby1990.Entities? = null,
        val wantsWatch: Boolean = false,
        val wantsList: Boolean = false
    )

    data class Classification(
        val patternId: String?,
        val entities: Entities,
        /** One short question when a required entity is missing. */
        val missingQuestion: String? = null
    )

    // ---- Entity extractors -------------------------------------------

    /** PNR: exactly 10 digits (Indian Railways). A phone number is also
     * 10 digits, so PNR context words are required by the caller. */
    private val PNR_REGEX = Regex("\\b[0-9]{10}\\b")
    fun extractPnr(text: String): String? = PNR_REGEX.find(text)?.value

    /** Train number: 5 digits (some special trains are 5-digit too). */
    private val TRAIN_REGEX = Regex("\\b[0-9]{5}\\b")
    fun extractTrainNumber(text: String): String? = TRAIN_REGEX.find(text)?.value

    /**
     * Indian registration plate: SS-DD-AA(A)-NNNN with optional
     * spaces/hyphens (BR11AB1234, DL 8C AF 1234), plus the BH
     * series (22BH1234AA). Returned normalised without separators.
     * A bare state+district fragment never matches.
     */
    private val PLATE_REGEX = Regex(
        "\\b(?:[A-Z]{2}[\\s-]?[0-9]{1,2}[\\s-]?(?:[A-Z][\\s-]?){1,3}[0-9]{4}|[0-9]{2}[\\s-]?BH[\\s-]?[0-9]{4}[\\s-]?[A-Z]{1,2})\\b"
    )

    fun extractPlate(text: String): String? {
        val match = PLATE_REGEX.find(text.uppercase(Locale.ROOT)) ?: return null
        val normalised = match.value.replace(Regex("[\\s-]"), "")
        // Reject look-alikes: a plate must contain both letters and digits
        // and be 8-11 chars once normalised.
        if (normalised.length !in 8..11) return null
        if (normalised.none { it.isLetter() } || normalised.none { it.isDigit() }) return null
        return normalised
    }

    /** Flight number: 2-char airline code + 2-4 digits (6E123, AI-202, UK955). */
    private val FLIGHT_REGEX = Regex("\\b(?:[A-Z][0-9]|[0-9][A-Z]|[A-Z]{2})[\\s-]?[0-9]{2,4}\\b")
    fun extractFlightNumber(text: String): String? {
        val upper = text.uppercase(Locale.ROOT)
        for (match in FLIGHT_REGEX.findAll(upper)) {
            val normalised = match.value.replace(Regex("[\\s-]"), "")
            // A plate fragment (BR11) must not become a flight: the digit
            // part of a flight is 2-4 long and the whole token is <= 6.
            if (normalised.length in 4..6) return normalised
        }
        return null
    }

    /** Amount in rupees: "₹500", "500 rupaye", "Rs 1,200", "amount 840". */
    private val AMOUNT_REGEX = Regex(
        "(?:₹|rs\\.?|rupaye|rupees|amount)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)|([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:₹|rs\\.?|rupaye|rupees)",
        RegexOption.IGNORE_CASE
    )

    fun extractAmount(text: String): Double? {
        val match = AMOUNT_REGEX.find(text) ?: return null
        val raw = (match.groupValues[1].ifBlank { match.groupValues[2] }).replace(",", "")
        return raw.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    /** Date: dd/mm/yyyy, dd-mm-yyyy or yyyy-mm-dd -> epoch ms (IST midnight). */
    private val DATE_DMY = Regex("\\b([0-9]{1,2})[/-]([0-9]{1,2})[/-]([0-9]{4})\\b")
    private val DATE_YMD = Regex("\\b([0-9]{4})-([0-9]{1,2})-([0-9]{1,2})\\b")

    fun extractDateMs(text: String): Long? {
        val (day, month, year) = DATE_DMY.find(text)?.let {
            Triple(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt())
        } ?: DATE_YMD.find(text)?.let {
            Triple(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt())
        } ?: return null
        if (day !in 1..31 || month !in 1..12 || year !in 2024..2040) return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        cal.clear()
        cal.set(year, month - 1, day, 9, 0, 0)
        // Reject overflow dates (31 Feb rolls into March in lenient mode).
        if (cal.get(Calendar.DAY_OF_MONTH) != day || cal.get(Calendar.MONTH) != month - 1) return null
        return cal.timeInMillis
    }

    private val CITY_STOPWORDS = setOf(
        "aaj", "kal", "abhi", "mera", "meri", "mujhe", "kya", "kitna", "kitne",
        "sona", "sone", "chandi", "petrol", "diesel", "mandi", "bhav", "rate",
        "price", "hawa", "weather", "mausam", "train", "flight", "bill",
        "paas", "aas", "nazdeek", "najdeek", "sabse", "nearby"
    )

    /** "Purnea me petrol" / "Patna ka AQI" -> city token, else null. */
    fun extractCity(text: String): String? {
        val regex = Regex("\\b([A-Za-z]{3,})\\s+(?:me|mein|ka|ki)\\b", RegexOption.IGNORE_CASE)
        for (match in regex.findAll(text)) {
            val city = match.groupValues[1]
            if (city.lowercase(Locale.ROOT) !in CITY_STOPWORDS) {
                return city.replaceFirstChar { it.uppercase(Locale.ROOT) }
            }
        }
        return null
    }

    private val CROPS = listOf(
        "makka", "maize", "dhan", "paddy", "gehu", "wheat", "sarso", "mustard",
        "aloo", "potato", "pyaaz", "onion", "tamatar", "tomato", "chawal", "rice",
        "dal", "arhar", "chana", "soyabean", "soybean", "kapas", "cotton",
        "ganna", "sugarcane", "mirchi", "chilli", "lahsun", "garlic", "adrak", "ginger"
    )

    fun extractCrop(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return CROPS.firstOrNull { Regex("\\b$it\\b").containsMatchIn(lower) }
    }

    private val BILLERS = listOf(
        "bijli" to "Bijli (electricity)", "electricity" to "Bijli (electricity)",
        "mobile recharge" to "Mobile recharge", "recharge" to "Mobile recharge",
        "dth" to "DTH", "broadband" to "Broadband", "wifi" to "Broadband",
        "gas" to "Gas (LPG/PNG)", "lpg" to "Gas (LPG/PNG)",
        "fastag" to "FASTag", "pani" to "Pani (water)", "water bill" to "Pani (water)"
    )

    fun extractBiller(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return BILLERS.firstOrNull { lower.contains(it.first) }?.second
    }

    private val CURRENCIES = mapOf(
        "dollar" to "USD", "usd" to "USD", "euro" to "EUR", "eur" to "EUR",
        "pound" to "GBP", "gbp" to "GBP", "dirham" to "AED", "aed" to "AED",
        "riyal" to "SAR", "sar" to "SAR", "dinar" to "KWD", "yen" to "JPY",
        "rupaye" to "INR", "rupee" to "INR", "inr" to "INR"
    )

    /** "100 dollar kitne rupaye" -> (USD, INR). Defaults target INR. */
    fun extractCurrencyPair(text: String): Pair<String, String>? {
        val lower = text.lowercase(Locale.ROOT)
        val found = CURRENCIES.entries
            .mapNotNull { (word, code) ->
                Regex("\\b$word\\b").find(lower)?.range?.first?.let { it to code }
            }
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
        if (found.isEmpty()) return null
        val from = found.first()
        val to = found.getOrNull(1) ?: if (from == "INR") "USD" else "INR"
        return from to to
    }

    // ---- Intent classification -----------------------------------------

    private fun has(lower: String, vararg words: String): Boolean =
        words.any { lower.contains(it) }

    /**
     * Classify the user's words into a pattern + entities. Order
     * matters: specific entity shapes (plate, PNR, AWB) win over
     * generic keywords; money-adjacent patterns (bill, booking)
     * never fall through to a search.
     */
    fun classify(rawText: String): Classification {
        val text = rawText.trim()
        val lower = text.lowercase(Locale.ROOT)
        if (text.isBlank()) {
            return Classification(null, Entities(), "Kya check karna hai — train, bill, bhav, parcel, gaadi?")
        }

        val wantsWatch = has(
            lower, "yaad dilao", "yaad dila", "reminder", "remind", "watch",
            "nazar rakho", "bata dena", "alert"
        )
        val wantsList = has(lower, "list", "dikhao", "sab dikhao", "mere saved", "saved")
        val plate = extractPlate(text)
        val awb = PackageTrackingPolicy.extractAwb(text)
        val pnrContext = has(lower, "pnr", "ticket status", "chart", "waiting list", "waitlist", "rac")
        val pnr = if (pnrContext) extractPnr(text) else null
        val base = Entities(
            pnr = pnr,
            trainNumber = extractTrainNumber(text),
            plate = plate,
            flightNumber = extractFlightNumber(text),
            awb = awb,
            city = extractCity(text),
            crop = extractCrop(text),
            biller = extractBiller(text),
            amountRupees = extractAmount(text),
            dateMs = extractDateMs(text),
            wantsWatch = wantsWatch,
            wantsList = wantsList
        )

        // Booking-id capture after the user booked ("booking ho gaya PNR ...").
        BookingPrepare1940.extractBookingId(text)?.let { bid ->
            val kind = if (bid.length == 10 && bid.all { it.isDigit() }) {
                BookingPrepare1940.Kind.TRAIN
            } else BookingPrepare1940.Kind.FLIGHT
            val booking = BookingPrepare1940.BookingEntities(kind = kind, bookingId = bid)
            return Classification(kind.patternId, base.copy(booking = booking))
        }

        // Vehicle: plate shape, or vehicle words (plate may be missing -> ask).
        if (plate != null || has(
                lower, "gaadi", "gadi", "vehicle", "number plate", "rc details",
                "challan", "parivahan", "vahan", "insurance expiry", "puc"
            )
        ) {
            return if (plate != null) {
                Classification("vehicle-details", base)
            } else {
                Classification(
                    "vehicle-details", base,
                    "Gaadi ka number batao (jaise BR11AB1234) — Parivahan par official details check karunga, owner ka naam aadha chhupa hua hi dikhta hai."
                )
            }
        }

        // PNR.
        if (pnrContext || pnr != null) {
            return if (pnr != null) {
                Classification("pnr-status", base)
            } else {
                Classification("pnr-status", base, "PNR number batao — ticket par 10 digit ka number hota hai.")
            }
        }

        // Courier / parcel.
        if (awb != null || has(lower, "parcel", "courier", "awb", "delivery kahan", "order kahan")) {
            return if (awb != null) {
                Classification("courier-tracking", base)
            } else {
                Classification(
                    "courier-tracking", base,
                    "Parcel ka AWB / tracking number batao, ya bolo to shipment SMS se dhoondh lu."
                )
            }
        }

        // Slice 2 booking-prepare (before status: "ticket book"
        // must never fall into a status/search pattern). Payment
        // gate park is in BookingPrepare1940 — SL-1/3/4 untouched.
        val bookingKind = when {
            has(lower, "hotel", "kamra book", "room book", "stay book") ->
                BookingPrepare1940.Kind.HOTEL
            has(lower, "bus ticket", "bus book", "bus ki ticket") ->
                BookingPrepare1940.Kind.BUS
            has(lower, "flight") && has(
                lower, "book", "ticket", "chahiye", "sasti", "fare", "price"
            ) && base.flightNumber == null -> BookingPrepare1940.Kind.FLIGHT
            has(lower, "train", "rail") && has(
                lower, "book", "ticket", "tatkal", "seat", "reservation"
            ) && !has(lower, "pnr", "kahan hai", "running") ->
                BookingPrepare1940.Kind.TRAIN
            has(lower, "ticket book", "booking kar", "book kar do", "book karo") ->
                BookingPrepare1940.Kind.TRAIN
            else -> null
        }
        if (bookingKind != null) {
            val booking = BookingPrepare1940.BookingEntities(
                kind = bookingKind,
                route = BookingPrepare1940.extractRoute(text),
                city = base.city ?: BookingPrepare1940.extractRoute(text)?.to,
                dateMs = base.dateMs,
                travelClass = BookingPrepare1940.extractClass(text),
                quota = BookingPrepare1940.extractQuota(text),
                passengers = BookingPrepare1940.extractPassengers(text),
                tatkal = lower.contains("tatkal"),
                bookingId = BookingPrepare1940.extractBookingId(text)
            )
            return Classification(
                bookingKind.patternId,
                base.copy(booking = booking),
                BookingPrepare1940.missingQuestion(booking)
            )
        }
        // Flight status (before train: "flight" is unambiguous).
        if (has(lower, "flight", "hawai jahaz", "plane")) {
            return if (base.flightNumber != null) {
                Classification("flight-status", base)
            } else {
                Classification(
                    "flight-status", base,
                    "Flight number batao (jaise 6E123 ya AI202) — status check kar dunga."
                )
            }
        }

        // Train running vs enquiry/booking-prepare.
        if (has(lower, "train", "rail", "station")) {
            val running = has(
                lower, "kahan hai", "kaha hai", "running", "late", "delay",
                "pahunchi", "pahuchi", "platform", "live status"
            )
            return if (running) {
                if (base.trainNumber != null) {
                    Classification("train-running", base)
                } else {
                    Classification(
                        "train-running", base,
                        "Train number batao (5 digit) — live running status official NTES par check karunga."
                    )
                }
            } else {
                Classification("train-enquiry", base)
            }
        }

        // Slice 3 daily-money (before bill: "upi se bhejo" /
        // "kharcha kitna" must never fall into bill/search).
        // Paisa user ka step hai — link/summary hi banta hai.
        if (ShopDaily1970.isSpendingIntent(lower)) {
            val money = ShopDaily1970.MoneyEntities(
                kind = ShopDaily1970.MoneyKind.SPENDING,
                period = ShopDaily1970.spendingPeriod(lower)
            )
            return Classification("daily-money", base.copy(money = money))
        }
        if (ShopDaily1970.isUpiPayIntent(lower)) {
            val money = ShopDaily1970.MoneyEntities(
                kind = ShopDaily1970.MoneyKind.UPI_PAY,
                vpa = ShopDaily1970.extractVpa(text),
                amountRupees = base.amountRupees
            )
            val missing = when {
                money.vpa == null ->
                    "Kis UPI id par bhejna hai? Naam se UPI id guess nahi karunga — sahi id batao, link bana dunga, PIN aap daaloge."
                money.amountRupees == null -> "Kitne rupaye bhejne hain?"
                else -> null
            }
            return Classification("daily-money", base.copy(money = money), missing)
        }

        // Bills / recharge (money-adjacent: never a generic search).
        if (base.biller != null || has(lower, "bill", "recharge", "due date", "validity khatam")) {
            return Classification("bill-recharge", base)
        }

        // Slice 4 result/job/nearby (after booking/bill/money so
        // ticket/recharge/UPI never land here; before shopping so
        // "paas me dukaan" is nearby, not a purchase). Identifier
        // human-only, exact location kabhi search me nahi.
        val slice4Kind = when {
            ResultsJobsNearby1990.isResultIntent(lower) ->
                ResultsJobsNearby1990.Kind.EXAM_RESULT
            ResultsJobsNearby1990.isJobIntent(lower) ->
                ResultsJobsNearby1990.Kind.JOB
            ResultsJobsNearby1990.isNearbyIntent(lower) ->
                ResultsJobsNearby1990.Kind.NEARBY
            else -> null
        }
        if (slice4Kind != null) {
            val e4 = ResultsJobsNearby1990.entities(slice4Kind, text)
                .copy(city = ResultsJobsNearby1990.entities(slice4Kind, text).city ?: base.city)
            return Classification(
                slice4Kind.patternId, base.copy(slice4 = e4),
                ResultsJobsNearby1990.missingQuestion(e4)
            )
        }

        // Slice 3 shopping (after booking/bill so "ticket
        // kharidna"/"recharge" never land here; before prices so
        // "amazon par phone price" is shopping, not a rate lookup).
        // Checkout park hai — paisa/PIN/OTP user ka (SL-1/3/4).
        if (ShopDaily1970.isShoppingIntent(lower)) {
            val shop = ShopDaily1970.ShopEntities(
                product = ShopDaily1970.extractProduct(text),
                budgetRupees = ShopDaily1970.extractBudget(text)
                    ?: base.amountRupees,
                platform = ShopDaily1970.extractPlatform(text),
                wantsCod = has(lower, "cod", "cash on delivery"),
                orderId = ShopDaily1970.extractOrderId(text)
            )
            return Classification(
                "shopping-compare", base.copy(shop = shop),
                if (shop.orderId == null) ShopDaily1970.missingQuestion(shop) else null
            )
        }

        // Prices.
        if (has(lower, "sona", "sone", "chandi", "gold", "silver")) {
            return Classification("gold-price", base)
        }
        if (has(lower, "petrol", "diesel", "cng")) {
            return Classification("fuel-price", base)
        }
        if (has(lower, "mandi") || (base.crop != null && has(lower, "bhav", "rate", "price", "daam"))) {
            return Classification("mandi-price", base)
        }

        // Cricket.
        if (has(lower, "cricket", "score", "ipl", "match ka score")) {
            return Classification("cricket-score", base)
        }

        // Currency.
        val currencyPair = extractCurrencyPair(text)
        if (currencyPair != null && has(lower, "kitne", "kitna", "convert", "rate", "me badlo", "hoga")) {
            return Classification(
                "currency",
                base.copy(currencyFrom = currencyPair.first, currencyTo = currencyPair.second)
            )
        }

        // AQI.
        if (has(lower, "aqi", "hawa ki quality", "air quality", "pollution")) {
            return Classification("aqi", base)
        }

        // Existing executors (hooks — named, not duplicated).
        if (has(lower, "mausam", "weather", "baarish", "barish", "temperature")) {
            return Classification("weather-hook", base)
        }
        if (has(lower, "translate", "anuvad", "tarjuma")) {
            return Classification("translate-hook", base)
        }

        // Everyday tools: EMI, percent, unit, calculator.
        if (has(lower, "emi", "kist", "loan") &&
            (base.amountRupees != null || Regex("[0-9]").containsMatchIn(lower))
        ) {
            return Classification("everyday-tools", base)
        }
        if (has(lower, "%", "percent", "pratishat")) {
            return Classification("everyday-tools", base)
        }
        if (Regex("[0-9]\\s*(km|kg|quintal|litre|liter|mile|acre|hectare|sqft|celsius|fahrenheit)\\b")
                .containsMatchIn(lower)
        ) {
            return Classification("everyday-tools", base)
        }
        if (EverydayTools.calculate(normaliseExpression(text)) != null &&
            has(lower, "+", "-", "*", "/", "jodo", "ghatao", "guna", "bhag", "hisaab", "calculate")
        ) {
            return Classification("everyday-tools", base)
        }

        return Classification(
            null, base,
            "Ye common-service me samajh nahi aaya — train/PNR, parcel, gaadi number, bill/recharge, shopping, UPI/kharcha, exam result, naukri, paas ki jagah, sona-petrol-mandi bhav, cricket score, currency ya hisaab me se kya check karna hai?"
        )
    }

    /** Hinglish arithmetic words -> operators for the calculator. */
    fun normaliseExpression(text: String): String {
        var out = text.lowercase(Locale.ROOT)
        out = out.replace(Regex("\\bjodo\\b|\\bplus\\b|\\baur\\b"), "+")
        out = out.replace(Regex("\\bghatao\\b|\\bminus\\b"), "-")
        out = out.replace(Regex("\\bguna\\b|\\binto\\b"), "*")
        out = out.replace(Regex("\\bbhag\\b|\\bdivide\\b"), "/")
        // Keep only the arithmetic run: drop leading words and
        // any trailing words ("250 * 4 kitna hoga" -> "250 * 4").
        val firstDigit = out.indexOfFirst { it.isDigit() || it == '(' }
        if (firstDigit < 0) return out.trim()
        val tail = out.substring(firstDigit)
        val end = tail.indexOfFirst { it !in "0123456789.+-*/() " }
        return (if (end >= 0) tail.substring(0, end) else tail).trim()
    }

    /**
     * The entity-built search query for BROWSER_SEARCH patterns.
     * Built ONLY from validated entities + pattern terms — never
     * the raw utterance, and a PNR/plate/consumer-id can never be
     * interpolated here (those patterns are OFFICIAL_PAGE).
     */
    fun searchQuery(patternId: String, entities: Entities): String? = when (patternId) {
        "flight-status" -> entities.flightNumber?.let { "flight $it status today" }
        "gold-price" -> listOfNotNull(
            "gold price today per 10 gram 24K 22K silver price", entities.city, "India"
        ).joinToString(" ")
        "fuel-price" -> listOfNotNull(
            "petrol diesel price today per litre", entities.city, "India"
        ).joinToString(" ")
        "mandi-price" -> listOfNotNull(
            entities.crop, "mandi bhav today modal price per quintal", entities.city
        ).joinToString(" ")
        "cricket-score" -> "cricket live score today India match"
        "bill-recharge" -> entities.biller?.let { "$it recharge plans India price validity" }
        "train-booking", "flight-booking", "bus-booking", "hotel-booking" ->
            entities.booking?.let { BookingPrepare1940.searchQuery(it) }
        "shopping-compare" -> entities.shop?.let { ShopDaily1970.searchQuery(it) }
        "exam-result", "job-search", "nearby-places" ->
            entities.slice4?.let { ResultsJobsNearby1990.searchQuery(it) }
        else -> null
    }
}
