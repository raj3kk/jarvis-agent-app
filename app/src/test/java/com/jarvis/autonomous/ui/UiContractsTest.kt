package com.jarvis.autonomous.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiContractsTest {

    /** The release gate: every tab 0..29 has a well-formed contract (tab 30 BrainTest 2.3.9 me AI Brain me mila). */
    @Test fun `validate passes — no contract, no merge`() {
        val violations = UiContracts.validate()
        assertTrue("UI contract violations: $violations", violations.isEmpty())
    }

    @Test fun `every tab 0 to 29 has a contract`() {
        assertEquals((0..29).toList() + 31, UiContracts.tabIds())
        for (tabId in 0..29) {
            assertNotNull("tab $tabId has no contract", UiContracts.contractFor(tabId))
        }
    }

    @Test fun `tab names match the bottom bar`() {
        assertEquals("Command", UiContracts.contractFor(0)?.tabName)
        assertEquals("Permissions", UiContracts.contractFor(1)?.tabName)
        assertEquals("AI Brain", UiContracts.contractFor(2)?.tabName)
        assertEquals("Memory & Logs", UiContracts.contractFor(3)?.tabName)
        assertEquals("Projects", UiContracts.contractFor(4)?.tabName)
        assertEquals("Browser", UiContracts.contractFor(5)?.tabName)
        assertEquals("Licence", UiContracts.contractFor(6)?.tabName)
        assertEquals("Whiteboard", UiContracts.contractFor(7)?.tabName)
        assertEquals("Terminal", UiContracts.contractFor(8)?.tabName)
        assertEquals("Trained", UiContracts.contractFor(9)?.tabName)
        assertEquals("Skills", UiContracts.contractFor(10)?.tabName)
        assertEquals("Files", UiContracts.contractFor(11)?.tabName)
        assertEquals("Calls", UiContracts.contractFor(12)?.tabName)
        assertEquals("Work", UiContracts.contractFor(13)?.tabName)
        assertEquals("Live", UiContracts.contractFor(14)?.tabName)
        assertEquals("Automation", UiContracts.contractFor(15)?.tabName)
        assertEquals("Phone Control", UiContracts.contractFor(16)?.tabName)
        assertEquals("Jarvis Home", UiContracts.contractFor(17)?.tabName)
    }

    @Test fun `jarvis home contract carries the moved command blocks`() {
        val names = UiContracts.agentActions(17).map { it.name }
        assertTrue(names.contains("readStatus"))
        assertTrue(names.contains("stopTask"))
        assertTrue(names.contains("extractDocument"))
        assertTrue(names.contains("confirmDocument"))
        assertTrue(names.contains("saveOnDeviceDoc"))
        assertTrue(names.contains("deleteOnDeviceDoc"))
        assertTrue(names.contains("openWhiteboard"))
    }

    @Test fun `browser contract carries the agent actions`() {
        val names = UiContracts.agentActions(5).map { it.name }
        assertTrue(names.contains("navigate"))
        assertTrue(names.contains("tapElement"))
        assertTrue(names.contains("listElements"))
        assertTrue(names.contains("readPage"))
    }

    @Test fun `work contract carries resume restart discard`() {
        val names = UiContracts.agentActions(13).map { it.name }
        assertTrue(names.contains("resumeTask"))
        assertTrue(names.contains("restartTask"))
        assertTrue(names.contains("discardTask"))
    }

    @Test fun `work contract carries the hidden-run actions`() {
        val names = UiContracts.agentActions(13).map { it.name }
        assertTrue(names.contains("showHiddenRun"))
        assertTrue(names.contains("stopHiddenRun"))
        assertTrue(names.contains("showRunOrigin"))
        assertTrue(names.contains("showOutbox"))
    }

    @Test fun `automation contract is retrofitted in 1_55_0`() {
        val names = UiContracts.agentActions(15).map { it.name }
        assertTrue(names.contains("listAutomations"))
        assertTrue(names.contains("createAutomation"))
        assertTrue(names.contains("listPendingPosts"))
        assertTrue(names.contains("approvePendingPost"))
    }

    @Test fun `phone control contract carries the wizard and the self-check`() {
        val names = UiContracts.agentActions(16).map { it.name }
        assertTrue(names.contains("runWizard"))
        assertTrue(names.contains("runSelfCheck"))
        assertTrue(names.contains("restartHelper"))
        assertTrue(names.contains("grantWatchdog"))
        assertTrue(names.contains("pauseAll"))
    }

    @Test fun `command contract carries the See and Ask actions`() {
        val names = UiContracts.agentActions(0).map { it.name }
        assertTrue(names.contains("takeSeeAskPhoto"))
        assertTrue(names.contains("pickSeeAskPhoto"))
        assertTrue(names.contains("askAboutPhoto"))
        // See & Ask sends nothing and deletes nothing — none of
        // its actions is gated (the photo leaves the phone only
        // to the user's own BYOK endpoint, stated in the notes).
        val ask = UiContracts.agentActions(0).first { it.name == "askAboutPhoto" }
        assertTrue(!ask.gated)
        assertTrue(UiContracts.contractFor(0)!!.notes.contains("BYOK"))
        // 1.75.0 (VOICE_FIX C6/T9): Command has no persona;
        // Jarvis Home carries persona + root-cause cards.
        assertFalse(
            UiContracts.contractFor(0)!!.actions.any { it.name == "view3dCharacter" }
        )
        assertTrue(
            UiContracts.contractFor(17)!!.actions.any { it.name == "view3dCharacter" }
        )
        assertTrue(
            UiContracts.contractFor(17)!!.actions.any { it.name == "readBounceReport" }
        )
    }

    @Test fun `dangerous actions are gated`() {
        val callDial = UiContracts.agentActions(12).first { it.name == "dial" }
        assertTrue(callDial.gated)
        val goLive = UiContracts.agentActions(14).first { it.name == "goLive" }
        assertTrue(goLive.gated)
        val discard = UiContracts.agentActions(13).first { it.name == "discardTask" }
        assertTrue(discard.gated)
    }

    @Test fun `live contract is present even though the tab merges later`() {
        val live = UiContracts.contractFor(14)
        assertNotNull(live)
        assertTrue(live!!.actions.any { it.name == "goLive" })
        assertTrue(live.actions.any { it.name == "setStreamKey" })
    }

    @Test fun `every contract has at least one action and one state source`() {
        for (contract in UiContracts.ALL) {
            assertTrue("tab ${contract.tabId} has no actions", contract.actions.isNotEmpty())
            assertTrue("tab ${contract.tabId} has no state sources", contract.stateSources.isNotEmpty())
        }
    }

    // 1.67.0-PRO (vc 132) — S4/S1.2: the Permissions tab carries
    // the Vivo keep-alive checklist (four manual ticks, the
    // user's word) and the watchdog grant wizard + status.
    @Test fun `permissions contract carries the checklist and watchdog actions`() {
        val permissions = UiContracts.contractFor(1)
        assertNotNull(permissions)
        val names = permissions!!.actions.map { it.name }
        for (expected in listOf(
            "confirmAutostartDone", "confirmRecentsLockDone",
            "confirmNoCleanerDone", "confirmNoPowerSavingDone",
            "openAppDetailsForChecklist", "showForceStopRule",
            "runWatchdogGrant", "showWatchdogStatus", "toggleWatchdog"
        )) {
            assertTrue("tab 1 is missing action $expected", names.contains(expected))
        }
        assertTrue(permissions.stateSources.contains("JarvisPreferences"))
        val grant = permissions.actions.first { it.name == "runWatchdogGrant" }
        assertTrue(grant.needsUser)
        val toggle = permissions.actions.first { it.name == "toggleWatchdog" }
        assertTrue(toggle.gated)
    }
}
