package com.riccardopinato.phoneguard.charging

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

class ChargingStateMonitor(
    context: Context
) {
    private val appContext =
        context.applicationContext

    fun isPowerConnected(): Boolean {
        val battery =
            appContext.registerReceiver(
                null,
                IntentFilter(
                    Intent.ACTION_BATTERY_CHANGED
                )
            ) ?: return false

        val plugged =
            battery.getIntExtra(
                BatteryManager.EXTRA_PLUGGED,
                0
            )

        // Battery status may lag behind the cable state. Only a positive
        // external power source is sufficient to arm Charging protection.
        return plugged > 0
    }
}
