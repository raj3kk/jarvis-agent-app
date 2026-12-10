package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — PhoneControlStore (§6.1): persisted Phone Control state.
 *
 * JVM-runnable surface: the State JSON round-trip and the honest
 * status line (the four states the tab can show). The
 * SharedPreferences load/save needs a Context — CI / phone only.
 * No secrets live here (the IPC token is memory-only, the ADB
 * keypair is in the Keystore) — the tests pin that the stored
 * state carries no token field.
 */
class PhoneControlStoreTest {

    private fun fullState() = PhoneControlStore.State(
        paired = true,
        pairedAtMs = 1_700_000_000_000L,
        lastAdbPort = 37123,
        certSha256 = "aa".repeat(32),
        helperTransport = PhoneControlStore.HelperTransport.SHIZUKU,
        helperAlive = true,
        helperDisplayId = 7,
        helperTrusted = true,
        watchdogGrantHeld = true,
        watchdogGrantedAtMs = 1_700_000_100_000L,
        wirelessRestoreEnabled = true,
        paused = false,
        directPairingAvailable = false,
        seatHolderLabel = "WhatsApp bhejo",
        seatQueueLabels = listOf("Settings kholo", "Photo dekho")
    )

    @Test fun `defaults are unpaired and foreground-only`() {
        val state = PhoneControlStore.State()
        assertFalse(state.paired)
        assertEquals(-1, state.lastAdbPort)
        assertEquals("", state.certSha256)
        assertEquals(PhoneControlStore.HelperTransport.AUTO, state.helperTransport)
        assertFalse(state.helperAlive)
        assertEquals(-1, state.helperDisplayId)
        assertFalse(state.helperTrusted)
        assertFalse(state.watchdogGrantHeld)
        assertFalse(state.wirelessRestoreEnabled)
        assertFalse(state.paused)
        assertFalse(state.directPairingAvailable)
        assertEquals("", state.seatHolderLabel)
        assertTrue(state.seatQueueLabels.isEmpty())
    }

    @Test fun `json round-trips every field`() {
        val state = fullState()
        val back = PhoneControlStore.State.fromJson(state.toJson())
        assertEquals(state, back)
    }

    @Test fun `fromJson of null or empty is the default state`() {
        assertEquals(PhoneControlStore.State(), PhoneControlStore.State.fromJson(null))
        assertEquals(PhoneControlStore.State(), PhoneControlStore.State.fromJson(JSONObject()))
    }

    @Test fun `an unknown transport falls back to AUTO`() {
        val obj = JSONObject().put("helperTransport", "BLUETOOTH")
        assertEquals(
            PhoneControlStore.HelperTransport.AUTO,
            PhoneControlStore.State.fromJson(obj).helperTransport
        )
    }

    @Test fun `blank seat queue labels are dropped on read`() {
        val obj = JSONObject().put(
            "seatQueueLabels",
            org.json.JSONArray(listOf("kaam ek", "", "   ", "kaam do"))
        )
        assertEquals(
            listOf("kaam ek", "kaam do"),
            PhoneControlStore.State.fromJson(obj).seatQueueLabels
        )
    }

    @Test fun `stored state carries no token field`() {
        val json = fullState().toJson().toString()
        assertFalse(json.contains("token"))
        assertFalse(json.contains("keypair"))
        assertFalse(json.contains("pairingCode"))
    }

    @Test fun `status line is honest when not paired`() {
        val line = PhoneControlStore.statusLine(PhoneControlStore.State())
        assertTrue(line.contains("Not paired"))
        assertTrue(line.contains("foreground only"))
    }

    @Test fun `status line shows ready with the trusted display id`() {
        val line = PhoneControlStore.statusLine(fullState())
        assertTrue(line.contains("ready"))
        assertTrue(line.contains("7"))
        assertTrue(line.contains("trusted"))
    }

    @Test fun `status line refuses hidden runs on an untrusted display`() {
        val line = PhoneControlStore.statusLine(fullState().copy(helperTrusted = false))
        assertTrue(line.contains("trusted nahi"))
    }

    @Test fun `status line reports a paired-but-down helper honestly`() {
        val line = PhoneControlStore.statusLine(fullState().copy(helperAlive = false))
        assertTrue(line.contains("helper down"))
        assertTrue(line.contains("Wi-Fi"))
    }
}
