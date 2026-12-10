package com.jarvis.autonomous.shell

import java.io.ByteArrayInputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperProtocolTest {

    private fun roundtrip(obj: JSONObject): JSONObject {
        val bytes = HelperProtocol.encode(obj)
        val input = ByteArrayInputStream(bytes)
        return HelperProtocol.decode { n ->
            val buf = ByteArray(n)
            var read = 0
            while (read < n) {
                val r = input.read(buf, read, n - read)
                if (r < 0) throw IllegalStateException("short read")
                read += r
            }
            buf
        }
    }

    @Test fun `encode decode roundtrip preserves the request`() {
        val req = HelperProtocol.Request("ping", JSONObject().apply { put("token", "abc") })
        val back = roundtrip(req.toJson())
        assertEquals("ping", back.optString("op"))
        assertEquals("abc", back.optJSONObject("params")?.optString("token"))
    }

    @Test fun `an allowlisted op validates`() {
        val req = HelperProtocol.validateRequest(
            JSONObject().apply {
                put("op", "create_display")
                put("params", JSONObject().apply { put("width", 1080) })
            }
        )
        assertEquals("create_display", req?.op)
    }

    @Test fun `an unknown op is refused`() {
        assertNull(HelperProtocol.validateRequest(JSONObject().apply { put("op", "rm_rf") }))
    }

    @Test fun `a credential param is refused`() {
        val req = HelperProtocol.validateRequest(
            JSONObject().apply {
                put("op", "ping")
                put("params", JSONObject().apply { put("api_key", "secret") })
            }
        )
        assertNull(req)
    }

    @Test fun `a raw shell param is refused`() {
        val req = HelperProtocol.validateRequest(
            JSONObject().apply {
                put("op", "ping")
                put("params", JSONObject().apply { put("shell", "id") })
            }
        )
        assertNull(req)
    }

    @Test fun `a response validates and roundtrips`() {
        val res = HelperProtocol.Response(true, JSONObject().apply { put("displayId", 7) })
        val back = HelperProtocol.validateResponse(roundtrip(res.toJson()))
        assertTrue(back?.ok == true)
        assertEquals(7, back?.data?.optInt("displayId"))
    }

    @Test fun `a response without ok is refused`() {
        assertNull(HelperProtocol.validateResponse(JSONObject().apply { put("data", JSONObject()) }))
    }
}
