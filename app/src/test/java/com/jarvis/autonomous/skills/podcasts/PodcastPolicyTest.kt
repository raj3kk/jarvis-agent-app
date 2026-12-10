package com.jarvis.autonomous.skills.podcasts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.49.0-PRO (vc 114) — PodcastPolicy pure unit tests (JVM, no
 * Android). N12 podcasts-audiobooks: command parsing.
 */
class PodcastPolicyTest {

    @Test
    fun blankResumes() {
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("").command)
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("   ").command)
    }

    @Test
    fun continueMyPodcastResumes() {
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("continue my podcast").command)
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("mera podcast dobara chalao").command)
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("podcast chalao").command)
        // Bare media noun, no show name — resume, never a search.
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("podcast bajao").command)
        assertEquals(PodcastPolicy.PodcastCommand.RESUME, PodcastPolicy.parse("episode chalao").command)
    }

    @Test
    fun pauseNextPrevious() {
        assertEquals(PodcastPolicy.PodcastCommand.PAUSE, PodcastPolicy.parse("podcast roko").command)
        assertEquals(PodcastPolicy.PodcastCommand.PAUSE, PodcastPolicy.parse("pause karo").command)
        assertEquals(PodcastPolicy.PodcastCommand.NEXT, PodcastPolicy.parse("agli episode").command)
        assertEquals(PodcastPolicy.PodcastCommand.PREVIOUS, PodcastPolicy.parse("pichli episode").command)
    }

    @Test
    fun whatIsPlaying() {
        assertEquals(
            PodcastPolicy.PodcastCommand.WHAT_IS_PLAYING,
            PodcastPolicy.parse("kya baj raha hai").command
        )
        assertEquals(
            PodcastPolicy.PodcastCommand.WHAT_IS_PLAYING,
            PodcastPolicy.parse("what's playing").command
        )
    }

    @Test
    fun playShowStripsWrappers() {
        val parsed = PodcastPolicy.parse("play The Ranveer Show podcast")
        assertEquals(PodcastPolicy.PodcastCommand.PLAY_SHOW, parsed.command)
        assertEquals("The Ranveer Show", parsed.query)
        val parsed2 = PodcastPolicy.parse("Raj Shamani bajao")
        assertEquals(PodcastPolicy.PodcastCommand.PLAY_SHOW, parsed2.command)
        assertEquals("Raj Shamani", parsed2.query)
    }

    @Test
    fun isRememberableQueryNeedsTwoChars() {
        assertTrue(PodcastPolicy.isRememberableQuery("The Ranveer Show"))
        assertTrue(!PodcastPolicy.isRememberableQuery("x"))
        assertTrue(!PodcastPolicy.isRememberableQuery("  "))
    }
}
