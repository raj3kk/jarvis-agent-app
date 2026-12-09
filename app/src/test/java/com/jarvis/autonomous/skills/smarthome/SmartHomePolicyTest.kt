package com.jarvis.autonomous.skills.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0 (N4 smart-home — cat-smart-home): pure validation + resolution. */
class SmartHomePolicyTest {

    @Test
    fun serviceValidation() {
        assertTrue(SmartHomePolicy.isValidService("turn_on"))
        assertTrue(SmartHomePolicy.isValidService("turn_off"))
        assertTrue(SmartHomePolicy.isValidService("toggle"))
        assertTrue(SmartHomePolicy.isValidService("set_temperature"))
        assertFalse(SmartHomePolicy.isValidService("explode"))
        assertFalse(SmartHomePolicy.isValidService(""))
        assertEquals("turn_on", SmartHomePolicy.normalizeService("TURN_ON"))
    }

    @Test
    fun entityIdShape() {
        assertTrue(SmartHomePolicy.isEntityId("light.living_room"))
        assertTrue(SmartHomePolicy.isEntityId("switch.plug_1"))
        assertTrue(SmartHomePolicy.isEntityId("climate.bedroom"))
        assertFalse(SmartHomePolicy.isEntityId("living room light"))
        assertFalse(SmartHomePolicy.isEntityId("light."))
        assertFalse(SmartHomePolicy.isEntityId(".living_room"))
        assertFalse(SmartHomePolicy.isEntityId("light living_room"))
        assertFalse(SmartHomePolicy.isEntityId(""))
    }

    @Test
    fun domainOf() {
        assertEquals("light", SmartHomePolicy.domainOf("light.living_room"))
        assertEquals("lock", SmartHomePolicy.domainOf("lock.front_door"))
        assertNull(SmartHomePolicy.domainOf("living room light"))
        assertNull(SmartHomePolicy.domainOf(""))
    }

    @Test
    fun servicePath() {
        assertEquals("/api/services/light/turn_on", SmartHomePolicy.servicePath("light", "turn_on"))
        assertEquals("/api/services/climate/set_temperature", SmartHomePolicy.servicePath("climate", "SET_TEMPERATURE"))
    }

    @Test
    fun resolveEntityPrefersExactThenFriendly() {
        val states = listOf(
            "light.living_room" to "Living Room Light",
            "light.bedroom" to "Bedroom Light",
            "switch.plug_1" to "Heater Plug"
        )
        assertEquals("light.living_room", SmartHomePolicy.resolveEntity("light.living_room", states))
        assertEquals("light.living_room", SmartHomePolicy.resolveEntity("Living Room Light", states))
        assertEquals("light.bedroom", SmartHomePolicy.resolveEntity("bedroom", states))
        assertEquals("switch.plug_1", SmartHomePolicy.resolveEntity("heater", states))
        assertNull(SmartHomePolicy.resolveEntity("kitchen fan", states))
        assertNull(SmartHomePolicy.resolveEntity("", states))
        // An entity id that is not in the list is never guessed.
        assertNull(SmartHomePolicy.resolveEntity("light.kitchen", states))
    }

    @Test
    fun urlValidation() {
        assertTrue(SmartHomePolicy.isValidUrl("http://192.168.1.50:8123"))
        assertTrue(SmartHomePolicy.isValidUrl("https://ha.example.com"))
        assertTrue(SmartHomePolicy.isValidUrl("http://homeassistant.local:8123/"))
        assertFalse(SmartHomePolicy.isValidUrl("192.168.1.50"))
        assertFalse(SmartHomePolicy.isValidUrl("http://"))
        assertFalse(SmartHomePolicy.isValidUrl(""))
        assertFalse(SmartHomePolicy.isValidUrl("ftp://example.com"))
    }

    @Test
    fun normalizeUrlDropsTrailingSlash() {
        assertEquals("http://192.168.1.50:8123", SmartHomePolicy.normalizeUrl("http://192.168.1.50:8123/"))
        assertEquals("http://192.168.1.50:8123", SmartHomePolicy.normalizeUrl("  http://192.168.1.50:8123  "))
    }

    @Test
    fun isConfiguredNeedsUrlAndToken() {
        assertTrue(SmartHomePolicy.isConfigured("http://192.168.1.50:8123", "tok123"))
        assertFalse(SmartHomePolicy.isConfigured("http://192.168.1.50:8123", ""))
        assertFalse(SmartHomePolicy.isConfigured("", "tok123"))
        assertFalse(SmartHomePolicy.isConfigured("192.168.1.50", "tok123"))
    }

    @Test
    fun notConfiguredLineNeverInventsADevice() {
        val line = SmartHomePolicy.notConfiguredLine()
        assertTrue(line.contains("connect"))
        assertFalse(line.contains("light.living_room"))
    }

    @Test
    fun doneLineNamesDeviceServiceAndState() {
        val line = SmartHomePolicy.doneLine("light.living_room", "turn_on", "on")
        assertTrue(line.contains("light.living_room"))
        assertTrue(line.contains("turn_on"))
        assertTrue(line.contains("on"))
    }
}
