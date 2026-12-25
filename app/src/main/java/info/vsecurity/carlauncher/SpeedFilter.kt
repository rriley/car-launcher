package info.vsecurity.carlauncher

import kotlin.math.roundToInt

/** Turns raw GPS speeds into the number on screen. Pure Kotlin so it can be unit tested. */
class SpeedFilter {
    private var lastFixMs: Long? = null
    private var kmh = 0f

    fun onFix(metersPerSecond: Float, nowMs: Long) {
        val value = metersPerSecond * 3.6f
        // A position glitch, not driving. Skipped, so a run of them blanks the display.
        if (!value.isFinite() || value > MAX_KMH) return
        kmh = if (value < STANDSTILL_KMH) 0f else value
        lastFixMs = nowMs
    }

    /** Speed in km/h or mph, or null when the last fix is too old to trust. */
    fun current(nowMs: Long, mph: Boolean = false): Int? {
        val last = lastFixMs ?: return null
        return if (nowMs - last > STALE_MS) null else (if (mph) kmh / KMH_PER_MPH else kmh).roundToInt()
    }

    companion object {
        /** A parked car's GPS speed wanders a little; anything below this shows as 0. */
        const val STANDSTILL_KMH = 3f
        const val KMH_PER_MPH = 1.609344f
        const val MAX_KMH = 250f
        const val STALE_MS = 4_000L
    }
}
