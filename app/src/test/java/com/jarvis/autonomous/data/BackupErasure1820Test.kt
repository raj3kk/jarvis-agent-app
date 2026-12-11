package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc147 restore drill: backup -> wipe-equivalent -> restore round-trip. */
class BackupErasure1820Test {

    private fun samplePayload(): JSONObject {
        val sections = JSONObject().apply {
            put("chat", JSONArray().put(JSONObject().put("sender", "user").put("message", "namaste")))
            put("friend_memories", JSONArray().put("dost ka naam"))
        }
        val settings = mapOf<String, Any?>(
            "language_mode" to "hi", "hud_alpha" to 0.8f,
            "api_key" to "SECRET-KEY", "fcm_token" to "tok",
            "pairing_device_id" to "dev1", "my_password_hint" to "x"
        )
        val cases = JSONArray().put(JSONObject().put("caseId", "c1"))
        val sites = JSONArray().put(JSONObject().apply {
            put("host", "example.com"); put("saved_at_ms", 10L)
            put("last_used_at_ms", 20L); put("auto_login", true)
            put("username", "u"); put("password", "p")
        })
        return BackupManager.buildPayload(sections, settings, cases, sites, 123L)
    }

    @Test fun secretsNeverEnterPayload() {
        val text = samplePayload().toString()
        assertFalse(text.contains("SECRET-KEY"))
        assertFalse(text.contains("fcm_token"))
        assertFalse(text.contains("pairing_device_id"))
        assertFalse(text.contains("\"password\""))
        assertFalse(text.contains("\"username\""))
        assertTrue(text.contains("example.com"))
        assertTrue(text.contains("language_mode"))
    }

    @Test fun roundTripDrill() {
        val payload = samplePayload()
        val envelope = BackupCrypto.encrypt(payload.toString(), "sahi-passphrase-1")
        assertFalse(envelope.contains("namaste")) // ciphertext, not plaintext
        val restored = BackupCrypto.decrypt(envelope, "sahi-passphrase-1")
        assertEquals(payload.toString(), restored)
        val parsed = JSONObject(restored!!)
        assertEquals(1, parsed.getJSONArray("cafe_cases").length())
        assertEquals("example.com",
            parsed.getJSONArray("vault_sites").getJSONObject(0).getString("host"))
    }

    @Test fun wrongPassphraseAndForeignFileFailClean() {
        val envelope = BackupCrypto.encrypt(samplePayload().toString(), "sahi-passphrase-1")
        assertNull(BackupCrypto.decrypt(envelope, "galat-passphrase"))
        assertNull(BackupCrypto.decrypt("{\"format\":\"other\"}", "sahi-passphrase-1"))
        assertNull(BackupCrypto.decrypt("not json", "sahi-passphrase-1"))
    }

    @Test fun erasureScopeAndClientParse() {
        assertTrue(UnifiedErasure.STORE_SECTIONS_TO_ERASE.contains(JarvisStore.SEC_CHAT))
        assertTrue(UnifiedErasure.STORE_SECTIONS_TO_ERASE.contains(JarvisStore.SEC_FIELDS))
        val ok = ErasureClient.parse(JSONObject(
            """{"ok":true,"counts":{"memories":3,"traces":2},"total":5,""" +
            """"retained":["tenant","billing_records"],"qdrant_deleted":true}"""
        ))
        assertTrue(ok is ErasureClient.Result.Ok)
        ok as ErasureClient.Result.Ok
        assertEquals(5, ok.total); assertEquals(3, ok.counts["memories"])
        assertTrue(ok.retained.contains("billing_records"))
        assertTrue(ErasureClient.parse(JSONObject("""{"ok":false,"error":"confirm_required"}"""))
            is ErasureClient.Result.Err)
    }
}
