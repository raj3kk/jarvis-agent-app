package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc142 — self-update contract vs hub v57 /api/app/update shape:
 * update offer, min-version force gate, kill-switch, rollback note,
 * install-over copy. (Live hub verified separately in final audit.)
 */
class AppUpdatePolicyTest {

    private fun body(
        updateAvailable: Boolean = true,
        force: Boolean = false,
        blocked: Boolean = false,
        minVc: Int = 0,
        latestVc: Int = 142,
        sha: String = "a".repeat(64)
    ): String = """
        {"ok":true,"hub_version":"57","current_version_code":141,
         "update_available":$updateAvailable,"force_update":$force,
         "update_blocked":$blocked,"min_version_code":$minVc,
         "rollback_note":"Masla ho to purana version hub se milega.",
         "install_note":"Naya version purane ke upar hi install karo — app uninstall mat karo, warna data aur pairing chali jayegi.",
         "latest":{"id":"rel-1.77.0","version":"1.77.0",
          "version_name":"1.77.0-PRO","version_code":$latestVc,
          "size_bytes":90500000,"size_label":"86.31 MiB",
          "sha256":"$sha",
          "download_url":"https://drive.google.com/uc?export=download&id=example",
          "changelog":["Setup checklist","Self-update"],
          "is_current":true,"created_at":1,"published_by":"admin",
          "min_version_code":$minVc,"update_blocked":$blocked,
          "rollback_note":"Masla ho to purana version hub se milega."}}
    """.trimIndent()

    @Test
    fun `hub contract parses and offers newer version`() {
        val check = AppUpdatePolicy.parse(body())
        assertNotNull(check)
        check!!
        assertEquals(142, check.latest!!.versionCode)
        assertEquals("1.77.0-PRO", check.latest!!.versionName)
        assertTrue(AppUpdatePolicy.shouldOffer(check, 141))
        assertFalse(AppUpdatePolicy.isForce(check, 141))
        assertTrue(check.installNote.contains("uninstall mat karo"))
        assertTrue(check.rollbackNote.contains("purana version"))
    }

    @Test
    fun `same or older latest is never offered`() {
        val check = AppUpdatePolicy.parse(body(latestVc = 141))!!
        assertFalse(AppUpdatePolicy.shouldOffer(check, 141))
        val older = AppUpdatePolicy.parse(body(latestVc = 140))!!
        assertFalse(AppUpdatePolicy.shouldOffer(older, 141))
    }

    @Test
    fun `min-version gate forces below-minimum installs`() {
        val check = AppUpdatePolicy.parse(body(force = true, minVc = 142))!!
        assertTrue(AppUpdatePolicy.isForce(check, 141))
        // Local re-check: hub flag missing but min above current.
        val localOnly = AppUpdatePolicy.parse(body(force = false, minVc = 142))!!
        assertTrue(AppUpdatePolicy.isForce(localOnly, 141))
        assertFalse(AppUpdatePolicy.isForce(localOnly, 142))
    }

    @Test
    fun `kill-switch blocks offer even when forced`() {
        val check = AppUpdatePolicy.parse(
            body(updateAvailable = false, force = false, blocked = true, minVc = 142)
        )!!
        assertTrue(check.updateBlocked)
        assertFalse(AppUpdatePolicy.shouldOffer(check, 141))
        assertFalse(AppUpdatePolicy.isForce(check, 141))
        assertTrue(AppUpdatePolicy.blockedNote(check).isNotBlank())
    }

    @Test
    fun `malformed or hashless payload is never offered`() {
        assertNull(AppUpdatePolicy.parse("not json"))
        assertNull(AppUpdatePolicy.parse("""{"ok":false}"""))
        val badSha = AppUpdatePolicy.parse(body(sha = "xyz"))!!
        assertFalse(AppUpdatePolicy.shouldOffer(badSha, 141))
    }

    @Test
    fun `no latest means honest no-update`() {
        val check = AppUpdatePolicy.parse(
            """{"ok":true,"update_available":false,"latest":null}"""
        )!!
        assertNull(check.latest)
        assertFalse(AppUpdatePolicy.shouldOffer(check, 141))
    }
}
