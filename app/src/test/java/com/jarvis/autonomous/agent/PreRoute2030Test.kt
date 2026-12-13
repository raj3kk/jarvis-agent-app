package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.3 jad-fix: user shabdon se seedha action (LLM decision par
 * nirbharta kam). Har route utterance -> action saboot hai, sirf
 * classifier nahi. Chat-mention hijack nahi hona chahiye.
 */
class PreRoute2030Test {

    private fun route(text: String) = PreRoute2030.decide(text).route

    @Test fun trainEnquirySeedhaCommonService() {
        assertEquals(PreRoute2030.Route.COMMON_SERVICE,
            route("Purnea se Patna ka train dekho, kal kitne baje hai"))
        assertEquals("train-enquiry",
            PreRoute2030.decide("Purnea se Patna train batao").patternId)
    }

    @Test fun trainBookingSeedha() {
        assertEquals(PreRoute2030.Route.COMMON_SERVICE,
            route("Patna se Delhi train ticket book karo kal"))
    }

    @Test fun pnrSeedha() {
        assertEquals(PreRoute2030.Route.COMMON_SERVICE,
            route("PNR 1234567890 ka status batao"))
    }

    @Test fun hotelBusFlightBookingSeedha() {
        assertEquals(PreRoute2030.Route.COMMON_SERVICE,
            route("Patna me hotel book karo kal ke liye"))
        assertEquals(PreRoute2030.Route.COMMON_SERVICE,
            route("bus ticket book karo Purnea se Patna"))
    }

    @Test fun mausamSeedhaWeatherCityKeSaath() {
        val d = PreRoute2030.decide("Purnea me mausam kaisa hai aaj")
        assertEquals(PreRoute2030.Route.WEATHER, d.route)
        assertEquals("Purnea", d.city)
        assertEquals(PreRoute2030.Route.WEATHER, route("aaj mausam kaisa hai"))
    }

    @Test fun cafeScholarshipSeedha() {
        val d = PreRoute2030.decide("mera scholarship form bharna hai")
        assertEquals(PreRoute2030.Route.CAFE, d.route)
        assertTrue(d.cafeServiceId.contains("scholarship") ||
            d.cafeServiceId.contains("pms"))
    }

    @Test fun cafeCertificateSeedha() {
        val d = PreRoute2030.decide("jaati praman patra banana hai mere liye")
        assertEquals(PreRoute2030.Route.CAFE, d.route)
        assertTrue(d.cafeServiceId.isNotBlank())
    }

    @Test fun cafeServicesListSeedha() {
        val d = PreRoute2030.decide("cafe me kya kya service hai list dikhao")
        assertEquals(PreRoute2030.Route.CAFE, d.route)
        assertEquals("services", d.cafeOp)
    }

    @Test fun videoSeedhaBinaYoutubeShabdKe() {
        val d = PreRoute2030.decide("comedy video chalao")
        assertEquals(PreRoute2030.Route.VIDEO, d.route)
        assertTrue(d.query.contains("comedy"))
        assertEquals(PreRoute2030.Route.VIDEO, route("youtube par lofi gaana bajao"))
    }

    @Test fun scrapeSeedhaUrlKeSaath() {
        assertEquals(PreRoute2030.Route.SCRAPE,
            route("https://example.com se data nikalo"))
    }

    @Test fun captionLaganaSeedha() {
        assertEquals(PreRoute2030.Route.CAPTION_ATTACH,
            route("meri video par caption lagao"))
    }

    @Test fun chatMentionHijackNahi() {
        assertEquals(PreRoute2030.Route.NONE,
            route("train me safar karna mujhe bahut pasand hai"))
        assertEquals(PreRoute2030.Route.NONE,
            route("kal mausam acha tha, hum ghumne gaye the"))
        assertEquals(PreRoute2030.Route.NONE, route("tum kaise ho bhai"))
    }

    @Test fun negationParRouteNahi() {
        assertEquals(PreRoute2030.Route.NONE,
            route("train ticket mat book karo"))
        assertEquals(PreRoute2030.Route.NONE,
            route("video mat chalao abhi"))
    }

    @Test fun multiStepKaamTeamAuto() {
        assertEquals(PreRoute2030.Route.TEAM_AUTO,
            route("pehle mausam ki jaankari pata karo aur phir caption likho reel ke liye"))
        assertEquals(PreRoute2030.Route.TEAM_AUTO,
            route("compare karo Samsung phone vs iPhone, dono ki price dekho"))
    }

    @Test fun singleKaamTeamNahi() {
        assertNotEquals(PreRoute2030.Route.TEAM_AUTO,
            route("Purnea me mausam kaisa hai"))
        assertNotEquals(PreRoute2030.Route.TEAM_AUTO,
            route("caption likho meri reel ke liye"))
    }

    @Test fun llmFailParChupNahiSaafJawab() {
        for (text in listOf(
            "Purnea se Patna train batao", "mausam kaisa hai",
            "scholarship form bharna hai", "comedy video chalao",
            "kuch ajeeb sa kaam karo"
        )) {
            val line = PreRoute2030.fallbackLine(text)
            assertTrue("fallback khaali: $text", line.length > 20)
            assertTrue("fallback: $text -> $line",
                line.lowercase().contains("bhai") ||
                    line.lowercase().contains("dobara"))
        }
    }

    @Test fun appSectionsSawalUiContractsSe() {
        assertTrue(PreRoute2030.isAppSectionsQuestion(
            "jarvis app me kya kya hai sections batao"))
        assertTrue(!PreRoute2030.isAppSectionsQuestion("mausam batao"))
    }
}
