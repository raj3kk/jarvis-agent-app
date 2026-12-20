package com.jarvis.autonomous.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.3 L1: draw_on_hud pure parser + image-url + live-line. */
class HudDraw233Test {

    @Test fun lineCircleRectTextParse() {
        val r = HudDraw233.parse(
            """[{"type":"line","x1":10,"y1":20,"x2":900,"y2":20,"color":"#FF5252","width":6},
                {"type":"circle","cx":500,"cy":500,"r":120,"fill":true},
                {"type":"rect","x":100,"y":100,"w":300,"h":200,"color":"#8000E676"},
                {"type":"text","x":50,"y":80,"text":"Namaste bhai","size":48}]""")
        assertEquals(4, r.commands.size)
        assertEquals(0, r.skipped)
        val line = r.commands[0] as HudDraw233.Cmd.Line
        assertEquals(10f, line.x1); assertEquals(900f, line.x2)
        assertEquals(0xFFFF5252L, line.colorArgb); assertEquals(6f, line.width)
        val circle = r.commands[1] as HudDraw233.Cmd.Circle
        assertTrue(circle.fill); assertEquals(120f, circle.r)
        assertEquals(HudDraw233.DEFAULT_COLOR, circle.colorArgb)
        val rect = r.commands[2] as HudDraw233.Cmd.Rect
        assertEquals(0x8000E676L, rect.colorArgb); assertFalse(rect.fill)
        val text = r.commands[3] as HudDraw233.Cmd.Text
        assertEquals("Namaste bhai", text.text); assertEquals(48f, text.size)
    }

    @Test fun galatCommandSkipSachCount() {
        val r = HudDraw233.parse(
            """[{"type":"triangle","x":1,"y":2},
                {"type":"line","x1":1,"y1":2},
                {"type":"circle","cx":5,"cy":5,"r":0},
                {"type":"text","x":5,"y":5,"text":"  "},
                42,
                {"type":"rect","x":0,"y":0,"w":10,"h":10}]""")
        assertEquals(1, r.commands.size)
        assertEquals(5, r.skipped)
        assertEquals(6, r.total)
    }

    @Test fun cap200ExtraSkipped() {
        val sb = StringBuilder("[")
        repeat(205) { i ->
            if (i > 0) sb.append(',')
            sb.append("""{"type":"circle","cx":$i,"cy":5,"r":3}""")
        }
        sb.append(']')
        val r = HudDraw233.parse(sb.toString())
        assertEquals(200, r.commands.size)
        assertEquals(5, r.skipped)
    }

    @Test fun coordsClampAurSizeClamp() {
        val r = HudDraw233.parse(
            """[{"type":"line","x1":-50,"y1":2000,"x2":1000,"y2":0,"width":999},
                {"type":"text","x":5,"y":5,"text":"a","size":9999}]""")
        val line = r.commands[0] as HudDraw233.Cmd.Line
        assertEquals(0f, line.x1); assertEquals(1000f, line.y1)
        assertEquals(HudDraw233.MAX_WIDTH, line.width)
        val text = r.commands[1] as HudDraw233.Cmd.Text
        assertEquals(HudDraw233.MAX_TEXT_SIZE, text.size)
    }

    @Test fun clearAurGarbageAurKhaali() {
        val c = HudDraw233.parse("""[{"type":"clear"}]""")
        assertEquals(1, c.commands.size)
        assertTrue(c.commands[0] is HudDraw233.Cmd.Clear)
        val g = HudDraw233.parse("ye json nahi hai")
        assertEquals(0, g.commands.size); assertEquals(1, g.skipped)
        val e = HudDraw233.parse("")
        assertEquals(0, e.commands.size); assertEquals(0, e.skipped)
        val notArray = HudDraw233.parse("""{"type":"line"}""")
        assertEquals(0, notArray.commands.size); assertEquals(1, notArray.skipped)
    }

    @Test fun escapedTextAurGalatColorDefault() {
        val r = HudDraw233.parse(
            """[{"type":"text","x":1,"y":2,"text":"a\"b\ncA","color":"lal"}]""")
        val t = r.commands[0] as HudDraw233.Cmd.Text
        assertEquals("a\"b\ncA", t.text)
        assertEquals(HudDraw233.DEFAULT_COLOR, t.colorArgb)
    }

    @Test fun imageUrlPehchan() {
        assertTrue(HudDraw233.isImageUrl("https://x.com/a.PNG?v=2"))
        assertTrue(HudDraw233.isImageUrl("http://x.com/b.jpg"))
        assertTrue(HudDraw233.isImageUrl("https://x.com/c.webp#frag"))
        assertFalse(HudDraw233.isImageUrl("https://x.com/page.html"))
        assertFalse(HudDraw233.isImageUrl("data:image/png;base64,AAAA"))
        assertFalse(HudDraw233.isImageUrl("file:///sdcard/a.png"))
        assertFalse(HudDraw233.isImageUrl(null))
        assertFalse(HudDraw233.isImageUrl("https://x.com/a.png.exe"))
    }

    @Test fun liveLineJoinAurTail() {
        assertEquals("namaste", HudLive233.join("", "namaste"))
        assertEquals("namaste bhai", HudLive233.join("namaste", "bhai"))
        assertEquals("namaste bhai", HudLive233.join("namaste", "namaste bhai"))
        assertEquals("namaste bhai", HudLive233.join("namaste bhai", "bhai"))
        assertEquals("Jarvis: haan bhai", HudLive233.line(false, "haan bhai"))
        assertEquals("Tum: haan", HudLive233.line(true, "haan"))
        val long = "x".repeat(500)
        assertTrue(HudLive233.line(false, long).length <= 240)
    }
}
