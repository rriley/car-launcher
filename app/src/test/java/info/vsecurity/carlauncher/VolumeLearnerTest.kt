package info.vsecurity.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeLearnerTest {
    private var time = 10_000L

    /** Presses a key and has the MCU answer with [level] on message 517, first argument. */
    private fun VolumeLearner.press(up: Boolean, level: Int, arg1: (Int) -> Int = { it }) {
        pressed(up, time)
        time += 100
        message(517, arg1(level), 0, null, time)
        time += 2_000
    }

    @Test
    fun learnsTheLevelAfterTwoMatchingPresses() {
        val learner = VolumeLearner()
        learner.press(up = true, level = 12) // First report: nothing to compare with yet.
        learner.press(up = true, level = 13)
        assertNull(learner.source)
        learner.press(up = false, level = 12)
        assertEquals("517.a1", learner.source)
        assertEquals(12, learner.level)
    }

    @Test
    fun findsALevelPackedWithFlags() {
        val learner = VolumeLearner()
        for ((up, level) in listOf(true to 12, true to 13, true to 14)) {
            learner.press(up, level) { 0x100 or it }
        }
        assertEquals("517.a1lo", learner.source)
        assertEquals(14, learner.level)
    }

    @Test
    fun ignoresValuesThatMoveWithoutAPress() {
        val learner = VolumeLearner()
        // A counter that ticks up on its own, now and then right after a press.
        for (tick in 0..5) learner.message(600, tick, 0, null, time + tick)
        learner.pressed(up = true, time + 10)
        learner.message(600, 6, 0, null, time + 20)
        learner.pressed(up = true, time + 3_000)
        learner.message(600, 7, 0, null, time + 3_010)
        assertNull(learner.source)
    }

    @Test
    fun ignoresChangesLongAfterThePress() {
        val learner = VolumeLearner()
        for (level in 12..15) {
            learner.pressed(up = true, time)
            learner.message(517, level, 0, null, time + VolumeLearner.WINDOW_MS + 1)
            time += 5_000
        }
        assertNull(learner.source)
    }

    @Test
    fun readsBytes() {
        val learner = VolumeLearner()
        for (level in 20 downTo 18) {
            learner.pressed(up = false, time)
            learner.message(523, 0, 0, byteArrayOf(1, level.toByte()), time + 50)
            time += 2_000
        }
        assertEquals("523.b1", learner.source)
        assertEquals(18, learner.level)
    }

    @Test
    fun keepsWhatWasLearnedAndFollowsTheSteeringWheel() {
        val learner = VolumeLearner(source = "517.a1", level = 10)
        learner.message(517, 9, 0, null, time) // No press of ours: the steering wheel.
        assertEquals(9, learner.level)
        learner.message(999, 50, 0, null, time) // Other messages leave it alone.
        assertEquals(9, learner.level)
    }
}
