package info.vsecurity.carlauncher

/**
 * The head unit's volume as its MCU reports it, in message 515, the one the stock status bar reads.
 * The first argument holds the level, plus a top bit that is set while muted. The second one ends in
 * the highest level: on the car it was 0x80000028, so 40.
 */
data class VolumeState(val level: Int? = null, val max: Int = DEFAULT_MAX, val muted: Boolean = false) {
    fun after(what: Int, arg1: Int, arg2: Int): VolumeState {
        if (what != MESSAGE) return this
        val reportedMax = arg2 and 0xFF
        return VolumeState(
            level = arg1 and 0xFF,
            max = if (reportedMax > 0) reportedMax else max,
            muted = arg1 and MUTED != 0,
        )
    }

    /** The level one step up or down, or null when there is nothing to change. */
    fun stepped(up: Boolean): Int? {
        val goal = ((level ?: return null) + if (up) 1 else -1).coerceIn(0, max)
        // While muted even the same level is worth sending, because setting one unmutes.
        return goal.takeIf { it != level || muted }
    }

    companion object {
        const val MESSAGE = 515
        /** Sent as message 515's argument, asks the MCU to report the volume. */
        const val QUERY = 255

        /** Message 515's first argument when changing something; the second is the new value. */
        const val SET_MUTE = 0
        const val SET_LEVEL = 1
        const val DEFAULT_MAX = 40
        private const val MUTED = Int.MIN_VALUE // The top bit.
    }
}
