package com.jarvis.autonomous.skills.commonservices

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Common-services TOP SLICE — the ServicePattern registry.
 *
 * One pattern shape for every "roz-marra" service (train, PNR,
 * vehicle, bills, prices, scores…): intent -> entities -> source
 * (keyless API or a browser tab with a purpose) -> login-wall
 * handling -> extract schema (named fields) -> structured result
 * card (source + checked-at, honest status) -> optional watch.
 *
 * Why a registry instead of bespoke code per service: the gap
 * audit (2026-12-11) found 49 of 61 catalogue skills are playbook
 * text and every transactional one stops at search+link. Patterns
 * are the deterministic half: entity validation, source choice,
 * park rules and card honesty live in code, so the planner cannot
 * improvise a status, a price or a date.
 *
 * Safety lines baked into every pattern:
 * - SL-1: Jarvis never pays, never enters a PIN/card. Booking and
 *   bill patterns are prepare-only and park at payment.
 * - SL-3: OTP is human-only — a login wall parks, never auto-fills.
 * - SL-4: captcha is human-assist only — surface and park.
 * - ToS-honest sources only: official API, official public page,
 *   or the user's own browser session at human pace. PNRs and
 *   plate numbers never go to a search engine or an unofficial
 *   API (irctc.dev is UNVERIFIED — not used).
 * - Vehicle data is masked-owner only, exactly what Parivahan
 *   shows; nothing here promises owner name/address/phone.
 * - Personal lookups stay on-device; no hub retention.
 *
 * Pure Kotlin — zero Android imports — JVM unit-testable.
 */
object ServicePatternRegistry {

    /** How a pattern reaches its source. */
    enum class SourceKind {
        /** Keyless public API, fetched deterministically on-device. */
        KEYLESS_API,

        /** Official page in the user's own browser session (human pace). */
        OFFICIAL_PAGE,

        /**
         * Entity-built web search answered from extracted result
         * cards (BrowserSearchAnswer). The query is built from
         * validated entities, never the raw utterance, and never
         * carries a PNR, plate or consumer id.
         */
        BROWSER_SEARCH,

        /** Pure on-device computation (calculator, unit, EMI). */
        ON_DEVICE,

        /** An existing deterministic executor owns it (weather, translate). */
        EXISTING_EXECUTOR
    }

    /** What happens when the source asks for a human step. */
    enum class LoginWall {
        /** No login needed for the read. */
        NONE,

        /** Saved session/vault may carry it; OTP/captcha still park. */
        SESSION_OR_PARK,

        /** Always a human step (OTP + captcha by design, e.g. VAHAN). */
        HUMAN_STEP_ALWAYS
    }

    data class ServicePattern(
        val id: String,
        /** Hinglish title — also the browser-tab purpose label. */
        val title: String,
        val sourceKind: SourceKind,
        /** Source name shown on every card ("NTES (Indian Railways)"). */
        val sourceName: String,
        /** Official page URL for OFFICIAL_PAGE patterns, else null. */
        val sourceUrl: String?,
        val loginWall: LoginWall,
        /** Named fields the extract step looks for (the schema). */
        val extractFields: List<String>,
        /** True when a saved entity + re-check watch makes sense. */
        val watchable: Boolean,
        /** True when the flow prepares but must park before money. */
        val prepareOnly: Boolean,
        /** Catalogue skill that exposes this pattern (silent use). */
        val skillId: String
    )

    val PATTERNS: List<ServicePattern> = listOf(
        ServicePattern(
            id = "pnr-status",
            title = "PNR status",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "NTES / Indian Railways enquiry",
            sourceUrl = "https://enquiry.indianrail.gov.in/mntes/",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("train", "journey date", "chart status", "berth/seat", "passenger status"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-train-enquiry"
        ),
        ServicePattern(
            id = "train-running",
            title = "Train running status",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "NTES Spot Your Train (Indian Railways)",
            sourceUrl = "https://enquiry.indianrail.gov.in/mntes/",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("current station", "delay", "expected arrival", "platform"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-train-enquiry"
        ),
        ServicePattern(
            id = "train-enquiry",
            title = "Train enquiry / booking taiyaari",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "IRCTC train search (official)",
            sourceUrl = "https://www.irctc.co.in/nget/train-search",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("trains between stations", "departure/arrival", "class availability", "fare"),
            watchable = false,
            prepareOnly = true,
            skillId = "cat-train-enquiry"
        ),
        // Slice 2 (1.94.0): book-to-payment-gate, prepareOnly.
        ServicePattern(
            id = "train-booking",
            title = "Train ticket booking taiyaari",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "IRCTC train search (official) + tulna",
            sourceUrl = "https://www.irctc.co.in/nget/train-search",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("trains", "class availability", "fare + convenience fee", "WL/RAC"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-booking-prepare"
        ),
        ServicePattern(
            id = "flight-booking",
            title = "Flight booking taiyaari",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "Google Flights tulna + airline site",
            sourceUrl = "https://www.google.com/travel/flights",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("flights", "landed price", "baggage", "cancellation"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-booking-prepare"
        ),
        ServicePattern(
            id = "bus-booking",
            title = "Bus ticket booking taiyaari",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "redBus tulna + state RTC official site",
            sourceUrl = "https://www.redbus.in/",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("buses", "fare + fee", "seat", "boarding point"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-booking-prepare"
        ),
        ServicePattern(
            id = "hotel-booking",
            title = "Hotel booking taiyaari",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "MMT/Goibibo/Booking tulna (kul price + cancellation)",
            sourceUrl = "https://www.makemytrip.com/hotels/",
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("hotels", "total price + tax", "cancellation", "pay-at-hotel"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-booking-prepare"
        ),
        ServicePattern(
            id = "flight-status",
            title = "Flight status",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Web search (airline/airport pages)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("status", "departure/arrival time", "terminal/gate", "delay"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "courier-tracking",
            title = "Parcel / courier tracking",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "Carrier official tracking page + shipment SMS",
            sourceUrl = null, // per-carrier homepage from PackageTrackingPolicy
            loginWall = LoginWall.NONE,
            extractFields = listOf("carrier", "latest status", "location", "expected delivery"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-package-tracking"
        ),
        ServicePattern(
            id = "vehicle-details",
            title = "Gaadi details (number plate se)",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "Parivahan / VAHAN — Know Your Vehicle Details (MoRTH)",
            sourceUrl = "https://parivahan.gov.in/parivahan/",
            loginWall = LoginWall.HUMAN_STEP_ALWAYS,
            extractFields = listOf(
                "vehicle class", "fuel", "registration date", "RTO",
                "insurance validity", "PUC validity", "fitness validity", "hypothecation"
            ),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-vehicle-details"
        ),
        ServicePattern(
            id = "gold-price",
            title = "Sona/chandi ka bhav",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Web search (dated price pages)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("24K rate per 10g", "22K rate per 10g", "silver rate", "rate date", "city"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "fuel-price",
            title = "Petrol/diesel ka rate",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Web search (dated city price pages)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("petrol price/litre", "diesel price/litre", "city", "rate date"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "mandi-price",
            title = "Mandi bhav",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Web search (Agmarknet/mandi pages)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("crop", "mandi", "modal price/quintal", "min-max", "rate date"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "currency",
            title = "Currency conversion",
            sourceKind = SourceKind.KEYLESS_API,
            sourceName = "Frankfurter (ECB/central-bank daily rates)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("rate", "converted amount", "rate date"),
            watchable = false,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "aqi",
            title = "Hawa ki quality (AQI)",
            sourceKind = SourceKind.KEYLESS_API,
            sourceName = "Open-Meteo air quality (modelled)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("US AQI", "PM2.5", "city"),
            watchable = false,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "everyday-tools",
            title = "Calculator / unit / EMI",
            sourceKind = SourceKind.ON_DEVICE,
            sourceName = "On-device hisaab",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("result"),
            watchable = false,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "bill-recharge",
            title = "Bill / recharge",
            sourceKind = SourceKind.OFFICIAL_PAGE,
            sourceName = "Biller / operator / user ke UPI app me",
            sourceUrl = null,
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("biller", "amount due", "due date", "validity"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-bills-recharge"
        ),
        ServicePattern(
            id = "cricket-score",
            title = "Cricket score",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Web search (live score pages)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("teams", "score", "overs", "result/next match"),
            watchable = true,
            prepareOnly = false,
            skillId = "cat-roz-marra-lookup"
        ),
        ServicePattern(
            id = "weather-hook",
            title = "Mausam",
            sourceKind = SourceKind.EXISTING_EXECUTOR,
            sourceName = "Open-Meteo (WEATHER_NEWS executor)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("temperature", "forecast"),
            watchable = false,
            prepareOnly = false,
            skillId = "cat-weather-news"
        ),
        ServicePattern(
            id = "translate-hook",
            title = "Translation",
            sourceKind = SourceKind.EXISTING_EXECUTOR,
            sourceName = "ML Kit on-device (TRANSLATE executor)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("translated text"),
            watchable = false,
            prepareOnly = false,
            skillId = "cat-translation"
        ),
        // Slice 3 (1.97.0): shopping + daily-money, prepareOnly.
        ServicePattern(
            id = "shopping-compare",
            title = "Shopping tulna / checkout taiyaari",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Amazon/Flipkart/Meesho aadi tulna (kul landed price)",
            sourceUrl = null,
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("product", "landed price", "delivery", "return policy", "seller"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-shopping-compare"
        ),
        ServicePattern(
            id = "daily-money",
            title = "Roz ka paisa (UPI / kharcha)",
            sourceKind = SourceKind.ON_DEVICE,
            sourceName = "User ka UPI app / bank SMS (phone par hi)",
            sourceUrl = null,
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("vpa", "amount", "kharcha total"),
            watchable = false,
            prepareOnly = true,
            skillId = "cat-daily-money"
        ),
        // Slice 4 (1.99.0): result/job/nearby, prepareOnly.
        ServicePattern(
            id = "exam-result",
            title = "Exam result taiyaari",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Board/exam ki official site (.gov.in/.nic.in)",
            sourceUrl = null,
            loginWall = LoginWall.HUMAN_STEP_ALWAYS,
            extractFields = listOf("board/exam", "class", "year", "official result link"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-exam-result"
        ),
        ServicePattern(
            id = "job-search",
            title = "Naukri / job khoj taiyaari",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Official notification (sarkari) / job suchna",
            sourceUrl = null,
            loginWall = LoginWall.SESSION_OR_PARK,
            extractFields = listOf("role", "qualification", "eligibility", "last date"),
            watchable = true,
            prepareOnly = true,
            skillId = "cat-job-search"
        ),
        ServicePattern(
            id = "nearby-places",
            title = "Paas me jagah khoj",
            sourceKind = SourceKind.BROWSER_SEARCH,
            sourceName = "Sheher/area se jagah suchna (exact location nahi)",
            sourceUrl = null,
            loginWall = LoginWall.NONE,
            extractFields = listOf("category", "city/area", "address", "phone", "timing"),
            watchable = false,
            prepareOnly = true,
            skillId = "cat-nearby-places"
        )
    )

    private val BY_ID: Map<String, ServicePattern> = PATTERNS.associateBy { it.id }

    fun byId(id: String): ServicePattern? = BY_ID[id]

    /** Honest outcome of one pattern run — never a silent success. */
    enum class CardStatus {
        /** Fresh value read from the source just now. */
        OK,

        /** A saved/older value, labelled with its checked-at time. */
        STALE,

        /** Source could not be read; no value is claimed. */
        UNAVAILABLE,

        /** Waiting on the user's own step (OTP/captcha/login/payment). */
        PARKED
    }

    /**
     * The structured result card every pattern returns. [lines]
     * carry only values actually read (or computed on-device);
     * [source] + [checkedAtMs] ride every live number; [nextStep]
     * names the exact human step when parked, or the watch offer.
     */
    data class ResultCard(
        val patternId: String,
        val title: String,
        val status: CardStatus,
        val lines: List<String>,
        val source: String,
        val checkedAtMs: Long,
        val nextStep: String = ""
    ) {
        /** Chat/speak text: title, lines, source + checked-at, next step. */
        fun format(): String {
            val sb = StringBuilder(title)
            for (line in lines) sb.append("\n").append(line)
            sb.append("\nSource: ").append(source)
            sb.append(" · check kiya: ").append(formatCheckedAt(checkedAtMs))
            if (status == CardStatus.STALE) sb.append(" (purana data hai, fresh check baki hai)")
            if (nextStep.isNotBlank()) sb.append("\n").append(nextStep)
            return sb.toString()
        }
    }

    /** "11 Dec, 2:42 pm" in the device zone the caller passes (IST default in tests). */
    fun formatCheckedAt(ms: Long, zone: TimeZone = TimeZone.getDefault()): String {
        if (ms <= 0L) return "samay pata nahi"
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
        fmt.timeZone = zone
        return fmt.format(Date(ms)).lowercase(Locale.ENGLISH)
    }

    /**
     * A saved entity the user asked Jarvis to keep an eye on.
     * [entityKey] is the on-device identity (PNR, plate, AWB, bill
     * id…); it never leaves the phone. [watchCommand] is the plain
     * command a LocalScheduler firing replays through the normal
     * planner chain — no second scheduler, no hidden execution.
     */
    data class SavedEntity(
        val patternId: String,
        val entityKey: String,
        val label: String,
        val lastSummary: String,
        val lastCheckedMs: Long,
        val watchJobId: String = "",
        val expiryMs: Long = 0L
    )

    /**
     * The re-check command for a watch firing. Plain user language
     * so the planner routes it back to COMMON_SERVICE; carries the
     * entity the user themselves saved (on-device scheduler only).
     */
    fun watchCommand(patternId: String, entityKey: String, label: String): String =
        when (patternId) {
            "pnr-status" -> "PNR $entityKey ka status check karke batao"
            "train-running" -> "Train $entityKey kahan hai, running status batao"
            "flight-status" -> "Flight $entityKey ka status batao"
            "courier-tracking" -> "Parcel $entityKey kahan hai, track karke batao"
            "vehicle-details" -> "Meri gaadi $entityKey ki insurance/PUC expiry check karke batao"
            "bill-recharge" -> "$label ka bill/recharge due hai, check karke batao"
            "gold-price" -> "Aaj sone ka bhav batao"
            "fuel-price" -> "Aaj petrol diesel ka rate batao"
            "mandi-price" -> "$label ka mandi bhav batao"
            "cricket-score" -> "Cricket score batao"
            "train-booking" -> "PNR $entityKey ka status check karke batao"
            "flight-booking", "bus-booking", "hotel-booking" ->
                "Meri booking $entityKey ka status check karke batao"
            "shopping-compare" -> "Mera order $entityKey kahan hai, delivery status batao"
            "exam-result" -> "$label ka result official site par check karke batao"
            "job-search" -> "$label naukri ki taza suchna aur aakhri tareekh batao"
            else -> "$label check karke batao"
        }

    /** Mask all but the last 4 chars for display (consumer ids, PNR in lists). */
    fun maskTail(value: String, visible: Int = 4): String {
        val clean = value.trim()
        if (clean.length <= visible) return clean
        return "•".repeat(clean.length - visible) + clean.takeLast(visible)
    }
}
