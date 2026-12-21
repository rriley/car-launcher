package info.vsecurity.carlauncher

import android.os.Handler
import android.os.Looper
import android.os.Message
import java.util.TreeMap

/**
 * The built-in radio on TopWay head units, through their system class android.tw.john.TWUtil.
 * The class only exists in that firmware, so it is reached by reflection and [open] does nothing
 * elsewhere. Message numbers are those used by the open-source TopWay radio apps.
 *
 * Only status queries and seek are ever sent. Do not add others lightly: 1025,0 for example
 * starts an automatic scan that overwrites every saved station.
 */
class RadioLink(private val onChange: () -> Unit) {
    var tuner = TunerState()
        private set

    /** What the firmware answered, for the diagnostics export. */
    var status = "not opened"
        private set
    private val seen = TreeMap<String, String>()

    private var link: Any? = null
    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (link == null) return
            if (seen.size < 60) seen["${msg.what}/${msg.arg1 and 0xFF}"] = "${msg.arg1},${msg.arg2}"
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
            for (message in listOf(TunerState.FOCUS, TunerState.TUNER, TunerState.RDS)) {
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

    fun seek(up: Boolean) = try {
        send(TunerState.TUNER, 1, if (up) 0 else 1)
    } catch (e: Throwable) {
        status = "seek failed: ${e.cause ?: e}"
    }

    fun describe() = "$status; on: ${tuner.on}; messages: $seen"

    private fun send(vararg values: Int) {
        val util = link ?: return
        val types = Array<Class<*>>(values.size) { Int::class.java }
        util.javaClass.getMethod("write", *types).invoke(util, *values.toTypedArray())
    }

    private companion object {
        const val TAG = "carlauncher"
        const val QUERY = 255
        /** 40448 is the head unit's audio source; it is only logged so far. */
        val MESSAGES = shortArrayOf(769, 1025, 1026, 1028, 1029, 40448.toShort())
    }
}
