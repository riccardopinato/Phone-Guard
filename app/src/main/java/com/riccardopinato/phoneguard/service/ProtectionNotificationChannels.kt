package com.riccardopinato.phoneguard.service

/** Stable system channel IDs shared by the foreground service and read-only diagnostics. */
object ProtectionNotificationChannels {
    const val MONITOR = "phone_guard_monitor"
    const val ALARM = "phone_guard_alarm"
}

enum class NotificationChannelReadiness {
    AVAILABLE,
    APP_BLOCKED,
    CHANNEL_BLOCKED,
    NOT_INITIALIZED,
    UNKNOWN
}

/**
 * Inspect only the current Android configuration, not actual notification delivery.
 * Android channel importance NONE is zero, positive values permit posting, and
 * negative/unspecified importance cannot establish availability.
 */
fun notificationChannelReadiness(
    appNotificationsEnabled: Boolean?,
    channelImportance: Int?
): NotificationChannelReadiness = when {
    appNotificationsEnabled == false -> NotificationChannelReadiness.APP_BLOCKED
    appNotificationsEnabled == null -> NotificationChannelReadiness.UNKNOWN
    channelImportance == null -> NotificationChannelReadiness.NOT_INITIALIZED
    channelImportance == 0 -> NotificationChannelReadiness.CHANNEL_BLOCKED
    channelImportance > 0 -> NotificationChannelReadiness.AVAILABLE
    else -> NotificationChannelReadiness.UNKNOWN
}
