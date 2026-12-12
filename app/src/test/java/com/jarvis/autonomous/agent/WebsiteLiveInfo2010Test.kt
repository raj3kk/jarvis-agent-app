package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.WebsitePlan2010
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.1: website plan-first workflow + live-info about-request. */
class WebsiteLiveInfo2010Test {

    @Test fun chaiStorePlanFirst() {
        val goal = "abhi ek website banao chai store ka"
        assertTrue(WebsitePlan2010.isWebsiteBuildRequest(goal))
        assertFalse(WebsitePlan2010.planAlreadyApproved(goal))
        val plan = WebsitePlan2010.planText(goal)
        assertTrue(plan.contains("menu.html"))
        assertTrue(plan.contains("contact.html"))
        assertTrue(plan.contains("Backend"))
        assertTrue(plan.contains("Store ka naam"))
        assertTrue(plan.contains("Menu me kya-kya"))
        assertTrue(plan.contains("seedha banao"))
        assertTrue(WebsitePlan2010.planAlreadyApproved("seedha banao chai store website"))
    }

    @Test fun buildGoalCarriesAnswerAndPages() {
        val goal = WebsitePlan2010.buildGoal(
            "chai store website banao",
            "Naam: Raj Chai. Menu: masala chai 20, adrak chai 30. Order WhatsApp se."
        )
        assertTrue(goal.contains("Raj Chai"))
        assertTrue(goal.contains("menu.html"))
        assertTrue(goal.contains("backend/server.js"))
        assertTrue(goal.contains("cart"))
    }

    @Test fun aboutRequestIsLiveInfo() {
        assertTrue(LiveInfo2010.isAboutRequest("flow99 ke baare me batao"))
        assertTrue(LiveInfo2010.isAboutRequest("iske baare me jaankari nikalo"))
        assertTrue(LiveInfo2010.isAboutRequest("flow99 ki deep research karo"))
        assertFalse(LiveInfo2010.isAboutRequest("chai store website banao"))
        assertFalse(LiveInfo2010.isAboutRequest("flow99 p login karo"))
        assertTrue(AiModeSessionPolicy.needsLiveInfo("flow99 ke baare me batao"))
    }

    @Test fun filterDropsJunkAndDupes() {
        val raw = """
            Accept all cookies to continue browsing this website now
            Flow99 is a WhatsApp automation platform for businesses in India.
            Flow99 is a WhatsApp automation platform for businesses in India.
            Sign in to your account to see more details here please
            Pricing starts at 499 rupees per month for the starter plan.
        """.trimIndent()
        val lines = LiveInfo2010.filterLines(raw)
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("WhatsApp automation"))
    }
}
