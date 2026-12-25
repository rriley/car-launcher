package info.vsecurity.carlauncher

import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.Inflater

/**
 * Reads the offline map that tools/build_map.py makes; the format is described there. Only the
 * cells asked for are unpacked. Pure Kotlin so it can be unit tested. Not thread-safe.
 */
class MapData(private val file: ByteBuffer) {
    /** Points are x and y in turn, in units of the cell: [UNITS] to a side. */
    class Area(val kind: Int, val rings: List<IntArray>)
    class Road(val kind: Int, val ramp: Boolean, val name: String?, val points: IntArray)
    class Place(val rank: Int, val name: String, val x: Int, val y: Int)
    class Cell(
        val sea: Boolean,
        val covered: Boolean,
        val areas: List<Area> = emptyList(),
        val roads: List<Road> = emptyList(),
        val places: List<Place> = emptyList(),
    )

    class Level(val zoom: Int, val count: Int, val index: Int)

    /** The day the OpenStreetMap data is from. */
    val date: String
    val levels: List<Level>

    /** Cells unpacked so far, for the export. */
    var cellsRead = 0
        private set

    private val recent = object : LinkedHashMap<Long, Cell>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, Cell>) = size > CACHED_CELLS
    }

    init {
        val magic = ByteArray(4).also { file.get(it) }
        if (String(magic, Charsets.US_ASCII) != "CMAP") throw IOException("not a map file")
        val version = file.get().toInt()
        if (version != VERSION) throw IOException("map version $version")
        date = String(ByteArray(10).also { file.get(it) }, Charsets.US_ASCII)
        levels = List(file.get().toInt()) { Level(file.get().toInt(), file.getInt(), file.getInt()) }
    }

    /** A cell missing from the file is plain land outside the mapped area. */
    fun cell(level: Level, x: Int, y: Int): Cell {
        val id = (level.zoom.toLong() shl 32) or key(x, y).toLong()
        return recent.getOrPut(id) {
            val entry = find(level, key(x, y))
            if (entry < 0) Cell(sea = false, covered = false) else read(entry)
        }
    }

    /** Whether the map has data around a place. */
    fun covers(point: MapPoint): Boolean {
        val level = levels[minOf(1, levels.size - 1)]
        val cells = 1 shl level.zoom
        val entry = find(level, key((point.x * cells).toInt(), (point.y * cells).toInt()))
        return entry >= 0 && file.getInt(entry + 12) and COVERED != 0
    }

    private fun key(x: Int, y: Int) = (x shl 16) or y

    /** The position of the cell's index entry, or -1. */
    private fun find(level: Level, key: Int): Int {
        var low = 0
        var high = level.count - 1
        while (low <= high) {
            val middle = (low + high) / 2
            val entry = level.index + middle * ENTRY_BYTES
            val found = file.getInt(entry)
            when {
                found < key -> low = middle + 1
                found > key -> high = middle - 1
                else -> return entry
            }
        }
        return -1
    }

    private fun read(entry: Int): Cell {
        val position = file.getInt(entry + 4)
        val length = file.getInt(entry + 8)
        val flags = file.getInt(entry + 12)
        val sea = flags and SEA != 0
        val covered = flags and COVERED != 0
        if (length == 0) return Cell(sea, covered)
        cellsRead++
        val packed = ByteArray(length)
        file.duplicate().apply { position(position) }.get(packed)
        val input = Reader(unpack(packed))
        val names = List(input.number()) { input.text() }
        return Cell(
            sea,
            covered,
            areas = List(input.number()) {
                Area(input.number(), List(input.number()) { input.points() })
            },
            roads = List(input.number()) {
                val kind = input.number()
                Road(kind % RAMP, kind >= RAMP, names.getOrNull(input.number() - 1), input.points())
            },
            places = List(input.number()) {
                Place(input.number(), names[input.number()], input.signed(), input.signed())
            },
        )
    }

    private fun unpack(packed: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            var out = ByteArray(packed.size * 3)
            var size = 0
            while (!inflater.finished()) {
                if (size == out.size) out = out.copyOf(size * 2)
                val count = inflater.inflate(out, size, out.size - size)
                if (count == 0 && !inflater.finished() && inflater.needsInput()) {
                    throw IOException("map cell cut short")
                }
                size += count
            }
            return out // Longer than the content, which says itself where it ends.
        } finally {
            inflater.end()
        }
    }

    private class Reader(private val bytes: ByteArray) {
        private var at = 0

        fun number(): Int {
            var value = 0
            var shift = 0
            while (true) {
                val byte = bytes[at++].toInt()
                value = value or ((byte and 127) shl shift)
                if (byte >= 0) return value
                shift += 7
            }
        }

        fun signed(): Int = number().let { (it ushr 1) xor -(it and 1) }

        fun text(): String {
            val length = number()
            at += length
            return String(bytes, at - length, length, Charsets.UTF_8)
        }

        fun points(): IntArray {
            val points = IntArray(number() * 2)
            var x = 0
            var y = 0
            for (i in points.indices step 2) {
                x += signed()
                y += signed()
                points[i] = x
                points[i + 1] = y
            }
            return points
        }
    }

    companion object {
        const val UNITS = 4096
        const val LAND = 0
        const val GREEN = 1
        const val WATER = 2

        private const val VERSION = 1
        private const val ENTRY_BYTES = 16
        private const val SEA = 1
        private const val COVERED = 2
        private const val RAMP = 16
        private const val CACHED_CELLS = 24
    }
}
