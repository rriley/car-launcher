package info.vsecurity.carlauncher

import java.util.Locale

/** What the TopWay radio last told us. Pure Kotlin so it can be unit tested. */
data class TunerState(
    val on: Boolean = false,
    val am: Boolean = false,
    val frequency: Int = 0,
    val station: String? = null,
    /** 0 and 1 are FM, 2 is AM; null before the radio has reported it. */
    val band: Int? = null,
    /** Index of the saved station that is tuned, or -1. */
    val preset: Int = -1,
    /** Frequencies of this band's saved stations by index; 0 is an empty place. */
    val presets: Map<Int, Int> = emptyMap(),
    /** The radio is searching all stations and saving them over the presets. */
    val storing: Boolean = false,
) {
    /** For example "98.5 FM", or null before the radio has reported a frequency. */
    val label: String?
        get() = when {
            frequency <= 0 -> null
            am -> "$frequency AM"
            else -> String.format(Locale.US, "%.2f", frequency / 100.0).removeSuffix("0") + " FM"
        }

    fun after(what: Int, arg1: Int, arg2: Int, text: String?): TunerState = when (what) {
        FOCUS -> copy(on = arg1 == 1) // 0 is released, 3 is paused.
        TUNER -> when (arg1) {
            0 -> copy(storing = arg2 and STORING != 0)
            1 -> copy(am = arg2 == 2, band = arg2, preset = if (arg2 == band) preset else -1)
            2 -> copy(
                frequency = arg2,
                // The old station's name does not belong to a new frequency.
                station = text.clean() ?: station.takeIf { arg2 == frequency },
            )
            4 -> copy(preset = if (arg2 in 0 until PRESET_COUNT) arg2 else -1)
            else -> this
        }
        // The index is the low byte; RDS codes can sit above it.
        PRESET -> (arg1 and 0xFF).let {
            if (it < PRESET_COUNT) copy(presets = presets + (it to arg2)) else this
        }
        RDS -> text.clean()?.let { copy(station = it) } ?: this
        else -> this
    }

    /**
     * Index of the next saved station up or down, going round at the ends, or null when none can
     * be picked. Empty places are skipped, as the stock radio's own buttons do.
     */
    fun presetAfter(up: Boolean): Int? {
        if (band == null || storing) return null
        val saved = presets.filterValues { it > 0 }.keys.sorted()
        return if (up) {
            saved.firstOrNull { it > preset } ?: saved.firstOrNull()
        } else {
            saved.lastOrNull { it < preset } ?: saved.lastOrNull()
        }
    }

    private fun String?.clean() = this?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        const val FOCUS = 769
        const val TUNER = 1025
        const val PRESET = 1026
        const val RDS = 1028
        const val PRESET_COUNT = 18
        private const val STORING = 0x80
    }
}
