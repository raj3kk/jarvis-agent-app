package com.jarvis.autonomous.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.53.0 (Live L2) — pure tests for LiveChatClient parsing.
 * The network calls are not exercised here (no token on the VM);
 * [LiveChatClient.parseListResponse] is the tested surface.
 * No Android APIs — runs in the JVM harness.
 */
class LiveChatClientTest {

    private val samplePage = """
        {
          "nextPageToken": "NEXT123",
          "pollingIntervalMillis": 10000,
          "items": [
            {
              "id": "msg-1",
              "snippet": {
                "displayMessage": "Jarvis ye kya hai?",
                "publishedAt": "2026-12-09T16:00:00.000Z"
              },
              "authorDetails": { "displayName": "Priya" }
            },
            {
              "id": "msg-2",
              "snippet": {
                "displayMessage": "nice stream",
                "publishedAt": "2026-12-09T16:00:05.000Z"
              },
              "authorDetails": { "displayName": "Rahul" }
            },
            {
              "id": "msg-3",
              "snippet": { "displayMessage": "   ", "publishedAt": "2026-12-09T16:00:06.000Z" },
              "authorDetails": { "displayName": "Blank" }
            },
            {
              "id": "",
              "snippet": { "displayMessage": "no id here", "publishedAt": "2026-12-09T16:00:07.000Z" },
              "authorDetails": { "displayName": "Noid" }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `parseListResponse reads messages and the next page token`() {
        val (messages, next) = LiveChatClient.parseListResponse(samplePage)
        assertEquals("NEXT123", next)
        assertEquals(2, messages.size)
        assertEquals("msg-1", messages[0].id)
        assertEquals("Priya", messages[0].author)
        assertEquals("Jarvis ye kya hai?", messages[0].text)
        assertTrue(messages[0].publishedAtMs > 0L)
        assertEquals("msg-2", messages[1].id)
        assertEquals("Rahul", messages[1].author)
    }

    @Test
    fun `blank messages and blank ids are dropped`() {
        val (messages, _) = LiveChatClient.parseListResponse(samplePage)
        assertTrue(messages.none { it.id == "msg-3" || it.id.isBlank() })
    }

    @Test
    fun `malformed json yields an empty page not a throw`() {
        val (messages, next) = LiveChatClient.parseListResponse("{not json")
        assertEquals(0, messages.size)
        assertNull(next)
    }

    @Test
    fun `empty items yields an empty page`() {
        val (messages, next) = LiveChatClient.parseListResponse(
            """{"nextPageToken": "", "items": []}"""
        )
        assertEquals(0, messages.size)
        assertNull(next)
    }

    @Test
    fun `no token provider means NoToken not a network call`() {
        val client = LiveChatClient(tokenProvider = { null })
        val list = client.listMessages("chat-id")
        assertTrue(list is LiveChatClient.ListResult.NoToken)
        val post = client.postReply("chat-id", "hello")
        assertTrue(post is LiveChatClient.PostResult.NoToken)
    }

    @Test
    fun `blank token also means NoToken`() {
        val client = LiveChatClient(tokenProvider = { "   " })
        assertTrue(client.listMessages("chat-id") is LiveChatClient.ListResult.NoToken)
    }
}
