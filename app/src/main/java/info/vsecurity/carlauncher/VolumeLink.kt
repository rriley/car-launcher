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
 * - 515,1,level sets the level and 515,0,1 or 515,0,0 mutes or unmutes, as the slider and the mute
 *   button of the stock service's own volume window do, on channel 16. Setting a level unmutes;
 * - the MCU's virtual volume keys, message 513, argument 1, then 1 for up or 2 for down, also on
 *   channel 16, work too, but make the stock volume window pop up. They are only the fallback for
 *   when the level is unknown.
 */
class VolumeLink(private val log: (String) -> Unit, private val onChange: () -> Unit) {
    var state = VolumeState()
        private set

    /** Set after a change, so the level the MCU answers with gets logged. */
    private var awaitingReport = false

    /** The level last set, until the MCU is asked again: reports of earlier steps may still come. */
    private var wanted: Int? = null
    private var status = "not opened"
    private var listener: Any? = null
    private var keys: Any? = null

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (listener == null) return
            if (awaitingReport && msg.what == VolumeState.MESSAGE) {
                awaitingReport = false
                log("volume reported: ${msg.arg1},${msg.arg2}")
            }
            val next = state.after(msg.what, msg.arg1, msg.arg2)
            if (next != state) {
                state = next
                onChange()
            }
        }
    }

    private val closeKeys = Runnable { closeKeys() }
    private val query = Runnable { query() }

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
            query()
        } catch (_: ClassNotFoundException) {
            status = "not a TopWay unit"
        } catch (e: Throwable) { // Firmware code: anything can come out of it, Errors included.
            status = "failed: ${e.cause ?: e}"
            close()
        }
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        awaitingReport = false
        wanted = null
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
        if (state.level == null) {
            write(KEY_MESSAGE, 1, if (up) KEY_UP else KEY_DOWN)
            return
        }
        setLevel(state.copy(level = wanted ?: state.level).stepped(up) ?: return)
        onChange()
    }

    /** Sets the level at once. The slider shows it by itself, so this does not call [onChange]. */
    fun setLevel(level: Int) {
        if (state.level == null) return
        val goal = level.coerceIn(0, state.max)
        if (!write(VolumeState.MESSAGE, VolumeState.SET_LEVEL, goal)) return
        // Shown straight away; the MCU's own answer replaces it.
        state = state.copy(level = goal, muted = false)
        wanted = goal
        querySoon()
    }

    fun toggleMute() {
        if (state.level == null) return
        val mute = !state.muted
        val sent = write(VolumeState.MESSAGE, VolumeState.SET_MUTE, if (mute) 1 else 0)
        log("mute $mute: ${if (sent) "sent" else "not sent"}, $status")
        querySoon()
    }

    private fun querySoon() {
        handler.removeCallbacks(query)
        handler.postDelayed(query, QUERY_DELAY_MS)
        awaitingReport = false
    }

    /** Asks the MCU for the volume. The first time is on opening, the others follow a change. */
    private fun query() {
        wanted = null
        val util = listener ?: return
        try {
            util.javaClass.getMethod("write", Int::class.java, Int::class.java)
                .invoke(util, VolumeState.MESSAGE, VolumeState.QUERY)
            awaitingReport = true
        } catch (e: Throwable) {
            status = "volume query failed: ${e.cause ?: e}"
        }
    }

    /** Sends one command on the stock service's channel. Returns whether it went out. */
    private fun write(message: Int, arg1: Int, arg2: Int): Boolean {
        try {
            // If channel 16 will not open, the listening channel also reaches the MCU.
            val util = keys ?: openKeys() ?: listener ?: return false
            val result = util.javaClass
                .getMethod("write", Int::class.java, Int::class.java, Int::class.java)
                .invoke(util, message, arg1, arg2)
            status = "$message,$arg1,$arg2 returned $result"
            handler.removeCallbacks(closeKeys)
            handler.postDelayed(closeKeys, KEYS_IDLE_MS)
            return true
        } catch (_: ClassNotFoundException) {
        } catch (e: Throwable) {
            status = "$message,$arg1,$arg2 failed: ${e.cause ?: e}"
        }
        return false
    }

    private fun openKeys(): Any? {
        val type = Class.forName("android.tw.john.TWUtil")
        val util = type.getConstructor(Int::class.java).newInstance(KEY_CHANNEL)
        val opened = type.getMethod("open", ShortArray::class.java)
            .invoke(util, shortArrayOf(KEY_MESSAGE.toShort(), VolumeState.MESSAGE.toShort()))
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
        const val QUERY_DELAY_MS = 500L
        const val KEYS_IDLE_MS = 3000L
    }
}
