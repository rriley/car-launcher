package info.vsecurity.carlauncher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

class LauncherApp : Application() {
    lateinit var apps: AppRepository
        private set
    lateinit var tiles: Tiles
        private set

    lateinit var events: EventLog
        private set
    lateinit var sessions: SessionTracker
        private set

    /** What the radio said while the home screen was last open, for the export. */
    var radioReport = "home screen not opened yet"

    /** What the volume link learned while the home screen was last open, for the export. */
    var volumeReport = "home screen not opened yet"

    /** How drawing the map went while the home screen was last open, for the export. */
    var mapReport = "home screen not opened yet"

    /** How the last update or failed check went, for the export. Saved, as an update restarts the app. */
    var updateReport: String
        get() = updatePrefs.getString("report", null) ?: "none yet"
        set(value) = updatePrefs.edit().putString("report", value).apply()
    private val updatePrefs by lazy { getSharedPreferences("update", MODE_PRIVATE) }

    /**
     * Whether the head unit is in night mode, which follows the headlights. Remembered, so the
     * right colours show at once after a restart. Night until a unit says otherwise.
     */
    var night: Boolean
        get() = screenPrefs.getBoolean("night", true)
        set(value) = screenPrefs.edit().putBoolean("night", value).apply()
    private val screenPrefs by lazy { getSharedPreferences("screen", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        events = EventLog(this)
        sessions = SessionTracker(this).also { it.start() }
        tiles = Tiles(this)
        apps = AppRepository(this)
        apps.start()
        followMirroringStatus()
        events.add("launcher started")
    }

    /**
     * Whether Tlink5 last said its sound started (MAIN_AUDIO_START) or stopped, or null when it
     * has said neither since a phone connected.
     */
    var mirroringAudio: Boolean? = null
        private set
    private val mirroringListeners = mutableSetOf<() -> Unit>()

    fun addMirroringListener(listener: () -> Unit) {
        mirroringListeners += listener
    }

    fun removeMirroringListener(listener: () -> Unit) {
        mirroringListeners -= listener
    }

    /** Tlink5 broadcasts its status, including when its sound starts and stops. The card needs it. */
    private fun followMirroringStatus() {
        val receiver = object : BroadcastReceiver() {
            private var last: String? = null

            override fun onReceive(context: Context, intent: Intent) {
                // Tlink5 also sends many messages without a status; they say nothing useful.
                if (intent.getStringExtra("status") == null) return
                val status = "Tlink5: ${intent.getStringExtra("status")}, " +
                    "mode ${intent.getStringExtra("phoneMode")}, extras ${intent.extras?.keySet()?.joinToString()}"
                if (status != last) events.add(status)
                last = status
                val audio = when (intent.getStringExtra("status")) {
                    "MAIN_AUDIO_START" -> true
                    "MAIN_AUDIO_STOP" -> false
                    "CONNECTED", "DISCONNECT", "DISCONNECTED" -> null
                    else -> return
                }
                mirroringAudio = audio
                mirroringListeners.toList().forEach { it() }
            }
        }
        registerReceiver(receiver, IntentFilter(NowPlaying.MIRRORING_PACKAGE))
    }
}
