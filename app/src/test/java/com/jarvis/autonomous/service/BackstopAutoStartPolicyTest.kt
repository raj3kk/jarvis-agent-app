package com.jarvis.autonomous.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.3 (A-F1) — BackstopAutoStartPolicy tests. Pure JVM: the
 * policy is a pure function, no I/O of any kind.
 *
 * The hard rule under test: the backstop starts the service ONLY
 * when it is down AND the network is available AND the user left
 * auto-start on. Every other combination is a no-op — in
 * particular, a running service is never re-started and a missing
 * network never triggers a start.
 */
class BackstopAutoStartPolicyTest {

    @Test
    fun startsWhenDownNetworkUpAutoStartOn() {
        assertTrue(
            BackstopAutoStartPolicy.shouldStart(
                serviceRunning = false, networkAvailable = true, autoStartOn = true
            )
        )
    }

    @Test
    fun neverRestartsRunningService() {
        assertFalse(
            BackstopAutoStartPolicy.shouldStart(
                serviceRunning = true, networkAvailable = true, autoStartOn = true
            )
        )
    }

    @Test
    fun neverStartsWithoutNetwork() {
        assertFalse(
            BackstopAutoStartPolicy.shouldStart(
                serviceRunning = false, networkAvailable = false, autoStartOn = true
            )
        )
    }

    @Test
    fun neverStartsWhenAutoStartOff() {
        assertFalse(
            BackstopAutoStartPolicy.shouldStart(
                serviceRunning = false, networkAvailable = true, autoStartOn = false
            )
        )
    }

    @Test
    fun allOffIsNoOp() {
        assertFalse(
            BackstopAutoStartPolicy.shouldStart(
                serviceRunning = true, networkAvailable = false, autoStartOn = false
            )
        )
    }
}
