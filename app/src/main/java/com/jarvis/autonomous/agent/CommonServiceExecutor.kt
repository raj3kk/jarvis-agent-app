package com.jarvis.autonomous.agent

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.jarvis.autonomous.data.CommonServiceStore
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.PackageStore
import com.jarvis.autonomous.data.UpiPaymentPolicy
import com.jarvis.autonomous.data.WeatherClient
import com.jarvis.autonomous.skills.commonservices.BookingPrepare1940
import com.jarvis.autonomous.skills.commonservices.CommonServiceClient
import com.jarvis.autonomous.skills.commonservices.CommonServicePolicy
import com.jarvis.autonomous.data.UpiSmsPolicy
import com.jarvis.autonomous.data.UpiSmsReader
import com.jarvis.autonomous.skills.commonservices.EverydayTools
import com.jarvis.autonomous.skills.commonservices.ResultsJobsNearby1990
import com.jarvis.autonomous.skills.commonservices.ShopDaily1970
import com.jarvis.autonomous.skills.commonservices.ServicePatternRegistry
import com.jarvis.autonomous.skills.tracking.PackageTrackingPolicy
import java.net.URLEncoder
import java.util.Locale

/**
 * Common-services TOP SLICE — the COMMON_SERVICE executor.
 *
 * Thin Android edge over the pure pattern engine
 * (skills/commonservices/): classification and entity validation
 * already happened in [CommonServicePolicy]; this class only
 * runs the chosen pattern — keyless API fetch, official page in
 * the user's browser session, entity-built browser search,
 * on-device tools, saved-entity/watch writes — and posts ONE
 * structured result card (source + checked-at + honest status).
 *
 * Kept out of JarvisAgentEngine's dispatch body on purpose: the
 * engine branch is a few lines, so rebasing over the queued
 * samajhdar PR (#71, which rewrites engine/prompt areas) stays
 * additive. Browser loading and chat posting are callbacks into
 * the engine's existing paths (background tab + grounded search
 * answer + captcha human-assist all inherited, none rebuilt).
 *
 * Safety: never pays (SL-1 — bill/booking park at payment, UPI
 * link only opens the user's own app), OTP human-only (SL-3),
 * captcha human-assist (SL-4), PNR/plate never in a search query
 * or a log line (details below carry pattern ids only).
 */
class CommonServiceExecutor(
    private val context: Context,
    private val browserLoad: suspend (url: String, speakSummary: Boolean, question: String) -> String,
    private val postChat: (String) -> Unit
) {

    data class Outcome(val ok: Boolean, val detail: String)

    suspend fun run(rawText: String): Outcome {
        val now = System.currentTimeMillis()
        val classification = CommonServicePolicy.classify(rawText)
        val patternId = classification.patternId
        val entities = classification.entities

        if (entities.wantsList && patternId == null) return listSaved()
        if (patternId == null) {
            postChat(classification.missingQuestion ?: "Kya check karna hai?")
            return Outcome(false, "COMMON_SERVICE -> unclassified, asked")
        }
        val pattern = ServicePatternRegistry.byId(patternId)
            ?: return Outcome(false, "COMMON_SERVICE -> unknown pattern $patternId")
        if (classification.missingQuestion != null) {
            postChat(classification.missingQuestion)
            return Outcome(false, "COMMON_SERVICE($patternId) -> missing entity, asked")
        }

        return when (patternId) {
            "pnr-status", "train-running", "train-enquiry", "vehicle-details" ->
                officialPage(pattern, entities, now)
            "flight-status", "gold-price", "fuel-price", "mandi-price", "cricket-score" ->
                browserSearch(pattern, entities, now)
            "courier-tracking" -> courier(pattern, entities, now)
            "currency" -> currency(pattern, entities, rawText, now)
            "aqi" -> aqi(pattern, entities, now)
            "everyday-tools" -> everydayTools(pattern, rawText, now)
            "train-booking", "flight-booking", "bus-booking", "hotel-booking" ->
                bookingPrepare(pattern, entities, now)
            "bill-recharge" -> bill(pattern, entities, rawText, now)
            "shopping-compare" -> shopping(pattern, entities, now)
            "daily-money" -> dailyMoney(pattern, entities, now)
            "exam-result", "job-search", "nearby-places" ->
                slice4Prepare(pattern, entities, now)
            "weather-hook" -> weather(pattern, entities, now)
            "translate-hook" -> {
                postChat(
                    "Translation on-device hota hai — bolo: \"translate karo: <text>\" " +
                        "aur kis language me chahiye (Hindi/English)."
                )
                Outcome(true, "COMMON_SERVICE(translate-hook) -> routed to TRANSLATE")
            }
            else -> Outcome(false, "COMMON_SERVICE -> no executor for $patternId")
        }
    }

    // ---- Pattern runners -------------------------------------------------

    /**
     * Official page in the user's own session. The card parks
     * honestly: login/OTP/captcha/payment are the user's step,
     * and the browser layer's own captcha assist takes over when
     * a challenge appears. The entity is saved on-device so a
     * watch/re-check needs no re-typing.
     */
    private suspend fun officialPage(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val (entityKey, label) = when (pattern.id) {
            "pnr-status" -> entities.pnr!! to "PNR ${ServicePatternRegistry.maskTail(entities.pnr)}"
            "train-running" -> entities.trainNumber!! to "Train ${entities.trainNumber}"
            "vehicle-details" -> entities.plate!! to "Gaadi ${entities.plate}"
            else -> "" to pattern.title
        }
        val lines = when (pattern.id) {
            "pnr-status" -> listOf(
                "$label ka status official NTES enquiry par khol raha hun.",
                "Page par PNR daalna / captcha aaye to wo aapka step hai — main OTP/captcha kabhi nahi bharta."
            )
            "train-running" -> listOf(
                "$label ki live position official NTES Spot Your Train par khol raha hun.",
                "Delay/platform wahi page dikhayega — main andaza nahi lagaunga."
            )
            "vehicle-details" -> listOf(
                "$label ki details Parivahan (sarkari) par khol raha hun.",
                "Mobile OTP + captcha aapko daalna hoga. Owner ka naam aadha chhupa hua hi dikhta hai — pura naam/address/phone sarkari page par nahi milta, aur main uska vaada nahi karta.",
                "Insurance/PUC/fitness expiry wahi dikhegi; expiry date bata do to reminder laga dunga."
            )
            else -> listOf(
                "IRCTC official train search khol raha hun — trains, seat availability aur fare wahi dikhega.",
                "Booking taiyaar kar dunga, lekin login/captcha aur payment aapka step hai — main kabhi payment ya PIN nahi daalta."
            )
        }
        var nextStep = ""
        if (entityKey.isNotBlank()) {
            nextStep = saveAndMaybeWatch(pattern, entityKey, label, lines.first(), entities, now)
        }
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.PARKED,
            lines = lines,
            source = pattern.sourceName,
            checkedAtMs = now,
            nextStep = nextStep
        )
        postChat(card.format())
        val url = pattern.sourceUrl ?: return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> card only")
        val result = browserLoad(url, true, pattern.title)
        return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> official page: ${result.take(80)}")
    }

    /**
     * Slice 2 book-to-payment-gate: compare card + source site in
     * the user's session, then PARK. Payment/PIN/OTP/captcha are
     * the user's step (SL-1/3/4). A stated booking id/PNR is
     * captured on-device with a tracking watch.
     */
    private suspend fun bookingPrepare(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val booking = entities.booking
            ?: return Outcome(false, "COMMON_SERVICE(${pattern.id}) -> no booking entities")
        val bid = booking.bookingId
        if (bid != null) {
            val label = "${pattern.title} ${ServicePatternRegistry.maskTail(bid)}"
            val next = saveAndMaybeWatch(
                pattern, bid, label, "Booking id note ho gaya", entities, now
            )
            val card = ServicePatternRegistry.ResultCard(
                patternId = pattern.id, title = pattern.title,
                status = ServicePatternRegistry.CardStatus.OK,
                lines = listOf(
                    "Booking id note kar liya (phone par hi hai, masked dikhega).",
                    "Status poochhne par official page par check karke bataunga."
                ),
                source = pattern.sourceName, checkedAtMs = now, nextStep = next
            )
            postChat(card.format())
            return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> booking id captured")
        }
        val lines = BookingPrepare1940.prepareCardLines(booking)
        val key = booking.route?.let { "${it.from}-${it.to}" }
            ?: booking.city ?: pattern.id
        val next = saveAndMaybeWatch(
            pattern, key, pattern.title, lines.firstOrNull().orEmpty(), entities, now
        )
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id, title = pattern.title,
            status = ServicePatternRegistry.CardStatus.PARKED,
            lines = lines, source = pattern.sourceName,
            checkedAtMs = now, nextStep = next
        )
        postChat(card.format())
        val url = pattern.sourceUrl
            ?: return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> card only")
        val query = CommonServicePolicy.searchQuery(pattern.id, entities) ?: pattern.title
        val result = browserLoad(url, true, query)
        return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> compare page: ${result.take(80)}")
    }

    /** Entity-built search answered from extracted result cards. */
    private suspend fun browserSearch(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val query = CommonServicePolicy.searchQuery(pattern.id, entities)
            ?: return Outcome(false, "COMMON_SERVICE(${pattern.id}) -> no query entities")
        val label = when (pattern.id) {
            "flight-status" -> "Flight ${entities.flightNumber}"
            "mandi-price" -> "${entities.crop ?: "Fasal"} mandi bhav"
            else -> pattern.title
        }
        var nextStep = "Rate/status ke saath uski date zaroor dekhna — purana rate aaj ka nahi hota."
        if (pattern.watchable) {
            val key = entities.flightNumber ?: entities.crop ?: pattern.id
            val watchLine = saveAndMaybeWatch(pattern, key, label, label, entities, now)
            if (watchLine.isNotBlank()) nextStep = watchLine
        }
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.OK,
            lines = listOf("$label check kar raha hun — jo milega source ke saath bataunga, andaza nahi."),
            source = pattern.sourceName,
            checkedAtMs = now,
            nextStep = nextStep
        )
        postChat(card.format())
        val url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")
        val result = browserLoad(url, true, query)
        return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> search: ${result.take(80)}")
    }

    private suspend fun courier(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val awb = entities.awb!!
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier(awb)
            ?: return Outcome(false, "COMMON_SERVICE(courier) -> carrier unknown")
        val stored = PackageStore(context).load().firstOrNull { it.awb == awb }
        val lines = mutableListOf<String>()
        if (stored != null) {
            lines += PackageTrackingPolicy.formatParcel(
                stored.awb, stored.carrierName, stored.status, stored.mediumConfidence
            )
            lines += "Ye last shipment SMS ka status hai."
        } else {
            val maybe = if (confidence == PackageTrackingPolicy.Confidence.MEDIUM) " lag raha hai" else ""
            lines += "AWB $awb (${carrier.name}$maybe) — abhi tak iska shipment SMS nahi mila."
        }
        lines += "Live status ke liye ${carrier.name} ki official tracking page khol raha hun — wahan AWB daalna hoga."
        val nextStep = saveAndMaybeWatch(
            pattern, awb, "Parcel $awb (${carrier.name})", lines.first(), entities, now
        )
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = if (stored != null) {
                ServicePatternRegistry.CardStatus.STALE
            } else {
                ServicePatternRegistry.CardStatus.PARKED
            },
            lines = lines,
            source = pattern.sourceName,
            checkedAtMs = stored?.lastSeenMs?.takeIf { it > 0 } ?: now,
            nextStep = nextStep
        )
        postChat(card.format())
        val result = browserLoad(carrier.trackingUrl, true, "${carrier.name} tracking $awb")
        return Outcome(true, "COMMON_SERVICE(courier) -> carrier page: ${result.take(80)}")
    }

    private suspend fun currency(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        rawText: String,
        now: Long
    ): Outcome {
        val from = entities.currencyFrom ?: "USD"
        val to = entities.currencyTo ?: "INR"
        val amount = Regex("[0-9][0-9,]*(?:\\.[0-9]+)?").find(rawText)
            ?.value?.replace(",", "")?.toDoubleOrNull() ?: 1.0
        val rate = CommonServiceClient.fetchCurrencyRate(from, to)
        if (rate == null) {
            val card = ServicePatternRegistry.ResultCard(
                patternId = pattern.id,
                title = pattern.title,
                status = ServicePatternRegistry.CardStatus.UNAVAILABLE,
                lines = listOf("$from se $to ka rate abhi nahi mila — network check karke dobara bolo. Andaza nahi lagaunga."),
                source = pattern.sourceName,
                checkedAtMs = now
            )
            postChat(card.format())
            return Outcome(false, "COMMON_SERVICE(currency) -> rate unavailable")
        }
        val converted = EverydayTools.convertCurrency(amount, rate.rate)
        val lines = listOf(
            "1 $from = ${EverydayTools.formatNumber(rate.rate)} $to (rate date: ${rate.rateDate})",
            "${EverydayTools.formatNumber(amount)} $from = " +
                (if (to == "INR" && converted != null) {
                    EverydayTools.formatRupees(converted)
                } else {
                    "${EverydayTools.formatNumber(converted ?: 0.0)} $to"
                })
        )
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.OK,
            lines = lines,
            source = pattern.sourceName,
            checkedAtMs = now,
            nextStep = "Ye roz ka official fixing rate hai, bank/exchange ka rate thoda alag hoga."
        )
        postChat(card.format())
        return Outcome(true, "COMMON_SERVICE(currency) -> $from/$to ${rate.rateDate}")
    }

    private suspend fun aqi(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val prefs = JarvisPreferences(context)
        val city = entities.city ?: prefs.weatherCity.trim().ifBlank { null }
        if (city == null) {
            postChat("Kis sheher ki hawa (AQI) bataun? Sheher ka naam bolo.")
            return Outcome(false, "COMMON_SERVICE(aqi) -> no city")
        }
        val geo = WeatherClient.geocode(city)
        val report = geo?.let { CommonServiceClient.fetchAqi(it.name, it.latitude, it.longitude) }
        if (report == null) {
            val card = ServicePatternRegistry.ResultCard(
                patternId = pattern.id,
                title = pattern.title,
                status = ServicePatternRegistry.CardStatus.UNAVAILABLE,
                lines = listOf("$city ka AQI abhi nahi mila — sheher ka naam ya network check karke dobara bolo."),
                source = pattern.sourceName,
                checkedAtMs = now
            )
            postChat(card.format())
            return Outcome(false, "COMMON_SERVICE(aqi) -> unavailable")
        }
        val lines = mutableListOf(
            "${report.city} AQI ${report.usAqi} — ${CommonServiceClient.aqiBand(report.usAqi)}"
        )
        report.pm25?.let { lines += "PM2.5 ${EverydayTools.formatNumber(it)} µg/m³" }
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.OK,
            lines = lines,
            source = pattern.sourceName + " (model estimate, CPCB station reading nahi)",
            checkedAtMs = now
        )
        postChat(card.format())
        return Outcome(true, "COMMON_SERVICE(aqi) -> ${report.city} ${report.usAqi}")
    }

    private fun everydayTools(
        pattern: ServicePatternRegistry.ServicePattern,
        rawText: String,
        now: Long
    ): Outcome {
        val lower = rawText.lowercase(Locale.ROOT)
        val line: String? = when {
            lower.contains("emi") || lower.contains("kist") -> emiLine(rawText)
            lower.contains("%") || lower.contains("percent") || lower.contains("pratishat") ->
                percentLine(rawText)
            else -> unitLine(rawText) ?: calculatorLine(rawText)
        }
        if (line == null) {
            postChat(
                "Hisaab samajh nahi aaya — aise bolo: \"250 guna 4\", \"5 quintal kitne kg\", " +
                    "\"200 ka 15%\", ya \"50000 loan 12% 24 mahine EMI\"."
            )
            return Outcome(false, "COMMON_SERVICE(everyday-tools) -> unparsed")
        }
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.OK,
            lines = listOf(line),
            source = pattern.sourceName,
            checkedAtMs = now
        )
        postChat(card.format())
        return Outcome(true, "COMMON_SERVICE(everyday-tools) -> computed")
    }

    private fun emiLine(rawText: String): String? {
        val numbers = Regex("[0-9][0-9,]*(?:\\.[0-9]+)?").findAll(rawText)
            .mapNotNull { it.value.replace(",", "").toDoubleOrNull() }.toList()
        if (numbers.size < 3) return null
        val principal = numbers.max()
        val rate = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*%").find(rawText)
            ?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val months = Regex("([0-9]+)\\s*(?:mahine|months?|month|saal|years?)", RegexOption.IGNORE_CASE)
            .find(rawText)?.let {
                val n = it.groupValues[1].toInt()
                if (it.value.contains("saal", true) || it.value.contains("year", true)) n * 12 else n
            } ?: return null
        val result = EverydayTools.emi(principal, rate, months) ?: return null
        return "${EverydayTools.formatRupees(principal)} loan, $rate% saalana, $months mahine: " +
            "EMI ${EverydayTools.formatRupees(result.monthlyEmi)}/mahina, " +
            "kul byaj ${EverydayTools.formatRupees(result.totalInterest)}, " +
            "kul dena ${EverydayTools.formatRupees(result.totalPayable)}."
    }

    private fun percentLine(rawText: String): String? {
        val match = Regex("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*(?:ka|of)\\s*([0-9]+(?:\\.[0-9]+)?)\\s*%")
            .find(rawText.lowercase(Locale.ROOT))
            ?: Regex("([0-9]+(?:\\.[0-9]+)?)\\s*%\\s*(?:of|ka)\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)")
                .find(rawText.lowercase(Locale.ROOT))
            ?: return null
        val first = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val second = match.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null
        // "200 ka 15%" -> of=200 percent=15; "15% of 200" -> percent=15 of=200.
        val percentFirst = rawText.indexOf('%') in 0..(rawText.length / 2 + 4) &&
            match.value.trimStart().startsWith(first.toInt().toString())
        val (percent, of) = if (percentFirst && second > first) first to second else second to first
        val result = EverydayTools.percentOf(percent, of) ?: return null
        return "${EverydayTools.formatNumber(of)} ka ${EverydayTools.formatNumber(percent)}% = " +
            EverydayTools.formatNumber(result)
    }

    private fun unitLine(rawText: String): String? {
        val lower = rawText.lowercase(Locale.ROOT)
        val ambiguous = EverydayTools.AMBIGUOUS_UNITS.firstOrNull { lower.contains(it) }
        if (ambiguous != null) {
            return "$ambiguous har jile me alag hota hai — apne jile ka map batao (1 $ambiguous = kitne sqft), " +
                "tabhi sahi hisaab dunga. Andaze se nahi bataunga."
        }
        val match = Regex(
            "([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([a-z]+)\\s*(?:kitne|kitna|me|in|to|=)?\\s*([a-z]+)?"
        ).find(lower) ?: return null
        val value = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val from = EverydayTools.canonicalUnit(match.groupValues[2]) ?: return null
        val toRaw = match.groupValues[3]
        val to = EverydayTools.canonicalUnit(toRaw) ?: defaultTarget(from) ?: return null
        val result = EverydayTools.convert(value, from, to) ?: return null
        return "${EverydayTools.formatNumber(value)} $from = ${EverydayTools.formatNumber(result)} $to"
    }

    private fun defaultTarget(from: String): String? = when (from) {
        "quintal" -> "kg"; "kg" -> "gram"; "km" -> "mile"; "mile" -> "km"
        "litre" -> "ml"; "acre" -> "sqft"; "hectare" -> "acre"
        "c" -> "f"; "f" -> "c"; "tonne", "ton" -> "kg"
        else -> null
    }

    private fun calculatorLine(rawText: String): String? {
        val expression = CommonServicePolicy.normaliseExpression(rawText)
        val result = EverydayTools.calculate(expression) ?: return null
        return "$expression = ${EverydayTools.formatNumber(result)}"
    }

    /**
     * Bill/recharge: remember + remind + prepare. Fetching the
     * live amount needs the biller/UPI-app session (no BBPS API
     * without a licence — Jarvis is not a BBPOU), so the card
     * says exactly that. A UPI link is built ONLY from a real
     * VPA + amount the user stated; the user pays + PIN (SL-1).
     */
    private suspend fun bill(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        rawText: String,
        now: Long
    ): Outcome {
        val biller = entities.biller ?: "Bill"
        val consumerId = Regex("\\b[0-9]{6,16}\\b").find(rawText)?.value
        val lines = mutableListOf<String>()
        entities.amountRupees?.let {
            lines += "$biller amount: ${EverydayTools.formatRupees(it)} (aapke bataye hue)."
        }
        if (consumerId != null) {
            lines += "Consumer number ${ServicePatternRegistry.maskTail(consumerId)} note kar liya (phone par hi rahega)."
        }
        lines += "Live bill amount biller ke app / aapke UPI app me hi dikhega — " +
            "mere paas Bharat Connect (BBPS) ka licence/API nahi hai, isliye amount andaze se nahi bataunga."
        lines += "Dhyaan: bijli katne ki dhamki wale SMS/call fraud hote hain — unke number par kabhi call/payment mat karo."
        lines += ShopDaily1970.rechargeHonestyLine()
        lines += ShopDaily1970.billGateLine()
        lines += ShopDaily1970.upiFraudLine()

        var nextStep = ""
        val entityKey = consumerId ?: biller
        val watchEntities = if (entities.dateMs != null || entities.wantsWatch) {
            entities
        } else {
            entities.copy(wantsWatch = false)
        }
        nextStep = saveAndMaybeWatch(
            pattern, entityKey, biller, lines.first(), watchEntities, now
        )

        // Prepare payment only from a user-stated VPA + amount.
        val vpa = Regex("[A-Za-z0-9._\\-]{2,}@[A-Za-z]{2,}").find(rawText)?.value
        val upiLink = if (vpa != null && entities.amountRupees != null) {
            UpiPaymentPolicy.buildUpiLink(vpa, entities.amountRupees, biller, "$biller bill")
        } else {
            null
        }
        if (upiLink != null) {
            val opened = runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(upiLink))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
            lines += if (opened) {
                "UPI app khol diya hai ${EverydayTools.formatRupees(entities.amountRupees!!)} ke saath — PIN daal ke payment aapko karna hai."
            } else {
                "UPI app nahi khula — apne UPI app me $biller ka bill khol ke pay karo."
            }
        } else if (rawText.lowercase(Locale.ROOT).contains("plan")) {
            val query = CommonServicePolicy.searchQuery("bill-recharge", entities)
            if (query != null) {
                val card = ServicePatternRegistry.ResultCard(
                    patternId = pattern.id, title = pattern.title,
                    status = ServicePatternRegistry.CardStatus.OK, lines = lines,
                    source = pattern.sourceName, checkedAtMs = now, nextStep = nextStep
                )
                postChat(card.format())
                val url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")
                val result = browserLoad(url, true, query)
                return Outcome(true, "COMMON_SERVICE(bill) -> plan search: ${result.take(80)}")
            }
        }

        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.PARKED,
            lines = lines,
            source = pattern.sourceName,
            checkedAtMs = now,
            nextStep = nextStep.ifBlank {
                "Due date bata do to pehle yaad dila dunga. Payment hamesha aapke UPI app me, PIN aapka."
            }
        )
        postChat(card.format())
        return Outcome(true, "COMMON_SERVICE(bill) -> saved/remind/prepare")
    }

    /**
     * Slice 3 shopping: compare card + entity-built search in
     * the user's session, then PARK at checkout. Payment/PIN/
     * OTP/captcha are the user's step (SL-1/3/4). A stated order
     * id is captured on-device with a delivery watch.
     */
    private suspend fun shopping(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val shop = entities.shop
            ?: return Outcome(false, "COMMON_SERVICE(shopping) -> no shop entities")
        val oid = shop.orderId
        if (oid != null) {
            val label = "Order ${ServicePatternRegistry.maskTail(oid)}"
            val next = saveAndMaybeWatch(
                pattern, oid, label, "Order id note ho gaya", entities, now
            )
            val card = ServicePatternRegistry.ResultCard(
                patternId = pattern.id, title = pattern.title,
                status = ServicePatternRegistry.CardStatus.OK,
                lines = listOf(
                    "Order id note kar liya (phone par hi hai, masked dikhega).",
                    "Delivery status poochhne par check karke bataunga; parcel ka AWB mile to wo bhi bata dena."
                ),
                source = pattern.sourceName, checkedAtMs = now, nextStep = next
            )
            postChat(card.format())
            return Outcome(true, "COMMON_SERVICE(shopping) -> order id captured")
        }
        val lines = ShopDaily1970.prepareCardLines(shop)
        val key = shop.product ?: pattern.id
        val next = saveAndMaybeWatch(
            pattern, key, pattern.title, lines.firstOrNull().orEmpty(), entities, now
        )
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id, title = pattern.title,
            status = ServicePatternRegistry.CardStatus.PARKED,
            lines = lines, source = pattern.sourceName,
            checkedAtMs = now, nextStep = next
        )
        postChat(card.format())
        val query = CommonServicePolicy.searchQuery(pattern.id, entities)
            ?: return Outcome(true, "COMMON_SERVICE(shopping) -> card only")
        val url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")
        val result = browserLoad(url, true, query)
        return Outcome(true, "COMMON_SERVICE(shopping) -> compare search: ${result.take(80)}")
    }

    /**
     * Slice 3 daily-money: UPI link only from a user-stated VPA
     * + amount (link opens the user's own UPI app, PIN is his —
     * SL-1); spending summary from bank SMS debits only, bodies
     * never logged or shown.
     */
    private fun dailyMoney(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val money = entities.money
            ?: return Outcome(false, "COMMON_SERVICE(daily-money) -> no money entities")
        return when (money.kind) {
            ShopDaily1970.MoneyKind.UPI_PAY -> {
                val link = if (money.vpa != null && money.amountRupees != null) {
                    UpiPaymentPolicy.buildUpiLink(money.vpa, money.amountRupees)
                } else {
                    null
                }
                if (link == null) {
                    postChat(
                        "UPI link nahi bana — sahi UPI id aur rakam batao. " +
                            "Naam se UPI id guess nahi karunga."
                    )
                    return Outcome(false, "COMMON_SERVICE(daily-money) -> bad vpa/amount")
                }
                val opened = runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(link))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(false)
                val card = ServicePatternRegistry.ResultCard(
                    patternId = pattern.id, title = pattern.title,
                    status = ServicePatternRegistry.CardStatus.PARKED,
                    lines = listOf(
                        if (opened) {
                            "UPI app khol diya hai ${EverydayTools.formatRupees(money.amountRupees!!)} ke saath."
                        } else {
                            "UPI app nahi khula — apne UPI app me khud pay karo."
                        },
                        ShopDaily1970.upiGateLine(),
                        ShopDaily1970.upiFraudLine()
                    ),
                    source = pattern.sourceName, checkedAtMs = now
                )
                postChat(card.format())
                Outcome(true, "COMMON_SERVICE(daily-money) -> upi link opened=$opened")
            }
            ShopDaily1970.MoneyKind.SPENDING -> {
                if (!UpiSmsReader.hasSmsPermission(context)) {
                    postChat(
                        "Kharcha bank SMS se ginna hai — SMS permission doge to " +
                            "debit wala kharcha jod kar bata dunga. SMS chat me " +
                            "kabhi nahi dikhaunga, sirf kul rakam."
                    )
                    return Outcome(false, "COMMON_SERVICE(daily-money) -> no sms permission")
                }
                val spanMs = when (money.period) {
                    "today" -> 24L * 60 * 60 * 1000
                    "week" -> 7L * 24 * 60 * 60 * 1000
                    else -> 30L * 24 * 60 * 60 * 1000
                }
                val rows = runCatching {
                    UpiSmsReader.readSmsRows(context, now - spanMs, now, 2000)
                }.getOrDefault(emptyList())
                val entries = rows.mapNotNull { (body, dateMs, sender) ->
                    UpiSmsPolicy.parseSms(body, dateMs, sender)
                }
                val summary = UpiSmsPolicy.summarize(entries)
                val card = ServicePatternRegistry.ResultCard(
                    patternId = pattern.id, title = pattern.title,
                    status = ServicePatternRegistry.CardStatus.OK,
                    lines = listOf(
                        UpiSmsPolicy.formatSummary(summary, money.period),
                        "Sirf bank SMS ke debit gine hain — credit/refund nahi. " +
                            "Cash kharcha isme nahi aata."
                    ),
                    source = pattern.sourceName, checkedAtMs = now
                )
                postChat(card.format())
                Outcome(true, "COMMON_SERVICE(daily-money) -> spending count=${summary.count}")
            }
            ShopDaily1970.MoneyKind.BILL_RECHARGE ->
                Outcome(false, "COMMON_SERVICE(daily-money) -> bill kind routed elsewhere")
        }
    }


    /**
     * Slice 4 result/job/nearby: prepare card + entity-built
     * search, then PARK. Roll/DOB/identifier, apply/submit,
     * OTP/captcha/payment are the user's step (SL-1/3/4);
     * exact location never enters the query.
     */
    private suspend fun slice4Prepare(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val e4 = entities.slice4
            ?: return Outcome(false, "COMMON_SERVICE(${pattern.id}) -> no slice4 entities")
        val lines = ResultsJobsNearby1990.prepareCardLines(e4)
        val key = listOfNotNull(
            e4.board, e4.examClass, e4.role, e4.category, e4.city
        ).joinToString(" ").ifBlank { pattern.id }
        val next = saveAndMaybeWatch(
            pattern, key, pattern.title, lines.firstOrNull().orEmpty(), entities, now
        )
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id, title = pattern.title,
            status = ServicePatternRegistry.CardStatus.PARKED,
            lines = lines, source = pattern.sourceName,
            checkedAtMs = now, nextStep = next
        )
        postChat(card.format())
        val query = CommonServicePolicy.searchQuery(pattern.id, entities)
            ?: return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> card only")
        val url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")
        val result = browserLoad(url, true, query)
        return Outcome(true, "COMMON_SERVICE(${pattern.id}) -> prepare search: ${result.take(80)}")
    }

    private suspend fun weather(
        pattern: ServicePatternRegistry.ServicePattern,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): Outcome {
        val prefs = JarvisPreferences(context)
        val city = entities.city ?: prefs.weatherCity.trim().ifBlank { null }
        if (city == null) {
            postChat("Kis sheher ka mausam bataun? Sheher ka naam bolo.")
            return Outcome(false, "COMMON_SERVICE(weather-hook) -> no city")
        }
        val geo = WeatherClient.geocode(city)
        val report = geo?.let { WeatherClient.fetchWeather(it) }
        if (report == null) {
            postChat("$city ka mausam abhi nahi mila — dobara bolo.")
            return Outcome(false, "COMMON_SERVICE(weather-hook) -> unavailable")
        }
        prefs.weatherCity = report.city
        val card = ServicePatternRegistry.ResultCard(
            patternId = pattern.id,
            title = pattern.title,
            status = ServicePatternRegistry.CardStatus.OK,
            lines = listOf(WeatherClient.formatReport(report, emptyList())),
            source = pattern.sourceName,
            checkedAtMs = now
        )
        postChat(card.format())
        return Outcome(true, "COMMON_SERVICE(weather-hook) -> ${report.city}")
    }

    private fun listSaved(): Outcome {
        val saved = CommonServiceStore(context).load()
        if (saved.isEmpty()) {
            postChat("Abhi koi common-service cheez saved nahi hai — PNR, parcel, gaadi ya bill batao to note kar lunga.")
            return Outcome(false, "COMMON_SERVICE(list) -> none saved")
        }
        val lines = saved.take(10).joinToString("\n") { entity ->
            val shown = when (entity.patternId) {
                "pnr-status", "bill-recharge" ->
                    "${entity.label} (${ServicePatternRegistry.maskTail(entity.entityKey)})"
                else -> entity.label
            }
            "• $shown — ${entity.lastSummary.take(80)}"
        }
        postChat("Saved cheezein (phone par hi hain):\n$lines")
        return Outcome(true, "COMMON_SERVICE(list) -> ${saved.size} saved")
    }

    // ---- Save + watch ------------------------------------------------------

    /**
     * Save the entity on-device; when the user asked for a watch
     * (or gave an expiry/due date) schedule the re-check/reminder
     * on the existing LocalScheduler. Returns the next-step line.
     */
    private fun saveAndMaybeWatch(
        pattern: ServicePatternRegistry.ServicePattern,
        entityKey: String,
        label: String,
        summary: String,
        entities: CommonServicePolicy.Entities,
        now: Long
    ): String {
        val store = CommonServiceStore(context)
        val existing = store.find(pattern.id, entityKey)
        var watchJobId = existing?.watchJobId ?: ""
        var line = "Note kar liya — dobara poochhne par number nahi mangunga."

        val expiryMs = entities.dateMs ?: existing?.expiryMs ?: 0L
        val wantsSchedule = entities.wantsWatch || entities.dateMs != null
        if (wantsSchedule && pattern.watchable) {
            val command = ServicePatternRegistry.watchCommand(pattern.id, entityKey, label)
            val triggerMs = when {
                entities.dateMs != null && pattern.id == "vehicle-details" ->
                    entities.dateMs - 7L * 24 * 60 * 60 * 1000
                entities.dateMs != null && pattern.id == "bill-recharge" ->
                    entities.dateMs - 2L * 24 * 60 * 60 * 1000
                else -> now + 24L * 60 * 60 * 1000
            }
            when (val result = LocalScheduler.createOneShot(
                context, command, maxOf(triggerMs, now + 60_000L), label
            )) {
                is LocalScheduler.ScheduleResult.Ok -> {
                    watchJobId = result.job.id
                    line = if (entities.dateMs != null) {
                        "Reminder laga diya hai — date se pehle yaad dila dunga."
                    } else {
                        "Watch laga diya hai — kal phir check karke bataunga. Rukwana ho to bolo."
                    }
                }
                is LocalScheduler.ScheduleResult.Err ->
                    line = "Note kar liya, lekin reminder nahi laga (${result.message})."
            }
        }

        store.upsert(
            ServicePatternRegistry.SavedEntity(
                patternId = pattern.id,
                entityKey = entityKey,
                label = label,
                lastSummary = summary,
                lastCheckedMs = now,
                watchJobId = watchJobId,
                expiryMs = expiryMs
            )
        )
        return line
    }
}
