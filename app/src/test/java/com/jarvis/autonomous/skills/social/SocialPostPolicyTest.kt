package com.jarvis.autonomous.skills.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.52.0 — social posting policy: platform parsing, post
 * validation, approval keys + durable grants, per-platform
 * goals and session URLs.
 */
class SocialPostPolicyTest {

    @Test
    fun parsePlatformsAcceptsKnownIdsInCanonicalOrder() {
        assertEquals(
            listOf("instagram", "youtube"),
            SocialPostPolicy.parsePlatforms("youtube, instagram")
        )
        assertEquals(listOf("facebook"), SocialPostPolicy.parsePlatforms("Facebook"))
        assertEquals(
            listOf("instagram", "youtube", "facebook"),
            SocialPostPolicy.parsePlatforms("facebook youtube instagram")
        )
        // Duplicates collapse; blanks are ignored.
        assertEquals(listOf("instagram"), SocialPostPolicy.parsePlatforms("instagram, instagram, "))
    }

    @Test
    fun parsePlatformsRejectsUnknownAndEmptyIsEmpty() {
        assertNull(SocialPostPolicy.parsePlatforms("tiktok"))
        assertNull(SocialPostPolicy.parsePlatforms("instagram, tiktok"))
        assertEquals(emptyList<String>(), SocialPostPolicy.parsePlatforms(""))
        assertEquals(emptyList<String>(), SocialPostPolicy.parsePlatforms("   "))
    }

    @Test
    fun validatePostRefusesNoPlatformUnknownPlatformAndNoVideo() {
        assertNotNull(SocialPostPolicy.validatePost(emptyList(), "/sdcard/Download/Jarvis/v.mp4", "hi"))
        assertNotNull(SocialPostPolicy.validatePost(listOf("tiktok"), "/sdcard/Download/Jarvis/v.mp4", "hi"))
        assertNotNull(SocialPostPolicy.validatePost(listOf("instagram"), "", "hi"))
        assertNotNull(SocialPostPolicy.validatePost(listOf("instagram"), "   ", "hi"))
    }

    @Test
    fun validatePostAcceptsBlankCaptionButCapsInstagramCaption() {
        assertNull(
            SocialPostPolicy.validatePost(listOf("youtube"), "/sdcard/Download/Jarvis/v.mp4", "")
        )
        assertNull(
            SocialPostPolicy.validatePost(
                listOf("instagram"), "/sdcard/Download/Jarvis/v.mp4", "a".repeat(2200)
            )
        )
        assertNotNull(
            SocialPostPolicy.validatePost(
                listOf("instagram"), "/sdcard/Download/Jarvis/v.mp4", "a".repeat(2201)
            )
        )
        // The cap is Instagram-only: a long YouTube description is fine.
        assertNull(
            SocialPostPolicy.validatePost(
                listOf("youtube"), "/sdcard/Download/Jarvis/v.mp4", "a".repeat(5000)
            )
        )
    }

    @Test
    fun approvalKeyIsSortedSoSameSetAlwaysMatches() {
        assertEquals(
            "POST_SOCIAL:instagram,youtube",
            SocialPostPolicy.approvalKey(listOf("youtube", "instagram"))
        )
        assertEquals(
            "POST_SOCIAL:instagram,youtube",
            SocialPostPolicy.approvalKey(listOf("instagram", "youtube"))
        )
        assertEquals("POST_SOCIAL:facebook", SocialPostPolicy.approvalKey(listOf("facebook")))
    }

    @Test
    fun allGrantedNeedsEveryPlatform() {
        val grants = setOf("instagram", "youtube")
        assertTrue(SocialPostPolicy.allGranted(listOf("instagram"), grants))
        assertTrue(SocialPostPolicy.allGranted(listOf("instagram", "youtube"), grants))
        assertFalse(SocialPostPolicy.allGranted(listOf("instagram", "facebook"), grants))
        assertFalse(SocialPostPolicy.allGranted(listOf("facebook"), grants))
        assertFalse(SocialPostPolicy.allGranted(emptyList(), grants))
    }

    @Test
    fun approvalQuestionNamesPlatformsVideoAndGrantOption() {
        val q = SocialPostPolicy.approvalQuestion(listOf("instagram", "youtube"), "v.mp4")
        assertTrue(q.contains("Instagram"))
        assertTrue(q.contains("YouTube"))
        assertTrue(q.contains("v.mp4"))
        assertTrue(q.contains("Allow all time"))
    }

    @Test
    fun startAndSessionUrlsArePerPlatform() {
        assertEquals("https://www.instagram.com/", SocialPostPolicy.startUrl("instagram"))
        assertEquals("https://www.youtube.com/upload", SocialPostPolicy.startUrl("youtube"))
        assertEquals("https://www.facebook.com/", SocialPostPolicy.startUrl("facebook"))
        assertEquals("https://www.youtube.com/", SocialPostPolicy.sessionUrl("youtube"))
        assertEquals("", SocialPostPolicy.startUrl("tiktok"))
        assertEquals("", SocialPostPolicy.sessionUrl("tiktok"))
    }

    @Test
    fun goalNamesFileCaptionAndStopConditions() {
        val goal = SocialPostPolicy.buildGoal("youtube", "/sdcard/Download/Jarvis/v.mp4", "Subah ki video")
        assertTrue(goal.contains("v.mp4"))
        assertTrue(goal.contains("Subah ki video"))
        assertTrue(goal.contains("Shorts"))
        assertTrue(goal.contains("OTP"))
        val noCaption = SocialPostPolicy.buildGoal("instagram", "/sdcard/Download/Jarvis/v.mp4", "")
        assertTrue(noCaption.contains("Reel"))
        assertTrue(noCaption.contains("9:16"))
        assertTrue(noCaption.contains("Caption khaali chhodo"))
        assertEquals("", SocialPostPolicy.buildGoal("tiktok", "/x.mp4", "hi"))
    }

    @Test
    fun sessionMissingLineNamesThePlatform() {
        assertTrue(SocialPostPolicy.sessionMissingLine("instagram").contains("Instagram"))
        assertTrue(SocialPostPolicy.sessionMissingLine("youtube").contains("YouTube"))
        assertTrue(SocialPostPolicy.sessionMissingLine("facebook").contains("Facebook"))
    }
}
