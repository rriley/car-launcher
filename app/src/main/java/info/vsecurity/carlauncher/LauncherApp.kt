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

    /** What the radio said while the home screen was last open, for the export. */
    var radioReport = "home screen not opened yet"

    override fun onCreate() {
        super.onCreate()
        events = EventLog(this)
        tiles = Tiles(this)
        apps = AppRepository(this)
        apps.start()
        logMirroringStatus()
    }

    /** Tlink5 broadcasts its connection status. Only logged so far, to learn what it sends. */
    private fun logMirroringStatus() {
        val receiver = object : BroadcastReceiver() {
            private var last: String? = null

            override fun onReceive(context: Context, intent: Intent) {
                val status = "Tlink5: ${intent.getStringExtra("status")}, " +
                    "mode ${intent.getStringExtra("phoneMode")}, extras ${intent.extras?.keySet()?.joinToString()}"
                if (status != last) events.add(status)
                last = status
            }
        }
        registerReceiver(receiver, IntentFilter(NowPlaying.MIRRORING_PACKAGE))
    }
}
