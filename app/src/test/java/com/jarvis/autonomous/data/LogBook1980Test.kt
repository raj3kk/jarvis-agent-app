package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBook1980Test {
    private val now = 1_800_000_000_000L

    @Test fun redactionKillsSecretsEverywhere() {
        val dirty = "otp 482913 password=hunter2 Bearer abc.def token=xyz " +
            "key sk-1234567890abcdef phone 9876543210 mail a@b.com upi ram@okaxis " +
            "card 4111 1111 1111 1111 url https://x.com/p?token=zzz"
        val clean = LogBook1980.redact(dirty)
        for (secret in listOf("482913", "hunter2", "abc.def", "sk-1234", "9876543210", "a@b.com", "ram@okaxis", "4111", "token=zzz")) {
            assertFalse("leaked $secret in $clean", clean.contains(secret))
        }
        val pdf = LogBook1980.pdfText(
            listOf(LogBook1980.entry(now, "browser", "LOGIN", dirty)), "Aaj", "1.98.0", now
        )
        assertFalse(pdf.contains("482913"))
        assertFalse(pdf.contains("hunter2"))
    }

    @Test fun levelAndSignatureGrouping() {
        assertEquals(LogBook1980.Level.CRASH, LogBook1980.levelOf("crash", "NPE", "x"))
        assertEquals(LogBook1980.Level.ERROR, LogBook1980.levelOf("browser", "LOAD_FAILED", "page nahi khula"))
        assertEquals(LogBook1980.Level.WARN, LogBook1980.levelOf("workflow", "PARK", "park ho gaya"))
        val a = LogBook1980.entry(now, "browser", "LOAD_FAILED", "example.com 3 baar fail 1200ms")
        val b = LogBook1980.entry(now + 1000, "browser", "LOAD_FAILED", "example.com 5 baar fail 900ms")
        assertEquals(a.signature, b.signature)
        val g = LogBook1980.groups(listOf(a, b))
        assertEquals(1, g.size)
        assertEquals(2, g[0].count)
    }

    @Test fun rangePresetsAndCustomKabSeKabTak() {
        val entries = listOf(
            LogBook1980.entry(now - 30 * 60_000, "llm", "OK", "aadha ghanta pehle"),
            LogBook1980.entry(now - 3L * 24 * 3600_000, "llm", "OK", "teen din pehle")
        )
        val hour = LogBook1980.presetRange(LogBook1980.RangePreset.LAST_HOUR, now)
        assertEquals(1, LogBook1980.filter(entries, hour).size)
        assertEquals(2, LogBook1980.filter(entries, null).size)
        val (range, err) = LogBook1980.customRange("2026-12-12 09:00", "2026-12-12 18:00")
        assertTrue(err == null && range != null && range.second > range.first)
        assertTrue(LogBook1980.customRange("kal", "aaj").second != null)
        assertTrue(LogBook1980.customRange("2026-12-12 18:00", "2026-12-12 09:00").second != null)
    }

    @Test fun filterSearchLevelSourceAndPdfShape() {
        val entries = listOf(
            LogBook1980.entry(now, "browser", "LOAD_FAILED", "site nahi khuli"),
            LogBook1980.entry(now - 1000, "subagent", "DONE", "research ho gaya"),
            LogBook1980.entry(now - 2000, "browser", "OK", "site khul gayi")
        )
        assertEquals(1, LogBook1980.filter(entries, null, level = LogBook1980.Level.ERROR).size)
        assertEquals(2, LogBook1980.filter(entries, null, source = "browser").size)
        assertEquals(1, LogBook1980.filter(entries, null, query = "research").size)
        val pdf = LogBook1980.pdfText(entries, "Aaj", "1.98.0-PRO", now)
        assertTrue(pdf.contains("Kul log: 3"))
        assertTrue(pdf.contains("Error/Crash: 1"))
        val workflow = pdf.substringAfter("Pura workflow")
        assertTrue(workflow.indexOf("site khul gayi") < workflow.indexOf("site nahi khuli"))
        assertTrue(LogBook1980.pdfFileName(now).endsWith(".pdf"))
    }
}
