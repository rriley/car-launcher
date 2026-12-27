package info.vsecurity.carlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * The offline map, with the direction of travel up and the car in the middle until a finger drags it
 * elsewhere. A thread of its own draws a piece larger than the view; until that no longer fills the
 * view, or its names lean too much, only that picture is shifted and turned.
 */
class MapView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private class Picture(val bitmap: Bitmap, val center: MapPoint, val zoom: Int, val up: Float)

    var zoom = DEFAULT_ZOOM
        private set
    val canZoomIn get() = zoom < MAX_ZOOM
    val canZoomOut get() = zoom > MIN_ZOOM

    /** Told when [message] changes. */
    var onMessage: () -> Unit = {}

    /** Why there is no map to see, as a string resource, or null. */
    var message: Int? = null
        private set(value) {
            if (field == value) return
            field = value
            onMessage()
        }

    /** Told when [dragged] changes. */
    var onDragged: () -> Unit = {}

    /** Whether the map shows a place it was dragged to, instead of following the car. */
    val dragged get() = lookingAt != null

    private var lookingAt: MapPoint? = null
        set(value) {
            val changed = (field == null) != (value == null)
            if (changed) heldUp = bearing ?: 0f
            field = value
            if (changed) onDragged()
        }
    private var car: MapPoint? = null
    private val center get() = lookingAt ?: car
    private var bearing: Float? = null

    /** The compass direction at the top. It is held while dragged: a turning map is hard to read. */
    private val up get() = if (dragged) heldUp else bearing ?: 0f
    private var heldUp = 0f
    private var live = false

    private val main = Handler(Looper.getMainLooper())
    private val goBack = Runnable { followCar() }
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var picture: Picture? = null
    private var drawing = false

    private var running = false

    /** Counts stops, so a picture finished after a stop is thrown away. */
    private var session = 0

    // Only the drawing thread touches these two.
    private var data: MapData? = null
    private var renderer: MapRenderer? = null

    private var error: String? = null
    private var details = "nothing drawn yet"
    private var lastMs = 0L
    private var slowestMs = 0L
    private var drawn = 0

    private val density = resources.displayMetrics.density
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.map_marker) }
    private val markerEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.map_marker_edge)
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        strokeJoin = Paint.Join.ROUND
    }
    private val arrow = Path().apply {
        moveTo(0f, -20 * density)
        lineTo(14 * density, 16 * density)
        lineTo(0f, 8 * density)
        lineTo(-14 * density, 16 * density)
        close()
    }
    private val target = RectF()

    init {
        setBackgroundColor(context.getColor(R.color.map_land))
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, 12 * density)
        }
    }

    fun start() {
        running = true
        if (thread == null) {
            thread = HandlerThread("map", android.os.Process.THREAD_PRIORITY_BACKGROUND).also {
                it.start()
                worker = Handler(it.looper)
            }
        }
        refresh()
    }

    /** Frees the picture. The thread stays, idle, so there is never a second one beside it. */
    fun stop() {
        running = false
        main.removeCallbacks(goBack)
        dragging = false
        lookingAt = null
        session++
        worker?.removeCallbacksAndMessages(null)
        drawing = false
        picture = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
        thread?.quitSafely()
        thread = null
        worker = null
    }

    /** [newBearing] is null while the direction is unknown, which keeps the last one. */
    fun moveTo(point: MapPoint, newBearing: Float?) {
        val old = car
        val world = MapProjection.worldPixels(zoom)
        val moved = old == null || abs(point.x - old.x) * world > 0.5 || abs(point.y - old.y) * world > 0.5
        val turned = newBearing != null && (bearing == null || MapProjection.angleBetween(newBearing, bearing!!) > 2)
        if (!moved && !turned) return
        if (moved) car = point
        if (turned) bearing = newBearing
        refresh()
    }

    /** Whether the position is current. The marker is faded while it is not. */
    fun setLive(now: Boolean) {
        if (live == now) return
        live = now
        invalidate()
    }

    fun zoomTo(level: Int) {
        zoom = level.coerceIn(MIN_ZOOM, MAX_ZOOM)
        goBackLater()
        refresh()
    }

    fun followCar() {
        main.removeCallbacks(goBack)
        lookingAt = null
        refresh()
    }

    /** The driver should not have to remember to go back to the car. */
    private fun goBackLater() {
        main.removeCallbacks(goBack)
        if (dragged && !dragging) main.postDelayed(goBack, GO_BACK_MS)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var touchX = 0f
    private var touchY = 0f

    @SuppressLint("ClickableViewAccessibility") // Only drags count, and a click does nothing.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = event.x
                touchY = event.y
                main.removeCallbacks(goBack)
            }
            MotionEvent.ACTION_MOVE -> {
                // A brush against the screen must not move the map.
                if (!dragging && hypot(event.x - touchX, event.y - touchY) <= slop) return true
                if (dragging) dragBy(event.x - touchX, event.y - touchY)
                dragging = true
                touchX = event.x
                touchY = event.y
            }
            // The first finger may lift before a second one, which would make the map jump.
            MotionEvent.ACTION_POINTER_UP -> {
                val left = if (event.actionIndex == 0) 1 else 0
                touchX = event.getX(left)
                touchY = event.getY(left)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                goBackLater()
            }
        }
        return true
    }

    private fun dragBy(x: Float, y: Float) {
        val from = center ?: return
        val world = MapProjection.worldPixels(zoom)
        val moved = MapProjection.turn(x.toDouble(), y.toDouble(), up)
        lookingAt = MapPoint(
            (from.x - moved.x / world).coerceIn(0.0, MAP_EDGE),
            (from.y - moved.y / world).coerceIn(0.0, MAP_EDGE),
        )
        refresh()
    }

    /** For the export, which gets passed around, so without the position. */
    fun describe(): String = error?.let { "error: $it" }
        ?: "$details, zoom $zoom, drawn $drawn times, last $lastMs ms, slowest $slowestMs ms"

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        picture = null
        refresh()
    }

    private fun refresh() {
        invalidate()
        val worker = worker ?: return
        val center = center ?: return
        if (!running || drawing || error != null || width == 0 || height == 0 || isGood(picture, center)) return
        drawing = true
        val zoom = zoom
        val session = session
        val up = up
        // Long enough on both sides to fill the view however far the car turns meanwhile.
        val least = diagonal() * (1 + 2 * SPARE)
        val pictureWidth = maxOf(width * OVERSIZE, least).toInt()
        val pictureHeight = maxOf(height * OVERSIZE, least).toInt()
        worker.post {
            var made: Picture? = null
            var failure: String? = null
            var note: Int? = null
            var summary = details
            val began = SystemClock.elapsedRealtime()
            try {
                val map = data ?: openMap().also { data = it }
                val renderer = renderer ?: MapRenderer(context, map).also { renderer = it }
                val bitmap = Bitmap.createBitmap(pictureWidth, pictureHeight, Bitmap.Config.ARGB_8888)
                renderer.draw(bitmap, center, zoom, up)
                made = Picture(bitmap, center, zoom, up)
                if (!map.covers(center)) note = R.string.map_outside
                summary = "data of ${map.date}, ${map.cellsRead} cells read"
            } catch (_: FileNotFoundException) {
                failure = "no map in this build"
                note = R.string.map_missing
            } catch (e: Exception) { // A damaged file can fail anywhere, and must not stop the home screen.
                failure = e.toString()
                note = R.string.map_broken
            }
            val took = SystemClock.elapsedRealtime() - began
            main.post { finished(session, made, failure, note, summary, took) }
        }
    }

    private fun finished(
        from: Int, made: Picture?, failure: String?, note: Int?, summary: String, took: Long,
    ) {
        if (from != session) return
        drawing = false
        picture = made
        error = failure
        message = note
        details = summary
        lastMs = took
        slowestMs = maxOf(slowestMs, took)
        drawn++
        refresh() // The car or the zoom may have moved on meanwhile.
    }

    /** Whether the picture will still fill the view for a while. */
    private fun isGood(picture: Picture?, center: MapPoint): Boolean {
        if (picture == null || picture.zoom != zoom) return false
        if (MapProjection.angleBetween(picture.up, up) > MAX_LEAN) return false
        val world = MapProjection.worldPixels(zoom)
        val spare = diagonal() * SPARE
        // Where the view's corners are on the picture.
        val middle = MapProjection.turn(
            (center.x - picture.center.x) * world, (center.y - picture.center.y) * world, -picture.up,
        )
        return listOf(height / 2.0, -height / 2.0).all { y ->
            val corner = MapProjection.turn(width / 2.0, y, up - picture.up)
            abs(middle.x) + abs(corner.x) < picture.bitmap.width / 2 - spare &&
                abs(middle.y) + abs(corner.y) < picture.bitmap.height / 2 - spare
        }
    }

    private fun diagonal() = hypot(width.toFloat(), height.toFloat())

    private fun openMap(): MapData = context.assets.openFd(FILE).use { asset ->
        FileInputStream(asset.fileDescriptor).channel.use {
            // The mapping stays valid after its file is closed.
            MapData(it.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val center = center ?: return
        picture?.let {
            // While a new zoom level is being drawn, the old picture is stretched.
            val scale = 2.0.pow(zoom - it.zoom).toFloat()
            val world = MapProjection.worldPixels(zoom)
            val halfWidth = it.bitmap.width * scale / 2
            val halfHeight = it.bitmap.height * scale / 2
            target.set(-halfWidth, -halfHeight, halfWidth, halfHeight)
            canvas.save()
            canvas.translate(width / 2f, height / 2f)
            canvas.rotate(-up)
            canvas.translate(
                ((it.center.x - center.x) * world).toFloat(), ((it.center.y - center.y) * world).toFloat(),
            )
            canvas.rotate(it.up)
            canvas.drawBitmap(it.bitmap, null, target, picturePaint)
            canvas.restore()
        }
        if (error == null) drawMarker(canvas, center)
    }

    private fun drawMarker(canvas: Canvas, center: MapPoint) {
        val car = car ?: return
        val world = MapProjection.worldPixels(zoom)
        val alpha = if (live) 255 else 110
        markerFill.alpha = alpha
        markerEdge.alpha = alpha
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.rotate(-up)
        canvas.translate(((car.x - center.x) * world).toFloat(), ((car.y - center.y) * world).toFloat())
        val direction = bearing
        if (direction == null) {
            canvas.drawCircle(0f, 0f, 11 * density, markerEdge)
            canvas.drawCircle(0f, 0f, 11 * density, markerFill)
        } else {
            canvas.rotate(direction)
            canvas.drawPath(arrow, markerEdge)
            canvas.drawPath(arrow, markerFill)
        }
        canvas.restore()
    }

    companion object {
        const val DEFAULT_ZOOM = 15
        private const val MIN_ZOOM = 8
        private const val MAX_ZOOM = 17
        private const val MAP_EDGE = 0.999999
        private const val GO_BACK_MS = 15_000L
        private const val FILE = "gcc.map"

        /** How much larger than the view a picture is drawn. */
        private const val OVERSIZE = 1.6f

        /** The next picture is started when less than this part of the view's diagonal is left over. */
        private const val SPARE = 0.06f

        /** How many degrees names may lean before the next picture is started. */
        private const val MAX_LEAN = 8f
    }
}
