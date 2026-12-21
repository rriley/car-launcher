package info.vsecurity.carlauncher

/**
 * Finds which head unit message carries the volume level. The firmware's volume message is not
 * known, so every message the MCU sends is watched: a value that goes up by exactly one right
 * after our volume-up key, or down by one after volume-down, is a vote for that value, and any
 * other change is a vote against. Two votes and no rival with a different value make it the
 * volume from then on.
 *
 * A value is named "what.field", for example "515.a1" for the first argument of message 515.
 */
class VolumeLearner(source: String? = null, level: Int? = null) {
    var source = source
        private set
    var level = level
        private set

    private val last = HashMap<String, Int>()
    private val votes = LinkedHashMap<String, Int>()
    private var pressDirection = 0
    private var pressedAt = 0L
    /** One vote per key at most, however many messages follow it. */
    private val voted = HashSet<String>()

    fun pressed(up: Boolean, now: Long) {
        pressDirection = if (up) 1 else -1
        pressedAt = now
        voted.clear()
    }

    /** Returns true when the level or the source changed. */
    fun message(what: Int, arg1: Int, arg2: Int, bytes: ByteArray?, now: Long): Boolean {
        val values = fields(what, arg1, arg2, bytes)
        val recent = pressDirection != 0 && now - pressedAt in 0..WINDOW_MS
        for ((name, value) in values) {
            val before = last.put(name, value)
            if (before == null || value == before) continue
            if (recent && value - before == pressDirection && voted.add(name)) {
                votes[name] = (votes[name] ?: 0) + 1
            } else {
                // Moved some other way: probably not the volume. The volume can move by itself
                // too, from the steering wheel, but rarely compared with our own presses.
                votes[name] = (votes[name] ?: 0) - 1
            }
        }
        val before = this.source to this.level
        if (this.source == null) {
            val leaders = votes.filterValues { it >= VOTES_NEEDED }.keys
                .filter { last[it] in 0..MAX_LEVEL }
            // A level and its low byte look the same: take the plainer one. Different values
            // that both moved are a coincidence still to be settled by the next press.
            if (leaders.map { last[it] }.distinct().size == 1) this.source = leaders.firstOrNull()
        }
        values[this.source]?.takeIf { it in 0..MAX_LEVEL }?.let { level = it }
        return (this.source to this.level) != before
    }

    private fun fields(what: Int, arg1: Int, arg2: Int, bytes: ByteArray?): Map<String, Int> {
        val values = linkedMapOf(
            "$what.a1" to arg1,
            "$what.a2" to arg2,
            // A level is often packed with flags, such as mute, in the higher bits.
            "$what.a1lo" to (arg1 and 0xFF),
            "$what.a2lo" to (arg2 and 0xFF),
        )
        bytes?.take(MAX_BYTES)?.forEachIndexed { i, b -> values["$what.b$i"] = b.toInt() and 0xFF }
        return values
    }

    companion object {
        const val WINDOW_MS = 1500L
        const val VOTES_NEEDED = 2
        /** Anything higher is not a volume level. */
        const val MAX_LEVEL = 100
        private const val MAX_BYTES = 8
    }
}
