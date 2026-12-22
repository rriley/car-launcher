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

    /** Band 1 with stations saved at 0, 2 and 5, and empty places between. */
    private fun saved(preset: Int) = TunerState()
        .after(1025, 1, 1, null)
        .after(1026, 0, 9860, null)
        .after(1026, 1, 0, null)
        .after(1026, 2, 9960, null)
        .after(1026, 5, 10170, null)
        .after(1026, 17, 0, null)
        .after(1025, 4, preset, null)

    @Test fun stepsThroughSavedStationsSkippingEmptyPlaces() {
        assertEquals(2, saved(0).presetAfter(up = true))
        assertEquals(5, saved(2).presetAfter(up = true))
        assertEquals(0, saved(2).presetAfter(up = false))
    }

    @Test fun goesRoundAtTheEnds() {
        assertEquals(0, saved(5).presetAfter(up = true))
        assertEquals(5, saved(0).presetAfter(up = false))
    }

    @Test fun startsAtAnEndWhenNoPresetIsTuned() {
        assertEquals(-1, saved(255).preset)
        assertEquals(0, saved(255).presetAfter(up = true))
        assertEquals(5, saved(255).presetAfter(up = false))
    }

    @Test fun picksNoPresetWithoutABandOrSavedStations() {
        assertNull(TunerState().after(1026, 0, 9860, null).presetAfter(up = true))
        assertNull(TunerState().after(1025, 1, 1, null).presetAfter(up = true))
    }

    @Test fun picksNoPresetWhileTheRadioIsStoringStations() {
        val storing = saved(0).after(1025, 0, 0x80, null)
        assertNull(storing.presetAfter(up = true))
        assertEquals(2, storing.after(1025, 0, 0, null).presetAfter(up = true))
    }

    @Test fun readsThePresetIndexFromTheLowByte() {
        assertEquals(mapOf(3 to 9990), TunerState().after(1026, 0x12340003, 9990, null).presets)
        assertEquals(emptyMap<Int, Int>(), TunerState().after(1026, 128, 9990, null).presets)
    }

    @Test fun changingBandForgetsThePreset() {
        assertEquals(2, saved(2).after(1025, 1, 1, null).preset)
        assertEquals(-1, saved(2).after(1025, 1, 0, null).preset)
    }
}
