package com.jarvis.autonomous.skills.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.49.0-PRO (vc 114) — PackageTrackingPolicy pure unit tests
 * (JVM, no Android, no network). N11 package-tracking: carrier
 * detection, SMS parsing, status derivation, AWB extraction.
 */
class PackageTrackingPolicyTest {

    @Test
    fun detectCarrierIndiaPostS10() {
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier("EE123456789IN")!!
        assertEquals("india-post", carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.HIGH, confidence)
    }

    @Test
    fun detectCarrierAmazonTba() {
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier("TBA123456789012")!!
        assertEquals("amazon", carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.HIGH, confidence)
    }

    @Test
    fun detectCarrierFlipkartOrderId() {
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier("OD123456789012")!!
        assertEquals("flipkart", carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.HIGH, confidence)
    }

    @Test
    fun detectCarrierFourteenDigitsIsDelhiveryMedium() {
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier("12345678901234")!!
        assertEquals("delhivery", carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.MEDIUM, confidence)
    }

    @Test
    fun detectCarrierElevenDigitsIsBlueDartMedium() {
        val (carrier, confidence) = PackageTrackingPolicy.detectCarrier("12345678901")!!
        assertEquals("bluedart", carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.MEDIUM, confidence)
    }

    @Test
    fun detectCarrierUnknownReturnsNull() {
        assertNull(PackageTrackingPolicy.detectCarrier("hello"))
        assertNull(PackageTrackingPolicy.detectCarrier("12345"))
        assertNull(PackageTrackingPolicy.detectCarrier(""))
    }

    @Test
    fun carrierFromSenderHints() {
        assertEquals("delhivery", PackageTrackingPolicy.carrierFromSender("AD-DELHIV")?.id)
        assertEquals("amazon", PackageTrackingPolicy.carrierFromSender("VM-AMAZON")?.id)
        assertEquals("flipkart", PackageTrackingPolicy.carrierFromSender("BP-FLPKRT")?.id)
        assertEquals("india-post", PackageTrackingPolicy.carrierFromSender("AD-IPOST")?.id)
        assertNull(PackageTrackingPolicy.carrierFromSender("AD-HDFCBK"))
    }

    @Test
    fun statusFromBodyMostSpecificFirst() {
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.DELIVERED,
            PackageTrackingPolicy.statusFromBody("Your parcel has been delivered. Thank you!")
        )
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.OUT_FOR_DELIVERY,
            PackageTrackingPolicy.statusFromBody("Your parcel is out for delivery today.")
        )
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.IN_TRANSIT,
            PackageTrackingPolicy.statusFromBody("Your shipment is in transit and reached the Patna hub.")
        )
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.SHIPPED,
            PackageTrackingPolicy.statusFromBody("Your order has been shipped via Delhivery.")
        )
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.DELAYED,
            PackageTrackingPolicy.statusFromBody("Delivery delayed due to weather.")
        )
        assertEquals(
            PackageTrackingPolicy.ParcelStatus.UNKNOWN,
            PackageTrackingPolicy.statusFromBody("Thank you for shopping with us.")
        )
    }

    @Test
    fun parseShipmentSmsDelhiveryOutForDelivery() {
        val hits = PackageTrackingPolicy.parseShipmentSms(
            "Your Delhivery parcel 12345678901234 is out for delivery today.",
            1796000000000L, "AD-DELHIV"
        )
        assertEquals(1, hits.size)
        val hit = hits[0]
        assertEquals("12345678901234", hit.awb)
        assertEquals("delhivery", hit.carrier.id)
        assertEquals(PackageTrackingPolicy.Confidence.HIGH, hit.confidence)
        assertEquals(PackageTrackingPolicy.ParcelStatus.OUT_FOR_DELIVERY, hit.status)
    }

    @Test
    fun parseShipmentSmsS10IsOneHitNotTwo() {
        // The DTDC pattern must not also match the tail of an S10 code.
        val hits = PackageTrackingPolicy.parseShipmentSms(
            "India Post: article EE123456789IN is out for delivery.",
            1796000000000L, "AD-IPOST"
        )
        assertEquals(1, hits.size)
        assertEquals("EE123456789IN", hits[0].awb)
        assertEquals("india-post", hits[0].carrier.id)
    }

    @Test
    fun parseShipmentSmsBankSmsWithDigitsIsNotAParcel() {
        // A bare 14-digit run in a bank SMS (no shipment keyword,
        // no carrier sender) must never become a parcel.
        val hits = PackageTrackingPolicy.parseShipmentSms(
            "Rs 500 debited from your account 12345678901234. UPI ref 987654321098.",
            1796000000000L, "AD-HDFCBK"
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun parseShipmentSmsBlankBodyIsEmpty() {
        assertTrue(PackageTrackingPolicy.parseShipmentSms("", 0L, "").isEmpty())
    }

    @Test
    fun extractAwbFindsS10InsideSentence() {
        assertEquals(
            "EE123456789IN",
            PackageTrackingPolicy.extractAwb("EE123456789IN kahan hai?")
        )
        assertNull(PackageTrackingPolicy.extractAwb("mera parcel kahan hai"))
        assertNull(PackageTrackingPolicy.extractAwb("call 9876543210"))
    }

    @Test
    fun formatParcelNamesStatusInHinglish() {
        assertEquals(
            "AWB EE123456789IN (India Post) — aaj delivery ke liye nikla hua hai",
            PackageTrackingPolicy.formatParcel(
                "EE123456789IN", "India Post",
                PackageTrackingPolicy.ParcelStatus.OUT_FOR_DELIVERY, false
            )
        )
        assertEquals(
            "AWB 12345678901234 (Delhivery (lag raha hai)) — raste me hai",
            PackageTrackingPolicy.formatParcel(
                "12345678901234", "Delhivery",
                PackageTrackingPolicy.ParcelStatus.IN_TRANSIT, true
            )
        )
    }
}
