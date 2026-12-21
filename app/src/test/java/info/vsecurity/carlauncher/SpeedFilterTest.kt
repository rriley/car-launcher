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
