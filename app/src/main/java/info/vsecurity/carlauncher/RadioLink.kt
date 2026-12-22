package info.vsecurity.carlauncher

import android.os.Handler
import android.os.Looper
import android.os.Message
import java.util.TreeMap

/**
 * The built-in radio on TopWay head units, through their system class android.tw.john.TWUtil.
 * The class only exists in that firmware, so it is reached by reflection and [open] does nothing
 * elsewhere. Message numbers are those used by the TopWay radio apps credited in README.md.
 *
 * Only status queries, seek and "tune to a saved station" are ever sent. Do not add others lightly:
 * 1025,0 for example starts an automatic scan that overwrites every saved station.
 *
 * It also passes on the unit's day or night report, which follows the headlights.
 */
class RadioLink(
    private val log: (String) -> Unit,
    private val onNight: (Boolean) -> Unit,
    private val onChange: () -> Unit,
) {
    var tuner = TunerState()
        private set

    /** What the firmware answered, for the diagnostics export. */
    var status = "not opened"
        private set
    private val seen = TreeMap<String, String>()

    /** The last day or night report. Kept while closed, so only a change is logged. */
    private var nightReport: String? = null

    private var link: Any? = null
    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (link == null) return
            if (seen.size < 60) seen["${msg.what}/${msg.arg1 and 0xFF}"] = "${msg.arg1},${msg.arg2}"
            if (msg.what == NIGHT) {
                logNight("${msg.arg1},${msg.arg2}")
                onNight(msg.arg1 == 1)
            }
            val next = tuner.after(msg.what, msg.arg1, msg.arg2, msg.obj as? String)
            if (next != tuner) {
                tuner = next
                onChange()
            }
        }
    }

    fun open() {
        if (link != null) return
        tuner = TunerState()
        try {
            val type = Class.forName("android.tw.john.TWUtil")
            val util = type.getConstructor(Int::class.java).newInstance(1)
            val result = type.getMethod("open", ShortArray::class.java).invoke(util, MESSAGES)
            status = "open returned $result"
            if (result != 0) return
            link = util
            type.getMethod("start").invoke(util)
            type.getMethod("addHandler", String::class.java, Handler::class.java)
                .invoke(util, TAG, handler)
            for (message in listOf(TunerState.FOCUS, TunerState.TUNER, TunerState.RDS, NIGHT)) {
                send(message, QUERY)
            }
        } catch (_: ClassNotFoundException) {
            status = "not a TopWay unit"
        } catch (e: Throwable) { // Firmware code: anything can come out of it, Errors included.
            status = "failed: ${e.cause ?: e}"
            close()
        }
    }

    fun close() {
        val util = link ?: return
        link = null
        handler.removeCallbacksAndMessages(null)
        try {
            util.javaClass.getMethod("removeHandler", String::class.java).invoke(util, TAG)
            util.javaClass.getMethod("stop").invoke(util)
            util.javaClass.getMethod("close").invoke(util)
        } catch (e: Throwable) {
            status = "close failed: ${e.cause ?: e}"
        }
    }

    /** Searches for the next station with a signal. Returns what happened, for the event log. */
    fun seek(up: Boolean) = command(TunerState.TUNER, 1, if (up) 0 else 1)

    /**
     * Tunes to the next saved station, or seeks when none is known. The command is the one the
     * stock radio code (inside com.tw.bt) sends for its next and previous buttons.
     */
    fun preset(up: Boolean): String {
        val index = tuner.presetAfter(up)
        val band = tuner.band
        if (index == null || band == null) return seek(up)
        return command(TunerState.PRESET, index, band)
    }

    private fun logNight(report: String) {
        if (report == nightReport) return
        nightReport = report
        log("night mode report: $report")
    }

    private fun command(vararg values: Int): String = try {
        "sent ${values.joinToString(",")} to the radio (write returned ${send(*values)})"
    } catch (e: Throwable) {
        "radio command ${values.joinToString(",")} failed: ${e.cause ?: e}".also { status = it }
    }

    fun describe() = "$status; on: ${tuner.on}; band: ${tuner.band}; preset: ${tuner.preset}; messages: $seen"

    private fun send(vararg values: Int): Any? {
        val util = link ?: return "nothing, not open"
        val types = Array<Class<*>>(values.size) { Int::class.java }
        return util.javaClass.getMethod("write", *types).invoke(util, *values.toTypedArray())
    }

    private companion object {
        const val TAG = "carlauncher"
        const val QUERY = 255
        /**
         * Argument 1 is 1 in night mode; argument 2 holds the day and the night brightness. Only
         * ever query it: any other first argument sets the screen's brightness.
         */
        const val NIGHT = 516
        /** 40448 is the head unit's audio source; it is only logged so far. */
        val MESSAGES = shortArrayOf(769, 1025, 1026, 1028, 1029, NIGHT.toShort(), 40448.toShort())
    }
}
