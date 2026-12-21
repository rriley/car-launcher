package info.vsecurity.carlauncher

import android.service.notification.NotificationListenerService

/**
 * Does nothing itself: Android only lets an app see other apps' media sessions when it has an
 * enabled notification listener. Notifications are never read or stored.
 */
class MediaListenerService : NotificationListenerService()
