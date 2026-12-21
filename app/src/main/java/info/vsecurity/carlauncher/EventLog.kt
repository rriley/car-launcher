package info.vsecurity.carlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last few system events, for the diagnostics export. It survives restarts.
 *
 * Off since 0.4.11: the launcher works, so nothing needs watching. Set [ENABLED] to true to turn
 * it back on while chasing a problem in the car; the calls to [add] are all still in place.
 */
class EventLog(context: Context) {
    private val prefs = context.getSharedPreferences("events", Context.MODE_PRIVATE)

    init {
        // Lines from when it was on would only look current in the export.
        if (!ENABLED) prefs.edit().clear().apply()
    }

    @SuppressLint("ApplySharedPref") // commit() on purpose, see below.
    @Synchronized
    fun add(text: String) {
        if (!ENABLED) return
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        // Time since power-on tells a real reboot from waking up.
        val line = "$time up ${SystemClock.elapsedRealtime() / 1000}s: $text"
        // Written at once: the firmware kills this app at times, and lines still waiting to be
        // written would be lost with it. Events are rare, so the short disk write is fine.
        prefs.edit().putString(KEY, (lines() + line).takeLast(MAX_LINES).joinToString("\n")).commit()
    }

    fun lines(): List<String> =
        if (ENABLED) prefs.getString(KEY, null)?.split("\n").orEmpty() else emptyList()

    companion object {
        const val ENABLED = false


        private const val KEY = "lines"
        private const val MAX_LINES = 150
    }
}
