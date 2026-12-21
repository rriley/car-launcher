package info.vsecurity.carlauncher

import android.content.Context
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The last few system events, for the diagnostics export. It survives restarts. */
class EventLog(context: Context) {
    private val prefs = context.getSharedPreferences("events", Context.MODE_PRIVATE)

    @Synchronized
    fun add(text: String) {
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        // Time since power-on tells a real reboot from waking up.
        val line = "$time up ${SystemClock.elapsedRealtime() / 1000}s: $text"
        prefs.edit().putString(KEY, (lines() + line).takeLast(MAX_LINES).joinToString("\n")).apply()
    }

    fun lines(): List<String> = prefs.getString(KEY, null)?.split("\n").orEmpty()

    private companion object {
        const val KEY = "lines"
        const val MAX_LINES = 150
    }
}
