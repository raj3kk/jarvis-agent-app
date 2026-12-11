package com.jarvis.autonomous.browser

import com.jarvis.autonomous.data.BrowserTabKind
import com.jarvis.autonomous.data.BrowserTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samajhdar P3: purpose labels, reuse, eviction, close gate, refs, inventory. */
class TabPurposePolicyTest {

    private fun tab(
        id: String,
        purpose: String = "",
        url: String = "https://example.com",
        kind: BrowserTabKind = BrowserTabKind.BACKGROUND,
        taskId: String? = null,
        lastUsedMs: Long = 0L
    ) = BrowserTabState(
        tabId = id, kind = kind, url = url, title = "",
        taskId = taskId, lastUsedMs = lastUsedMs, purpose = purpose
    )

    @Test
    fun labelForDistilsAndCaps() {
        val label = TabPurposePolicy.labelFor(
            "flow99 par login karke dashboard kholo aur orders dekho"
        )
        assertTrue(label.isNotBlank())
        assertTrue(label.length <= TabPurposePolicy.MAX_PURPOSE_CHARS)
        assertEquals("", TabPurposePolicy.labelFor(""))
    }

    @Test
    fun hostOfNormalises() {
        assertEquals("flow99.in", TabPurposePolicy.hostOf("https://www.flow99.in/login"))
        assertEquals("", TabPurposePolicy.hostOf("not a url"))
    }

    @Test
    fun reuseByExactPurposeThenHost() {
        val states = listOf(
            tab("t1", purpose = "orders dekho", url = "https://a.example.com"),
            tab("t2", purpose = "video banana", url = "https://flow99.in")
        )
        assertEquals("t1", TabPurposePolicy.findReusableTab(states, "orders dekho")?.tabId)
        assertEquals(
            "t2",
            TabPurposePolicy.findReusableTab(states, "kuch aur", host = "flow99.in")?.tabId
        )
        assertNull(TabPurposePolicy.findReusableTab(states, "bilkul alag kaam"))
    }

    @Test
    fun reuseNeverStealsAnotherTasksTabUnlessShowing() {
        val states = listOf(
            tab("t1", purpose = "orders dekho", taskId = "task-9")
        )
        assertNull(TabPurposePolicy.findReusableTab(states, "orders dekho"))
        assertEquals(
            "t1",
            TabPurposePolicy.findReusableTab(
                states, "orders dekho", ownTaskId = "task-9"
            )?.tabId
        )
        assertEquals(
            "t1",
            TabPurposePolicy.findReusableTab(
                states, "orders dekho", allowTaskBound = true
            )?.tabId
        )
    }

    @Test
    fun evictionPurposeLessIdleFirstForegroundAndMidStepNever() {
        val states = listOf(
            tab("fg", kind = BrowserTabKind.FOREGROUND, lastUsedMs = 1),
            tab("busy", lastUsedMs = 2),
            tab("purposeful", purpose = "orders", lastUsedMs = 3),
            tab("idle-new", lastUsedMs = 50),
            tab("idle-old", lastUsedMs = 10)
        )
        val order = TabPurposePolicy.evictionOrder(states, setOf("busy"))
            .map { it.tabId }
        assertEquals(listOf("idle-old", "idle-new", "purposeful"), order)
    }

    @Test
    fun closeDecisionGatesForegroundAndMidTaskOnly() {
        val fg = tab("fg", kind = BrowserTabKind.FOREGROUND)
        val bg = tab("bg", taskId = "finished-task")
        assertEquals(
            TabPurposePolicy.CloseDecision.BLOCKED_MID_TASK,
            TabPurposePolicy.closeDecision(bg, "fg", setOf("bg"), confirmed = true)
        )
        assertEquals(
            TabPurposePolicy.CloseDecision.NEEDS_CONFIRM_FOREGROUND,
            TabPurposePolicy.closeDecision(fg, "fg", emptySet(), confirmed = false)
        )
        assertEquals(
            TabPurposePolicy.CloseDecision.ALLOW,
            TabPurposePolicy.closeDecision(fg, "fg", emptySet(), confirmed = true)
        )
        // A finished task's bound tab may close.
        assertEquals(
            TabPurposePolicy.CloseDecision.ALLOW,
            TabPurposePolicy.closeDecision(bg, "fg", emptySet(), confirmed = false)
        )
    }

    @Test
    fun resolveRefExactPurposeHostAmbiguous() {
        val states = listOf(
            tab("t1", purpose = "orders dekho", url = "https://flow99.in"),
            tab("t2", purpose = "orders export", url = "https://other.example.com")
        )
        assertEquals("t2", TabPurposePolicy.resolveTabRef(states, "t2")?.tabId)
        assertEquals("t1", TabPurposePolicy.resolveTabRef(states, "orders dekho")?.tabId)
        assertEquals("t1", TabPurposePolicy.resolveTabRef(states, "flow99.in")?.tabId)
        assertNull(TabPurposePolicy.resolveTabRef(states, "orders"))
        assertNull(TabPurposePolicy.resolveTabRef(states, "nahi hai"))
    }

    @Test
    fun inventoryCapsAtFiveAndNamesSaved() {
        val states = (1..7).map {
            tab("t$it", purpose = "kaam $it", url = "https://s$it.example.com")
        }
        val text = TabPurposePolicy.inventoryText(
            states, activeTabId = "t1",
            liveTabIds = setOf("t1", "t2", "t3", "t4", "t5")
        )
        val lines = text.lines()
        assertEquals(6, lines.size)
        assertTrue(lines[0].contains("t1") && lines[0].contains("active"))
        assertTrue(lines[1].contains("background"))
        assertTrue(lines[5].contains("+2 saved"))
        assertEquals("", TabPurposePolicy.inventoryText(emptyList(), null, emptySet()))
    }
}
