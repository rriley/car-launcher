package info.vsecurity.carlauncher

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.Deflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MapDataTest {
    // 300 is stored in two bytes.
    private val content = byteArrayOf(
        1, 2, 'A'.code.toByte(), 'l'.code.toByte(),
        1, MapData.WATER.toByte(), 1, 3, 0, 0, 20, 0, 0, 20, // Water: (0,0) (10,0) (10,10)
        2,
        16, 0, 2, 2, 1, 4, 4, // A motorway ramp without a name: (1,-1) (3,1)
        5, 1, 2, 0xD8.toByte(), 4, 0, 1, 0, // A street, "Al": (300,0) (299,0)
        1, 2, 0, 8, 10, // A village, "Al", at (4,5)
    )

    private fun file(version: Int = 1): ByteBuffer {
        val packed = ByteArray(200)
        val size = Deflater().run {
            setInput(content)
            finish()
            deflate(packed)
        }
        val cells = listOf( // x, y, length, flags
            intArrayOf(1, 2, size, 2),
            intArrayOf(1, 3, 0, 3),
            intArrayOf(3, 0, 0, 1),
        )
        val header = 16 + 9
        return ByteBuffer.allocate(header + 16 * cells.size + size).apply {
            put("CMAP".toByteArray()).put(version.toByte()).put("2026-12-24".toByteArray()).put(1)
            put(2).putInt(cells.size).putInt(header)
            for ((x, y, length, flags) in cells) {
                putInt((x shl 16) or y).putInt(header + 16 * cells.size).putInt(length).putInt(flags)
            }
            put(packed, 0, size)
            flip()
        }
    }

    private val data = MapData(file())
    private val level = data.levels.single()

    @Test fun readsTheHeader() {
        assertEquals("2026-12-24", data.date)
        assertEquals(2, level.zoom)
    }

    @Test fun readsACell() {
        val cell = data.cell(level, 1, 2)
        assertFalse(cell.sea)
        assertEquals(MapData.WATER, cell.areas.single().kind)
        assertArrayEquals(intArrayOf(0, 0, 10, 0, 10, 10), cell.areas.single().rings.single())
        val (ramp, street) = cell.roads
        assertEquals(0, ramp.kind)
        assertTrue(ramp.ramp)
        assertNull(ramp.name)
        assertArrayEquals(intArrayOf(1, -1, 3, 1), ramp.points)
        assertEquals(5, street.kind)
        assertFalse(street.ramp)
        assertEquals("Al", street.name)
        assertArrayEquals(intArrayOf(300, 0, 299, 0), street.points)
        with(cell.places.single()) {
            assertEquals("Al", name)
            assertEquals(2, rank)
            assertEquals(4, x)
            assertEquals(5, y)
        }
    }

    @Test fun unpacksACellOnce() {
        data.cell(level, 1, 2)
        data.cell(level, 1, 2)
        assertEquals(1, data.cellsRead)
    }

    @Test fun tellsSeaFromLand() {
        assertTrue(data.cell(level, 1, 3).sea)
        assertFalse(data.cell(level, 0, 0).sea) // Not in the file.
    }

    @Test fun knowsWhereItHasData() {
        assertTrue(data.covers(MapPoint(0.3, 0.6)))
        assertTrue(data.covers(MapPoint(0.3, 0.8))) // Its sea.
        assertFalse(data.covers(MapPoint(0.8, 0.1))) // Someone else's.
        assertFalse(data.covers(MapPoint(0.1, 0.1)))
    }

    @Test fun refusesOtherFiles() {
        assertThrows(IOException::class.java) { MapData(file(version = 9)) }
        assertThrows(IOException::class.java) { MapData(ByteBuffer.wrap(ByteArray(100))) }
    }

    /** The real map, when it has been built: every cell must be readable. */
    @Test fun realMap() {
        val file = File("src/main/assets/gcc.map")
        assumeTrue(file.exists())
        RandomAccessFile(file, "r").channel.use { channel ->
            val buffer = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
            val map = MapData(buffer)
            for (it in map.levels) {
                for (i in 0 until it.count) {
                    val key = buffer.getInt(it.index + 16 * i)
                    map.cell(it, key ushr 16, key and 0xFFFF)
                }
            }
            val cities = listOf(
                25.2854 to 51.5310, 24.7136 to 46.6753, 25.2048 to 55.2708,
                29.3759 to 47.9774, 26.2285 to 50.5860, 23.5880 to 58.3829,
            )
            for ((latitude, longitude) in cities) {
                val point = MapProjection.project(latitude, longitude)
                assertTrue(map.covers(point))
                val finest = map.levels.last()
                val cells = 1 shl finest.zoom
                val cell = map.cell(finest, (point.x * cells).toInt(), (point.y * cells).toInt())
                assertTrue("$latitude $longitude", cell.roads.size > 50)
            }
            assertFalse(map.covers(MapProjection.project(51.5, 0.0)))
        }
    }
}
