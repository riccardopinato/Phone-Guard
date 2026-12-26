package com.riccardopinato.phoneguard.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtectionNotificationChannelsTest {
    @Test fun existingChannelIdsRemainStable() {
        assertEquals("phone_guard_monitor", ProtectionNotificationChannels.MONITOR)
        assertEquals("phone_guard_alarm", ProtectionNotificationChannels.ALARM)
    }

    @Test fun channelDisabledOverridesAppPermission() {
        assertEquals(
            NotificationChannelReadiness.CHANNEL_BLOCKED,
            notificationChannelReadiness(true, 0)
        )
        assertEquals(
            NotificationChannelReadiness.AVAILABLE,
            notificationChannelReadiness(true, 2)
        )
    }

    @Test fun globalBlockOverridesChannelAvailability() {
        for (importance in listOf(null, 0, 2, 4)) {
            assertEquals(
                NotificationChannelReadiness.APP_BLOCKED,
                notificationChannelReadiness(false, importance)
            )
        }
    }

    @Test fun uninitializedChannelDoesNotPretendToBeEnabledOrBlocked() {
        assertEquals(
            NotificationChannelReadiness.NOT_INITIALIZED,
            notificationChannelReadiness(true, null)
        )
    }

    @Test fun unknownSettingsNeverClaimAvailability() {
        assertEquals(
            NotificationChannelReadiness.UNKNOWN,
            notificationChannelReadiness(null, 4)
        )
        assertEquals(
            NotificationChannelReadiness.UNKNOWN,
            notificationChannelReadiness(true, -1000)
        )
    }
}
