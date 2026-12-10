package com.jarvis.autonomous.skills.social

/**
 * 1.52.0 (Automation + Flow→post — LIVE_3D_PLAN Phase 3 P3-3):
 * the pure policy for posting a video to Instagram / YouTube /
 * Facebook.
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM. The Android side (session check per platform +
 * the browser driver) lives in the engine; this file only
 * decides WHAT is valid, WHICH page the browser agent starts
 * from, and HOW approval works.
 *
 * APPROVAL (SL-13, user Q6 2026-12-09): posting is a PUBLIC
 * act — it needs the user's explicit per-action approval until
 * he says otherwise. The engine asks (voice question) for a
 * direct POST_SOCIAL turn, and a scheduled run PARKS the
 * prepared video as a pending post instead of publishing. The
 * ONLY lift is a durable 'Allow all time' grant, per platform
 * ([AutomationStore.postGrants], revocable from the Automation
 * tab) — the grant key is [approvalKey]. Nothing else lifts
 * SL-13, and a grant for one platform never covers another.
 *
 * POSTING PATH (honest): there is no official upload API wired
 * for these platforms in the app (the hub has no YouTube scope
 * and no social scopes; Instagram has no public post API at
 * all). Posting drives each platform's WEB upload flow in
 * Jarvis's own browser, on the user's logged-in session
 * ([startUrl] per platform). When a platform has no session
 * the run fails honestly naming that platform — the vault /
 * auto-login from 1.51.0 is the fix path (seam:
 * [AutomationSessionGate]), not a guessed login here.
 *
 * Per-platform rules are the public ones: Instagram reels are
 * 9:16 vertical, caption ≤ 2200 chars; YouTube Shorts are
 * vertical ≤ 60 s (a Flow clip is 4–8 s, so it qualifies) and
 * the title is ≤ 100 chars; Facebook accepts 16:9 or 9:16.
 * The caption is used as the title/description as each
 * platform expects — the browser-agent goal ([buildGoal])
 * says so in plain words.
 */
object SocialPostPolicy {

    /** Platforms, in the canonical order (also the grant order). */
    val PLATFORMS: List<String> = listOf("instagram", "youtube", "facebook")

    /** Instagram caption cap (public). */
    const val INSTAGRAM_CAPTION_MAX = 2200

    /** YouTube title cap (public). */
    const val YOUTUBE_TITLE_MAX = 100

    /** A Flow clip (4–8 s) is always inside the YouTube Shorts ≤ 60 s limit. */
    const val YOUTUBE_SHORTS_MAX_SEC = 60

    /**
     * Parse a comma/space-separated platform list ("instagram,
     * youtube") into canonical ids, or null when any entry is
     * unknown. Empty input parses to an empty list (the caller
     * refuses "no platform", it is not a parse error).
     */
    fun parsePlatforms(raw: String): List<String>? {
        val parts = raw.split(",", " ").map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (parts.any { it !in PLATFORMS }) return null
        return PLATFORMS.filter { it in parts.toSet() }
    }

    /** The page the browser agent starts the upload flow from (the platform's web upload entry). */
    fun startUrl(platform: String): String = when (platform.lowercase()) {
        "instagram" -> "https://www.instagram.com/"
        "youtube" -> "https://www.youtube.com/upload"
        "facebook" -> "https://www.facebook.com/"
        else -> ""
    }

    /** The host whose session cookies prove the user is logged in to [platform]. */
    fun sessionUrl(platform: String): String = when (platform.lowercase()) {
        "instagram" -> "https://www.instagram.com/"
        "youtube" -> "https://www.youtube.com/"
        "facebook" -> "https://www.facebook.com/"
        else -> ""
    }

    /** Plain-words platform name for chat lines. */
    fun displayName(platform: String): String = when (platform.lowercase()) {
        "instagram" -> "Instagram"
        "youtube" -> "YouTube"
        "facebook" -> "Facebook"
        else -> platform
    }

    /**
     * Validate a post: platforms known + non-empty, a video file
     * path present. The caption may be blank (a post without a
     * caption is allowed). Returns the refusal line, or null.
     */
    fun validatePost(platforms: List<String>, videoPath: String, caption: String): String? {
        if (platforms.isEmpty()) return "Kam se kam ek platform chuno — instagram, youtube ya facebook."
        if (platforms.any { it !in PLATFORMS }) return "Platform samajh nahi aaya — instagram, youtube ya facebook me se chuno."
        if (videoPath.isBlank()) return "Video ka file nahi mila — pehle video banao, phir post karo."
        if ("instagram" in platforms && caption.length > INSTAGRAM_CAPTION_MAX) {
            return "Caption bahut lambi hai — Instagram par $INSTAGRAM_CAPTION_MAX characters se kam rakho."
        }
        return null
    }

    /**
     * The durable-grant key for [platforms] (SL-13 lift, user
     * Q6): "POST_SOCIAL:instagram,youtube" — sorted, so the
     * same set always maps to the same key. A grant is per
     * PLATFORM (stored per platform id in AutomationStore), so
     * this key is the session-confirm key; the durable check is
     * "every platform in the grant set".
     */
    fun approvalKey(platforms: List<String>): String =
        "POST_SOCIAL:" + platforms.map { it.lowercase() }.filter { it in PLATFORMS }.sorted().joinToString(",")

    /** True when every platform in [platforms] has a durable 'Allow all time' grant. */
    fun allGranted(platforms: List<String>, grants: Set<String>): Boolean =
        platforms.isNotEmpty() && platforms.all { it.lowercase() in grants.map { g -> g.lowercase() }.toSet() }

    /** The voice question for a direct post (names the platforms + the video, and the grant option). */
    fun approvalQuestion(platforms: List<String>, videoName: String): String {
        val names = platforms.map { displayName(it) }.joinToString(", ")
        return "Ye video ($videoName) $names par post kar dun? " +
            "Automation tab me is platform ke liye 'Allow all time' on kar sakte ho, to aage poochha nahi jayega."
    }

    /**
     * The browser-agent goal for posting [videoPath] to one
     * platform: open the upload flow, pick the file, set the
     * caption/title, publish. The agent must NOT invent a login
     * (the engine session-checks first) and must stop at an OTP
     * / captcha / review screen and say so.
     */
    fun buildGoal(platform: String, videoPath: String, caption: String): String {
        val fileName = videoPath.substringAfterLast("/")
        val captionPart = if (caption.isBlank()) {
            "Caption khaali chhodo — kuch invent mat karo."
        } else {
            "Caption/title: \"$caption\"."
        }
        return when (platform.lowercase()) {
            "instagram" -> "Instagram par ek Reel post karo. " +
                "Video file: $fileName. $captionPart " +
                "Steps: Instagram kholo, Create dabao, video file chuno (Reel, 9:16), caption likho, Share karo. " +
                "Agar login maanga, OTP / captcha aaya — to wahin ruko aur batao."
            "youtube" -> "YouTube par ek Shorts video upload karo. " +
                "Video file: $fileName. $captionPart " +
                "Steps: YouTube upload kholo, video file chuno, title + description likho (Shorts), visibility jo user ne pehle se set ki ho wahi rakho, Publish karo. " +
                "Agar login maanga, OTP / captcha aaya — to wahin ruko aur batao."
            "facebook" -> "Facebook par ek video post karo. " +
                "Video file: $fileName. $captionPart " +
                "Steps: Facebook kholo, Create post / Reel dabao, video file chuno, caption likho, Post karo. " +
                "Agar login maanga, OTP / captcha aaya — to wahin ruko aur batao."
            else -> ""
        }
    }

    /** The honest line when a platform has no session (the user must log in first, in the Browser tab). */
    fun sessionMissingLine(platform: String): String =
        "${displayName(platform)} par login nahi hai — Browser tab me ${displayName(platform)} kholo aur login karo, " +
            "phir dobara bolo. Jarvis login invent nahi karta."
}
