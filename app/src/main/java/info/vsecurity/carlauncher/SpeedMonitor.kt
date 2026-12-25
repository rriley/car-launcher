package info.vsecurity.carlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** GPS speed straight from the receiver, without Google Play Services. */
class SpeedMonitor(
    private val context: Context,
    private val onMove: (Location) -> Unit,
    private val onChange: (status: Status, speed: Int?) -> Unit,
) {
    enum class Status { NO_PERMISSION, LOCATION_OFF, SEARCHING, OK }

    /** Whether to report miles per hour instead of km/h. */
    var mph = false

    private val manager = context.getSystemService(LocationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var filter = SpeedFilter()
    private var previous: Location? = null

    // Asked once in start(): each is a call into the system, too dear for every tick. Granting the
    // permission starts this again, and the listener hears the GPS being switched on and off.
    private var allowed = false
    private var gpsOn = false

    // Every method is overridden: before Android 11 the interface has no default methods, and
    // leaving one out crashes with AbstractMethodError.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onFix(location)

        override fun onProviderEnabled(provider: String) = onGps(true)

        override fun onProviderDisabled(provider: String) = onGps(false)

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    /** Notices when fixes stop arriving, for example in a tunnel. */
    private val ticker = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, 1_000)
        }
    }

    @SuppressLint("MissingPermission") // Checked by hasPermission().
    fun start() {
        stop()
        filter = SpeedFilter()
        previous = null
        allowed = hasPermission()
        gpsOn = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        if (allowed) {
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 500, 0f, listener, Looper.getMainLooper(),
                )
            } catch (_: IllegalArgumentException) {
                // No GPS receiver: publish() reports it as switched off.
            }
        }
        ticker.run()
    }

    fun stop() {
        handler.removeCallbacks(ticker)
        manager.removeUpdates(listener)
    }

    private fun onGps(on: Boolean) {
        gpsOn = on
        publish()
    }

    private fun onFix(location: Location) {
        val speed = if (location.hasSpeed()) location.speed else speedFromDistance(location)
        previous = location
        onMove(location)
        if (speed != null) filter.onFix(speed, SystemClock.elapsedRealtime())
        publish()
    }

    /** Some cheap receivers report positions without a speed. */
    private fun speedFromDistance(location: Location): Float? {
        val from = previous ?: return null
        val seconds = (location.elapsedRealtimeNanos - from.elapsedRealtimeNanos) / 1e9f
        return if (seconds in 0.2f..5f) from.distanceTo(location) / seconds else null
    }

    fun publish() {
        val speed = filter.current(SystemClock.elapsedRealtime(), mph)
        val status = when {
            !allowed -> Status.NO_PERMISSION
            !gpsOn -> Status.LOCATION_OFF
            speed == null -> Status.SEARCHING
            else -> Status.OK
        }
        onChange(status, if (status == Status.OK) speed else null)
    }

    private fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
}
