package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniParserPolicyTest {

    @Test fun verdictIsDeferAndOnDeviceRefused() {
        assertEquals("DEFER", OmniParserPolicy.VERDICT)
        assertFalse(OmniParserPolicy.shouldUseOnDevice())
    }

    @Test fun requestJsonNeedsImageAndSize() {
        assertNull(OmniParserPolicy.requestJson(""))
        assertNull(OmniParserPolicy.requestJson("abc", width = 0))
        val req = OmniParserPolicy.requestJson("abc123", 1080, 1920)
        assertEquals("microsoft/OmniParser-v2.0", req!!.optString("model"))
        assertEquals(1080, req.optInt("width"))
    }

    @Test fun parseValidResponse() {
        val raw = """{"model":"microsoft/OmniParser-v2.0","elements":[
            {"id":0,"x":100,"y":200,"x2":300,"y2":260,"label":"search button"},
            {"id":1,"x":500,"y":200,"x2":560,"y2":260,"label":"cart icon"}]}"""
        val r = OmniParserPolicy.parseResponse(raw)
        assertEquals(2, r!!.elements.size)
        assertEquals("search button", r.elements[0].label)
        assertEquals(100, r.elements[0].x)
    }

    @Test fun parseRejectsOutOfRangeCoords() {
        val raw = """{"elements":[{"id":0,"x":0,"y":0,"x2":1500,"y2":100,"label":"wide"}]}"""
        assertNull(OmniParserPolicy.parseResponse(raw))
    }

    @Test fun parseRejectsInvertedBox() {
        val raw = """{"elements":[{"id":0,"x":300,"y":200,"x2":100,"y2":260,"label":"bad"}]}"""
        assertNull(OmniParserPolicy.parseResponse(raw))
    }

    @Test fun parseRejectsMissingLabel() {
        val raw = """{"elements":[{"id":0,"x":100,"y":200,"x2":300,"y2":260,"label":""}]}"""
        assertNull(OmniParserPolicy.parseResponse(raw))
    }

    @Test fun parseRejectsMalformedJson() {
        assertNull(OmniParserPolicy.parseResponse("not json"))
        assertNull(OmniParserPolicy.parseResponse("""{"nope":[]}"""))
    }

    @Test fun parseCapsAtSixtyElements() {
        val els = (0 until 80).joinToString(",") {
            """{"id":$it,"x":10,"y":10,"x2":20,"y2":20,"label":"el $it"}"""
        }
        val r = OmniParserPolicy.parseResponse("""{"elements":[$els]}""")
        assertEquals(OmniParserPolicy.MAX_ELEMENTS, r!!.elements.size)
    }

    @Test fun somContextTextNumbersElements() {
        val r = OmniParserPolicy.parseResponse(
            """{"elements":[{"id":3,"x":100,"y":200,"x2":300,"y2":260,"label":"search button"}]}"""
        )!!
        val text = OmniParserPolicy.somContextText(r.elements)
        assertTrue(text.contains("[3] search button"))
        assertEquals("", OmniParserPolicy.somContextText(emptyList()))
    }
}
