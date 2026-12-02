package com.backscreen.wallpaper.music

import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import com.backscreen.wallpaper.core.BackScreen
import com.backscreen.wallpaper.core.FeatureSettings
import com.backscreen.wallpaper.lyricsapi.LyricConnection
import com.backscreen.wallpaper.notifications.NotificationAccess
import java.util.Locale

internal object MusicSettings : FeatureSettings("music_lyrics")

internal data class PlayingSong(
    val key: String,
    val title: String,
    val position: Long,
    val duration: Long,
    val playing: Boolean,
    val actions: Long,
    val previousCue: LyricConnection.Cue?,
    val cue: LyricConnection.Cue?,
    val nextCue: LyricConnection.Cue?,
)

/** MediaSession is the playback clock and control endpoint. SuperLyric supplies timed text only. */
internal class RearMusic(
    private val context: Context,
    private val changed: (PlayingSong?) -> Unit,
) : AutoCloseable {
    private var lyric: LyricConnection.Track? = null
    private var current: MediaController? = null
    private var sessions = emptyList<MediaController>()
    private var refreshAt = 0L
    private val categories = mutableMapOf<String, Boolean>()
    private var closed = false
    private val connection = LyricConnection { track ->
        BackScreen.mainHandler.post { if (!closed) lyric = track }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (closed) return
            update()
            if (!closed) BackScreen.mainHandler.postDelayed(this, 250)
        }
    }

    init { BackScreen.mainHandler.post(poll) }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        if (now >= refreshAt) {
            refreshAt = now + 1250
            sessions = try {
                context.getSystemService(MediaSessionManager::class.java)
                    .getActiveSessions(NotificationAccess.component(context))
            } catch (_: SecurityException) {
                emptyList()
            }
        }
        val candidates = sessions.mapNotNull { controller ->
            val state = controller.playbackState ?: return@mapNotNull null
            val metadata = controller.metadata ?: return@mapNotNull null
            if (!isMusic(controller.packageName, metadata)) return@mapNotNull null
            Triple(controller, state, metadata)
        }
        val best = candidates.firstOrNull { it.second.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull { it.first.sessionToken == current?.sessionToken }
        if (best == null || best.second.state == PlaybackState.STATE_STOPPED ||
            best.second.state == PlaybackState.STATE_NONE || best.second.state == PlaybackState.STATE_ERROR) {
            current = null
            changed(null)
            return
        }
        val (controller, state, metadata) = best
        current = controller
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val matching = lyric?.takeIf {
            (it.publisher().isNullOrBlank() || it.publisher() == controller.packageName) &&
                title.isNotBlank() && normalized(it.title()) == normalized(title)
        }
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 }
            ?: matching?.duration()?.coerceAtLeast(0) ?: 0
        val playing = state.state == PlaybackState.STATE_PLAYING
        val elapsed = if (playing && state.lastPositionUpdateTime > 0) {
            ((now - state.lastPositionUpdateTime).coerceAtLeast(0) * state.playbackSpeed).toLong()
        } else 0
        val position = (state.position.coerceAtLeast(0) + elapsed).coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        val key = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
            ?: (title + "|" + metadata.getString(MediaMetadata.METADATA_KEY_ARTIST))
        val cues = matching?.cues().orEmpty()
        val found = cues.binarySearchBy(position) { it.start() }
        val index = if (found >= 0) found else -found - 2
        changed(PlayingSong("${controller.sessionToken.hashCode()}:$key", title, position,
            duration, playing, state.actions,
            cues.getOrNull(index - 1), cues.getOrNull(index), cues.getOrNull(index + 1)))
    }

    @Suppress("DEPRECATION")
    private fun isMusic(packageName: String, metadata: MediaMetadata): Boolean {
        if (lyric?.publisher() == packageName) return true
        if (!metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).isNullOrBlank() ||
            !metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).isNullOrBlank()) return true
        return categories.getOrPut(packageName) {
            val info = runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
            info?.category == ApplicationInfo.CATEGORY_AUDIO
        }
    }

    fun previous() { current?.transportControls?.skipToPrevious() }
    fun next() { current?.transportControls?.skipToNext() }
    fun toggle() {
        val controller = current ?: return
        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) controller.transportControls.pause()
        else controller.transportControls.play()
    }

    override fun close() {
        closed = true
        BackScreen.mainHandler.removeCallbacks(poll)
        connection.close()
        sessions = emptyList()
        current = null
    }

    private fun normalized(text: String) = text.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
}
