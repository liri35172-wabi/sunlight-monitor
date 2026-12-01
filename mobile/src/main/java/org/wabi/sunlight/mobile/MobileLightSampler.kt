package org.wabi.sunlight.mobile

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class PhoneLightSample(val lux: Float?, val sensorAvailable: Boolean, val timedOut: Boolean = false)

/** Temporary phone-only reading: never writes to SunlightStore or any sync channel. */
object MobileLightSampler {
    private const val TIMEOUT_MS = 1_500L

    suspend fun sampleOnce(context: Context): PhoneLightSample {
        val manager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val light = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
            ?: return PhoneLightSample(null, sensorAvailable = false)
        val value = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Float?> { continuation ->
                val handler = Handler(Looper.getMainLooper())
                val completed = AtomicBoolean(false)
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val lux = event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return
                        if (completed.compareAndSet(false, true) && continuation.isActive) {
                            manager.unregisterListener(this)
                            continuation.resume(lux)
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                continuation.invokeOnCancellation { handler.post { manager.unregisterListener(listener) } }
                manager.registerListener(listener, light, SensorManager.SENSOR_DELAY_NORMAL, handler)
            }
        }
        return if (value == null) PhoneLightSample(null, sensorAvailable = true, timedOut = true)
        else PhoneLightSample(value, sensorAvailable = true)
    }
}
