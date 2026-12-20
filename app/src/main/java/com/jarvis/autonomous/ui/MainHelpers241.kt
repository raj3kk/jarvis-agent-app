package com.jarvis.autonomous.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import com.jarvis.autonomous.service.JarvisAccessibilityService

/** 2.4.1 R7 aur kaatna: MainActivity se thumbnail +
 * accessibility jaanch alag file, behaviour wahi. */

/**
 * Thumbnail for the See & Ask sheet: downsampled to a 512 px
 * longest side (bounds-first decode, never the full frame in
 * memory). Null = undecodable — the sheet still asks, and the
 * engine reports the real failure honestly.
 */
fun loadSeeAskThumbnail(context: Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
    }
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    var sample = 1
    while (longest / sample > 512) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }.getOrNull()
}

internal fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expectedComponentName = "${context.packageName}/${JarvisAccessibilityService::class.java.canonicalName}"
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabledServices.contains(expectedComponentName, ignoreCase = true) ||
        JarvisAccessibilityService.instance != null
}
