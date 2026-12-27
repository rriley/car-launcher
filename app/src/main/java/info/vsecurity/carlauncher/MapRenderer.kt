package info.vsecurity.carlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** Draws a piece of the map into a bitmap, in the colours of [context]. For one thread only. */
class MapRenderer(context: Context, private val data: MapData) {
    private val density = context.resources.displayMetrics.density
    private val land = context.getColor(R.color.map_land)
    private val water = context.getColor(R.color.map_water)
    private val green = context.getColor(R.color.map_green)
    private val casing = context.getColor(R.color.map_casing)
    private val roadColors = intArrayOf(
        R.color.map_motorway, R.color.map_trunk, R.color.map_primary, R.color.map_secondary,
        R.color.map_road, R.color.map_road, R.color.map_road, R.color.map_track,
    ).map(context::getColor)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.map_label)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val halo = Paint(text).apply {
        color = context.getColor(R.color.map_halo)
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        strokeJoin = Paint.Join.ROUND
    }

    private class Line(val road: MapData.Road, val path: Path)
    private class Label(val name: String, val box: RectF)

    /** [up] is the compass direction at the top. Names are level whatever it is. */
    fun draw(bitmap: Bitmap, center: MapPoint, zoom: Int, up: Float) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(land)
        val level = data.levels.first { zoom <= it.zoom + LEVEL_REACH || it === data.levels.last() }
        val world = MapProjection.worldPixels(zoom)
        val side = world / (1 shl level.zoom)
        val scale = (side / MapData.UNITS).toFloat()
        // The bitmap's box on the map with north up, which is larger when it is turned.
        val corner = MapProjection.turn(bitmap.width / 2.0, bitmap.height / 2.0, up)
        val otherCorner = MapProjection.turn(bitmap.width / 2.0, -bitmap.height / 2.0, up)
        val reachX = maxOf(abs(corner.x), abs(otherCorner.x))
        val reachY = maxOf(abs(corner.y), abs(otherCorner.y))
        val middleX = center.x * world
        val middleY = center.y * world
        val screen = RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())

        /** [place] puts the cell's units on the bitmap. */
        class Shown(val cell: MapData.Cell, val place: Matrix)
        val last = (1 shl level.zoom) - 1
        val cells = mutableListOf<Shown>()
        for (x in floor((middleX - reachX) / side).toInt()..floor((middleX + reachX) / side).toInt()) {
            for (y in floor((middleY - reachY) / side).toInt()..floor((middleY + reachY) / side).toInt()) {
                if (x !in 0..last || y !in 0..last) continue
                val place = Matrix()
                place.setScale(scale, scale)
                place.postTranslate((x * side - middleX).toFloat(), (y * side - middleY).toFloat())
                place.postRotate(-up)
                place.postTranslate(bitmap.width / 2f, bitmap.height / 2f)
                place.mapRect(bounds, whole)
                if (RectF.intersects(bounds, screen)) cells += Shown(data.cell(level, x, y), place)
            }
        }

        // Each layer goes over all cells before the next, because shapes reach into the next cell.
        fill.color = water
        fill.isAntiAlias = false
        for (it in cells) {
            if (it.cell.sea) {
                canvas.save()
                canvas.concat(it.place)
                canvas.drawRect(whole, fill)
                canvas.restore()
            }
        }
        fill.isAntiAlias = true
        for ((kind, color) in listOf(MapData.LAND to land, MapData.GREEN to green, MapData.WATER to water)) {
            fill.color = color
            for (it in cells) {
                for (area in it.cell.areas) {
                    if (area.kind != kind) continue
                    val path = Path()
                    path.fillType = Path.FillType.EVEN_ODD
                    for (ring in area.rings) {
                        path.add(ring)
                        path.close()
                    }
                    path.transform(it.place)
                    if (path.isNear(screen)) canvas.drawPath(path, fill)
                }
            }
        }

        val lines = cells.flatMap { shown ->
            shown.cell.roads.filter { it.kind <= smallestRoad(zoom) }
                .map { Line(it, Path().apply {
                    add(it.points)
                    transform(shown.place)
                }) }
                .filter { it.path.isNear(screen) }
        }.sortedByDescending { it.road.kind }
        if (zoom >= CASING_ZOOM) {
            stroke.color = casing
            for (line in lines) {
                if (line.road.kind == TRACK) continue
                stroke.strokeWidth = width(line.road, zoom) + 2 * density
                canvas.drawPath(line.path, stroke)
            }
        }
        for (line in lines) {
            stroke.color = roadColors[line.road.kind]
            stroke.strokeWidth = width(line.road, zoom)
            canvas.drawPath(line.path, stroke)
        }

        val labels = mutableListOf<Label>()
        cells.flatMap { shown ->
            shown.cell.places.filter { it.rank <= smallestPlace(zoom) }
                .map { place ->
                    place to floatArrayOf(place.x.toFloat(), place.y.toFloat()).also(shown.place::mapPoints)
                }
        }.sortedBy { it.first.rank }.forEach { (place, at) ->
            drawPlace(canvas, screen, labels, place, at[0], at[1])
        }
        val named = lines.asReversed().filter {
            it.road.name != null && !it.road.ramp && it.road.kind <= smallestNamedRoad(zoom)
        }
        for (line in named) {
            if (labels.size >= MAX_LABELS) break
            drawRoadName(canvas, screen, labels, line)
        }
    }

    private fun Path.add(points: IntArray) {
        moveTo(points[0].toFloat(), points[1].toFloat())
        for (i in 2 until points.size step 2) lineTo(points[i].toFloat(), points[i + 1].toFloat())
    }

    private val bounds = RectF()
    private val whole = RectF(0f, 0f, MapData.UNITS.toFloat(), MapData.UNITS.toFloat())

    private fun Path.isNear(screen: RectF): Boolean {
        computeBounds(bounds, true)
        // Not RectF.intersects: a road straight north has a box without width.
        val reach = 16 * density
        return bounds.left < screen.right + reach && bounds.right > screen.left - reach &&
            bounds.top < screen.bottom + reach && bounds.bottom > screen.top - reach
    }

    private fun drawPlace(
        canvas: Canvas, screen: RectF, labels: MutableList<Label>, place: MapData.Place, x: Float, y: Float,
    ) {
        // A district is often in the data twice, as a suburb and as a neighbourhood.
        if (labels.any { it.name == place.name }) return
        val size = PLACE_SIZES[place.rank.coerceIn(PLACE_SIZES.indices)]
        setTextSize(size)
        val half = text.measureText(place.name) / 2
        val height = size * density
        val box = RectF(x - half, y - height / 2, x + half, y + height / 2)
        if (!fits(box, screen, labels)) return
        labels += Label(place.name, box)
        val baseline = y + height * 0.35f
        canvas.drawText(place.name, x - half, baseline, halo)
        canvas.drawText(place.name, x - half, baseline, text)
    }

    /** Writes the name along the first stretch that is long and straight enough and still free. */
    private fun drawRoadName(canvas: Canvas, screen: RectF, labels: MutableList<Label>, line: Line) {
        val name = line.road.name ?: return
        setTextSize(ROAD_NAME_SIZE)
        val length = text.measureText(name)
        val measure = PathMeasure(line.path, false)
        val room = measure.length - length
        if (room < 0) return
        val from = FloatArray(2)
        val to = FloatArray(2)
        // From the middle outwards: names sit better there than at a junction.
        val steps = (room / (NAME_STEP * density)).toInt().coerceAtMost(MAX_NAME_STEPS)
        for (i in 0..steps) {
            val side = if (i % 2 == 0) i / 2 else -(i + 1) / 2
            val start = (room / 2 + side * room / (steps + 1)).coerceIn(0f, room)
            measure.getPosTan(start, from, null)
            measure.getPosTan(start + length, to, null)
            if (hypot(to[0] - from[0], to[1] - from[1]) < length * 0.97f) continue
            val pad = ROAD_NAME_SIZE * density / 2
            val box = RectF(
                minOf(from[0], to[0]) - pad, minOf(from[1], to[1]) - pad,
                maxOf(from[0], to[0]) + pad, maxOf(from[1], to[1]) + pad,
            )
            if (!fits(box, screen, labels) || labels.any { it.name == name && it.box.isClose(box) }) continue
            labels += Label(name, box)
            // A straight baseline from left to right: following every bend crowds the letters.
            val path = Path()
            if (to[0] >= from[0]) {
                path.moveTo(from[0], from[1])
                path.lineTo(to[0], to[1])
            } else {
                path.moveTo(to[0], to[1])
                path.lineTo(from[0], from[1])
            }
            // The chord can be a little shorter than the text, which would lose its last letter.
            val chord = PathMeasure(path, false).length
            val squeeze = minOf(1f, chord / (length + 1))
            text.textScaleX = squeeze
            halo.textScaleX = squeeze
            val drop = ROAD_NAME_SIZE * density * 0.35f
            canvas.drawTextOnPath(name, path, 0f, drop, halo)
            canvas.drawTextOnPath(name, path, 0f, drop, text)
            text.textScaleX = 1f
            halo.textScaleX = 1f
            return
        }
    }

    private fun setTextSize(size: Float) {
        text.textSize = size * density
        halo.textSize = size * density
    }

    private fun fits(box: RectF, screen: RectF, labels: List<Label>) =
        screen.contains(box) && labels.none { RectF.intersects(it.box, box) }

    private fun RectF.isClose(other: RectF) =
        abs(centerX() - other.centerX()) < REPEAT_DP * density &&
            abs(centerY() - other.centerY()) < REPEAT_DP * density

    private fun smallestRoad(zoom: Int) = when {
        zoom <= 8 -> 1
        zoom <= 10 -> 2
        zoom <= 11 -> 3
        zoom <= 13 -> 4
        zoom <= 14 -> 5
        else -> TRACK
    }

    private fun smallestNamedRoad(zoom: Int) = when {
        zoom <= 11 -> 0
        zoom <= 13 -> 2
        zoom <= 14 -> 3
        zoom <= 15 -> 4
        else -> 6
    }

    private fun smallestPlace(zoom: Int) = when {
        zoom <= 9 -> 0
        zoom <= 11 -> 1
        zoom <= 14 -> 2
        else -> 3
    }

    private fun width(road: MapData.Road, zoom: Int): Float {
        val full = WIDTHS[road.kind] * when {
            zoom <= 10 -> 0.35f
            zoom <= 13 -> 0.5f
            zoom == 14 -> 0.6f
            zoom == 15 -> 0.8f
            zoom == 16 -> 1.1f
            else -> 1.6f
        }
        return maxOf(1f, if (road.ramp) full * 0.6f else full) * density
    }

    private companion object {
        const val TRACK = 7

        /** A level of the file serves up to this many zoom levels above its cells' own. */
        const val LEVEL_REACH = 3
        const val CASING_ZOOM = 14
        const val ROAD_NAME_SIZE = 15f
        const val NAME_STEP = 24
        const val MAX_NAME_STEPS = 12
        const val REPEAT_DP = 220
        const val MAX_LABELS = 45
        val PLACE_SIZES = floatArrayOf(22f, 19f, 16f, 15f)
        val WIDTHS = floatArrayOf(11f, 10f, 9f, 8f, 7f, 5f, 3f, 1.5f)
    }
}
