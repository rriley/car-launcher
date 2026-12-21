package info.vsecurity.carlauncher

import info.vsecurity.carlauncher.TileMatcher.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TileMatcherTest {
    private val apps = listOf(
        Candidate("Calculator", "com.android.calculator2", ".Calculator"),
        Candidate("Radio Garden", "com.example.garden", ".Main"),
        Candidate("FM", "com.tw.radio", ".RadioActivity"),
        Candidate("Phone Link", "com.zjinnova.zlink", ".MainActivity"),
        Candidate("BT", "com.tw.bt", ".BtPhoneActivity"),
    )

    @Test fun packageNameBeatsLabel() = assertEquals(2, TileMatcher.best(Slot.RADIO.keywords, apps))

    @Test fun findsCarPlayApp() = assertEquals(3, TileMatcher.best(Slot.CARPLAY.keywords, apps))

    @Test fun matchesActivityName() = assertEquals(4, TileMatcher.best(Slot.PHONE.keywords, apps))

    @Test fun ignoresSpacesAndCaseInLabels() = assertEquals(
        0,
        TileMatcher.best(Slot.CARPLAY.keywords, listOf(Candidate("Car Play", "a.b", ".C"))),
    )

    @Test fun earlierKeywordWins() {
        val two = listOf(Candidate("x", "com.bluetooth", ""), Candidate("y", "com.btphone", ""))
        assertEquals(1, TileMatcher.best(Slot.PHONE.keywords, two))
    }

    @Test fun noMatch() = assertNull(TileMatcher.best(Slot.RADIO.keywords, apps.take(1)))
}
