package com.jarvis.autonomous.agent

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.jarvis.autonomous.data.PhoneTest242
import java.io.File

/**
 * 2.0.7 bada order — Brain se bani image/video fetch ke baad
 * Gallery me save+show (Pictures/Jarvis, Movies/Jarvis).
 * Asal file/uri se copy; save na ho to null — jhootha daava nahi,
 * caller Downloads wala sach bolta hai.
 */
object BrainMediaSaver {

    fun saveToGallery(context: Context, media: BrainMedia): String? {
        val name = media.fileName.ifBlank {
            media.localPath.substringAfterLast('/')
        }.ifBlank { return null }
        val mime = BrainMediaPolicy.mimeFor(name, media.mime)
        if (!BrainMediaPolicy.isGalleryMedia(mime, name)) return null
        return runCatching {
            val resolver = context.contentResolver
            val collection = if (mime.startsWith("video/")) {
                MediaStore.Video.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relPath = BrainMediaPolicy.galleryRelativePath(mime, name)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = resolver.insert(collection, values)
                ?: return@runCatching null
            val copied = resolver.openOutputStream(uri, "wt")?.use { out ->
                when {
                    media.localPath.isNotBlank() &&
                        File(media.localPath).isFile ->
                        File(media.localPath).inputStream().use {
                            it.copyTo(out)
                        }
                    media.fileUri.isNotBlank() ->
                        resolver.openInputStream(Uri.parse(media.fileUri))
                            ?.use { it.copyTo(out) }
                            ?: return@runCatching null
                    else -> return@runCatching null
                }
                true
            } ?: false
            if (copied) {
                // 2.4.2 P1: asal video file gallery me gayi
                // tabhi phone-test item 17 khud-tick.
                if (mime.startsWith("video/")) {
                    PhoneTest242.signal(context, "video_bana")
                }
                "$relPath/$name"
            } else null
        }.getOrNull()
    }

    /** Saari media gallery me; jo save hui unke path. */
    fun saveAll(context: Context, files: List<BrainMedia>): List<String> =
        files.mapNotNull { saveToGallery(context, it) }
}
