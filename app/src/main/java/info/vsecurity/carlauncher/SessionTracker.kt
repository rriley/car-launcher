package info.vsecurity.carlauncher

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Remembers when each media session last changed, for as long as the launcher runs.
 *
 * The stock Bluetooth app leaves old sessions behind, some frozen as "playing", and Android
 * lists those above the live one. Only the live one ever changes, so the session that changed
 * last is the live one. Neither Android's order nor its timestamps can tell: it stamps a
 * playing session's state with the time it is read.
 */
class SessionTracker(private val context: Context) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val changed = HashMap<MediaSession.Token, Long>()
    private val watched = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var started = false

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    /** Needs Notification access; does nothing without it, and nothing when already running. */
    fun start() {
        if (started) return
        val component = ComponentName(context, MediaListenerService::class.java)
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            watch(manager.getActiveSessions(component))
            started = true
        } catch (_: SecurityException) {
            // No Notification access yet; the home screen calls again later.
        }
    }

    /** When [token]'s session last changed (elapsed-realtime ms), or 0 if not seen to. */
    fun lastChanged(token: MediaSession.Token): Long = changed[token] ?: 0

    private fun watch(sessions: List<MediaController>) {
        val tokens = sessions.map { it.sessionToken }.toSet()
        for (token in watched.keys - tokens) {
            watched.remove(token)?.let { (controller, callback) -> controller.unregisterCallback(callback) }
            changed.remove(token)
        }
        for (controller in sessions) {
            val token = controller.sessionToken
            if (token in watched) continue
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = mark(token)
                override fun onMetadataChanged(metadata: MediaMetadata?) = mark(token)
            }
            controller.registerCallback(callback, handler)
            watched[token] = controller to callback
        }
    }

    private fun mark(token: MediaSession.Token) {
        changed[token] = SystemClock.elapsedRealtime()
    }
}
