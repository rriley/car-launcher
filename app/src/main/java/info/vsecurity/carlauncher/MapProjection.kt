package info.vsecurity.carlauncher

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** A place on the Web Mercator map: x grows eastwards and y southwards, both from 0 to 1. */
data class MapPoint(val x: Double, val y: Double)

/** Pure Kotlin so it can be unit tested. */
object MapProjection {
    private const val TILE = 256.0

    fun project(latitude: Double, longitude: Double) = MapPoint(
        x = (longitude + 180) / 360,
        y = (1 - asinh(tan(Math.toRadians(latitude))) / PI) / 2,
    )

    /** Turns an offset clockwise on the screen, where y points down. */
    fun turn(x: Double, y: Double, degrees: Float): MapPoint {
        val angle = Math.toRadians(degrees.toDouble())
        return MapPoint(x * cos(angle) - y * sin(angle), x * sin(angle) + y * cos(angle))
    }

    /** The angle between two directions, from 0 to 180. */
    fun angleBetween(a: Float, b: Float): Float {
        val difference = (a - b).mod(360f)
        return minOf(difference, 360 - difference)
    }

    /** Pixels across the whole world at a zoom level, counted as other web maps do. */
    fun worldPixels(zoom: Int): Double = TILE * (1L shl zoom)
}
