package com.jarvis.autonomous.skills.commonservices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Common slice4 (1.99.0): exam result / job / nearby. */
class ResultsJobsNearby1990Test {

    @Test fun classifyResultBoardClassYear() {
        val c = CommonServicePolicy.classify("Bihar Board 10th ka result 2026 kab aayega")
        assertEquals("exam-result", c.patternId)
        assertEquals("Bihar Board (BSEB)", c.entities.slice4?.board)
        assertEquals("Class 10", c.entities.slice4?.examClass)
        assertEquals("2026", c.entities.slice4?.year)
        assertNull(c.missingQuestion)
    }

    @Test fun resultMissingBoardAsksNoRollNumber() {
        val c = CommonServicePolicy.classify("mera result check karo")
        assertEquals("exam-result", c.patternId)
        assertNotNull(c.missingQuestion)
        assertTrue(c.missingQuestion!!.contains("Roll number mujhe mat do"))
    }

    @Test fun resultQueryNeverCarriesIdentifier() {
        val c = CommonServicePolicy.classify(
            "CBSE 12th result roll number 12345678 dob 01/01/2008"
        )
        val q = CommonServicePolicy.searchQuery("exam-result", c.entities)
        assertNotNull(q)
        assertFalse(q!!.contains("12345678"))
        assertFalse(q.contains("2008"))
        assertTrue(q.contains("gov.in"))
    }

    @Test fun classifyJobSarkariQualification() {
        val c = CommonServicePolicy.classify("12th pass ke liye sarkari naukri batao")
        assertEquals("job-search", c.patternId)
        assertEquals("12th pass", c.entities.slice4?.qualification)
        assertTrue(c.entities.slice4!!.sarkari)
        val lines = ResultsJobsNearby1990.prepareCardLines(c.entities.slice4!!)
            .joinToString("\n")
        assertTrue(lines.contains("dhokha"))
        assertTrue(lines.contains("official notification"))
        assertTrue(lines.contains("vaada main kabhi nahi"))
    }

    @Test fun classifyNearbyCategoryCity() {
        val c = CommonServicePolicy.classify("Purnea me paas me hospital batao")
        assertEquals("nearby-places", c.patternId)
        assertEquals("Hospital", c.entities.slice4?.category)
        assertEquals("Purnea", c.entities.slice4?.city)
        val q = CommonServicePolicy.searchQuery("nearby-places", c.entities)
        assertTrue(q!!.contains("Hospital"))
        assertTrue(q.contains("Purnea"))
    }

    @Test fun nearbyMissingCityAsksNoExactLocation() {
        val c = CommonServicePolicy.classify("paas me ATM batao")
        assertEquals("nearby-places", c.patternId)
        assertNotNull(c.missingQuestion)
        assertTrue(c.missingQuestion!!.contains("exact location"))
    }

    @Test fun slice4NeverStealsBookingBillShoppingCricket() {
        assertEquals("train-booking", CommonServicePolicy.classify(
            "Patna se Delhi train ticket book karo 20/12/2026").patternId)
        assertEquals("bill-recharge", CommonServicePolicy.classify(
            "mobile recharge karna hai").patternId)
        assertEquals("shopping-compare", CommonServicePolicy.classify(
            "amazon par phone kharidna hai 15000 ke andar").patternId)
        assertEquals("cricket-score", CommonServicePolicy.classify(
            "cricket match ka score batao").patternId)
        assertEquals("hotel-booking", CommonServicePolicy.classify(
            "Patna me hotel book karo 20/12/2026").patternId)
    }

    @Test fun officialHostAndGateHonesty() {
        assertTrue(ResultsJobsNearby1990.isOfficialHost("results.biharboardonline.gov.in"))
        assertTrue(ResultsJobsNearby1990.isOfficialHost("www.cbse.nic.in"))
        assertFalse(ResultsJobsNearby1990.isOfficialHost("biharboard-result.com"))
        val lines = ResultsJobsNearby1990.prepareCardLines(
            ResultsJobsNearby1990.Entities(
                ResultsJobsNearby1990.Kind.EXAM_RESULT, board = "CBSE"
            )
        ).joinToString("\n")
        assertTrue(lines.contains("captcha"))
        assertTrue(lines.contains("dhokha"))
        assertFalse(lines.contains("pass ho gaya"))
    }
}
