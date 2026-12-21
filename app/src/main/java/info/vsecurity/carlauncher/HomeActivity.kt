package info.vsecurity.carlauncher

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import java.util.Date
import java.util.Locale

class HomeActivity : Activity() {
    private val app get() = application as LauncherApp
    private lateinit var speedMonitor: SpeedMonitor
    private lateinit var mediaMonitor: MediaMonitor
    private var speedStatus = SpeedMonitor.Status.SEARCHING
    private var hasMediaAccess = false

    private val tileViews = mapOf(
        Slot.CARPLAY to R.id.tile_carplay,
        Slot.RADIO to R.id.tile_radio,
        Slot.PHONE to R.id.tile_phone,
    )
    private val appsListener: () -> Unit = { showTiles() }
    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showClock()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        speedMonitor = SpeedMonitor(this, ::showSpeed)
        mediaMonitor = MediaMonitor(this, ::showMedia)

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
        findViewById<View>(R.id.media_info).setOnClickListener {
            if (!hasMediaAccess) openNotificationAccess()
        }
        findViewById<View>(R.id.speed_area).setOnClickListener { fixSpeed() }

        if (savedInstanceState == null && !hasLocationPermission() && !askedForLocation) {
            askForLocation()
        }
        if (!startupReminderShown && StartupService.wasSwitchedOff(this)) {
            startupReminderShown = true
            toast(getString(R.string.startup_switched_off))
        }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        registerReceiver(clockReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        showClock()
        app.apps.addListener(appsListener)
        showTiles()
        speedMonitor.start()
        mediaMonitor.start()
    }

    override fun onStop() {
        visible = false
        unregisterReceiver(clockReceiver)
        app.apps.removeListener(appsListener)
        speedMonitor.stop()
        mediaMonitor.stop()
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

    // Clock

    private fun showClock() {
        val now = Date()
        val time = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm"
        findViewById<TextView>(R.id.clock).text = DateFormat.format(time, now)
        findViewById<TextView>(R.id.date).text =
            DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMMM"), now)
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

    // Speed

    private fun showSpeed(status: SpeedMonitor.Status, kmh: Int?) {
        speedStatus = status
        findViewById<TextView>(R.id.speed).setTextIfChanged(
            kmh?.toString() ?: getString(R.string.no_speed),
        )
        with(findViewById<TextView>(R.id.speed_status)) {
            // Hidden while the speed is fine, so the number sits in the middle.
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

    private fun fixSpeed() {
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
            else -> Unit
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

        /** Once per launcher start is enough. */
        private var startupReminderShown = false
    }
}

fun Context.isDefaultHome(): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName == packageName
}
