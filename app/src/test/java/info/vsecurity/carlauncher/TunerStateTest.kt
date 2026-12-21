package info.vsecurity.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerStateTest {
    @Test fun focusTurnsItOnAndOff() {
        assertTrue(TunerState().after(769, 1, 0, null).on)
        assertFalse(TunerState(on = true).after(769, 0, 0, null).on)
        assertFalse(TunerState(on = true).after(769, 3, 0, null).on)
    }

    @Test fun formatsFrequencies() {
        assertNull(TunerState().label)
        assertEquals("98.5 FM", TunerState(frequency = 9850).label)
        assertEquals("100.0 FM", TunerState(frequency = 10000).label)
        assertEquals("91.75 FM", TunerState(frequency = 9175).label)
        assertEquals("954 AM", TunerState(am = true, frequency = 954).label)
    }

    @Test fun stationNameFollowsTheFrequency() {
        val tuned = TunerState().after(1025, 2, 9850, "Car FM  ")
        assertEquals("Car FM", tuned.station)
        assertEquals("Car FM", tuned.after(1025, 2, 9850, null).station)
        assertNull(tuned.after(1025, 2, 9890, null).station)
    }
}
