package com.riccardopinato.phoneguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.riccardopinato.phoneguard.charging.ChargingStateMonitor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChargingStateMonitorInstrumentedTest {
    private fun monitor(intent: Intent?): ChargingStateMonitor {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext(): Context = this
            override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? = intent
        }
        return ChargingStateMonitor(context)
    }

    private fun battery(plugged: Int?, status: Int) = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
        if (plugged != null) putExtra(BatteryManager.EXTRA_PLUGGED, plugged)
        putExtra(BatteryManager.EXTRA_STATUS, status)
    }

    @Test
    fun missingOrNonPositivePlugNeverArmsCharging() {
        assertFalse(monitor(null).isPowerConnected())
        for (status in listOf(BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL)) {
            for (plugged in listOf(null, 0, -1)) {
                assertFalse(monitor(battery(plugged, status)).isPowerConnected())
            }
        }
    }

    @Test
    fun realPowerSourceCountsEvenWhenBatteryNotCharging() {
        for (plugged in listOf(BatteryManager.BATTERY_PLUGGED_AC, BatteryManager.BATTERY_PLUGGED_USB, BatteryManager.BATTERY_PLUGGED_WIRELESS)) {
            assertTrue(monitor(battery(plugged, BatteryManager.BATTERY_STATUS_NOT_CHARGING)).isPowerConnected())
        }
    }
}
