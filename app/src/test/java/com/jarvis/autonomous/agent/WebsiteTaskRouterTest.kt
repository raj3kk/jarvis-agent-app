package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.12-PRO (A2) — WebsiteTaskRouter tests.
 * Pure JVM tests: the router has zero Android imports.
 *
 * The PDF turns (2026-12-08) must route to the browser agent; a website
 * BUILD, a bare open, and a pure search must NOT (they belong to the
 * loop/planner's own paths).
 */
class WebsiteTaskRouterTest {

    @Test
    fun pdfLoginSetupTurnsAreWebsiteTasks() {
        assertTrue(WebsiteTaskRouter.isWebsiteTask("flow99 p setup kro login kr k"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("tum kr sahi apne browser se kro"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("us website p ja k login kro to pura setup v kr dena"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("flow99 setup kro pura"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("tum Kro nhi to chrome kholo waha se setup Kro"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("CMS scholarship ka form bharo"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("flow99 p login kro"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("is site pe login karo"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("ye form bharo"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("gmail me sign in karo"))
        assertTrue(WebsiteTaskRouter.isWebsiteTask("naya account banao flow99 pe"))
    }

    @Test
    fun buildsSearchesAndBareOpensAreNotWebsiteTasks() {
        // A website BUILD is CREATE_PROJECT work, not browser work.
        assertFalse(WebsiteTaskRouter.isWebsiteTask("website banao"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask("ek website banao mere liye"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask("site banao"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask("app banao"))
        // A bare open / search has no login/setup/form action.
        assertFalse(WebsiteTaskRouter.isWebsiteTask("flow99.in kholo"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask("chrome kholo"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask("flow99 search kro ushke bare m batao"))
        // "flow99 ka setup" has no verb, so the CLASSIFIER keeps it
        // TALK and the router is never consulted — the router itself
        // only answers "is this a website task, given a work turn".
        assertFalse(WebsiteTaskRouter.isWebsiteTask("flow99 kya hai"))
        // Pure chat is not a task.
        assertFalse(WebsiteTaskRouter.isWebsiteTask("aur bhai kya haal hai?"))
        assertFalse(WebsiteTaskRouter.isWebsiteTask(""))
    }

    @Test
    fun extractStartUrlFindsExplicitUrls() {
        assertEquals("https://flow99.in/login", WebsiteTaskRouter.extractStartUrl("https://flow99.in/login pe login karo"))
        assertEquals("https://flow99.in", WebsiteTaskRouter.extractStartUrl("flow99.in pe setup kro"))
        assertEquals("https://www.example.com/form", WebsiteTaskRouter.extractStartUrl("www.example.com/form bharo"))
        // No URL named — the agent starts from a search for the goal.
        assertEquals("", WebsiteTaskRouter.extractStartUrl("flow99 p setup kro login kr k"))
        assertEquals("", WebsiteTaskRouter.extractStartUrl("ye form bharo"))
        assertEquals("", WebsiteTaskRouter.extractStartUrl(""))
    }
}
