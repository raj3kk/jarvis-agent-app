package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageState1980Test {
    private val valid = (0..29).toSet()
    private val now = 1_800_000_000_000L

    @Test fun restoreSamePageAfterRestart() {
        val s = PageState1980.Snapshot(tab = 5, backStack = listOf(0, 4), updatedAtMs = now - 60_000)
        assertEquals(5, PageState1980.restoreTab(s, valid, now))
        val round = PageState1980.decode(PageState1980.encode(s.copy(chatSectionId = "sec|1", draft = "kal train|check")))
        assertEquals(5, round!!.tab)
        assertEquals(listOf(0, 4), round.backStack)
        assertEquals("sec|1", round.chatSectionId)
        assertEquals("kal train|check", round.draft)
    }

    @Test fun explicitAndPreviewBeatSnapshotStaleInvalidHome() {
        val s = PageState1980.Snapshot(tab = 5, updatedAtMs = now)
        assertEquals(13, PageState1980.restoreTab(s, valid, now, explicitTab = 13))
        assertEquals(4, PageState1980.restoreTab(s, valid, now, pendingPreview = true))
        assertEquals(0, PageState1980.restoreTab(s.copy(updatedAtMs = now - PageState1980.FRESH_MS - 1), valid, now))
        assertEquals(0, PageState1980.restoreTab(s.copy(tab = 99), valid, now))
        assertEquals(0, PageState1980.restoreTab(null, valid, now))
        assertNull(PageState1980.decode("garbage"))
    }

    @Test fun backStackPopsThenHomeThenExit() {
        var stack = PageState1980.push(emptyList(), 0, 5, valid)
        stack = PageState1980.push(stack, 5, 4, valid)
        assertEquals(listOf(0, 5), stack)
        val b1 = PageState1980.back(stack, 4, valid)!!
        assertEquals(5, b1.first)
        val b2 = PageState1980.back(b1.second, 5, valid)!!
        assertEquals(0, b2.first)
        assertNull(PageState1980.back(emptyList(), 0, valid))
        assertEquals(0, PageState1980.back(emptyList(), 7, valid)!!.first)
    }

    @Test fun sensitiveDraftNeverSaved() {
        assertEquals("", PageState1980.safeDraft("mera otp 482913 hai"))
        assertEquals("", PageState1980.safeDraft("password: hunter2"))
        assertEquals("kal subah train check karna", PageState1980.safeDraft("kal subah train check karna"))
        val enc = PageState1980.encode(PageState1980.Snapshot(tab = 0, draft = "otp 123456", updatedAtMs = now))
        assertTrue(!enc.contains("123456"))
    }

    @Test fun safeUrlStripsCredentialParamsKeepsRest() {
        assertEquals(
            "https://example.com/page?a=1",
            PageState1980.safeUrl("https://example.com/page?a=1&token=abc&otp=123#x")
        )
        assertEquals("https://example.com/", PageState1980.safeUrl("https://example.com/"))
    }
}
