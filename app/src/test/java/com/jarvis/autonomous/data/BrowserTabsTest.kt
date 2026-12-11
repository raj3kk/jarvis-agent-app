package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.0-PRO — BrowserTabs tests (design §2 + §3).
 * M5/M7/M8/M9 pin the persistence + resume math here (the phone
 * checks prove the live behaviour; these tests pin the round-trips
 * and the caps).
 */
class BrowserTabsTest {

    private fun tab(id: String, kind: BrowserTabKind = BrowserTabKind.FOREGROUND, url: String = "https://example.com") =
        BrowserTabState(
            tabId = id, kind = kind, url = url, title = "Example",
            scrollX = 0, scrollY = 120,
            historyStack = listOf("https://example.com", "https://example.com/page"),
            historyIndex = 1, taskId = "task-$id",
            createdAtMs = 1000L, lastUsedMs = 2000L
        )

    @Test
    fun `tab state round-trips through JSON including scroll and history stack`() {
        // M5: open 3 tabs, kill, reopen — same URLs and scroll positions.
        val tabs = listOf(tab("tab-1"), tab("tab-2", BrowserTabKind.BACKGROUND, "https://news.example.com"))
        val decoded = BrowserTabStore.decode(BrowserTabStore.encode(tabs))
        assertEquals(2, decoded.size)
        assertEquals("https://example.com", decoded[0].url)
        assertEquals(120, decoded[0].scrollY)
        assertEquals(listOf("https://example.com", "https://example.com/page"), decoded[0].historyStack)
        assertEquals(1, decoded[0].historyIndex)
        assertEquals("task-tab-1", decoded[0].taskId)
        assertEquals(BrowserTabKind.BACKGROUND, decoded[1].kind)
        assertEquals("https://news.example.com", decoded[1].url)
    }

    @Test
    fun `decode tolerates corrupt or missing sections`() {
        assertTrue(BrowserTabStore.decode(null).isEmpty())
        assertTrue(BrowserTabStore.decode(JSONObject()).isEmpty())
        assertTrue(BrowserTabStore.decode(JSONObject().put("tabs", "not-an-array")).isEmpty())
        assertNull(BrowserTabState.fromJson(null))
        assertNull(BrowserTabState.fromJson(JSONObject().put("url", "https://x.com")))
    }

    @Test
    fun `eviction picks idle finished-task bg tab first, then idle queued-task bg tab, never a user tab`() {
        val user = tab("user-1", BrowserTabKind.FOREGROUND)
        val finished = tab("bg-1", BrowserTabKind.BACKGROUND).copy(lastUsedMs = 100L)
        val queued = tab("bg-2", BrowserTabKind.BACKGROUND).copy(lastUsedMs = 200L)
        val midStep = tab("bg-3", BrowserTabKind.BACKGROUND).copy(lastUsedMs = 50L)
        val tabs = listOf(user, finished, queued, midStep)
        // Finished-task bg tab wins even though the mid-step tab is least-recently-used.
        assertEquals(
            "bg-1",
            BrowserTabStore.evictionCandidate(tabs, setOf("bg-1"), setOf("bg-2"), setOf("bg-3"))?.tabId
        )
        // No finished tab — the queued-task bg tab is next.
        assertEquals(
            "bg-2",
            BrowserTabStore.evictionCandidate(tabs, emptySet(), setOf("bg-2"), setOf("bg-3"))?.tabId
        )
        // Only a mid-step bg tab and a user tab — WAIT (null), never evict either.
        assertNull(
            BrowserTabStore.evictionCandidate(tabs, emptySet(), emptySet(), setOf("bg-1", "bg-2", "bg-3"))
        )
        assertNull(
            BrowserTabStore.evictionCandidate(listOf(user), emptySet(), emptySet(), emptySet())
        )
    }

    @Test
    fun `history caps at 500 and dedupes consecutive duplicates`() {
        // M7: visit 3 pages — all 3 listed newest-first.
        var entries = emptyList<BrowserHistoryEntry>()
        entries = BrowserHistoryStore.add(entries, "https://a.com", "A", "tab-1", 1000L)
        entries = BrowserHistoryStore.add(entries, "https://b.com", "B", "tab-1", 2000L)
        entries = BrowserHistoryStore.add(entries, "https://c.com", "C", "tab-1", 3000L)
        assertEquals(3, entries.size)
        val newest = BrowserHistoryStore.newestFirst(entries)
        assertEquals("https://c.com", newest[0].url)
        assertEquals("https://a.com", newest[2].url)
        // Consecutive duplicate collapses.
        entries = BrowserHistoryStore.add(entries, "https://c.com", "C", "tab-1", 4000L)
        assertEquals(3, entries.size)
        // A re-visit after another page is a new entry.
        entries = BrowserHistoryStore.add(entries, "https://a.com", "A", "tab-1", 5000L)
        assertEquals(4, entries.size)
        // Cap: 600 adds keep the last 500.
        var big = emptyList<BrowserHistoryEntry>()
        for (i in 1..600) {
            big = BrowserHistoryStore.add(big, "https://site-$i.com", "S$i", "tab-1", i.toLong())
        }
        assertEquals(500, big.size)
        assertEquals("https://site-101.com", big.first().url)
        assertEquals("https://site-600.com", big.last().url)
    }

    @Test
    fun `history delete one and recently-closed cap at 10`() {
        var entries = emptyList<BrowserHistoryEntry>()
        entries = BrowserHistoryStore.add(entries, "https://a.com", "A", "tab-1", 1000L)
        entries = BrowserHistoryStore.add(entries, "https://b.com", "B", "tab-1", 2000L)
        val afterDelete = BrowserHistoryStore.deleteOne(entries, "https://a.com", 1000L)
        assertEquals(1, afterDelete.size)
        assertEquals("https://b.com", afterDelete[0].url)
        // Recently closed keeps the last 10, newest first.
        var closed = emptyList<BrowserTabState>()
        for (i in 1..12) closed = BrowserHistoryStore.recordClosed(closed, tab("tab-$i"))
        assertEquals(10, closed.size)
        assertEquals("tab-12", closed.first().tabId)
        assertEquals("tab-3", closed.last().tabId)
    }

    @Test
    fun `history round-trips through JSON`() {
        val entries = listOf(
            BrowserHistoryEntry("https://a.com", "A", 1000L, "tab-1"),
            BrowserHistoryEntry("https://b.com", "B", 2000L, "tab-2")
        )
        val section = BrowserHistoryStore.encode(entries, listOf(tab("tab-9")))
        assertEquals(2, BrowserHistoryStore.decodeEntries(section).size)
        assertEquals("https://b.com", BrowserHistoryStore.decodeEntries(section)[1].url)
        assertEquals(1, BrowserHistoryStore.decodeRecentlyClosed(section).size)
        assertEquals("tab-9", BrowserHistoryStore.decodeRecentlyClosed(section)[0].tabId)
    }

    @Test
    fun `browser task record round-trips and resumes at stepIndex plus one`() {
        // M8: a 6-step job killed at step 3 resumes at step 4, extracts kept.
        val record = BrowserTaskRecord(
            taskId = "task-1", goal = "find the price", kind = "browser_job", status = "RUNNING",
            tabId = "tab-1", currentUrl = "https://shop.example.com", stepIndex = 3,
            steps = listOf("goto", "type", "click", "extract", "extract", "answer"),
            lastResult = "price=499", llmCallsUsed = 4, workUnitsDone = 2,
            parkedTurnText = "aur ek sawaal", parkedTurnReceivedMs = 5000L
        )
        val decoded = BrowserTaskStore.decode(BrowserTaskStore.encode(listOf(record)))
        assertEquals(1, decoded.size)
        val back = decoded[0]
        assertEquals(4, BrowserTaskStore.resumeStepIndex(back))
        assertEquals("price=499", back.lastResult)
        assertEquals("aur ek sawaal", back.parkedTurnText)
        assertEquals(listOf("goto", "type", "click", "extract", "extract", "answer"), back.steps)
        // The persisted step list still has the next step.
        assertEquals("extract", back.steps[BrowserTaskStore.resumeStepIndex(back)])
    }

    @Test
    fun `Force-Stop resume card lists unfinished tasks and discard marks DONE-discarded`() {
        // M9: Force-Stop, reopen — the "adhure kaam" card lists the task with Resume/Discard.
        val tasks = listOf(
            BrowserTaskRecord(taskId = "t1", goal = "price check", kind = "browser_job", status = "RUNNING", createdAtMs = 100L),
            BrowserTaskRecord(taskId = "t2", goal = "news search", kind = "search", status = "QUEUED", createdAtMs = 200L),
            BrowserTaskRecord(taskId = "t3", goal = "done thing", kind = "search", status = "DONE", createdAtMs = 300L),
            BrowserTaskRecord(taskId = "t4", goal = "failed thing", kind = "loop", status = "FAILED", createdAtMs = 400L)
        )
        val unfinished = BrowserTaskStore.unfinishedForResumeCard(tasks)
        assertEquals(listOf("t1", "t2"), unfinished.map { it.taskId })
        assertEquals("2 kaam adhure hain — Resume ya Discard karo.", BrowserTaskStore.resumeCardLine(tasks))
        assertNull(BrowserTaskStore.resumeCardLine(listOf(tasks[2])))
        val discarded = BrowserTaskStore.markDiscarded(tasks[0])
        assertEquals("DONE", discarded.status)
        assertTrue(discarded.discarded)
        assertEquals("DONE-discarded", discarded.displayStatus())
        // A discarded record stays in the list and leaves the card.
        val afterDiscard = BrowserTaskStore.unfinishedForResumeCard(listOf(discarded, tasks[1]))
        assertEquals(listOf("t2"), afterDiscard.map { it.taskId })
    }

    @Test
    fun `GEN-2 spill creates a QUEUED task record when the durable queue is full`() {
        val spilled = BrowserTaskStore.spillAsQueued("spill-1", "phase 2 goal", "browser_job", 7000L)
        assertEquals("QUEUED", spilled.status)
        assertEquals("phase 2 goal", spilled.goal)
        assertEquals(7000L, spilled.createdAtMs)
    }

    @Test
    fun `resume card command parses resume and discard by task name`() {
        val tasks = listOf(
            BrowserTaskRecord(taskId = "t1", goal = "price check", kind = "browser_job", status = "RUNNING"),
            BrowserTaskRecord(taskId = "t2", goal = "news search", kind = "search", status = "QUEUED")
        )
        val resume = ResumeCardCommand.parse("price check dobara shuru karo", tasks)
        assertTrue(resume is ResumeCardAction.Resume)
        assertEquals("t1", (resume as ResumeCardAction.Resume).taskId)
        val discard = ResumeCardCommand.parse("news search chhod do", tasks)
        assertTrue(discard is ResumeCardAction.Discard)
        assertEquals("t2", (discard as ResumeCardAction.Discard).taskId)
        assertTrue(ResumeCardCommand.parse("adhure kaam resume karo", tasks) is ResumeCardAction.ResumeAll)
        assertTrue(ResumeCardCommand.parse("adhure kaam chhod do", tasks) is ResumeCardAction.DiscardAll)
        assertNull(ResumeCardCommand.parse("aaj mausam kaisa hai", tasks))
        assertNull(ResumeCardCommand.parse("price check dobara shuru karo", emptyList()))
    }

    @Test
    fun `merge keeps previous step info when the terminal save carries none`() {
        // 1.36.7 (§1.2): the DONE save builds a fresh record
        // (stepIndex -1, steps []) — without the merge the
        // per-step progress would be wiped on finish.
        val prev = BrowserTaskRecord(
            taskId = "t1", goal = "price check", kind = "browser_job", status = "RUNNING",
            currentUrl = "https://shop.example.com", stepIndex = 1,
            steps = listOf("goto", "search", "compare"),
            parkedTurnText = "konsa budget?", parkedTurnReceivedMs = 500L
        )
        val incoming = BrowserTaskRecord(
            taskId = "t1", goal = "price check", kind = "browser_job", status = "DONE",
            lastResult = "Sabse sasti ₹4,200 ki hai."
        )
        val merged = BrowserTaskStore.mergeStepInfo(prev, incoming)
        assertEquals("DONE", merged.status)
        assertEquals("Sabse sasti ₹4,200 ki hai.", merged.lastResult)
        assertEquals(1, merged.stepIndex)
        assertEquals(listOf("goto", "search", "compare"), merged.steps)
        assertEquals("https://shop.example.com", merged.currentUrl)
        assertEquals("konsa budget?", merged.parkedTurnText)
        assertEquals(500L, merged.parkedTurnReceivedMs)
    }

    @Test
    fun `merge keeps the incoming step info when it carries its own`() {
        val prev = BrowserTaskRecord(
            taskId = "t1", goal = "price check", kind = "browser_job", status = "RUNNING",
            stepIndex = 0, steps = listOf("goto", "search")
        )
        val incoming = BrowserTaskRecord(
            taskId = "t1", goal = "price check", kind = "browser_job", status = "RUNNING",
            currentUrl = "https://shop.example.com/item", stepIndex = 1,
            steps = listOf("goto", "search", "compare")
        )
        val merged = BrowserTaskStore.mergeStepInfo(prev, incoming)
        assertEquals(1, merged.stepIndex)
        assertEquals(listOf("goto", "search", "compare"), merged.steps)
        assertEquals("https://shop.example.com/item", merged.currentUrl)
    }

    @Test
    fun `merge is a no-op without a previous record or for another task`() {
        val incoming = BrowserTaskRecord(
            taskId = "t1", goal = "price check", kind = "browser_job", status = "DONE"
        )
        assertEquals(incoming, BrowserTaskStore.mergeStepInfo(null, incoming))
        val other = BrowserTaskRecord(
            taskId = "t2", goal = "other", kind = "search", status = "RUNNING",
            stepIndex = 2, steps = listOf("a", "b", "c")
        )
        assertEquals(incoming, BrowserTaskStore.mergeStepInfo(other, incoming))
    }

    @Test
    fun `purpose round-trips and old JSON defaults blank`() {
        val withPurpose = tab("tab-p").copy(purpose = "orders dekho")
        val decoded = BrowserTabStore.decode(BrowserTabStore.encode(listOf(withPurpose)))
        assertEquals("orders dekho", decoded[0].purpose)
        // Pre-P3 JSON has no purpose key.
        val legacy = BrowserTabStore.decode(
            JSONObject(
                "{\"tabs\":[{\"tabId\":\"old\",\"kind\":\"BACKGROUND\"," +
                    "\"url\":\"https://example.com\"}]}"
            )
        )
        assertEquals("", legacy[0].purpose)
    }
}
