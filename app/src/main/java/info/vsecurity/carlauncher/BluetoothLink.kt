package info.vsecurity.carlauncher

/**
 * Music buttons for the stock Bluetooth app (com.tw.bt) on TopWay units. That app ignores
 * Android's media commands, and attaches its media key handler only on some firmware, so the
 * buttons do what its own on-screen buttons do: send one command through TWUtil channel 8.
 * Found in its code: next is 20,2, play/pause 20,0, previous 20,3.
 *
 * The channel is opened for one command and closed again. It is never started, so nothing
 * the Bluetooth app expects to receive is read away from it.
 */
object BluetoothLink {
    enum class Button(val code: Int) { PLAY_PAUSE(0), NEXT(2), PREVIOUS(3) }

    private const val CHANNEL = 8
    private const val MUSIC_COMMAND = 20

    /** The Bluetooth app's own settings for opening the channel. */
    private val MESSAGES = shortArrayOf(262, 267, 274, 513, 515, 769, 1296, -25080, -25059)
    private const val SPEED = 115_200

    /** Returns what happened, for the event log. */
    fun press(button: Button): String = try {
        val type = Class.forName("android.tw.john.TWUtil")
        val util = type.getConstructor(Int::class.java).newInstance(CHANNEL)
        val opened = type.getMethod("open", ShortArray::class.java, Int::class.java)
            .invoke(util, MESSAGES, SPEED)
        if (opened != 0) {
            "Bluetooth channel busy (open returned $opened)"
        } else {
            try {
                val written = type.getMethod("write", Int::class.java, Int::class.java)
                    .invoke(util, MUSIC_COMMAND, button.code)
                "sent ${button.name} to Bluetooth (write returned $written)"
            } finally {
                type.getMethod("close").invoke(util)
            }
        }
    } catch (_: ClassNotFoundException) {
        "not a TopWay unit"
    } catch (e: Throwable) { // Firmware code: anything can come out of it, Errors included.
        "Bluetooth command failed: ${e.cause ?: e}"
    }
}
