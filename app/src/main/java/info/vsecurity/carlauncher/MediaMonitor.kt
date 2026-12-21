package info.vsecurity.carlauncher

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/** Follows whichever app is playing, and controls it. */
class MediaMonitor(private val context: Context, private val onChange: (State) -> Unit) {
    data class State(
        val hasAccess: Boolean,
        val source: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val art: Bitmap? = null,
        val playing: Boolean = false,
    )

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controllers = emptyList<MediaController>()

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { setControllers(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
    }

    private fun hasAccess() = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(component)

    fun start() {
        stop()
        if (hasAccess()) {
            try {
                manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
                setControllers(manager.getActiveSessions(component))
                return
            } catch (_: SecurityException) {
                // Access was withdrawn just now.
            }
        }
        publish()
    }

    fun stop() {
        manager.removeOnActiveSessionsChangedListener(sessionsListener)
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
    }

    fun previous() = control(KeyEvent.KEYCODE_MEDIA_PREVIOUS) { it.skipToPrevious() }

    fun next() = control(KeyEvent.KEYCODE_MEDIA_NEXT) { it.skipToNext() }

    fun playPause() {
        val playing = current()?.isPlaying() == true
        control(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { if (playing) it.pause() else it.play() }
    }

    private fun control(keyCode: Int, action: (MediaController.TransportControls) -> Unit) {
        val controller = current()
        if (controller != null) {
            action(controller.transportControls)
        } else {
            // Works without Notification access: Android passes the key to the last player.
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun setControllers(new: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = new
        controllers.forEach { it.registerCallback(callback, handler) }
        publish()
    }

    /** The app that is playing, otherwise the most recent one that has a track loaded. */
    private fun current(): MediaController? =
        controllers.firstOrNull { it.isPlaying() } ?: controllers.firstOrNull { it.metadata != null }

    private fun MediaController.isPlaying() = when (playbackState?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
        else -> false
    }

    private fun publish() {
        val controller = current()
        if (controller == null) {
            onChange(State(hasAccess = hasAccess()))
            return
        }
        val data = controller.metadata
        onChange(
            State(
                hasAccess = true,
                source = appName(controller.packageName),
                title = data.text(MediaMetadata.METADATA_KEY_TITLE)
                    ?: data.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                artist = data.text(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: data.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: data.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                art = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: data?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
                playing = controller.isPlaying(),
            ),
        )
    }

    private fun MediaMetadata?.text(key: String) =
        this?.getText(key)?.toString()?.takeIf { it.isNotBlank() }

    private fun appName(packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) {
        packageName
    }
}
