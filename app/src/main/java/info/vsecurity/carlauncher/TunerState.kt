package info.vsecurity.carlauncher

import java.util.Locale

/** What the TopWay radio last told us. Pure Kotlin so it can be unit tested. */
data class TunerState(
    val on: Boolean = false,
    val am: Boolean = false,
    val frequency: Int = 0,
    val station: String? = null,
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
            1 -> copy(am = arg2 == 2)
            2 -> copy(
                frequency = arg2,
                // The old station's name does not belong to a new frequency.
                station = text.clean() ?: station.takeIf { arg2 == frequency },
            )
            else -> this
        }
        RDS -> text.clean()?.let { copy(station = it) } ?: this
        else -> this
    }

    private fun String?.clean() = this?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        const val FOCUS = 769
        const val TUNER = 1025
        const val RDS = 1028
    }
}
