package com.jarvis.autonomous.data

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.MediaStore
import com.jarvis.autonomous.service.JarvisNotificationService

/**
 * 1.36.18 (P0, N2 music-media) — MediaSession control of the
 * user's existing player: no Accessibility, no account, no new
 * permission.
 *
 * The active sessions come from the notification listener:
 * [MediaSessionManager.getActiveSessions] only answers for an
 * enabled listener, and [JarvisNotificationService] IS one, so
 * its static instance is the entry point. When the listener is
 * not running / not enabled (or no player has a session), every
 * function here returns null/false and the caller falls back to
 * the Accessibility media-key path — never a crash, never a
 * fake success.
 *
 * "Play X by name" does NOT go through MediaSession (a session
 * cannot start new content by name): it fires the platform
 * media-search intent ([MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH]),
 * which the user's own music app handles — no account, no key.
 * Spotify is the same shape with its app search URI, and only
 * when the app is installed (the Spotify Web API connector is
 * a later, account-gated step — not this file).
 */
object MediaSessionControl {

    data class NowPlaying(
        val title: String,
        val artist: String,
        val isPlaying: Boolean
    )

    /**
     * The best active session: the one currently playing, else
     * the first session with a playback state, else null. A
     * session with neither state nor metadata is not a player.
     */
    fun activeController(context: Context): MediaController? {
        val svc = JarvisNotificationService.instance ?: return null
        return runCatching {
            val msm = svc.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(svc, JarvisNotificationService::class.java)
            val sessions = msm.getActiveSessions(component)
            sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: sessions.firstOrNull { it.playbackState != null }
                ?: sessions.firstOrNull()
        }.getOrNull()
    }

    /** What is playing right now (title/artist/playing), or null when nothing is. */
    fun nowPlaying(context: Context): NowPlaying? {
        val controller = activeController(context) ?: return null
        return runCatching {
            val md = controller.metadata ?: return null
            val title = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).orEmpty().trim()
            val artist = md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST).orEmpty().trim()
            if (title.isBlank() && artist.isBlank()) return null
            val state = controller.playbackState?.state
            NowPlaying(title, artist, state == PlaybackState.STATE_PLAYING)
        }.getOrNull()
    }

    /**
     * Transport control on the active session: PLAY, PAUSE,
     * PLAY_PAUSE (toggle), NEXT, PREVIOUS. True when the command
     * was dispatched to a session; false when there is no
     * session (the caller falls back to Accessibility keys).
     */
    fun transport(context: Context, command: String): Boolean {
        val controller = activeController(context) ?: return false
        return runCatching {
            val controls = controller.transportControls
            when (command.trim().uppercase()) {
                "PLAY" -> controls.play()
                "PAUSE" -> controls.pause()
                "NEXT" -> controls.skipToNext()
                "PREVIOUS", "PREV" -> controls.skipToPrevious()
                else -> {
                    // PLAY_PAUSE (and anything else): toggle on
                    // the live state — never assume.
                    if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                        controls.pause()
                    } else {
                        controls.play()
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    /**
     * "Play <query> by name": the platform media-search intent,
     * handled by the user's own music app (YouTube Music,
     * Spotify, or whatever handles it). True when an app took
     * the intent; false when nothing on the phone handles it
     * (the caller says so honestly — it must never claim the
     * song is playing when no app opened).
     */
    fun playQuery(context: Context, query: String): Boolean {
        if (query.isBlank()) return false
        return runCatching {
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
                putExtra(SearchManager.QUERY, query.trim())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) == null) return false
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * "Play <query> on Spotify": the Spotify app's search URI.
     * True when the app opened the search; false when Spotify
     * is not installed (the caller says so honestly — the
     * Spotify Web API connector is not built yet, and opening
     * the app's search needs no account).
     */
    fun openSpotifySearch(context: Context, query: String): Boolean {
        if (query.isBlank()) return false
        return runCatching {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("spotify:search:${Uri.encode(query.trim())}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (intent.resolveActivity(context.packageManager) == null) return false
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
