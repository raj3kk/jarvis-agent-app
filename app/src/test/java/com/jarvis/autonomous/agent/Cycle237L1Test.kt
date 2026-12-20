package com.jarvis.autonomous.agent

import com.jarvis.autonomous.live.BroadcastApi
import com.jarvis.autonomous.live.BroadcastLifecycleDriver
import com.jarvis.autonomous.live.BroadcastTransitionPolicy
import com.jarvis.autonomous.live.YouTubeBroadcastClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.7 L1 caller-wiring: transition driver asal sequence
 * chalata hai (fake API par), sirf policy nahi. Phone proof
 * (GCP setup + asal live) naam se alag baki hai. */
class Cycle237L1Test {

    private class FakeApi(
        var lifeCycle: String = "ready",
        val streamStatuses: ArrayDeque<String> = ArrayDeque(listOf("active")),
        var transitionError: YouTubeBroadcastClient.Result<Boolean>? = null,
    ) : BroadcastApi {
        val calls = mutableListOf<String>()
        override fun streamStatus(streamId: String):
            YouTubeBroadcastClient.Result<String> {
            calls += "streamStatus:$streamId"
            val v = if (streamStatuses.size > 1) streamStatuses.removeFirst()
                else streamStatuses.firstOrNull() ?: "inactive"
            return YouTubeBroadcastClient.Result.Ok(v)
        }
        override fun transition(broadcastId: String, to: String):
            YouTubeBroadcastClient.Result<Boolean> {
            calls += "transition:$broadcastId:$to"
            transitionError?.let { transitionError = null; return it }
            lifeCycle = if (to == "live") "live" else "complete"
            return YouTubeBroadcastClient.Result.Ok(true)
        }
        override fun broadcastStatus(broadcastId: String):
            YouTubeBroadcastClient.Result<String> {
            calls += "broadcastStatus:$broadcastId"
            return YouTubeBroadcastClient.Result.Ok(lifeCycle)
        }
    }

    private fun driver(api: FakeApi) = BroadcastLifecycleDriver(api)

    @Test fun goLiveWaitsForStreamActiveThenTransitionsLiveOnce() {
        val api = FakeApi(streamStatuses = ArrayDeque(
            listOf("inactive", "ready", "active")))
        val out = driver(api).awaitStreamAndGoLive(
            "b1", "s1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Live)
        assertEquals(
            listOf("broadcastStatus:b1", "streamStatus:s1",
                "streamStatus:s1", "streamStatus:s1",
                "transition:b1:live"),
            api.calls)
    }

    @Test fun goLiveAlreadyLiveSendsNoTransition() {
        val api = FakeApi(lifeCycle = "live")
        val out = driver(api).awaitStreamAndGoLive("b1", "s1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.AlreadyLive)
        assertFalse(api.calls.any { it.startsWith("transition") })
    }

    @Test fun goLiveInvalidTransitionRetriesUntilAccepted() {
        val api = FakeApi(transitionError =
            YouTubeBroadcastClient.Result.HttpError(403, "invalidTransition"))
        val out = driver(api).awaitStreamAndGoLive("b1", "s1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Live)
        assertEquals(2, api.calls.count { it == "transition:b1:live" })
    }

    @Test fun goLiveStreamNeverActiveFailsWithoutTransition() {
        val api = FakeApi(streamStatuses = ArrayDeque(listOf("inactive")))
        val out = driver(api).awaitStreamAndGoLive(
            "b1", "s1", maxAttempts = 3, sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Failed)
        assertFalse(api.calls.any { it.startsWith("transition") })
    }

    @Test fun goLiveCancelledByStopSendsNoTransition() {
        val api = FakeApi(streamStatuses = ArrayDeque(listOf("inactive")))
        val out = driver(api).awaitStreamAndGoLive(
            "b1", "s1", sleeper = {}, isCancelled = { true })
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Cancelled)
        assertFalse(api.calls.any { it.startsWith("transition") })
    }

    @Test fun stopCompletesLiveBroadcastOnce() {
        val api = FakeApi(lifeCycle = "live")
        val out = driver(api).completeOnStop("b1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Completed)
        assertEquals(
            listOf("broadcastStatus:b1", "transition:b1:complete"),
            api.calls)
    }

    @Test fun stopAlreadyCompleteSendsNoTransition() {
        val api = FakeApi(lifeCycle = "complete")
        val out = driver(api).completeOnStop("b1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.AlreadyCompleted)
        assertFalse(api.calls.any { it.startsWith("transition") })
    }

    @Test fun stopReadyBroadcastSkipsWithSach() {
        // Kabhi LIVE nahi hua — complete bhejna galat hai.
        val api = FakeApi(lifeCycle = "ready")
        val out = driver(api).completeOnStop("b1", sleeper = {})
        assertTrue(out is BroadcastLifecycleDriver.Outcome.Skipped)
        assertFalse(api.calls.any { it.startsWith("transition") })
    }

    @Test fun autoTransitionOnlyFreshPrepared() {
        val now = 100_000_000L
        assertTrue(BroadcastTransitionPolicy.shouldAutoTransition(
            "prepared", now - 60_000L, now))
        assertFalse(BroadcastTransitionPolicy.shouldAutoTransition(
            "prepared", now - BroadcastTransitionPolicy.PREPARED_MAX_AGE_MS - 1, now))
        // Haath se key badli = invalid; complete ho chuka = nahi.
        assertFalse(BroadcastTransitionPolicy.shouldAutoTransition(
            "invalid", now - 60_000L, now))
        assertFalse(BroadcastTransitionPolicy.shouldAutoTransition(
            "completed", now - 60_000L, now))
        assertTrue(BroadcastTransitionPolicy.shouldComplete("live", true))
        assertFalse(BroadcastTransitionPolicy.shouldComplete("live", false))
        assertFalse(BroadcastTransitionPolicy.shouldComplete("completed", true))
    }

    @Test fun streamListParseNeverCarriesKey() {
        val json = """{"items":[{"id":"s1","snippet":{"title":"Jarvis"},
            "status":{"streamStatus":"active"},
            "cdn":{"ingestionInfo":{"streamName":"SECRETKEY123"}}}]}"""
        val streams = YouTubeBroadcastClient.parseStreams(json)
        assertEquals(1, streams.size)
        assertEquals("active", streams[0].status)
        assertFalse(streams[0].toString().contains("SECRETKEY123"))
        // No token par network nahi (listStreams + broadcastStatus).
        assertTrue(YouTubeBroadcastClient { null }.listStreams()
            is YouTubeBroadcastClient.Result.NoToken)
        assertTrue(YouTubeBroadcastClient { null }.broadcastStatus("b1")
            is YouTubeBroadcastClient.Result.NoToken)
    }

    @Test fun chatViewerTextToolSessionMeNahi() {
        // B1: bridge hi nahi — viewer ka tool hukm ("phone par
        // app kholo") tool-wale Live session tak ja hi nahi
        // sakta; chat jawab LLM+Swara (tool-bina) rasta hai.
        val coord = java.io.File(
            "src/main/java/com/jarvis/autonomous/live/" +
                "LiveChatCoordinator.kt").let {
            if (it.isFile) it else java.io.File(
                "app/src/main/java/com/jarvis/autonomous/live/" +
                    "LiveChatCoordinator.kt")
        }.readText()
        assertFalse(coord.contains("LiveChatGeminiBridge"))
        assertFalse(coord.contains("sendText("))
        assertTrue(coord.contains("SwaraTtsClient.speak"))
    }
}
