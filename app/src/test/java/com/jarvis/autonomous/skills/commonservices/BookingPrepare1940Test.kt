package com.jarvis.autonomous.skills.commonservices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Common slice2 (1.94.0): book-to-payment-gate policy. */
class BookingPrepare1940Test {

    @Test fun routeExtraction() {
        assertEquals(
            BookingPrepare1940.Route("Patna", "Delhi"),
            BookingPrepare1940.extractRoute("Patna se Delhi train ticket book karo")
        )
        assertNull(BookingPrepare1940.extractRoute("ticket book karo"))
        assertNull(BookingPrepare1940.extractRoute("Delhi se Delhi"))
    }

    @Test fun classifyTrainBookingWithEntities() {
        val c = CommonServicePolicy.classify(
            "Patna se Delhi sleeper me 2 passenger train ticket book karo 20/12/2026"
        )
        assertEquals("train-booking", c.patternId)
        assertEquals("Sleeper (SL)", c.entities.booking?.travelClass)
        assertEquals(2, c.entities.booking?.passengers)
        assertNull(c.missingQuestion)
    }

    @Test fun classifyFlightBusHotelBooking() {
        assertEquals("flight-booking", CommonServicePolicy.classify(
            "Delhi se Mumbai sasti flight ticket 20/12/2026").patternId)
        assertEquals("bus-booking", CommonServicePolicy.classify(
            "Patna se Gaya bus ticket book karo 20/12/2026").patternId)
        assertEquals("hotel-booking", CommonServicePolicy.classify(
            "Patna me hotel book karo 20/12/2026").patternId)
    }

    @Test fun statusPatternsUnchanged() {
        assertEquals("pnr-status", CommonServicePolicy.classify(
            "PNR 1234567890 ka status").patternId)
        assertEquals("flight-status", CommonServicePolicy.classify(
            "flight 6E123 status batao").patternId)
    }

    @Test fun missingRouteOrDateAsksOneQuestion() {
        val noRoute = CommonServicePolicy.classify("train ticket book karo")
        assertEquals("train-booking", noRoute.patternId)
        assertTrue(noRoute.missingQuestion!!.contains("Kahan se kahan"))
        val noDate = CommonServicePolicy.classify("Patna se Delhi train ticket book karo")
        assertTrue(noDate.missingQuestion!!.contains("tareekh"))
    }

    @Test fun paymentGateAndHonestyLines() {
        val e = BookingPrepare1940.BookingEntities(
            kind = BookingPrepare1940.Kind.TRAIN,
            route = BookingPrepare1940.Route("Patna", "Delhi"),
            travelClass = "Sleeper (SL)", tatkal = true
        )
        val lines = BookingPrepare1940.prepareCardLines(e).joinToString("\n")
        assertTrue(lines.contains("PNBE"))
        assertTrue(lines.contains("PIN"))
        assertTrue(lines.contains("Waiting list"))
        assertTrue(lines.contains("machine-speed"))
        assertTrue(lines.contains("convenience fee"))
    }

    @Test fun searchQueryEntityBuiltNoIds() {
        val e = BookingPrepare1940.BookingEntities(
            kind = BookingPrepare1940.Kind.FLIGHT,
            route = BookingPrepare1940.Route("Delhi", "Mumbai"),
            bookingId = "ABC1234567"
        )
        val q = BookingPrepare1940.searchQuery(e)!!
        assertTrue(q.contains("Delhi"))
        assertFalse(q.contains("ABC1234567"))
    }

    @Test fun bookingIdCapture() {
        assertEquals("1234567890",
            BookingPrepare1940.extractBookingId("booking ho gaya PNR 1234567890"))
        assertNull(BookingPrepare1940.extractBookingId("mera number 9876543210 hai"))
        val c = CommonServicePolicy.classify("booking ho gaya, PNR 1234567890")
        assertEquals("train-booking", c.patternId)
        assertEquals("1234567890", c.entities.booking?.bookingId)
    }

    @Test fun patternsPrepareOnlyWatchable() {
        for (id in listOf("train-booking", "flight-booking", "bus-booking", "hotel-booking")) {
            val p = ServicePatternRegistry.byId(id)!!
            assertTrue(id, p.prepareOnly)
            assertTrue(id, p.watchable)
            assertEquals("cat-booking-prepare", p.skillId)
        }
    }
}
