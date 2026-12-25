package info.vsecurity.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedFilterTest {
    private val filter = SpeedFilter()

    @Test fun nothingBeforeFirstFix() = assertNull(filter.current(0))

    @Test fun convertsToKmh() {
        filter.onFix(27.78f, 0)
        assertEquals(100, filter.current(500))
    }

    @Test fun convertsToMph() {
        filter.onFix(28.9f, 0)
        assertEquals(65, filter.current(500, mph = true))
        assertEquals(104, filter.current(500))
    }

    @Test fun mphIsNotRoundedTwice() {
        filter.onFix(39.45f / 3.6f, 0) // 24.51 mph, but 39 km/h is only 24.23.
        assertEquals(25, filter.current(0, mph = true))
    }

    @Test fun standstillJitterIsZero() {
        filter.onFix(0.7f, 0)
        assertEquals(0, filter.current(0))
    }

    @Test fun goesBlankWhenFixesStop() {
        filter.onFix(20f, 1_000)
        assertEquals(72, filter.current(5_000))
        assertNull(filter.current(5_001))
    }

    @Test fun ignoresGlitches() {
        filter.onFix(20f, 0)
        filter.onFix(1_650f, 1_000)
        filter.onFix(Float.NaN, 1_000)
        assertEquals(72, filter.current(1_000))
        assertNull(filter.current(4_001))
    }
}
