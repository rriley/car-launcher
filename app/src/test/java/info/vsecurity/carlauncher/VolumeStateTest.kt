package info.vsecurity.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeStateTest {
    @Test
    fun readsWhatTheCarSent() {
        // From the car's export: level 9, second argument 0x80000028.
        assertEquals(VolumeState(9, 40, false), VolumeState().after(515, 9, -2147483608))
    }

    @Test
    fun readsMute() {
        val state = VolumeState().after(515, Int.MIN_VALUE or 12, 40)
        assertEquals(VolumeState(12, 40, true), state)
    }

    @Test
    fun keepsTheMaxWhenNoneIsGiven() {
        assertEquals(30, VolumeState(5, 30).after(515, 6, 0).max)
    }

    @Test
    fun stepsWithinTheRange() {
        assertEquals(6, VolumeState(5, 40).stepped(up = true))
        assertEquals(4, VolumeState(5, 40).stepped(up = false))
        assertEquals(null, VolumeState(40, 40).stepped(up = true))
        assertEquals(null, VolumeState(0, 40).stepped(up = false))
        assertEquals(null, VolumeState().stepped(up = true))
    }

    @Test
    fun aStepUnmutesEvenAtTheEnd() {
        assertEquals(40, VolumeState(40, 40, muted = true).stepped(up = true))
    }

    @Test
    fun ignoresOtherMessages() {
        val state = VolumeState(5, 40)
        assertEquals(state, state.after(514, 6, 0))
    }
}
