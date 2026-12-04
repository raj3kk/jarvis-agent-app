package com.jarvis.autonomous.service

/**
 * 1.28.3 (A-F1): the backstop auto-start decision as a pure
 * function, so the gating logic is unit-tested without Android
 * (BackstopAutoStartPolicyTest). The worker answers the three
 * inputs (service running? network up? auto-start pref on?) and
 * this decides. Start only when the service is down AND the
 * network is available AND the user left auto-start on — every
 * other combination is a no-op.
 */
internal object BackstopAutoStartPolicy {
    fun shouldStart(serviceRunning: Boolean, networkAvailable: Boolean, autoStartOn: Boolean): Boolean =
        !serviceRunning && networkAvailable && autoStartOn
}
