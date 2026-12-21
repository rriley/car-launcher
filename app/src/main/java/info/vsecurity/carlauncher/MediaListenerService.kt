package info.vsecurity.carlauncher

import android.app.Notification
import android.service.notification.NotificationListenerService

/**
 * Android only lets an app see other apps' media sessions when it has an enabled notification
 * listener. Notifications themselves are not stored or shown anywhere.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    companion object {
        private var instance: MediaListenerService? = null

        /**
         * For the export: which stock car apps have a notification, and whether it has text that
         * could be song or station info. The text itself is left out.
         */
        fun describeStockApps(): String = try {
            instance?.activeNotifications.orEmpty()
                .filter { it.packageName.startsWith("com.tw.") || it.packageName == NowPlaying.MIRRORING_PACKAGE }
                .joinToString {
                    val extras = it.notification.extras
                    "${it.packageName} (title: ${extras.getCharSequence(Notification.EXTRA_TITLE) != null}, " +
                        "text: ${extras.getCharSequence(Notification.EXTRA_TEXT) != null})"
                }
                .ifEmpty { "none" }
        } catch (_: SecurityException) {
            "needs Notification access"
        }
    }
}
