package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc142 — first-run checklist contract: naya user checklist dekhta
 * hai, purana user kabhi nahi, pairing fail par saaf Hinglish
 * wajah + retry, permissions grouped wajah ke saath.
 */
class OnboardingPolicyTest {

    @Test
    fun `fresh install sees checklist`() {
        assertEquals(
            OnboardingPolicy.Decision.SHOW,
            OnboardingPolicy.decide("", paired = false, licenceActivated = false, apiKeySaved = false)
        )
    }

    @Test
    fun `existing paired user skips onboarding`() {
        assertEquals(
            OnboardingPolicy.Decision.SKIP_EXISTING_USER,
            OnboardingPolicy.decide("", paired = true, licenceActivated = false, apiKeySaved = false)
        )
        assertEquals(
            OnboardingPolicy.Decision.SKIP_EXISTING_USER,
            OnboardingPolicy.decide("", paired = false, licenceActivated = true, apiKeySaved = false)
        )
        assertEquals(
            OnboardingPolicy.Decision.SKIP_EXISTING_USER,
            OnboardingPolicy.decide("", paired = false, licenceActivated = false, apiKeySaved = true)
        )
    }

    @Test
    fun `in-progress resumes even after pairing inside onboarding`() {
        assertEquals(
            OnboardingPolicy.Decision.SHOW,
            OnboardingPolicy.decide("in_progress", paired = true, licenceActivated = true, apiKeySaved = true)
        )
        assertEquals(2, OnboardingPolicy.resumeStep(2))
        assertEquals(0, OnboardingPolicy.resumeStep(-5))
        assertEquals(
            OnboardingPolicy.STEPS.lastIndex,
            OnboardingPolicy.resumeStep(99)
        )
    }

    @Test
    fun `completed and skipped never auto-show`() {
        assertEquals(
            OnboardingPolicy.Decision.SKIP_DONE,
            OnboardingPolicy.decide("completed", false, false, false)
        )
        assertEquals(
            OnboardingPolicy.Decision.SKIP_SKIPPED,
            OnboardingPolicy.decide("skipped", false, false, false)
        )
    }

    @Test
    fun `checklist covers licence byok permissions model starters privacy`() {
        val ids = OnboardingPolicy.STEPS.map { it.id }
        assertEquals(
            listOf(
                "welcome", "licence_pairing", "byok_key",
                "permissions", "model_download", "starters"
            ),
            ids
        )
        assertTrue(OnboardingPolicy.AI_STUDIO_APIKEY_URL.startsWith("https://aistudio.google.com/"))
        assertTrue(OnboardingPolicy.BYOK_STEPS.size >= 3)
        assertTrue(OnboardingPolicy.PRIVACY_LINES.any { it.contains("uninstall mat karna") })
        assertTrue(OnboardingPolicy.STARTER_SUGGESTIONS.isNotEmpty())
        assertTrue(OnboardingPolicy.MODEL_WIFI_NOTE.contains("Wi-Fi"))
        assertTrue(OnboardingPolicy.MODEL_WIFI_NOTE.contains("wahi se aage"))
        assertTrue(
            OnboardingPolicy.modelProgressLabel(17_000_000, 34_000_000)
                .contains("50%")
        )
    }

    @Test
    fun `permission groups cover every manifest permission exactly once with wajah`() {
        val manifestPerms = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA",
            "android.permission.READ_SMS",
            "android.permission.health.READ_SLEEP",
            "android.permission.health.READ_STEPS",
            "android.permission.health.READ_EXERCISE",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
            "android.permission.FOREGROUND_SERVICE_CAMERA",
                "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                "android.permission.VIBRATE",
            "android.permission.WAKE_LOCK",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.PACKAGE_USAGE_STATS",
            "android.permission.WRITE_SETTINGS",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CONTACTS",
            "android.permission.FLASHLIGHT",
            "android.permission.CALL_COMPANION_APP",
            "android.permission.WRITE_SECURE_SETTINGS",
            "android.permission.REQUEST_INSTALL_PACKAGES"
        )
        val grouped = OnboardingPolicy.PERMISSION_GROUPS.flatMap { it.permissions }
        assertEquals(manifestPerms.sorted(), grouped.sorted())
        assertEquals(grouped.size, grouped.toSet().size)
        OnboardingPolicy.PERMISSION_GROUPS.forEach { group ->
            assertTrue(group.title, group.wajah.length >= 30)
        }
        // Runtime groups are asked one at a time; accessibility and
        // notification-listener are settings-only special access.
        assertTrue(
            OnboardingPolicy.PERMISSION_GROUPS.any {
                it.id == "accessibility" &&
                    it.kind == OnboardingPolicy.PermKind.SETTINGS
            }
        )
        assertTrue(
            OnboardingPolicy.PERMISSION_GROUPS.any {
                it.id == "install_update" &&
                    it.permissions.contains("android.permission.REQUEST_INSTALL_PACKAGES")
            }
        )
    }

    @Test
    fun `pairing failure is plain Hinglish with retry path and no jargon`() {
        PairingManager.PairingError.entries.forEach { kind ->
            val text = OnboardingPolicy.pairingRecoveryText(kind)
            val lower = text.lowercase()
            OnboardingPolicy.PAIRING_JARGON.forEach { jargon ->
                assertFalse("$kind contains jargon '$jargon': $text", lower.contains(jargon))
            }
            assertTrue(
                "$kind must name a retry path: $text",
                lower.contains("dobara") || lower.contains("try karo") ||
                    lower.contains("chhodo") || lower.contains("hatao")
            )
        }
    }

    @Test
    fun `api key shape check never accepts blanks or fragments`() {
        assertFalse(OnboardingPolicy.looksLikeApiKey(""))
        assertFalse(OnboardingPolicy.looksLikeApiKey("chhoti"))
        assertFalse(OnboardingPolicy.looksLikeApiKey("do shabd wali key yahan hai lambi"))
        assertTrue(OnboardingPolicy.looksLikeApiKey("AIzaSyExampleKey1234567890abcd"))
    }
}
