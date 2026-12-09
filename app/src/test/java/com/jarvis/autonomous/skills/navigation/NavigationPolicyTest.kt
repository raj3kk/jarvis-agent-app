package com.jarvis.autonomous.skills.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0 (N3 navigation — cat-navigation): pure URI builders + validation. */
class NavigationPolicyTest {

    @Test
    fun normalizeModeLowercasesAndDefaults() {
        assertEquals("driving", NavigationPolicy.normalizeMode("DRIVING"))
        assertEquals("walking", NavigationPolicy.normalizeMode(" walking "))
        assertEquals("transit", NavigationPolicy.normalizeMode("transit"))
        assertEquals("bicycling", NavigationPolicy.normalizeMode("bicycling"))
        assertEquals("driving", NavigationPolicy.normalizeMode("flying"))
        assertEquals("driving", NavigationPolicy.normalizeMode(""))
    }

    @Test
    fun navigationModeLetter() {
        assertEquals("d", NavigationPolicy.navigationModeLetter("driving"))
        assertEquals("w", NavigationPolicy.navigationModeLetter("walking"))
        assertEquals("b", NavigationPolicy.navigationModeLetter("bicycling"))
        assertNull(NavigationPolicy.navigationModeLetter("transit"))
    }

    @Test
    fun googleNavigationUriEncodesDestination() {
        assertEquals(
            "google.navigation:q=Patna%20Junction&mode=d",
            NavigationPolicy.googleNavigationUri("Patna Junction", "driving")
        )
        assertEquals(
            "google.navigation:q=Delhi%20Airport&mode=w",
            NavigationPolicy.googleNavigationUri("Delhi Airport", "walking")
        )
        assertNull(NavigationPolicy.googleNavigationUri("Patna Junction", "transit"))
    }

    @Test
    fun googleMapsDirectionsUrlCarriesTransitMode() {
        val url = NavigationPolicy.googleMapsDirectionsUrl("Patna Junction", "transit")
        assertTrue(url.startsWith("https://www.google.com/maps/dir/?api=1&destination="))
        assertTrue(url.contains("Patna%20Junction"))
        assertTrue(url.contains("travelmode=transit"))
    }

    @Test
    fun osmFallbackUrl() {
        val url = NavigationPolicy.osmDirectionsUrl("Patna Junction")
        assertTrue(url.startsWith("https://www.openstreetmap.org/directions?to="))
        assertTrue(url.contains("Patna%20Junction"))
    }

    @Test
    fun openTargetPicksMapsWhenInstalled() {
        val nav = NavigationPolicy.openTarget("Patna Junction", "driving", mapsInstalled = true)
        assertTrue(nav is NavigationPolicy.OpenTarget.MapsNavigation)
        val transit = NavigationPolicy.openTarget("Patna Junction", "transit", mapsInstalled = true)
        assertTrue(transit is NavigationPolicy.OpenTarget.MapsDirections)
        val fallback = NavigationPolicy.openTarget("Patna Junction", "driving", mapsInstalled = false)
        assertTrue(fallback is NavigationPolicy.OpenTarget.OsmFallback)
    }

    @Test
    fun destinationValidation() {
        assertTrue(NavigationPolicy.isValidDestination("Patna Junction"))
        assertFalse(NavigationPolicy.isValidDestination(""))
        assertFalse(NavigationPolicy.isValidDestination("   "))
        assertFalse(NavigationPolicy.isValidDestination("x".repeat(201)))
        assertTrue(NavigationPolicy.isValidDestination("x".repeat(200)))
    }

    @Test
    fun launchedLineNamesPlaceAndNeverAnEta() {
        val line = NavigationPolicy.launchedLine("Patna Junction", "driving", mapsInstalled = true)
        assertTrue(line.contains("Patna Junction"))
        assertTrue(line.contains("Google Maps"))
        // No invented ETA: the line must not contain a minute/hour estimate.
        assertFalse(line.contains("min me"))
        val fallback = NavigationPolicy.launchedLine("Patna Junction", "driving", mapsInstalled = false)
        assertTrue(fallback.contains("OpenStreetMap"))
    }
}
