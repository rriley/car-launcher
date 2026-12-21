package info.vsecurity.carlauncher

import kotlin.math.roundToInt

/** Turns raw GPS speeds into the number on screen. Pure Kotlin so it can be unit tested. */
class SpeedFilter {
    private var lastFixMs: Long? = null
    private var kmh = 0

    fun onFix(metersPerSecond: Float, nowMs: Long) {
        val value = metersPerSecond * 3.6f
        // A position glitch, not driving. Skipped, so a run of them blanks the display.
        if (!value.isFinite() || value > MAX_KMH) return
        kmh = if (value < STANDSTILL_KMH) 0 else value.roundToInt()
        lastFixMs = nowMs
    }

    /** Speed in km/h, or null when the last fix is too old to trust. */
    fun current(nowMs: Long): Int? {
        val last = lastFixMs ?: return null
        return if (nowMs - last > STALE_MS) null else kmh
    }

    companion object {
        /** A parked car's GPS speed wanders a little; anything below this shows as 0. */
        const val STANDSTILL_KMH = 3f
        const val MAX_KMH = 250f
        const val STALE_MS = 4_000L
    }
}
