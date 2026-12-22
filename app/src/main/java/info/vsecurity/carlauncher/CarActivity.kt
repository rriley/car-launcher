package info.vsecurity.carlauncher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle

/** A screen in the day or night colours, as the head unit last reported (see [LauncherApp.night]). */
abstract class CarActivity : Activity() {
    /** The mode this screen was drawn in. It takes a [recreate] to change it. */
    protected var drawnForNight = true
        private set

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        drawnForNight = (newBase.applicationContext as LauncherApp).night
        val type = newBase.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        val mode = if (drawnForNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        applyOverrideConfiguration(
            Configuration().apply {
                uiMode = type or mode
                fontScale = 0f // Not set, so the system's stays.
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Car)
        super.onCreate(savedInstanceState)
    }
}
