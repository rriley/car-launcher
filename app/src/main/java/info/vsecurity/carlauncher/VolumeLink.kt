package info.vsecurity.carlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import java.util.TreeMap

/**
 * The head unit's volume. On TopWay units the MCU's audio chip sets the volume: the stock service
 * holds Android's own music volume at a fixed level, so AudioManager cannot be used. Instead this
 * presses the MCU's virtual volume keys, as the stock service does for its "volumeup" and
 * "volumedown" commands: message 513, argument 1, then 1 for up or 2 for down, on its channel 16.
 *
 * Which message reports the level is not known, so [VolumeLearner] works it out from what the
 * MCU says after our own key presses. Only listening and the two keys are ever used: nothing
 * here sets a level directly, so a wrong guess can never make the sound jump.
 */
class VolumeLink(context: Context, private val onChange: () -> Unit) {
    private val prefs = context.getSharedPreferences("volume", Context.MODE_PRIVATE)
    private val events = (context.applicationContext as LauncherApp).events

    val learner = VolumeLearner(
        prefs.getString(KEY_SOURCE, null),
        prefs.getInt(KEY_LEVEL, -1).takeIf { it >= 0 },
    )

    /** The highest level seen so far, at least [DEFAULT_MAX], which is common on these units. */
    val max get() = maxOf(DEFAULT_MAX, prefs.getInt(KEY_MAX, 0), learner.level ?: 0)

    /** Presses still to send for the slider, and which way. */
    private var pressesLeft = 0
    private var pressUp = true

    private var status = "not opened"
    private val seen = TreeMap<String, String>()
    private var listener: Any? = null
    private var keys: Any? = null

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (listener == null) return
            val bytes = msg.obj as? ByteArray
            if (seen.size < MAX_SEEN) {
                seen["${msg.what}"] = "${msg.arg1},${msg.arg2}" +
                    (bytes?.take(8)?.joinToString(",", " [", "]") { (it.toInt() and 0xFF).toString() } ?: "")
            }
            val oldSource = learner.source
            if (learner.message(msg.what, msg.arg1, msg.arg2, bytes, SystemClock.elapsedRealtime())) {
                if (oldSource == null && learner.source != null) {
                    events.add("volume found in message ${learner.source}, level ${learner.level}")
                }
                save()
                onChange()
            }
        }
    }

    private val closeKeys = Runnable { closeKeys() }
    private val nextPress = Runnable { pressNext() }

    fun open() {
        if (listener != null) return
        try {
            val type = Class.forName("android.tw.john.TWUtil")
            // Channel 1, which the radio also shares without trouble. Channel 16, the stock
            // service's own, is never started here, so its key messages are not read away from it.
            val util = type.getConstructor(Int::class.java).newInstance(1)
            val result = type.getMethod("open", ShortArray::class.java).invoke(util, LISTEN)
            status = "listen open returned $result"
            if (result != 0) return
            listener = util
            type.getMethod("start").invoke(util)
            type.getMethod("addHandler", String::class.java, Handler::class.java)
                .invoke(util, TAG, handler)
        } catch (_: ClassNotFoundException) {
            status = "not a TopWay unit"
        } catch (e: Throwable) { // Firmware code: anything can come out of it, Errors included.
            status = "listen failed: ${e.cause ?: e}"
            close()
        }
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        pressesLeft = 0
        closeKeys()
        val util = listener ?: return
        listener = null
        try {
            util.javaClass.getMethod("removeHandler", String::class.java).invoke(util, TAG)
            util.javaClass.getMethod("stop").invoke(util)
            util.javaClass.getMethod("close").invoke(util)
        } catch (e: Throwable) {
            status = "close failed: ${e.cause ?: e}"
        }
    }

    /** One step, from the − and + buttons. */
    fun step(up: Boolean) {
        stopMoving()
        val result = press(up)
        // Logged while still learning, to show in the export what the MCU said back.
        if (learner.source == null) events.add("volume ${if (up) "up" else "down"}: $result")
    }

    /**
     * Moves to [level], from the slider. Needs the level to be known. Sends exactly the presses
     * needed, without waiting for each report, which may come late or not at all.
     */
    fun moveTo(level: Int) {
        val now = learner.level ?: return
        stopMoving()
        val goal = level.coerceIn(0, max)
        pressesLeft = kotlin.math.abs(goal - now)
        pressUp = goal > now
        pressNext()
    }

    private fun pressNext() {
        if (pressesLeft <= 0) return
        pressesLeft--
        press(pressUp)
        if (pressesLeft > 0) handler.postDelayed(nextPress, STEP_MS)
    }

    private fun stopMoving() {
        pressesLeft = 0
        handler.removeCallbacks(nextPress)
    }

    private fun press(up: Boolean): String = try {
        learner.pressed(up, SystemClock.elapsedRealtime())
        val util = keys ?: openKeys()
        val written = if (util != null) {
            util.javaClass.getMethod("write", Int::class.java, Int::class.java, Int::class.java)
                .invoke(util, KEY_MESSAGE, 1, if (up) KEY_UP else KEY_DOWN)
        } else {
            // Channel 16 would not open: try the listening channel, which also reaches the MCU.
            val other = listener ?: return "no channel open ($status)"
            other.javaClass.getMethod("write", Int::class.java, Int::class.java, Int::class.java)
                .invoke(other, KEY_MESSAGE, 1, if (up) KEY_UP else KEY_DOWN)
        }
        handler.removeCallbacks(closeKeys)
        handler.postDelayed(closeKeys, KEYS_IDLE_MS)
        "sent on channel ${if (util != null) KEY_CHANNEL else 1}, write returned $written"
    } catch (_: ClassNotFoundException) {
        "not a TopWay unit"
    } catch (e: Throwable) {
        "volume key failed: ${e.cause ?: e}"
    }

    private fun openKeys(): Any? {
        val type = Class.forName("android.tw.john.TWUtil")
        val util = type.getConstructor(Int::class.java).newInstance(KEY_CHANNEL)
        val opened = type.getMethod("open", ShortArray::class.java)
            .invoke(util, shortArrayOf(KEY_MESSAGE.toShort()))
        if (opened != 0) {
            status = "key channel open returned $opened"
            return null
        }
        keys = util
        return util
    }

    private fun closeKeys() {
        val util = keys ?: return
        keys = null
        try {
            util.javaClass.getMethod("close").invoke(util)
        } catch (_: Throwable) {
        }
    }

    private fun save() {
        prefs.edit()
            .putString(KEY_SOURCE, learner.source)
            .putInt(KEY_LEVEL, learner.level ?: -1)
            .putInt(KEY_MAX, maxOf(prefs.getInt(KEY_MAX, 0), learner.level ?: 0))
            .apply()
    }

    fun describe() = "$status; source: ${learner.source}, level: ${learner.level}/$max; " +
        "messages: $seen"

    companion object {
        private const val TAG = "carlauncher.volume"
        private const val KEY_CHANNEL = 16
        private const val KEY_MESSAGE = 513
        private const val KEY_UP = 1
        private const val KEY_DOWN = 2
        private const val STEP_MS = 120L
        private const val KEYS_IDLE_MS = 3000L
        private const val MAX_SEEN = 40
        const val DEFAULT_MAX = 40

        private const val KEY_SOURCE = "source"
        private const val KEY_LEVEL = "level"
        private const val KEY_MAX = "max"

        /** The audio messages the stock service listens for, and their neighbours. */
        val LISTEN = (513..527).map { it.toShort() }.toShortArray()

        /** Forgets what was learned, from the diagnostics screen. */
        fun forget(context: Context) =
            context.getSharedPreferences("volume", Context.MODE_PRIVATE).edit().clear().apply()
    }
}
