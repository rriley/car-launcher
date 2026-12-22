package info.vsecurity.carlauncher

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import info.vsecurity.carlauncher.NowPlaying.Choice
import info.vsecurity.carlauncher.NowPlaying.Target

/** Follows whatever is playing, and controls it. */
class MediaMonitor(
    private val context: Context,
    /** The head unit's day or night report. It arrives over the radio's link. */
    onNight: (Boolean) -> Unit,
    private val onChange: (State) -> Unit,
) {
    data class State(
        val hasAccess: Boolean,
        val source: String? = null,
        val title: String? = null,
        val artist: String? = null,
        val art: Bitmap? = null,
        val playing: Boolean = false,
        /** The radio can seek, but has no pause. */
        val canPause: Boolean = true,
    )

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val component = ComponentName(context, MediaListenerService::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controllers = emptyList<MediaController>()
    private val app = context.applicationContext as LauncherApp
    private val radio: RadioLink = RadioLink(app.events::add, onNight) { publish() }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { setControllers(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
    }

    /** Tlink5 never announces play or pause, but Android sees its sound start and stop. */
    private val audioCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            handler.removeCallbacks(publishLater)
            handler.postDelayed(publishLater, 400)
        }
    }
    private val publishLater = Runnable { publish() }
    private val mirroringListener: () -> Unit = { publish() }

    private fun hasAccess() = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(component)

    fun start() {
        stop()
        audio.registerAudioPlaybackCallback(audioCallback, handler)
        app.addMirroringListener(mirroringListener)
        app.sessions.start() // In case Notification access was granted since the launcher started.
        radio.open()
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
        app.radioReport = radio.describe()
        app.removeMirroringListener(mirroringListener)
        radio.close()
        audio.unregisterAudioPlaybackCallback(audioCallback)
        handler.removeCallbacks(publishLater)
        manager.removeOnActiveSessionsChangedListener(sessionsListener)
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
    }

    fun previous() {
        if (choose() == Choice.Radio) return logRadio(radio.preset(up = false))
        control(KeyEvent.KEYCODE_MEDIA_PREVIOUS, BluetoothLink.Button.PREVIOUS) { it.skipToPrevious() }
    }

    fun next() {
        if (choose() == Choice.Radio) return logRadio(radio.preset(up = true))
        control(KeyEvent.KEYCODE_MEDIA_NEXT, BluetoothLink.Button.NEXT) { it.skipToNext() }
    }

    /** Seeks when the card shows the radio. Returns false, doing nothing, for anything else. */
    fun seek(up: Boolean): Boolean {
        if (choose() != Choice.Radio) return false
        logRadio(radio.seek(up))
        return true
    }

    private fun logRadio(result: String) = app.events.add("button: $result")

    fun playPause() {
        val choice = choose()
        if (choice == Choice.Radio) return
        val playing = choice is Choice.App && controllers[choice.index].isPlaying()
        control(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, BluetoothLink.Button.PLAY_PAUSE) {
            if (playing) it.pause() else it.play()
        }
    }

    private fun control(
        keyCode: Int,
        bluetooth: BluetoothLink.Button,
        action: (MediaController.TransportControls) -> Unit,
    ) {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        val target = NowPlaying.target(choose(), sessions())
        val name = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_MEDIA_")
        app.events.add(
            "button $name: " + when (target) {
                is Target.Commands -> "command to ${controllers[target.index].packageName}"
                is Target.Keys -> "key to ${controllers[target.index].packageName}"
                Target.AnyApp -> "key to Android"
                Target.StockBluetooth -> BluetoothLink.press(bluetooth)
            },
        )
        when (target) {
            is Target.Commands -> action(controllers[target.index].transportControls)
            is Target.Keys -> with(controllers[target.index]) {
                dispatchMediaButtonEvent(down)
                dispatchMediaButtonEvent(up)
            }
            Target.AnyApp -> {
                // Works without Notification access too.
                audio.dispatchMediaKeyEvent(down)
                audio.dispatchMediaKeyEvent(up)
            }
            Target.StockBluetooth -> Unit // Sent above, so the log has its result.
        }
    }

    private fun setControllers(new: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = new
        controllers.forEach { it.registerCallback(callback, handler) }
        publish()
    }

    private fun sessions() = controllers.map {
        NowPlaying.Session(
            it.packageName, it.isPlaying(), it.metadata.title() != null,
            app.sessions.lastChanged(it.sessionToken),
        )
    }

    /** Tlink5 says when its sound starts and stops; until it has, go by whether anything plays. */
    private fun choose() = NowPlaying.choose(
        sessions(), radio.tuner.on, app.mirroringAudio ?: audio.isMusicActive,
    )

    private fun publish(): Unit = onChange(
        when (val choice = choose()) {
            is Choice.App -> appState(controllers[choice.index]).let { state ->
                // During Android Auto, the Bluetooth app's song is the phone's.
                val viaPhone = controllers[choice.index].packageName ==
                    NowPlaying.STOCK_BLUETOOTH_PACKAGE && NowPlaying.mirroring(sessions()) != null
                if (viaPhone) state.copy(source = context.getString(R.string.tile_carplay)) else state
            }
            Choice.Radio -> State(
                hasAccess = true,
                source = context.getString(R.string.tile_radio),
                title = radio.tuner.label,
                artist = radio.tuner.station,
                playing = true,
                canPause = false,
            )
            is Choice.Mirroring -> State(
                hasAccess = true,
                source = context.getString(R.string.tile_carplay),
                title = context.getString(
                    if (choice.playing) R.string.music_playing else R.string.music_paused,
                ),
                artist = context.getString(R.string.no_song_info),
                playing = choice.playing,
            )
            Choice.Nothing -> State(hasAccess = hasAccess())
        },
    )

    private fun appState(controller: MediaController): State {
        val data = controller.metadata
        return State(
            hasAccess = true,
            source = appName(controller.packageName),
            title = data.title(),
            artist = data.text(MediaMetadata.METADATA_KEY_ARTIST)
                ?: data.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: data.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            art = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: data?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            playing = controller.isPlaying(),
        )
    }

    private fun appName(packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) {
        packageName
    }
}

fun MediaController.isPlaying() = when (playbackState?.state) {
    PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
    else -> false
}

fun MediaMetadata?.title() =
    text(MediaMetadata.METADATA_KEY_TITLE) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

private fun MediaMetadata?.text(key: String) =
    this?.getText(key)?.toString()?.takeIf { it.isNotBlank() }
