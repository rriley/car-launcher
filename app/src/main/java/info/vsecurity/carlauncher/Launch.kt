package info.vsecurity.carlauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Opens an app, showing a message instead of crashing when it is missing or refuses. */
fun Activity.launchApp(
    component: ComponentName,
    label: String,
    category: String = Intent.CATEGORY_LAUNCHER,
) {
    val intent = Intent(Intent.ACTION_MAIN)
        .addCategory(category)
        .setComponent(component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    if (!tryStart(intent)) toast(getString(R.string.cannot_open, label))
}

/** Opens the first screen this unit has. Cheap firmware often leaves some of them out. */
fun Activity.openFirst(vararg intents: Intent) {
    if (intents.none { tryStart(it) }) toast(getString(R.string.no_settings_screen))
}

fun Activity.openNotificationAccess() = openFirst(
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    appDetailsIntent(),
    Intent(Settings.ACTION_SETTINGS),
)

fun Activity.openLocationSettings() = openFirst(
    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
    Intent(Settings.ACTION_SETTINGS),
)

fun Activity.appDetailsIntent() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

fun Activity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

private fun Activity.tryStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: Exception) { // ActivityNotFoundException, SecurityException
    false
}
