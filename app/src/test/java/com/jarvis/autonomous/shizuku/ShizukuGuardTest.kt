package com.jarvis.autonomous.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test
import com.jarvis.autonomous.shizuku.ShizukuGuard.GuardDecision
import com.jarvis.autonomous.shizuku.ShizukuGuard.GuardInputs

/**
 * 1.28.0 (Batch 8) — unit tests for the PURE guard decision logic
 * ([ShizukuGuard.decide]): the two-tick rule, the anti-fight rule,
 * the 1/hour rate cap, and the §3.4 service-restart stop. No phone,
 * no Shizuku, no Android API — every input is a plain value.
 */
class ShizukuGuardTest {

    private val now = 1_800_000_000_000L
    private val hour = ShizukuGuard.REAPPLY_MIN_INTERVAL_MS
    private val day = ShizukuGuard.PAUSE_MS

    private fun inputs(
        settingOn: Boolean = true,
        serviceRunning: Boolean = true,
        guardEnabled: Boolean = true,
        nowMs: Long = now,
        firstSeenOffMs: Long = 0L,
        lastReapplyMs: Long = 0L,
        pausedUntilMs: Long = 0L,
        serviceRestartAtMs: Long = 0L,
        grantHeld: Boolean = false,
        attemptCountThisEpisode: Int = 0
    ) = GuardInputs(
        settingOn, serviceRunning, guardEnabled, nowMs,
        firstSeenOffMs, lastReapplyMs, pausedUntilMs, serviceRestartAtMs,
        grantHeld, attemptCountThisEpisode
    )

    @Test
    fun okStateDoesNothing() {
        assertEquals(GuardDecision.NoAction, ShizukuGuard.decide(inputs()))
    }

    @Test
    fun okStateClearsStaleFirstSeen() {
        // Setting came back on its own (user re-enabled it by hand):
        // the recorded first-seen time is cleared, nothing re-applied.
        assertEquals(
            GuardDecision.ClearFirstSeen,
            ShizukuGuard.decide(inputs(firstSeenOffMs = now - 30 * 60_000L))
        )
    }

    @Test
    fun guardOffMeansNoActionEvenWhenSettingOff() {
        assertEquals(
            GuardDecision.NoAction,
            ShizukuGuard.decide(inputs(settingOn = false, guardEnabled = false))
        )
        assertEquals(
            GuardDecision.NoAction,
            ShizukuGuard.decide(
                inputs(settingOn = false, guardEnabled = false, firstSeenOffMs = now - hour)
            )
        )
    }

    @Test
    fun pausedMeansNoActionEvenWhenSettingOff() {
        assertEquals(
            GuardDecision.NoAction,
            ShizukuGuard.decide(
                inputs(settingOn = false, pausedUntilMs = now + hour, firstSeenOffMs = now - hour)
            )
        )
    }

    @Test
    fun twoTickRuleFirstSightOnlyRecords() {
        assertEquals(
            GuardDecision.RecordFirstSeen(now),
            ShizukuGuard.decide(inputs(settingOn = false))
        )
    }

    @Test
    fun twoTickRuleSecondTickReapplies() {
        // OFF for 15+ min (first seen one tick ago), never re-applied.
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(
                inputs(settingOn = false, firstSeenOffMs = now - 15 * 60_000L)
            )
        )
    }

    @Test
    fun rateCapBlocksReapplyWithinOneHour() {
        assertEquals(
            GuardDecision.NoAction,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 45 * 60_000L,
                    lastReapplyMs = now - 30 * 60_000L
                )
            )
        )
    }

    @Test
    fun rateCapExpiresAfterOneHour() {
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 2 * hour,
                    lastReapplyMs = now - 2 * hour
                )
            )
        )
    }

    @Test
    fun antiFightPausesInsteadOfReapplying() {
        // Guard re-applied 2 h ago; the user turned it off again and
        // the OFF was first seen 30 min ago (after the re-apply).
        assertEquals(
            GuardDecision.Pause(now + day),
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 30 * 60_000L,
                    lastReapplyMs = now - 2 * hour
                )
            )
        )
    }

    @Test
    fun antiFightWindowExpiresAfter24Hours() {
        // Same shape, but the re-apply was 25 h ago — the user is
        // not fighting a fresh re-apply, so the guard may re-apply.
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 30 * 60_000L,
                    lastReapplyMs = now - 25 * hour
                )
            )
        )
    }

    @Test
    fun antiFightDoesNotFireWhenOffPredatesReapply() {
        // OFF was first seen BEFORE the last re-apply (stale record
        // from an older episode): not a fight, re-apply is allowed.
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 3 * hour,
                    lastReapplyMs = now - 2 * hour
                )
            )
        )
    }

    @Test
    fun serviceAbsentFirstSightOnlyRecords() {
        assertEquals(
            GuardDecision.RecordFirstSeen(now),
            ShizukuGuard.decide(inputs(serviceRunning = false))
        )
    }

    @Test
    fun serviceAbsentSecondTickReappliesSetting() {
        assertEquals(
            GuardDecision.ReapplyServiceRestart,
            ShizukuGuard.decide(
                inputs(serviceRunning = false, firstSeenOffMs = now - 15 * 60_000L)
            )
        )
    }

    @Test
    fun serviceAbsentStopsRetryingAfterOneRestartReapply() {
        // A §3.4 restart re-apply already happened in THIS episode
        // (serviceRestartAt >= firstSeenOff) and the service is
        // still absent — the guard stops, no infinite loop.
        assertEquals(
            GuardDecision.ServiceAbsentUnrecoverable,
            ShizukuGuard.decide(
                inputs(
                    serviceRunning = false,
                    firstSeenOffMs = now - 2 * hour,
                    lastReapplyMs = now - hour,
                    serviceRestartAtMs = now - hour
                )
            )
        )
    }

    @Test
    fun serviceAbsentNewEpisodeMayReapplyAgain() {
        // The old restart re-apply predates this absence (a new
        // episode): the guard may try once more.
        assertEquals(
            GuardDecision.ReapplyServiceRestart,
            ShizukuGuard.decide(
                inputs(
                    serviceRunning = false,
                    firstSeenOffMs = now - 15 * 60_000L,
                    lastReapplyMs = now - 2 * day,
                    serviceRestartAtMs = now - 2 * day
                )
            )
        )
    }

    // 1.67.0-PRO (vc 132) — S1.5/S1.6: grantHeld selects the
    // executor in the worker, never the decision; the 5-attempt
    // cap ends the episode with EpisodeExhausted.
    @Test
    fun grantHeldDoesNotChangeTheDecision() {
        val base = inputs(settingOn = false, firstSeenOffMs = now - 15 * 60_000L)
        val held = base.copy(grantHeld = true)
        assertEquals(ShizukuGuard.decide(base), ShizukuGuard.decide(held))
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(inputs(settingOn = false, firstSeenOffMs = now - 15 * 60_000L, grantHeld = true))
        )
    }

    @Test
    fun fiveAttemptsExhaustTheEpisodeOnTheOffBranch() {
        // firstSeenOffMs predates the last re-apply: the OFF sight
        // is older than the last write, so the anti-fight rule
        // (OFF first seen AFTER a re-apply) does not fire — the
        // episode cap is what stops the 6th attempt.
        assertEquals(
            GuardDecision.EpisodeExhausted,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 3 * hour,
                    lastReapplyMs = now - 2 * hour,
                    attemptCountThisEpisode = 5
                )
            )
        )
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(
                inputs(
                    settingOn = false,
                    firstSeenOffMs = now - 3 * hour,
                    lastReapplyMs = now - 2 * hour,
                    attemptCountThisEpisode = 4
                )
            )
        )
    }

    @Test
    fun fiveAttemptsExhaustTheEpisodeOnTheServiceAbsentBranch() {
        assertEquals(
            GuardDecision.EpisodeExhausted,
            ShizukuGuard.decide(
                inputs(
                    settingOn = true,
                    serviceRunning = false,
                    firstSeenOffMs = now - 15 * 60_000L,
                    lastReapplyMs = now - 2 * hour,
                    attemptCountThisEpisode = 5
                )
            )
        )
    }

    @Test
    fun clearFirstSeenStillWinsWhenAttemptsAreExhausted() {
        // The worker resets the attempt count on ClearFirstSeen,
        // so a fresh OFF sight starts a fresh episode.
        assertEquals(
            GuardDecision.ClearFirstSeen,
            ShizukuGuard.decide(
                inputs(
                    settingOn = true,
                    firstSeenOffMs = now - 15 * 60_000L,
                    attemptCountThisEpisode = 5
                )
            )
        )
    }

    @Test
    fun grantHeldDoesNotChangeTheDecisionOnlyTheTransport() {
        // 1.65.0: the grantHeld input names the re-apply
        // transport (app-side WatchdogReapply when held, Shizuku
        // shell when not) — the DECISION itself is identical
        // either way, so the two-tick / anti-fight / rate-cap
        // rules never depend on which transport re-applies.
        val off = inputs(settingOn = false, firstSeenOffMs = now - 15 * 60_000L)
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(off)
        )
        assertEquals(
            GuardDecision.ReapplyAccessibility,
            ShizukuGuard.decide(off.copy(grantHeld = true))
        )
        // The anti-fight pause fires with the grant held too.
        val fight = inputs(
            settingOn = false,
            firstSeenOffMs = now - 30 * 60_000L,
            lastReapplyMs = now - 2 * hour,
            grantHeld = true
        )
        assertEquals(GuardDecision.Pause(now + day), ShizukuGuard.decide(fight))
    }
}
