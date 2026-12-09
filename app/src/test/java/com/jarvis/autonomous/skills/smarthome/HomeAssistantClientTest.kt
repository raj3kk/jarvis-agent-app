package com.jarvis.autonomous.skills.smarthome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0 (N4 smart-home): the Home Assistant client's pure JSON helpers. */
class HomeAssistantClientTest {

    @Test
    fun parseStatesJson() {
        val json = """[
            {"entity_id": "light.living_room", "state": "on",
             "attributes": {"friendly_name": "Living Room Light"}},
            {"entity_id": "switch.plug_1", "state": "off",
             "attributes": {"friendly_name": "Heater Plug"}},
            {"entity_id": "sensor.temp", "state": "24.5", "attributes": {}},
            {"state": "on"},
            "not-an-object"
        ]"""
        val states = HomeAssistantClient.parseStatesJson(json)
        assertEquals(3, states.size)
        assertEquals("light.living_room", states[0].entityId)
        assertEquals("Living Room Light", states[0].friendlyName)
        assertEquals("on", states[0].state)
        assertEquals("switch.plug_1", states[1].entityId)
        assertEquals("off", states[1].state)
        assertEquals("sensor.temp", states[2].entityId)
        assertEquals("", states[2].friendlyName)
        assertEquals("24.5", states[2].state)
    }

    @Test
    fun parseStatesJsonRejectsGarbage() {
        assertTrue(HomeAssistantClient.parseStatesJson("not json").isEmpty())
        assertTrue(HomeAssistantClient.parseStatesJson("").isEmpty())
        assertTrue(HomeAssistantClient.parseStatesJson("{}").isEmpty())
    }

    @Test
    fun buildServiceJsonSimpleService() {
        val json = HomeAssistantClient.buildServiceJson("light.living_room", "turn_on", "")
        assertTrue(json!!.contains("\"entity_id\""))
        assertTrue(json.contains("light.living_room"))
        assertFalse(json.contains("temperature"))
    }

    @Test
    fun buildServiceJsonTemperature() {
        val json = HomeAssistantClient.buildServiceJson("climate.bedroom", "set_temperature", "24")
        assertTrue(json!!.contains("climate.bedroom"))
        assertTrue(json.contains("24"))
        // A non-number temperature is refused (never a guessed value).
        assertNull(HomeAssistantClient.buildServiceJson("climate.bedroom", "set_temperature", "abc"))
        assertNull(HomeAssistantClient.buildServiceJson("climate.bedroom", "set_temperature", ""))
    }

    @Test
    fun parseServiceStateJson() {
        val json = """[
            {"entity_id": "light.living_room", "state": "on"},
            {"entity_id": "light.bedroom", "state": "off"}
        ]"""
        assertEquals("on", HomeAssistantClient.parseServiceStateJson(json))
        assertNull(HomeAssistantClient.parseServiceStateJson("[]"))
        assertNull(HomeAssistantClient.parseServiceStateJson("not json"))
        assertNull(HomeAssistantClient.parseServiceStateJson("""[{"entity_id": "x"}]"""))
    }
}
