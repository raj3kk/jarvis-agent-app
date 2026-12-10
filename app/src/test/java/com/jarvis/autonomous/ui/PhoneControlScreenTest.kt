package com.jarvis.autonomous.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — PhoneControlScreen (§6.1): the Phone Control tab contract.
 *
 * SPEC §8.1 names this test "(contract)": the screen itself is
 * Compose and renders on the phone, so the JVM test pins its
 * machine-readable surface — the tab-16 contract in UiContracts.
 * The screen and the contract must agree (no contract, no merge);
 * the wizard steps, self-check, seat queue and pause are all
 * reachable only through these 11 actions.
 */
class PhoneControlScreenTest {

    /** SPEC §6.1 — the 11 Phone Control actions, in contract order. */
    private val expectedActions = listOf(
        "runWizard", "runSelfCheck", "restartHelper", "stopHelper",
        "readHelperStatus", "grantWatchdog", "readSeatQueue",
        "readTriageWhitelist", "setTriageWhitelist", "pauseAll", "resumeAll"
    )

    @Test fun `tab 16 is Phone Control backed by PhoneControlScreen`() {
        val contract = UiContracts.contractFor(16)
        assertNotNull(contract)
        assertEquals("Phone Control", contract!!.tabName)
        assertEquals("ui/PhoneControlScreen.kt", contract.screenFile)
        assertTrue(UiContracts.tabIds().contains(16))
    }

    @Test fun `the contract carries exactly the eleven spec actions`() {
        val names = UiContracts.agentActions(16).map { it.name }
        assertEquals(expectedActions, names)
    }

    @Test fun `the wizard and the grant need the user`() {
        val actions = UiContracts.agentActions(16).associateBy { it.name }
        assertTrue(actions.getValue("runWizard").needsUser)
        assertTrue(actions.getValue("grantWatchdog").needsUser)
    }

    @Test fun `security-posture changes are gated`() {
        val actions = UiContracts.agentActions(16).associateBy { it.name }
        assertTrue(actions.getValue("restartHelper").gated)
        assertTrue(actions.getValue("stopHelper").gated)
        assertTrue(actions.getValue("setTriageWhitelist").gated)
        assertTrue(actions.getValue("pauseAll").gated)
        // Reads and resume are not gated.
        assertTrue(!actions.getValue("readHelperStatus").gated)
        assertTrue(!actions.getValue("readSeatQueue").gated)
        assertTrue(!actions.getValue("resumeAll").gated)
    }

    @Test fun `every action names its state source`() {
        val contract = UiContracts.contractFor(16)!!
        for (action in contract.actions) {
            assertTrue("action ${action.name} has no state source", action.stateSource.isNotBlank())
            assertTrue("action ${action.name} has no description", action.description.isNotBlank())
        }
        assertTrue(contract.stateSources.contains("PhoneControlStore"))
        assertTrue(contract.stateSources.contains("PhoneControlSelfCheck"))
        assertTrue(contract.stateSources.contains("WatchdogBootstrap"))
    }

    @Test fun `the self-check and seat queue are readable actions`() {
        val names = UiContracts.agentActions(16).map { it.name }
        assertTrue(names.contains("runSelfCheck"))
        assertTrue(names.contains("readSeatQueue"))
    }

    @Test fun `validate passes with the Phone Control contract present`() {
        assertTrue(UiContracts.validate().isEmpty())
    }
}
