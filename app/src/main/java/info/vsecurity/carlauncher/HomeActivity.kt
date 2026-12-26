package info.vsecurity.carlauncher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs

class HomeActivity : CarActivity() {
    private val app get() = application as LauncherApp
    private lateinit var speedMonitor: SpeedMonitor
    private lateinit var mediaMonitor: MediaMonitor
    private lateinit var volume: VolumeLink
    private lateinit var map: MapView
    private var draggingVolume = false
    private val repeats = Handler(Looper.getMainLooper())
    private val screenMode = Handler(Looper.getMainLooper())
    private var speedStatus = SpeedMonitor.Status.SEARCHING
    private var hasMediaAccess = false

    private val tileViews = mapOf(
        Slot.CARPLAY to R.id.tile_carplay,
        Slot.RADIO to R.id.tile_radio,
        Slot.PHONE to R.id.tile_phone,
    )
    private val appsListener: () -> Unit = { showTiles() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        logArrival("opened", intent)
        speedMonitor = SpeedMonitor(this, ::showPosition, ::showSpeed)
        showSpeedUnit()
        mediaMonitor = MediaMonitor(this, ::nightReported, ::showMedia)
        volume = VolumeLink(app.events::add, ::showVolume)
        setUpVolume()
        setUpMap()

        for ((slot, id) in tileViews) {
            val tile = findViewById<View>(id)
            tile.setOnClickListener { openTile(slot) }
            tile.setOnLongClickListener {
                chooseApp(slot)
                true
            }
        }
        with(findViewById<View>(R.id.tile_all)) {
            findViewById<ImageView>(R.id.tile_icon).setImageResource(R.drawable.ic_apps)
            findViewById<TextView>(R.id.tile_label).setText(R.string.all_apps)
            setOnClickListener { startActivity(Intent(context, DrawerActivity::class.java)) }
        }

        findViewById<View>(R.id.media_previous).setOnClickListener { mediaMonitor.previous() }
        findViewById<View>(R.id.media_play).setOnClickListener { mediaMonitor.playPause() }
        findViewById<View>(R.id.media_next).setOnClickListener { mediaMonitor.next() }
        // On the radio a tap goes through the saved stations and a long press seeks.
        findViewById<View>(R.id.media_previous).setOnLongClickListener { mediaMonitor.seek(up = false) }
        findViewById<View>(R.id.media_next).setOnLongClickListener { mediaMonitor.seek(up = true) }
        findViewById<View>(R.id.media_info).setOnClickListener {
            if (!hasMediaAccess) openNotificationAccess()
        }
        findViewById<View>(R.id.speed_area).setOnClickListener { speedTapped() }

        if (savedInstanceState == null && !hasLocationPermission() && !askedForLocation) {
            askForLocation()
        }
    }

    /** Home pressed, or something else asking for the home screen while it already exists. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        logArrival("brought to front", intent)
    }

    /**
     * Records who brings the home screen up: the asking app, when Android knows it, and the
     * intent's flags and extras. A Home key press carries android.intent.extra.FROM_HOME_KEY.
     * Written to find what sends the unit back home a few seconds after start-up; that was
     * left unsolved (see the Tlink5 ENTER and Bluetooth "Pair success" notes in CLAUDE.md).
     */
    private fun logArrival(how: String, intent: Intent) {
        if (!EventLog.ENABLED) return
        val extras = intent.extras?.keySet()?.joinToString().orEmpty()
        app.events.add(
            "home $how by ${referrer?.host ?: "unknown"}, flags 0x${Integer.toHexString(intent.flags)}" +
                if (extras.isEmpty()) "" else ", extras $extras",
        )
    }

    override fun onStart() {
        super.onStart()
        visible = true
        // Also catches the home screen showing because the app in front closed or was killed.
        app.events.add("home shown")
        app.apps.addListener(appsListener)
        showTiles()
        map.start()
        speedMonitor.start()
        mediaMonitor.start()
        volume.open()
        showVolume()
    }

    override fun onStop() {
        visible = false
        // Should the finger's release never arrive, the volume must not keep climbing.
        repeats.removeCallbacksAndMessages(null)
        draggingVolume = false
        screenMode.removeCallbacksAndMessages(null) // The unit is asked again in onStart.
        app.apps.removeListener(appsListener)
        speedMonitor.stop()
        savePosition()
        app.mapReport = "${map.describe()}; GPS fixes $fixes, $fixesWithDirection with a direction"
        map.stop()
        mediaMonitor.stop()
        app.volumeReport = volume.describe()
        volume.close()
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // There is nothing behind a home screen. While only trying the app out, Back leaves it.
        if (!isDefaultHome()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // Map

    private val mapPrefs by lazy { getSharedPreferences("map", MODE_PRIVATE) }
    private var lastFix: Location? = null
    private var savedFix: Location? = null
    private var fixes = 0
    private var fixesWithDirection = 0

    private fun setUpMap() {
        map = findViewById(R.id.map)
        map.onMessage = {
            with(findViewById<TextView>(R.id.map_message)) {
                map.message?.let(::setText)
                visibility = if (map.message == null) View.GONE else View.VISIBLE
            }
        }
        val follow = findViewById<View>(R.id.follow_car)
        follow.setOnClickListener { map.followCar() }
        map.onDragged = { follow.visibility = if (map.dragged) View.VISIBLE else View.GONE }
        findViewById<View>(R.id.zoom_in).setOnClickListener { zoomTo(map.zoom + 1) }
        findViewById<View>(R.id.zoom_out).setOnClickListener { zoomTo(map.zoom - 1) }
        zoomTo(mapPrefs.getInt("zoom", MapView.DEFAULT_ZOOM))
        // The last known place, until the GPS finds the car.
        map.moveTo(
            MapProjection.project(
                mapPrefs.getFloat("latitude", DOHA_LATITUDE).toDouble(),
                mapPrefs.getFloat("longitude", DOHA_LONGITUDE).toDouble(),
            ),
            null,
        )
    }

    private fun zoomTo(level: Int) {
        map.zoomTo(level)
        mapPrefs.edit().putInt("zoom", map.zoom).apply()
        for ((id, possible) in listOf(R.id.zoom_in to map.canZoomIn, R.id.zoom_out to map.canZoomOut)) {
            with(findViewById<ImageButton>(id)) {
                isEnabled = possible
                imageAlpha = if (possible) 255 else 70
            }
        }
    }

    private fun showPosition(fix: Location) {
        fixes++
        if (fix.hasBearing()) fixesWithDirection++
        lastFix = fix
        // A parked car's GPS direction is random, so the last one from driving stays.
        val bearing = if (fix.hasBearing() && fix.speed * 3.6f >= DIRECTION_KMH) fix.bearing else null
        map.moveTo(MapProjection.project(fix.latitude, fix.longitude), bearing)
        // The unit can lose power at any moment, so the place is also saved on the way.
        val saved = savedFix
        if (saved == null || saved.distanceTo(fix) > SAVE_METERS) savePosition()
    }

    private fun savePosition() {
        val fix = lastFix ?: return
        savedFix = fix
        mapPrefs.edit()
            .putFloat("latitude", fix.latitude.toFloat())
            .putFloat("longitude", fix.longitude.toFloat())
            .apply()
    }

    // Day or night

    /** Redraws in the other colours once the report has held for a moment, so a flash doesn't. */
    private fun nightReported(night: Boolean) {
        screenMode.removeCallbacksAndMessages(null)
        if (night == drawnForNight) return
        screenMode.postDelayed({ switchMode(night) }, MODE_SETTLE_MS)
    }

    private fun switchMode(night: Boolean) {
        if (draggingVolume) { // Redrawing would take the slider from under the finger.
            screenMode.postDelayed({ switchMode(night) }, MODE_SETTLE_MS)
            return
        }
        app.night = night
        app.events.add("screen changes to ${if (night) "night" else "day"}")
        recreate()
    }

    // Tiles

    private fun showTiles() {
        val apps = app.apps.apps ?: return // Still loading; appsListener calls again.
        app.tiles.assignDefaults(apps)
        for ((slot, id) in tileViews) {
            val component = app.tiles.assigned(slot)
            val entry = apps.find { it.component == component }
            with(findViewById<View>(id)) {
                val icon = findViewById<ImageView>(R.id.tile_icon)
                val fits = entry != null && app.tiles.fits(slot, entry)
                if (entry != null && !fits) {
                    app.apps.loadIcon(entry.component, icon)
                } else {
                    icon.tag = null // Drops an app icon that is still loading.
                    icon.setImageResource(if (fits) slot.icon else R.drawable.ic_add)
                }
                findViewById<TextView>(R.id.tile_label).text =
                    if (entry == null || fits) getString(slot.title) else entry.label
                findViewById<View>(R.id.tile_hint).visibility =
                    if (entry == null) View.VISIBLE else View.GONE
            }
        }
    }

    private fun openTile(slot: Slot) {
        val apps = app.apps.apps ?: return
        val component = app.tiles.assigned(slot)
        val entry = apps.find { it.component == component }
        if (entry != null) launchApp(entry.component, entry.label) else chooseApp(slot)
    }

    private fun chooseApp(slot: Slot) = startActivity(
        Intent(this, DrawerActivity::class.java).putExtra(DrawerActivity.EXTRA_SLOT, slot.name),
    )

    // Volume

    private fun setUpVolume() {
        repeatWhileHeld(findViewById(R.id.volume_down)) { volume.step(up = false) }
        repeatWhileHeld(findViewById(R.id.volume_up)) { volume.step(up = true) }
        findViewById<View>(R.id.volume_level).setOnClickListener { volume.toggleMute() }
        dragByThumbOnly(findViewById(R.id.volume_slider))
        findViewById<SeekBar>(R.id.volume_slider).setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && volume.state.level != null) {
                        volume.setLevel(progress)
                        findViewById<TextView>(R.id.volume_level).text = progress.toString()
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar) {
                    draggingVolume = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    draggingVolume = false
                    app.events.add("slider released at ${bar.progress}: ${volume.describe()}")
                    showVolume()
                }
            },
        )
    }

    private fun showVolume() {
        if (draggingVolume) return
        val state = volume.state
        with(findViewById<SeekBar>(R.id.volume_slider)) {
            max = state.max
            progress = state.level ?: 0
            // Greyed out until the head unit reports its volume, or while muted.
            isEnabled = state.level != null
            alpha = if (state.level == null || state.muted) 0.4f else 1f
        }
        findViewById<TextView>(R.id.volume_level).text = when {
            state.level == null -> getString(R.string.volume_unknown)
            state.muted -> getString(R.string.volume_muted)
            else -> state.level.toString()
        }
    }

    /**
     * Lets the slider be dragged by its thumb only: the volume changes at once, so a stray touch at
     * the loud end must not count. The thumb stays under the finger just where it was grabbed.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun dragByThumbOnly(slider: SeekBar) {
        val reach = GRAB_DP * resources.displayMetrics.density
        var shift = 0f
        slider.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val thumb = slider.paddingLeft - slider.thumbOffset + slider.thumb.bounds.exactCenterX()
                shift = thumb - event.x
                // Taking the touch here keeps the slider from seeing the rest of it.
                if (abs(shift) > reach) return@setOnTouchListener true
                draggingVolume = true
            }
            if (draggingVolume) {
                event.offsetLocation(shift, 0f)
                view.onTouchEvent(event)
            }
            true
        }
    }

    /** Runs [action] on press, then again and again while the button stays down. */
    @SuppressLint("ClickableViewAccessibility")
    private fun repeatWhileHeld(button: View, action: () -> Unit) {
        val repeat = object : Runnable {
            override fun run() {
                action()
                repeats.postDelayed(this, REPEAT_MS)
            }
        }
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    action()
                    repeats.postDelayed(repeat, FIRST_REPEAT_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    repeats.removeCallbacks(repeat)
                }
            }
            true
        }
        // Accessibility services and keyboards click instead of touching.
        button.setOnClickListener { action() }
    }

    // Speed

    private fun showSpeed(status: SpeedMonitor.Status, speed: Int?) {
        speedStatus = status
        map.setLive(status == SpeedMonitor.Status.OK)
        findViewById<TextView>(R.id.speed).setTextIfChanged(
            speed?.toString() ?: getString(R.string.no_speed),
        )
        with(findViewById<TextView>(R.id.speed_status)) {
            // Hidden while the speed is fine, so it covers less of the map.
            visibility = if (status == SpeedMonitor.Status.OK) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.speed_status).setTextIfChanged(
            when (status) {
                SpeedMonitor.Status.NO_PERMISSION -> getString(R.string.speed_permission)
                SpeedMonitor.Status.LOCATION_OFF -> getString(R.string.speed_location_off)
                SpeedMonitor.Status.SEARCHING -> getString(R.string.speed_searching)
                SpeedMonitor.Status.OK -> ""
            },
        )
    }

    private val speedPrefs by lazy { getSharedPreferences("speed", MODE_PRIVATE) }

    private fun showSpeedUnit() {
        speedMonitor.mph = speedPrefs.getBoolean("mph", false)
        findViewById<TextView>(R.id.speed_unit).setText(if (speedMonitor.mph) R.string.mph else R.string.kmh)
    }

    private fun switchSpeedUnit() {
        speedPrefs.edit().putBoolean("mph", !speedMonitor.mph).apply()
        showSpeedUnit()
        speedMonitor.publish()
    }

    /** Puts right what keeps the speed from showing, and otherwise changes its unit. */
    private fun speedTapped() {
        when (speedStatus) {
            SpeedMonitor.Status.NO_PERMISSION ->
                // Android stops showing its dialog after repeated refusals.
                if (askedForLocation &&
                    !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
                ) {
                    openFirst(appDetailsIntent())
                } else {
                    askForLocation()
                }
            SpeedMonitor.Status.LOCATION_OFF -> openLocationSettings()
            else -> switchSpeedUnit()
        }
    }

    private var askedForLocation: Boolean
        get() = getPreferences(MODE_PRIVATE).getBoolean("asked_location", false)
        set(value) = getPreferences(MODE_PRIVATE).edit().putBoolean("asked_location", value).apply()

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun askForLocation() = requestPermissions(
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ),
        1,
    )

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.isEmpty()) return // The dialog was interrupted, not answered.
        askedForLocation = true
        speedMonitor.start()
    }

    // Media

    private fun showMedia(state: MediaMonitor.State) {
        hasMediaAccess = state.hasAccess
        findViewById<TextView>(R.id.media_source).setTextIfChanged(
            state.source ?: getString(R.string.now_playing),
        )
        findViewById<TextView>(R.id.media_title).setTextIfChanged(
            when {
                !state.hasAccess -> getString(R.string.media_enable)
                else -> state.title ?: getString(
                    if (state.playing) R.string.now_playing else R.string.nothing_playing,
                )
            },
        )
        findViewById<TextView>(R.id.media_artist).setTextIfChanged(
            if (state.hasAccess) state.artist.orEmpty() else getString(R.string.media_enable_hint),
        )
        with(findViewById<ImageView>(R.id.media_art)) {
            setImageBitmap(state.art)
            visibility = if (state.art == null) View.GONE else View.VISIBLE
        }
        with(findViewById<ImageButton>(R.id.media_play)) {
            setImageResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play)
            isEnabled = state.canPause
            imageAlpha = if (state.canPause) 255 else 70
        }
    }

    /** Setting text makes the view measure itself again, so skip it when nothing changed. */
    private fun TextView.setTextIfChanged(new: String) {
        if (text.toString() != new) text = new
    }

    companion object {
        /** Whether the home screen is showing. */
        var visible = false
            private set

        private const val DOHA_LATITUDE = 25.2854f
        private const val DOHA_LONGITUDE = 51.5310f
        private const val DIRECTION_KMH = 5f
        private const val SAVE_METERS = 500f
        private const val GRAB_DP = 48
        private const val MODE_SETTLE_MS = 500L
        private const val FIRST_REPEAT_MS = 450L
        private const val REPEAT_MS = 180L
    }
}

fun Context.isDefaultHome(): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName == packageName
}
