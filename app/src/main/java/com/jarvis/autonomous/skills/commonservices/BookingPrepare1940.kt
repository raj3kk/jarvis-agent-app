package com.jarvis.autonomous.skills.commonservices

import java.util.Locale

/**
 * Common-services slice 2 (1.94.0) — "Book to payment gate":
 * train / flight / bus / hotel search-compare-prepare.
 *
 * The pattern is fixed and honest: search/compare card -> user
 * picks -> traveller details readied -> PARK at the payment
 * gate. Payment is always the user's own step in his own
 * app/site (SL-1: Jarvis never pays, never enters a PIN/card);
 * OTP human-only (SL-3); captcha human-assist (SL-4). After the
 * user books, the PNR/booking id is captured on-device and a
 * slice-1 tracking watch is offered. No price/availability is
 * ever invented here — numbers come from the page the user sees,
 * with landed-price (fare + fees + baggage) honesty and a
 * quote-expiry re-check before the payment park.
 *
 * Pure Kotlin — JVM unit-testable.
 */
object BookingPrepare1940 {

    enum class Kind(val patternId: String, val title: String) {
        TRAIN("train-booking", "Train ticket booking taiyaari"),
        FLIGHT("flight-booking", "Flight booking taiyaari"),
        BUS("bus-booking", "Bus ticket booking taiyaari"),
        HOTEL("hotel-booking", "Hotel booking taiyaari")
    }

    data class Route(val from: String, val to: String)

    data class BookingEntities(
        val kind: Kind,
        val route: Route? = null,
        val city: String? = null,
        val dateMs: Long? = null,
        val travelClass: String? = null,
        val quota: String? = null,
        val passengers: Int? = null,
        val tatkal: Boolean = false,
        val bookingId: String? = null
    )

    private val ROUTE_REGEX = Regex(
        "\\b([A-Za-z]{3,}(?: [A-Za-z]{3,})?)\\s+(?:se|to|-|–)\\s+([A-Za-z]{3,}(?: [A-Za-z]{3,})?)\\b",
        RegexOption.IGNORE_CASE
    )
    private val ROUTE_STOP = setOf(
        "ticket", "book", "booking", "train", "flight", "bus", "hotel",
        "karna", "kar", "hai", "chahiye", "kal", "aaj", "me", "ka", "ki",
        "sleeper", "tatkal", "general", "economy", "sasti", "sasta"
    )

    /** "Patna se Delhi" / "Delhi to Mumbai" -> route, else null. */
    fun extractRoute(text: String): Route? {
        for (m in ROUTE_REGEX.findAll(text)) {
            // Trim trailing/leading stop words a two-word city
            // capture may swallow ("Delhi train ticket" -> Delhi).
            fun trimStops(s: String): String {
                val words = s.trim().split(' ').toMutableList()
                while (words.size > 1 &&
                    words.last().lowercase(Locale.ROOT) in ROUTE_STOP
                ) words.removeAt(words.lastIndex)
                while (words.size > 1 &&
                    words.first().lowercase(Locale.ROOT) in ROUTE_STOP
                ) words.removeAt(0)
                return words.joinToString(" ")
            }
            val from = trimStops(m.groupValues[1])
            val to = trimStops(m.groupValues[2])
            val fromWord = from.substringAfterLast(' ').lowercase(Locale.ROOT)
            val toWord = to.substringBefore(' ').lowercase(Locale.ROOT)
            if (fromWord in ROUTE_STOP || toWord in ROUTE_STOP) continue
            fun cap(s: String) = s.split(' ').joinToString(" ") {
                it.lowercase(Locale.ROOT).replaceFirstChar { c -> c.uppercase(Locale.ROOT) }
            }
            if (cap(from) == cap(to)) continue
            return Route(cap(from), cap(to))
        }
        return null
    }

    private val CLASSES = listOf(
        "sleeper" to "Sleeper (SL)", "sl" to "Sleeper (SL)",
        "3ac" to "3AC", "3 ac" to "3AC", "2ac" to "2AC", "2 ac" to "2AC",
        "1ac" to "1AC", "1 ac" to "1AC", "ac chair" to "AC Chair (CC)",
        "chair car" to "Chair Car", "general" to "General",
        "economy" to "Economy", "business class" to "Business"
    )

    fun extractClass(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return CLASSES.firstOrNull { (word, _) ->
            Regex("\\b${Regex.escape(word)}\\b").containsMatchIn(lower)
        }?.second
    }

    fun extractQuota(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("tatkal") -> "Tatkal"
            lower.contains("ladies") || lower.contains("mahila") -> "Ladies"
            lower.contains("senior") || lower.contains("buzurg") -> "Senior Citizen"
            lower.contains("divyang") || lower.contains("handicap") -> "Divyang"
            else -> null
        }
    }

    fun extractPassengers(text: String): Int? {
        val m = Regex("\\b([1-9])\\s*(?:passenger|yaatri|yatri|log|aadmi|seat|ticket)\\b")
            .find(text.lowercase(Locale.ROOT)) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    /** Booking id / PNR capture after the user books (10-digit PNR or alnum id). */
    fun extractBookingId(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        if (!listOf("booking id", "booking ho", "book ho gaya", "ticket mil gaya", "ticket mil gayi")
                .any { lower.contains(it) }
        ) return null
        Regex("\\b[0-9]{10}\\b").find(text)?.let { return it.value }
        return Regex("\\b[A-Z0-9]{6,12}\\b").find(text.uppercase(Locale.ROOT))?.value
    }

    /** Major station codes — resolution aid only, IRCTC page governs. */
    val STATION_CODES: Map<String, String> = mapOf(
        "patna" to "PNBE", "delhi" to "NDLS", "new delhi" to "NDLS",
        "mumbai" to "CSMT", "kolkata" to "HWH", "howrah" to "HWH",
        "chennai" to "MAS", "bengaluru" to "SBC", "bangalore" to "SBC",
        "hyderabad" to "HYB", "ahmedabad" to "ADI", "pune" to "PUNE",
        "jaipur" to "JP", "lucknow" to "LKO", "kanpur" to "CNB",
        "varanasi" to "BSB", "prayagraj" to "PRYJ", "allahabad" to "PRYJ",
        "gaya" to "GAYA", "muzaffarpur" to "MFP", "darbhanga" to "DBG",
        "purnea" to "PRNA", "katihar" to "KIR", "bhagalpur" to "BGP",
        "ranchi" to "RNC", "dhanbad" to "DHN", "guwahati" to "GHY",
        "indore" to "INDB", "bhopal" to "BPL", "nagpur" to "NGP",
        "surat" to "ST", "kochi" to "ERS", "thiruvananthapuram" to "TVC",
        "bhubaneswar" to "BBS", "chandigarh" to "CDG", "amritsar" to "ASR",
        "gorakhpur" to "GKP", "agra" to "AGC", "jabalpur" to "JBP"
    )

    fun stationCode(city: String): String? =
        STATION_CODES[city.trim().lowercase(Locale.ROOT)]

    fun waitlistExplainHinglish(): String =
        "Waiting list (WL) matlab seat pakki nahi hai — chart bante samay " +
            "confirm ho sakti hai. RAC me aadhi seat (baith kar safar) milti hai. " +
            "Chart ke baad bhi waiting rahi to e-ticket apne aap cancel + refund hota hai."

    fun tatkalLineHinglish(): String =
        "Tatkal booking yatra se ek din pehle khulti hai (AC subah 10 baje, " +
            "non-AC 11 baje — IRCTC page par confirm karna). Main pehle se detail " +
            "taiyaar rakh dunga, lekin machine-speed submit nahi karunga — IRCTC " +
            "anti-bot account band kar sakta hai. Login/captcha/payment aapka step hai."

    fun paymentGateLine(): String =
        "Payment gate par ruk gaya hun — paisa aap khud apne app/site me doge. " +
            "Main kabhi payment, UPI PIN, card ya OTP nahi daalta. " +
            "Price payment se pehle ek baar phir padh lena — quote badal sakta hai."

    fun landedPriceLine(kind: Kind): String = when (kind) {
        Kind.TRAIN -> "Kul kharcha = fare + IRCTC convenience fee. Doosri site/app " +
            "par wahi ticket mehnga pad sakta hai — fee mila kar tulna karna."
        Kind.FLIGHT -> "Kul kharcha = ticket + baggage + seat/meal jaise add-on + " +
            "convenience fee. Sasta dikhne wala fare aksar bina baggage ka hota hai."
        Kind.BUS -> "Kul kharcha = fare + booking fee. State RTC ki site par fee " +
            "kam/zero ho sakti hai — dono jagah kul mila kar dekho."
        Kind.HOTEL -> "Kul kharcha = kamra + tax + fees. Cancellation policy aur " +
            "pay-at-hotel hai ya nahi, booking se pehle padh lena."
    }

    /** Compare sources per kind (official first, honest fee note). */
    fun compareSources(kind: Kind): List<Pair<String, String>> = when (kind) {
        Kind.TRAIN -> listOf(
            "IRCTC (official)" to "https://www.irctc.co.in/nget/train-search",
            "RailOne / ixigo (tulna ke liye)" to "https://www.ixigo.com/trains"
        )
        Kind.FLIGHT -> listOf(
            "Google Flights (tulna)" to "https://www.google.com/travel/flights",
            "Airline ki apni site (booking ke liye aksar behtar)" to ""
        )
        Kind.BUS -> listOf(
            "redBus (tulna)" to "https://www.redbus.in/",
            "State RTC ki official site" to ""
        )
        Kind.HOTEL -> listOf(
            "MakeMyTrip / Goibibo (tulna)" to "https://www.makemytrip.com/hotels/",
            "Booking.com / Agoda (tulna)" to "https://www.booking.com/"
        )
    }

    /** Entity-built search query — route/city/date words only, never ids. */
    fun searchQuery(e: BookingEntities): String? {
        val route = e.route
        return when (e.kind) {
            Kind.TRAIN -> route?.let {
                "trains ${it.from} to ${it.to} ${e.travelClass ?: ""} availability fare IRCTC"
            }
            Kind.FLIGHT -> route?.let { "flights ${it.from} to ${it.to} cheapest fare baggage" }
            Kind.BUS -> route?.let { "bus ${it.from} to ${it.to} fare timing redBus RTC" }
            Kind.HOTEL -> (e.city ?: route?.to)?.let { "hotels in $it price cancellation pay at hotel" }
        }?.replace(Regex("\\s+"), " ")?.trim()
    }

    fun missingQuestion(e: BookingEntities): String? = when {
        e.kind == Kind.HOTEL && e.city == null && e.route == null ->
            "Kis sheher me hotel chahiye, aur kis tareekh ko?"
        e.kind != Kind.HOTEL && e.route == null ->
            "Kahan se kahan jana hai? Jaise: Patna se Delhi, aur kis tareekh ko?"
        e.dateMs == null ->
            "Kis tareekh ko jana hai? Tareekh batao (jaise 20/12/2026), phir " +
                "search karke tulna dikhata hun — payment aap khud karoge."
        else -> null
    }

    fun prepareCardLines(e: BookingEntities): List<String> {
        val lines = ArrayList<String>()
        val route = e.route
        if (route != null) {
            var line = "${route.from} → ${route.to}"
            if (e.kind == Kind.TRAIN) {
                val a = stationCode(route.from); val b = stationCode(route.to)
                if (a != null && b != null) line += " ($a → $b)"
            }
            e.travelClass?.let { line += " · $it" }
            e.quota?.let { line += " · $it quota" }
            e.passengers?.let { line += " · $it yaatri" }
            lines.add(line)
        } else if (e.city != null) {
            lines.add("${e.city} me hotel")
        }
        lines.add("Tulna: " + compareSources(e.kind).joinToString(" · ") { it.first })
        lines.add(landedPriceLine(e.kind))
        if (e.kind == Kind.TRAIN) lines.add(waitlistExplainHinglish())
        if (e.tatkal) lines.add(tatkalLineHinglish())
        lines.add(
            "Pasand chun lo, yaatri detail taiyaar kar dunga, phir payment gate " +
                "par rukunga."
        )
        lines.add(paymentGateLine())
        lines.add(
            "Booking ho jaye to PNR/booking id bata dena — yahin save karke " +
                "status par nazar rakhunga."
        )
        return lines
    }

    fun watchCommand(kind: Kind, bookingId: String): String = when (kind) {
        Kind.TRAIN -> "PNR $bookingId ka status check karke batao"
        else -> "Meri ${kind.title} booking $bookingId ka status check karke batao"
    }
}
