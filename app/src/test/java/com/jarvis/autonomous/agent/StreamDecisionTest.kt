package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.33.2 (J1/J3) — streaming-path decision resolution. Pure JVM:
 * [resolveStreamedTurn] is pure logic, no I/O of any kind.
 *
 * The user evidence under test (screen recording 2026-12-06 21:53
 * IST): the streaming path posted the model's FULL decision JSON
 * to chat verbatim (reply + thought + action + all fields) and
 * read its fragments aloud, and an OPEN_BROWSER decision was
 * silently dropped — the search never ran and no summary ever
 * came back. The resolution rules pinned here:
 * - plain prose posts as-is, no action;
 * - a decision JSON posts ONLY its `reply`, and a non-NONE action
 *   is returned for routing (never dropped, never posted raw);
 * - JSON-looking text that does not parse yields the reply field
 *   leniently, or a fixed plain line — the raw JSON NEVER posts.
 */
class StreamDecisionTest {

    private val flow99Json = """
        {
          "reply": "Le bhai, browser pe search karke dekhte hain ki Flow99 kya cheez hai.",
          "thought": "User wants Flow99 WhatsApp automation details.",
          "action": "OPEN_BROWSER",
          "browserUrl": "https://www.google.com/search?q=Flow99+WhatsApp+automation",
          "browserSpeakSummary": true,
          "browserShowPage": true,
          "isCompleted": false
        }
    """.trimIndent()

    private val noneJson = """
        {"reply": "Hii bhai! Batao, kya scene hai aaj?", "thought": "Greeting.", "action": "NONE", "isCompleted": true}
    """.trimIndent()

    @Test
    fun plainProsePostsAsIsWithNoAction() {
        val resolved = resolveStreamedTurn("Hii bhai! Batao, kya karna hai?")
        assertEquals("Hii bhai! Batao, kya karna hai?", resolved.chatReply)
        assertNull("prose carries no action", resolved.routeDecision)
    }

    @Test
    fun decisionJsonPostsOnlyReply() {
        // J1: the recording's chat showed the ENTIRE JSON. Only
        // the reply survives — thought / action / flags never post.
        val resolved = resolveStreamedTurn(flow99Json)
        assertEquals(
            "Le bhai, browser pe search karke dekhte hain ki Flow99 kya cheez hai.",
            resolved.chatReply
        )
        assertTrue("no JSON syntax may survive into chat", !resolved.chatReply.contains("{"))
        assertTrue("no thought field may survive", !resolved.chatReply.contains("thought"))
    }

    @Test
    fun openBrowserDecisionIsRoutedNotDropped() {
        // J3: the recording's OPEN_BROWSER died silently. The
        // resolution returns it for routing through the A-C2 gate.
        val resolved = resolveStreamedTurn(flow99Json)
        val decision = resolved.routeDecision
        assertTrue("non-NONE action must be returned for routing", decision != null)
        assertEquals("OPEN_BROWSER", decision!!.action)
        assertEquals(
            "https://www.google.com/search?q=Flow99+WhatsApp+automation",
            decision.browserUrl
        )
        assertTrue(decision.browserSpeakSummary)
        assertTrue(decision.browserShowPage)
    }

    @Test
    fun noneDecisionPostsReplyWithNoRouting() {
        val resolved = resolveStreamedTurn(noneJson)
        assertEquals("Hii bhai! Batao, kya scene hai aaj?", resolved.chatReply)
        assertNull("NONE is not routed", resolved.routeDecision)
    }

    @Test
    fun truncatedJsonYieldsReplyLeniently() {
        // J1: a stream cut mid-object still shows the reply —
        // never the raw fragment, never silence.
        val truncated = """{"reply": "Hii bhai, sun raha hoon.", "thought": "User gre"""
        val resolved = resolveStreamedTurn(truncated)
        assertEquals("Hii bhai, sun raha hoon.", resolved.chatReply)
        assertNull(resolved.routeDecision)
    }

    @Test
    fun unparseableJsonYieldsFallbackLine() {
        // J1: JSON-looking text with no reply field at all falls
        // back to the fixed plain line — never the raw JSON.
        val resolved = resolveStreamedTurn("""{"action": "NONE", "thought": "x"""")
        assertEquals(TalkerReplyPolicy.TONE_ECHO_FALLBACK, resolved.chatReply)
        assertNull(resolved.routeDecision)
    }

    @Test
    fun unknownActionIsNotRouted() {
        // J1: an action the engine does not know is not routed
        // (routing it would fail inside the loop) — the reply
        // still posts, so the turn is not lost.
        val unknown = """{"reply": "Kar diya bhai.", "thought": "x", "action": "FLY_TO_MOON", "isCompleted": true}"""
        val resolved = resolveStreamedTurn(unknown)
        assertEquals("Kar diya bhai.", resolved.chatReply)
        assertNull("unknown action must not be routed", resolved.routeDecision)
    }

    @Test
    fun fencedJsonResolvesLikeBareJson() {
        val fenced = "```json\n$noneJson\n```"
        val resolved = resolveStreamedTurn(fenced)
        assertEquals("Hii bhai! Batao, kya scene hai aaj?", resolved.chatReply)
        assertNull(resolved.routeDecision)
    }

    @Test
    fun mergedTrailingContentFallsBackToReply() {
        // J1: a JSON object followed by a second merged object is
        // not a single decision — the reply field is extracted
        // leniently instead of posting the merged raw text.
        val merged = noneJson + "\n{\"reply\": \"dusra\", \"action\": \"NONE\"}"
        val resolved = resolveStreamedTurn(merged)
        assertEquals("Hii bhai! Batao, kya scene hai aaj?", resolved.chatReply)
        assertNull(resolved.routeDecision)
    }

    @Test
    fun findJsonObjectEndSkipsBracesInsideStrings() {
        // The shared brace scan: a '}' inside a string value must
        // not end the object (the reply itself may contain one).
        val text = """{"reply": "a } b", "action": "NONE"}"""
        val end = findJsonObjectEnd(text, 0)
        assertEquals(text.length - 1, end)
        val truncated = """{"reply": "a } b", "action": "NONE""""
        assertEquals(-1, findJsonObjectEnd(truncated, 0))
    }

    @Test
    fun extractReplyFieldLenientUnescapesQuotes() {
        val json = """{"reply": "Usne kaha \"karo\" bhai.", "thought": "x"}"""
        assertEquals("Usne kaha \"karo\" bhai.", extractReplyFieldLenient(json))
        assertNull(extractReplyFieldLenient("""{"thought": "no reply here"}"""))
    }
}
