package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.3 Lane-2: lane switcher sach label + session bache,
 *  HUD mini-screen URL, Command chat popup target. Pure. */
class BrowserLane233Test {

    @Test fun `switch par har lane ka page bacha rehta hai`() {
        var s = BrowserLane233.State()
        s = BrowserLane233.switch(s, BrowserLane233.Lane.JARVIS,
            "https://example.com/user-page")
        assertEquals(BrowserLane233.Lane.JARVIS, s.selected)
        assertEquals("https://example.com/user-page",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.USER))
        s = BrowserLane233.switch(s, BrowserLane233.Lane.GUEST,
            "https://gemini.google.com/app/abc")
        s = BrowserLane233.switch(s, BrowserLane233.Lane.USER,
            "https://www.google.com/search?udm=50&aep=11&q=x")
        // Wapas aane par teeno lane ke page wahi — session/page
        // switch se marta nahi.
        assertEquals("https://example.com/user-page",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.USER))
        assertEquals("https://gemini.google.com/app/abc",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.JARVIS))
        assertEquals("https://www.google.com/search?udm=50&aep=11&q=x",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.GUEST))
    }

    @Test fun `khaali current url purana page nahi mitata`() {
        var s = BrowserLane233.State(
            userUrl = "https://example.com/a")
        s = BrowserLane233.switch(s, BrowserLane233.Lane.JARVIS, "")
        assertEquals("https://example.com/a",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.USER))
        s = BrowserLane233.switch(s, BrowserLane233.Lane.USER,
            "about:blank")
        assertEquals("", BrowserLane233.urlFor(
            s, BrowserLane233.Lane.JARVIS))
    }

    @Test fun `jarvis lane label login sach bolta hai connected jhooth nahi`() {
        val binaLogin = BrowserLane233.sachLabel(
            BrowserLane233.Lane.JARVIS, loggedIn = false,
            laneOpen = false, currentUrl = "")
        assertTrue(binaLogin.contains("login nahi"))
        assertFalse(binaLogin.contains("Connected"))
        val loginLaneBand = BrowserLane233.sachLabel(
            BrowserLane233.Lane.JARVIS, loggedIn = true,
            laneOpen = false, currentUrl = "")
        assertTrue(loginLaneBand.contains("login hai"))
        assertTrue(loginLaneBand.contains("abhi khuli nahi"))
        val loginLaneKhuli = BrowserLane233.sachLabel(
            BrowserLane233.Lane.JARVIS, loggedIn = true,
            laneOpen = true,
            currentUrl = "https://gemini.google.com/app")
        assertTrue(loginLaneKhuli.contains("login session"))
        assertTrue(loginLaneKhuli.contains("gemini.google.com"))
    }

    @Test fun `guest aur user label sach`() {
        val guest = BrowserLane233.sachLabel(
            BrowserLane233.Lane.GUEST, loggedIn = true,
            laneOpen = false, currentUrl = "")
        assertTrue(guest.contains("Guest"))
        assertTrue(guest.contains("bina login"))
        val user = BrowserLane233.sachLabel(
            BrowserLane233.Lane.USER, loggedIn = false,
            laneOpen = true, currentUrl = "https://example.com/x")
        assertTrue(user.contains("Tumhara browser"))
        assertTrue(user.contains("example.com"))
        val userKhaali = BrowserLane233.sachLabel(
            BrowserLane233.Lane.USER, loggedIn = false,
            laneOpen = false, currentUrl = "")
        assertTrue(userKhaali.contains("koi page nahi"))
    }

    @Test fun `provider aur mode asal lane se`() {
        assertEquals("gemini", BrowserLane233.providerFor(
            BrowserLane233.Lane.JARVIS))
        assertEquals("login", BrowserLane233.modeFor(
            BrowserLane233.Lane.JARVIS))
        assertEquals("aimode", BrowserLane233.providerFor(
            BrowserLane233.Lane.GUEST))
        assertEquals("guest", BrowserLane233.modeFor(
            BrowserLane233.Lane.GUEST))
        assertNull(BrowserLane233.providerFor(
            BrowserLane233.Lane.USER))
        assertNull(BrowserLane233.modeFor(BrowserLane233.Lane.USER))
    }

    @Test fun `mini screen url sirf asal http page`() {
        assertEquals("https://example.com/a",
            BrowserLane233.miniScreenUrl("https://example.com/a"))
        assertNull(BrowserLane233.miniScreenUrl(""))
        assertNull(BrowserLane233.miniScreenUrl("about:blank"))
        assertNull(BrowserLane233.miniScreenUrl("data:text/html,x"))
        assertNull(BrowserLane233.miniScreenUrl(null))
    }

    @Test fun `mini url se full screen lane pehchan`() {
        assertEquals("gemini" to "login",
            BrowserLane233.laneForMiniUrl(
                "https://gemini.google.com/app/abc"))
        assertEquals("chatgpt" to "login",
            BrowserLane233.laneForMiniUrl("https://chatgpt.com/c/1"))
        assertEquals("flow" to "login",
            BrowserLane233.laneForMiniUrl(
                "https://labs.google/fx/tools/flow"))
        assertEquals("aimode" to "guest",
            BrowserLane233.laneForMiniUrl(
                "https://www.google.com/search?udm=50&aep=11&q=x"))
        // Aam website: Jarvis lane nahi — null, jhootha lane nahi.
        assertNull(BrowserLane233.laneForMiniUrl(
            "https://example.com/page"))
        assertNull(BrowserLane233.laneForMiniUrl(null))
    }

    @Test fun `popup target website image file pehchan`() {
        val web = BrowserLane233.popupTarget(
            "Bhai ye raha: https://example.com/report dekho")
        assertEquals("website", web?.kind)
        assertEquals("https://example.com/report", web?.value)
        val img = BrowserLane233.popupTarget(
            "Image ban gayi https://cdn.example.com/a.png).")
        assertEquals("image", img?.kind)
        assertEquals("https://cdn.example.com/a.png", img?.value)
        val file = BrowserLane233.popupTarget(
            "File save: /storage/emulated/0/Download/report.pdf")
        assertEquals("file", file?.kind)
        assertEquals("/storage/emulated/0/Download/report.pdf",
            file?.value)
        val vid = BrowserLane233.popupTarget(
            "Video: /data/user/0/com.jarvis/files/clip.mp4 taiyaar")
        assertEquals("video", vid?.kind)
        assertNull(BrowserLane233.popupTarget(
            "Bhai kaam ho gaya, kuch dikhane ko nahi"))
    }

    // ---- 2.3.4 Lane-2: Flow/ChatGPT alag chip ----
    @Test fun `flow aur chatgpt alag chip sach target ke saath`() {
        assertEquals("Flow", BrowserLane233.chipLabel(
            BrowserLane233.Lane.FLOW))
        assertEquals("ChatGPT", BrowserLane233.chipLabel(
            BrowserLane233.Lane.CHATGPT))
        assertEquals("flow", BrowserLane233.providerFor(
            BrowserLane233.Lane.FLOW))
        assertEquals("chatgpt", BrowserLane233.providerFor(
            BrowserLane233.Lane.CHATGPT))
        assertEquals("login", BrowserLane233.modeFor(
            BrowserLane233.Lane.FLOW))
        assertEquals("login", BrowserLane233.modeFor(
            BrowserLane233.Lane.CHATGPT))
        // Target wahi jo OwnBrainPolicy.providerUrl deta hai.
        assertEquals("https://labs.google/fx/tools/flow",
            BrowserLane233.targetUrl(BrowserLane233.Lane.FLOW))
        assertEquals("https://chatgpt.com/",
            BrowserLane233.targetUrl(BrowserLane233.Lane.CHATGPT))
        assertEquals("https://gemini.google.com/app",
            BrowserLane233.targetUrl(BrowserLane233.Lane.JARVIS))
        assertNull(BrowserLane233.targetUrl(
            BrowserLane233.Lane.USER))
    }

    @Test fun `flow chatgpt label login jhooth kabhi nahi`() {
        // brainLoggedIn = 3/3 pakka saboot; false par Flow/ChatGPT
        // ka login daava nahi, sirf sach haalat + target host.
        val flow = BrowserLane233.sachLabel(
            BrowserLane233.Lane.FLOW, loggedIn = false,
            laneOpen = false, currentUrl = "")
        assertTrue(flow.contains("Flow"))
        assertTrue(flow.contains("labs.google"))
        assertTrue(flow.contains("login pakka saboot nahi"))
        assertFalse(flow.contains("Connected"))
        assertFalse(flow.contains("login session"))
        val gpt = BrowserLane233.sachLabel(
            BrowserLane233.Lane.CHATGPT, loggedIn = false,
            laneOpen = true,
            currentUrl = "https://chatgpt.com/c/1")
        assertTrue(gpt.contains("ChatGPT"))
        assertTrue(gpt.contains("chatgpt.com"))
        assertTrue(gpt.contains("login pakka saboot nahi"))
        assertFalse(gpt.contains("login session"))
        val flowLogin = BrowserLane233.sachLabel(
            BrowserLane233.Lane.FLOW, loggedIn = true,
            laneOpen = true,
            currentUrl = "https://labs.google/fx/tools/flow")
        assertTrue(flowLogin.contains("login session"))
        assertTrue(flowLogin.contains("labs.google"))
    }

    @Test fun `flow chatgpt lane ka page alag bacha rehta hai`() {
        var s = BrowserLane233.State()
        s = BrowserLane233.switch(s, BrowserLane233.Lane.FLOW,
            "https://example.com/user")
        s = BrowserLane233.switch(s, BrowserLane233.Lane.CHATGPT,
            "https://labs.google/fx/tools/flow/project/1")
        s = BrowserLane233.switch(s, BrowserLane233.Lane.USER,
            "https://chatgpt.com/c/9")
        assertEquals("https://labs.google/fx/tools/flow/project/1",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.FLOW))
        assertEquals("https://chatgpt.com/c/9",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.CHATGPT))
        assertEquals("https://example.com/user",
            BrowserLane233.urlFor(s, BrowserLane233.Lane.USER))
    }

    // ---- 2.3.4 Lane-2: popup pehla target ----
    @Test fun `popup pehla target message ke kram se khule`() {
        // Website pehle, file baad me: pehla = website (pehle
        // file hamesha jeet jata tha, galat jagah khulta tha).
        val webFirst = BrowserLane233.popupTarget(
            "Site dekho https://example.com/report aur file " +
                "/storage/emulated/0/Download/report.pdf")
        assertEquals("website", webFirst?.kind)
        assertEquals("https://example.com/report", webFirst?.value)
        val fileFirst = BrowserLane233.popupTarget(
            "File /storage/emulated/0/Download/report.pdf aur " +
                "site https://example.com/report")
        assertEquals("file", fileFirst?.kind)
        assertEquals("/storage/emulated/0/Download/report.pdf",
            fileFirst?.value)
        val imgFirst = BrowserLane233.popupTarget(
            "Image https://cdn.example.com/a.png phir video " +
                "/data/user/0/x/clip.mp4")
        assertEquals("image", imgFirst?.kind)
        // URL ke andar /storage/ wala hissa alag file nahi banta.
        val inUrl = BrowserLane233.popupTarget(
            "Dekho https://cdn.example.com/storage/pic.png")
        assertEquals("image", inUrl?.kind)
        assertEquals("https://cdn.example.com/storage/pic.png",
            inUrl?.value)
        // Markdown sajawat target me nahi ghusti.
        val md = BrowserLane233.popupTarget(
            "**https://example.com/page** dekho")
        assertEquals("https://example.com/page", md?.value)
    }

    @Test fun `popup button sirf jarvis ke asal result par`() {
        assertTrue(BrowserLane233.shouldShowPopup(
            "Jarvis", "Ye dekho https://example.com/x"))
        assertFalse(BrowserLane233.shouldShowPopup(
            "You", "Ye dekho https://example.com/x"))
        assertFalse(BrowserLane233.shouldShowPopup(
            "Jarvis", "Ho gaya bhai"))
    }
}
