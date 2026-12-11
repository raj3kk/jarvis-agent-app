package com.jarvis.autonomous.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 1.77.0-PRO (vc142) — app self-update (CEO blocker 4).
 *
 * Skills auto-update hote the, app kabhi check hi nahi karta tha —
 * sideloaded user install-day version par atka rehta tha. Ab:
 * hub GET /api/app/update?version_code=N (hub v57) -> update prompt
 * -> user confirm -> APK download (progress ke saath) -> SHA-256
 * hub wale hash se verify (match na ho to file delete, install
 * kabhi nahi) -> install intent (purane ke upar, uninstall kabhi
 * nahi). Min-version gate = force prompt; kill-switch = hub update
 * rok de to app offer hi nahi karta. Rollback note hub se aata hai.
 */
object AppUpdatePolicy {

    data class Latest(
        val version: String,
        val versionName: String,
        val versionCode: Int,
        val sizeBytes: Long,
        val sizeLabel: String,
        val sha256: String,
        val downloadUrl: String,
        val changelog: List<String>
    )

    data class Check(
        val updateAvailable: Boolean,
        val forceUpdate: Boolean,
        val updateBlocked: Boolean,
        val minVersionCode: Int,
        val rollbackNote: String,
        val installNote: String,
        val latest: Latest?
    )

    const val DEFAULT_INSTALL_NOTE =
        "Naya version purane ke upar hi install karo — app uninstall mat karo, warna data aur pairing chali jayegi."

    /** Parse hub v57 /api/app/update body. Null on any malformed body. */
    fun parse(body: String): Check? = runCatching {
        val root = JSONObject(body)
        if (!root.optBoolean("ok", false)) return null
        val latestObj = root.optJSONObject("latest")
        val latest = latestObj?.let {
            val bullets = mutableListOf<String>()
            val arr = it.optJSONArray("changelog")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { s -> s.isNotBlank() }?.let(bullets::add)
                }
            }
            Latest(
                version = it.optString("version"),
                versionName = it.optString("version_name"),
                versionCode = it.optInt("version_code"),
                sizeBytes = it.optLong("size_bytes"),
                sizeLabel = it.optString("size_label"),
                sha256 = it.optString("sha256").lowercase(),
                downloadUrl = it.optString("download_url"),
                changelog = bullets
            )
        }
        Check(
            updateAvailable = root.optBoolean("update_available", false),
            forceUpdate = root.optBoolean("force_update", false),
            updateBlocked = root.optBoolean("update_blocked", false),
            minVersionCode = root.optInt("min_version_code", 0),
            rollbackNote = root.optString("rollback_note"),
            installNote = root.optString("install_note").ifBlank { DEFAULT_INSTALL_NOTE },
            latest = latest
        )
    }.getOrNull()

    /**
     * Local gate re-check (hub bolta hai, app bhi verify karta hai):
     * offer tabhi jab hub ne available kaha, kill-switch off hai,
     * latest sach me naya hai, aur download link + hash maujood hain.
     */
    fun shouldOffer(check: Check, currentVersionCode: Int): Boolean {
        val latest = check.latest ?: return false
        return check.updateAvailable &&
            !check.updateBlocked &&
            latest.versionCode > currentVersionCode &&
            latest.downloadUrl.startsWith("https://") &&
            latest.sha256.matches(Regex("[0-9a-f]{64}"))
    }

    fun isForce(check: Check, currentVersionCode: Int): Boolean =
        shouldOffer(check, currentVersionCode) &&
            (check.forceUpdate ||
                (check.minVersionCode > 0 && currentVersionCode < check.minVersionCode))

    fun promptTitle(check: Check): String {
        val latest = check.latest
        return if (latest != null) {
            "Jarvis ka naya version ${latest.versionName} aa gaya hai"
        } else {
            "Jarvis ka naya version aa gaya hai"
        }
    }

    fun blockedNote(check: Check): String =
        check.rollbackNote.ifBlank {
            "Is version ka update abhi roka gaya hai — kuch theek karke naya version jald aayega. Abhi wala version chalta rahega."
        }
}

object AppUpdateClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    sealed interface CheckResult {
        data class Ok(val check: AppUpdatePolicy.Check) : CheckResult
        data class Err(val hinglish: String) : CheckResult
    }

    /** Blocking — call on IO. Never throws. */
    fun check(currentVersionCode: Int): CheckResult = runCatching {
        val req = Request.Builder()
            .url("${PairingManager.HUB_URL}/api/app/update?version_code=$currentVersionCode")
            .header("User-Agent", "Jarvis-Android")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return CheckResult.Err(
                    "Update check nahi ho paya — internet check karke dobara try karo."
                )
            }
            val parsed = AppUpdatePolicy.parse(body)
                ?: return CheckResult.Err(
                    "Update ki jaankari samajh nahi aayi — thodi der baad dobara try karo."
                )
            CheckResult.Ok(parsed)
        }
    }.getOrElse {
        CheckResult.Err("Update check nahi ho paya — internet check karke dobara try karo.")
    }

    sealed interface DownloadResult {
        data class Ready(val file: File) : DownloadResult
        data class Err(val hinglish: String) : DownloadResult
    }

    /**
     * Download + SHA-256 verify. Blocking — call on IO.
     * Hash match na ho to file delete — adhoora/badla hua APK
     * kabhi install ke liye aage nahi badhta.
     */
    fun download(
        context: Context,
        latest: AppUpdatePolicy.Latest,
        onProgress: (doneBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult = runCatching {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "Jarvis-${latest.versionCode}.apk")
        val req = Request.Builder()
            .url(latest.downloadUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) Jarvis")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                return DownloadResult.Err(
                    "Download nahi ho paya — internet check karke dobara try karo."
                )
            }
            val body = resp.body
                ?: return DownloadResult.Err("Download khaali aaya — dobara try karo.")
            val total = if (latest.sizeBytes > 0) latest.sizeBytes else body.contentLength()
            var done = 0L
            body.byteStream().use { input ->
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        fos.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        }
        val actual = sha256Hex(out)
        if (actual == null || !actual.equals(latest.sha256, ignoreCase = true)) {
            out.delete()
            return DownloadResult.Err(
                "Download ki file sahi nahi nikli, isliye install roka gaya. Dobara download karo — purana version surakshit chalta rahega."
            )
        }
        DownloadResult.Ready(out)
    }.getOrElse {
        DownloadResult.Err("Download beech me ruk gaya — internet check karke dobara try karo.")
    }

    fun sha256Hex(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /** True when Android will let Jarvis start the installer. */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** System page where the user allows Jarvis to install updates. */
    fun installPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Install intent — system installer, user confirm karta hai,
     * purane version ke upar install hota hai (data/pairing bachta
     * hai). Uninstall ka koi raasta yahan hai hi nahi.
     */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
