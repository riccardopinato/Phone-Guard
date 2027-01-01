package com.riccardopinato.phoneguard.pocket.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.riccardopinato.phoneguard.pocket.model.SensorCapabilities
import java.util.IdentityHashMap

/** Opaque concrete sensor identity; only the real adapter knows native sensors. */
internal class SensorBinding(val type: Int, val maximumRange: Float)

internal fun interface SensorFrameListener {
    fun onFrame(sensor: SensorBinding, values: FloatArray)
}

/** The narrow native enrollment boundary. Controller admission remains real. */
internal interface SensorRegistrationPlatform {
    val capabilities: SensorCapabilities
    fun sensor(type: Int): SensorBinding?
    fun register(listener: SensorFrameListener, sensor: SensorBinding, period: Int): Boolean
    fun unregister(listener: SensorFrameListener)
}

internal class AndroidSensorRegistrationPlatform(context: Context) : SensorRegistrationPlatform {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val handler = Handler(Looper.getMainLooper())
    private val nativeByBinding = IdentityHashMap<SensorBinding, Sensor>()
    private val bindingsByType = mutableMapOf<Int, SensorBinding>()
    private val nativeListeners = IdentityHashMap<SensorFrameListener, SensorEventListener>()

    init {
        for (type in listOf(Sensor.TYPE_PROXIMITY, Sensor.TYPE_LIGHT, Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) {
            val native = manager.getDefaultSensor(type, true) ?: manager.getDefaultSensor(type) ?: continue
            val binding = SensorBinding(type, native.maximumRange)
            bindingsByType[type] = binding
            nativeByBinding[binding] = native
        }
    }

    override val capabilities = SensorController.detectCapabilities(appContext)

    override fun sensor(type: Int): SensorBinding? = bindingsByType[type]

    override fun register(listener: SensorFrameListener, sensor: SensorBinding, period: Int): Boolean {
        val native = nativeByBinding[sensor] ?: return false
        // Every controller attempt gets one distinct native listener; reuse it
        // only for that attempt's additional sensor registrations.
        val nativeListener = nativeListeners.getOrPut(listener) {
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null) return
                    val binding = nativeByBinding.entries.firstOrNull { it.value === event.sensor }?.key ?: return
                    listener.onFrame(binding, event.values)
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
        }
        return manager.registerListener(nativeListener, native, period, handler)
    }

    override fun unregister(listener: SensorFrameListener) {
        val native = nativeListeners[listener] ?: return
        // If Android throws, retain precisely the old native listener for the
        // controller's cleanup retry; do not silently drop it.
        manager.unregisterListener(native)
        nativeListeners.remove(listener)
    }
}
