package info.vsecurity.carlauncher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Brings Car Launcher back when the car starts. The firmware opens its own launcher after waking,
 * even though ours is the Home app, so for a short while this presses Home whenever another
 * launcher comes to the front. It only learns which app is in front, never what is on screen.
 *
 * An accessibility service because Android 10 stops ordinary apps from doing this in the background.
 */
class StartupService : AccessibilityService() {
    private val events get() = (application as LauncherApp).events
    private val prefs by lazy { getSharedPreferences("startup", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var otherLaunchers = emptySet<String>()
    private var front: String? = null
    private var guardUntil = 0L
    private var pressesLeft = 0

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    events.add("screen off, in front: $front")
                    prefs.edit().putBoolean(ASLEEP, true).apply()
                }
                Intent.ACTION_SCREEN_ON -> guard("screen on")
                else -> events.add(intent.action.orEmpty().substringAfterLast('.'))
            }
        }
    }

    override fun onServiceConnected() {
        prefs.edit().putBoolean(WANTED, true).apply()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SHUTDOWN)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
        // The firmware may kill apps while the car is off, so being started again after a sleep
        // counts as waking up too. Being started for any other reason must not press Home.
        when {
            SystemClock.elapsedRealtime() < BOOT_MS -> guard("service started at boot")
            prefs.getBoolean(ASLEEP, false) -> guard("service started after sleep")
            else -> events.add("service started")
        }
    }

    private fun guard(reason: String) {
        events.add("$reason, in front: $front")
        prefs.edit().putBoolean(ASLEEP, false).apply()
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        otherLaunchers = packageManager.queryIntentActivities(home, 0)
            .map { it.activityInfo.packageName }
            .filter { it != packageName && it != "com.android.settings" }
            .toSet()
        guardUntil = SystemClock.elapsedRealtime() + GUARD_MS
        pressesLeft = MAX_PRESSES
        // Nothing seen yet means we started after the launcher did.
        if (front == null && !HomeActivity.visible || front in otherLaunchers) pressHome()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val name = event.packageName?.toString() ?: return
        if (name == front || name == "com.android.systemui" || name == "android") return
        front = name
        if (SystemClock.elapsedRealtime() > guardUntil) return
        events.add("now in front: $name")
        if (name in otherLaunchers) pressHome()
    }

    private fun pressHome() {
        if (!isDefaultHome()) {
            events.add("not the Home app, so leaving it")
            return
        }
        if (pressesLeft-- <= 0) return // Never fight the firmware forever.
        handler.postDelayed({
            events.add("pressed Home: ${performGlobalAction(GLOBAL_ACTION_HOME)}")
        }, SETTLE_MS)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: IllegalArgumentException) {
            // Destroyed before it was connected.
        }
        super.onDestroy()
    }

    companion object {
        private const val ASLEEP = "asleep"
        private const val WANTED = "wanted"
        private const val BOOT_MS = 4 * 60_000L
        private const val GUARD_MS = 45_000L
        private const val SETTLE_MS = 300L
        private const val MAX_PRESSES = 5

        /** It was on once and is off now: app updates switch it off on this unit. */
        fun wasSwitchedOff(context: Context) =
            context.getSharedPreferences("startup", MODE_PRIVATE).getBoolean(WANTED, false) &&
                !isEnabled(context)

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val component = ComponentName(context, StartupService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
        }
    }
}
