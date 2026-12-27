package info.vsecurity.carlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class MapProjectionTest {
    @Test fun middleOfTheWorld() {
        val point = MapProjection.project(0.0, 0.0)
        assertEquals(0.5, point.x, 1e-12)
        assertEquals(0.5, point.y, 1e-12)
    }

    @Test fun northIsUpAndEastIsRight() {
        val doha = MapProjection.project(25.2854, 51.5310)
        val muscat = MapProjection.project(23.5880, 58.3829)
        assert(muscat.x > doha.x)
        assert(muscat.y > doha.y)
    }

    /** Doha is in tile 13/5268/3500, as other web maps number them. */
    @Test fun agreesWithOtherWebMaps() {
        val doha = MapProjection.project(25.2854, 51.5310)
        assertEquals(5268, (doha.x * (1 shl 13)).toInt())
        assertEquals(3500, (doha.y * (1 shl 13)).toInt())
    }

    /** Driving east, a place in the north is on the left. */
    @Test fun turnsClockwise() {
        val north = MapProjection.turn(0.0, -10.0, -90f)
        assertEquals(-10.0, north.x, 1e-9)
        assertEquals(0.0, north.y, 1e-9)
    }

    @Test fun anglesGoRoundNorth() {
        assertEquals(2f, MapProjection.angleBetween(359f, 1f), 1e-3f)
        assertEquals(2f, MapProjection.angleBetween(1f, 359f), 1e-3f)
        assertEquals(180f, MapProjection.angleBetween(90f, 270f), 1e-3f)
    }

    @Test fun worldDoublesWithEachZoom() {
        assertEquals(256.0, MapProjection.worldPixels(0), 0.0)
        assertEquals(1024.0, MapProjection.worldPixels(2), 0.0)
    }
}
