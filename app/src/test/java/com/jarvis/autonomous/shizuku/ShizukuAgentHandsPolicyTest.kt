package com.jarvis.autonomous.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuAgentHandsPolicyTest {

    // -- command builders --------------------------------------------------
    @Test fun `dump command goes to stdout`() {
        assertEquals("uiautomator dump /dev/stdout", ShizukuAgentHandsPolicy.dumpCommand())
    }

    @Test fun `tap command`() {
        assertEquals("input tap 540 1200", ShizukuAgentHandsPolicy.tapCommand(540, 1200))
    }

    @Test fun `swipe command with duration`() {
        assertEquals("input swipe 540 1680 540 720 300", ShizukuAgentHandsPolicy.swipeCommand(540, 1680, 540, 720))
    }

    @Test fun `keyevent command`() {
        assertEquals("input keyevent 4", ShizukuAgentHandsPolicy.keyEventCommand(4))
    }

    @Test fun `screencap command uses the fixed path`() {
        assertEquals(
            "screencap -p /data/local/tmp/jarvis-cap.png",
            ShizukuAgentHandsPolicy.screencapCommand()
        )
    }

    @Test fun `remove file command`() {
        assertEquals("rm -f /data/local/tmp/jarvis-cap.png", ShizukuAgentHandsPolicy.removeFileCommand("/data/local/tmp/jarvis-cap.png"))
    }

    // -- input text escaping ------------------------------------------------
    @Test fun `type command encodes spaces as percent-s`() {
        assertEquals("input text 'hello%sjarvis'", ShizukuAgentHandsPolicy.typeCommand("hello jarvis"))
    }

    @Test fun `type command single-quotes the arg so shell metachars are literal`() {
        // $ ; ` | must not reach the shell as operators.
        val cmd = ShizukuAgentHandsPolicy.typeCommand("a\$b;c`d|e")
        assertTrue(cmd.startsWith("input text '"))
        assertTrue(cmd.endsWith("'"))
        assertTrue(cmd.contains("a\$b;c`d|e"))
    }

    @Test fun `type command escapes an embedded single quote`() {
        val cmd = ShizukuAgentHandsPolicy.typeCommand("it's")
        assertEquals("input text 'it'\\''s'", cmd)
    }

    @Test fun `type lines splits on newlines`() {
        assertEquals(listOf("one", "two", "three"), ShizukuAgentHandsPolicy.typeLines("one\ntwo\nthree"))
        assertEquals(listOf("one"), ShizukuAgentHandsPolicy.typeLines("one"))
    }

    // -- nav / media maps -----------------------------------------------------
    @Test fun `nav keyevents cover back home recents only`() {
        assertEquals(4, ShizukuAgentHandsPolicy.navKeyEvent("BACK"))
        assertEquals(3, ShizukuAgentHandsPolicy.navKeyEvent("HOME"))
        assertEquals(187, ShizukuAgentHandsPolicy.navKeyEvent("RECENTS"))
        assertNull(ShizukuAgentHandsPolicy.navKeyEvent("NOTIFICATIONS"))
        assertNull(ShizukuAgentHandsPolicy.navKeyEvent("QUICK_SETTINGS"))
        assertNull(ShizukuAgentHandsPolicy.navKeyEvent("LOCK_SCREEN"))
        assertNull(ShizukuAgentHandsPolicy.navKeyEvent("SCREENSHOT"))
        assertNull(ShizukuAgentHandsPolicy.navKeyEvent("BOGUS"))
    }

    @Test fun `media keyevents mirror the accessibility service`() {
        assertEquals(87, ShizukuAgentHandsPolicy.mediaKeyEvent("NEXT"))
        assertEquals(88, ShizukuAgentHandsPolicy.mediaKeyEvent("PREVIOUS"))
        assertEquals(88, ShizukuAgentHandsPolicy.mediaKeyEvent("PREV"))
        assertEquals(127, ShizukuAgentHandsPolicy.mediaKeyEvent("PAUSE"))
        assertEquals(126, ShizukuAgentHandsPolicy.mediaKeyEvent("PLAY"))
        assertEquals(85, ShizukuAgentHandsPolicy.mediaKeyEvent("PLAY_PAUSE"))
        assertEquals(85, ShizukuAgentHandsPolicy.mediaKeyEvent("BOGUS"))
    }

    @Test fun `scroll swipe fractions`() {
        val up = ShizukuAgentHandsPolicy.scrollSwipeFractions("UP")
        assertEquals(0.5f, up[0]); assertEquals(0.7f, up[1]); assertEquals(0.5f, up[2]); assertEquals(0.3f, up[3])
        val down = ShizukuAgentHandsPolicy.scrollSwipeFractions("DOWN")
        assertEquals(0.3f, down[1]); assertEquals(0.7f, down[3])
    }

    @Test fun `parse wm size`() {
        assertEquals(1080 to 2400, ShizukuAgentHandsPolicy.parseWmSize("Physical size: 1080x2400\n"))
        assertNull(ShizukuAgentHandsPolicy.parseWmSize("garbage"))
        assertNull(ShizukuAgentHandsPolicy.parseWmSize("Physical size: 0x0"))
    }

    // -- gate ------------------------------------------------------------------
    @Test fun `gate needs both legs`() {
        assertTrue(ShizukuAgentHandsPolicy.isEnabled(userAllowed = true, shizukuReady = true))
        assertFalse(ShizukuAgentHandsPolicy.isEnabled(userAllowed = false, shizukuReady = true))
        assertFalse(ShizukuAgentHandsPolicy.isEnabled(userAllowed = true, shizukuReady = false))
        assertFalse(ShizukuAgentHandsPolicy.isEnabled(userAllowed = false, shizukuReady = false))
    }

    // -- bounds -----------------------------------------------------------------
    @Test fun `parse bounds`() {
        val b = ShizukuAgentHandsPolicy.parseBounds("[0,100][1080,200]")
        assertNotNull(b)
        assertEquals(0, b!!.left); assertEquals(100, b.top)
        assertEquals(1080, b.right); assertEquals(200, b.bottom)
        assertEquals(540, b.centerX); assertEquals(150, b.centerY)
        assertEquals(1080, b.width); assertEquals(100, b.height)
        assertTrue(b.contains(540, 150))
        assertFalse(b.contains(540, 500))
    }

    @Test fun `parse bounds rejects garbage`() {
        assertNull(ShizukuAgentHandsPolicy.parseBounds(""))
        assertNull(ShizukuAgentHandsPolicy.parseBounds("not bounds"))
        assertNull(ShizukuAgentHandsPolicy.parseBounds("[0,0]"))
    }

    // -- dump parsing -------------------------------------------------------------
    private val sampleDump = """
        <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
        <hierarchy rotation="0">
          <node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="com.example" content-desc="" clickable="false" enabled="true" scrollable="false" focused="false" bounds="[0,0][1080,2400]">
            <node index="1" text="Login &amp; Go" resource-id="com.example:id/login" class="android.widget.Button" package="com.example" content-desc="" clickable="true" enabled="true" scrollable="false" focused="false" bounds="[100,500][980,600]" />
            <node index="2" text="" resource-id="com.example:id/search" class="android.widget.EditText" package="com.example" content-desc="Search here" clickable="true" enabled="true" scrollable="false" focused="false" bounds="[100,200][980,300]" />
          </node>
        </hierarchy>
    """.trimIndent()

    @Test fun `dump usable check`() {
        assertTrue(ShizukuAgentHandsPolicy.isDumpUsable(sampleDump))
        assertFalse(ShizukuAgentHandsPolicy.isDumpUsable(""))
        assertFalse(ShizukuAgentHandsPolicy.isDumpUsable("ERROR: could not get idle state"))
        assertFalse(ShizukuAgentHandsPolicy.isDumpUsable("<hierarchy rotation=\"0\"></hierarchy>"))
    }

    @Test fun `parse dump builds the tree`() {
        val root = ShizukuAgentHandsPolicy.parseDumpXml(sampleDump)
        assertNotNull(root)
        assertEquals("android.widget.FrameLayout", root!!.className)
        assertEquals(2, root.children.size)
        val login = root.children[0]
        assertEquals("Login & Go", login.text) // &amp; unescaped
        assertEquals("com.example:id/login", login.resourceId)
        assertTrue(login.clickable)
        assertEquals(540, login.bounds.centerX)
        assertEquals(550, login.bounds.centerY)
        val search = root.children[1]
        assertEquals("Search here", search.label) // text empty -> content-desc
        assertEquals("android.widget.EditText", search.className)
    }

    @Test fun `parse dump returns null for unusable output`() {
        assertNull(ShizukuAgentHandsPolicy.parseDumpXml(""))
        assertNull(ShizukuAgentHandsPolicy.parseDumpXml("ERROR: could not get idle state"))
    }

    @Test fun `flatten nodes is depth-first and capped`() {
        val root = ShizukuAgentHandsPolicy.parseDumpXml(sampleDump)!!
        val nodes = ShizukuAgentHandsPolicy.flattenNodes(root)
        assertEquals(3, nodes.size)
        assertEquals("android.widget.FrameLayout", nodes[0].className)
        assertEquals("android.widget.Button", nodes[1].className)
        assertEquals("android.widget.EditText", nodes[2].className)
    }

    @Test fun `format tree is planner readable`() {
        val root = ShizukuAgentHandsPolicy.parseDumpXml(sampleDump)!!
        val tree = ShizukuAgentHandsPolicy.formatTree(root)
        assertTrue(tree.contains("Screen (Shizuku dump — 3 nodes):"))
        assertTrue(tree.contains("Login & Go"))
        assertTrue(tree.contains("(540,550)"))
        assertTrue(tree.contains("[clickable]"))
        assertTrue(tree.contains("Search here"))
    }

    @Test fun `find node by text is case-insensitive`() {
        val root = ShizukuAgentHandsPolicy.parseDumpXml(sampleDump)!!
        val nodes = ShizukuAgentHandsPolicy.flattenNodes(root)
        assertNotNull(ShizukuAgentHandsPolicy.findNodeByText(nodes, "login"))
        assertNotNull(ShizukuAgentHandsPolicy.findNodeByText(nodes, "SEARCH HERE"))
        assertNull(ShizukuAgentHandsPolicy.findNodeByText(nodes, "no such text"))
        assertNull(ShizukuAgentHandsPolicy.findNodeByText(nodes, ""))
    }

    @Test fun `find clickable at picks the smallest containing node`() {
        val root = ShizukuAgentHandsPolicy.parseDumpXml(sampleDump)!!
        val nodes = ShizukuAgentHandsPolicy.flattenNodes(root)
        val found = ShizukuAgentHandsPolicy.findClickableAt(nodes, 540, 550)
        assertNotNull(found)
        assertEquals("android.widget.Button", found!!.className)
        assertNull(ShizukuAgentHandsPolicy.findClickableAt(nodes, 540, 1500))
    }
}
