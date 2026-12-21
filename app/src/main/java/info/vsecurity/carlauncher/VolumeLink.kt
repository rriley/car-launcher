package info.vsecurity.carlauncher

import android.os.Handler
import android.os.Looper
import android.os.Message

/**
 * The head unit's volume. On TopWay units the MCU's audio chip sets the volume: the stock service
 * holds Android's own music volume at a fixed level, so AudioManager cannot be used. Instead this
 * works as the stock apps do:
 * - the level comes in message 515 (see [VolumeState]), and 515,255 asks for it, as the stock
 *   status bar does;
 * - changes are the MCU's virtual volume keys, message 513, argument 1, then 1 for up or 2 for
 *   down, on channel 16, as the stock service sends for its "volumeup" and "volumedown" commands.
 *
 * The firmware has no command to set a level, so the slider presses the keys as many times as
 * needed.
 */
class VolumeLink(private val onChange: () -> Unit) {
    var state = VolumeState()
        private set

    /** Presses still to send for the slider, and which way. */
    private var pressesLeft = 0
    private var pressUp = true

    private var status = "not opened"
    private var listener: Any? = null
    private var keys: Any? = null

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (listener == null) return
            val next = state.after(msg.what, msg.arg1, msg.arg2)
            if (next != state) {
                state = next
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
            val result = type.getMethod("open", ShortArray::class.java)
                .invoke(util, shortArrayOf(VolumeState.MESSAGE.toShort()))
            status = "open returned $result"
            if (result != 0) return
            listener = util
            type.getMethod("start").invoke(util)
            type.getMethod("addHandler", String::class.java, Handler::class.java)
                .invoke(util, TAG, handler)
            type.getMethod("write", Int::class.java, Int::class.java)
                .invoke(util, VolumeState.MESSAGE, VolumeState.QUERY)
        } catch (_: ClassNotFoundException) {
            status = "not a TopWay unit"
        } catch (e: Throwable) { // Firmware code: anything can come out of it, Errors included.
            status = "failed: ${e.cause ?: e}"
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
        press(up)
    }

    /**
     * Moves to [level], from the slider. Sends exactly the presses needed, without waiting for
     * each report, which may come late.
     */
    fun moveTo(level: Int) {
        val now = state.level ?: return
        stopMoving()
        val goal = level.coerceIn(0, state.max)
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

    private fun press(up: Boolean) {
        try {
            // If channel 16 will not open, the listening channel also reaches the MCU.
            val util = keys ?: openKeys() ?: listener ?: return
            util.javaClass.getMethod("write", Int::class.java, Int::class.java, Int::class.java)
                .invoke(util, KEY_MESSAGE, 1, if (up) KEY_UP else KEY_DOWN)
            handler.removeCallbacks(closeKeys)
            handler.postDelayed(closeKeys, KEYS_IDLE_MS)
        } catch (_: ClassNotFoundException) {
        } catch (e: Throwable) {
            status = "volume key failed: ${e.cause ?: e}"
        }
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

    fun describe() = "$status; $state"

    private companion object {
        const val TAG = "carlauncher.volume"
        const val KEY_CHANNEL = 16
        const val KEY_MESSAGE = 513
        const val KEY_UP = 1
        const val KEY_DOWN = 2
        const val STEP_MS = 120L
        const val KEYS_IDLE_MS = 3000L
    }
}
