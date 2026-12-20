package com.jarvis.autonomous.agent

import com.jarvis.autonomous.live.YouTubeOAuthPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.1 kinare behaviour test. Caller probe alag.
 * Token literal kabhi nahi — code se banao. */
class Cycle241Test {

    @Test fun parkSupervisorShabdSach() {
        assertNull(Park241.supervisorLine(true, false, "RETRY"))
        assertNull(Park241.supervisorLine(false, true, "RETRY"))
        assertTrue(Park241.supervisorLine(false, false, "RETRY")!!
            .contains("chal raha"))
        val blocker = Park241.stuckLine(false, "SACH_BLOCKER", 3, 3)!!
        assertFalse(blocker.contains("chal raha"))
        assertTrue(blocker.contains("sach blocker"))
        assertNull(Park241.stuckLine(true, "RETRY", 1, 3))
        assertTrue(Park241.stuckLine(false, "RETRY", 1, 3)!!
            .contains("chal raha"))
    }

    @Test fun tokenWajahSach() {
        val now = 1_000_000L
        assertEquals(Token241.Wajah.META_FAIL,
            Token241.wajah(false, 0L, true, now))
        assertEquals(Token241.Wajah.SETUP_NAHI,
            Token241.wajah(false, 0L, false, now))
        // expiry=0 setup ke baad = EXPIRE, NOT_SETUP nahi.
        assertEquals(Token241.Wajah.EXPIRE,
            Token241.wajah(true, 0L, false, now))
        assertEquals(Token241.Wajah.EXPIRE,
            Token241.wajah(true, now + 10_000L, false, now))
        assertTrue(Token241.sachLine(Token241.Wajah.META_FAIL)
            .contains("padh nahi paya"))
        assertTrue(Token241.partialSachLine()
            .contains("hub lane abhi nahi"))
        // setupState expiry=0 bhi EXPIRED.
        assertEquals(YouTubeOAuthPolicy.SetupState.EXPIRED,
            YouTubeOAuthPolicy.setupState(
                true, 0L,
                setOf(YouTubeOAuthPolicy.SCOPE_READONLY), now))
    }

    @Test fun profileFailClosedDonoTaraf() {
        // Multi ho, asal alag = login bhi nahi, guest bhi nahi.
        assertFalse(Profile241.chale(true, "login", "default"))
        assertFalse(Profile241.chale(true, "guest", "login"))
        assertTrue(Profile241.chale(true, "login", "login"))
        // Multi hi nahi = ek jar, ek-login pakka.
        assertTrue(Profile241.chale(false, "login", "default"))
        // Guest multi bina kabhi nahi (JAD-1).
        assertFalse(Profile241.chale(false, "guest", "default"))
        assertTrue(Profile241.chale(true, "guest", "guest"))
        assertFalse(Park241.supervisorLine(
            false, false, "SACH_BLOCKER")!!.contains("chal raha"))
    }

    @Test fun privacyRokoLinePalSach() {
        assertTrue(Privacy241.rokoLine("SENSITIVE", true)
            .contains("Sensitive"))
        assertTrue(Privacy241.rokoLine("CONSENT_BAND", false)
            .contains("consent band hai"))
        val wapas = Privacy241.rokoLine("CONSENT_BAND", true)
        assertTrue(wapas.contains("beech me band hua tha"))
        assertFalse(wapas.contains("consent band hai"))
    }

    @Test fun batteryNaapSach() {
        val line = Battery241.naapSachLine(80, true, false, 100, 512)
        assertTrue(line.contains("80%"))
        assertTrue(line.contains("100MB/512MB"))
        assertTrue(line.contains("idle"))
        assertTrue(Battery241.naapSachLine(-1, false, true, 0, 0)
            .contains("naap nahi mila"))
    }

    @Test fun mainRowsBehaviour() {
        assertEquals("GRANTED ✅", MainRows241.permissionStatus(true))
        assertEquals("REQUIRED ⚠️",
            MainRows241.permissionStatus(false))
        assertEquals("Re-check / Configure",
            MainRows241.permissionButton(true, "Do"))
        assertEquals("Do", MainRows241.permissionButton(false, "Do"))
        assertEquals("✓ Kar liya", MainRows241.checklistButton(true))
        assertEquals("Maine kar liya",
            MainRows241.checklistButton(false))
    }

    @Test fun supportPuranaAurNayeRoop() {
        assertTrue(Support241.puranaSavedChale(""))
        assertTrue(Support241.puranaSavedChale(
            "bhai app atakta hai, madad karo"))
        val gh = "ghp_" + "A".repeat(24)
        assertFalse(Support241.puranaSavedChale("token $gh hai"))
        assertTrue(Support240.rokWajah("key $gh") != null)
        val aws = "AKIA" + "B".repeat(16)
        assertTrue(Support240.rokWajah(aws) != null)
        val bearer = "Bearer " + "c".repeat(20)
        assertTrue(Support240.rokWajah(bearer) != null)
        // Aam baat na atke.
        assertNull(Support240.rokWajah(
            "password bhool gaya bhai, reset kaise karun"))
    }
}
