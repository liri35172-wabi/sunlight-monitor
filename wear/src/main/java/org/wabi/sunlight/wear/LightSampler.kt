package org.wabi.sunlight.wear

import android.content.ComponentName
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.wabi.sunlight.shared.StateSource
import org.wabi.sunlight.shared.SunlightStore
import org.wabi.sunlight.shared.SunlightSyncRouter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** One short read; always unregisters sensors and releases the bounded CPU wake lock. */
data class LightSampleResult(
    val lux: Float?, val worn: Boolean?, val sensorAvailable: Boolean, val timedOut: Boolean = false
)

object LightSampler {
    private const val SAMPLE_TIMEOUT_MS = 2_500L
    private const val WAKE_LOCK_MAX_MS = 3_000L

    suspend fun sampleOnce(context: Context): LightSampleResult {
        val app = context.applicationContext
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sunlight:LightSample")
        wakeLock.acquire(WAKE_LOCK_MAX_MS)
        try {
            val manager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val light = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
                ?: return LightSampleResult(null, null, sensorAvailable = false)
            val offBody = manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
            val measured = withTimeoutOrNull(SAMPLE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Pair<Float, Boolean?>?> { continuation ->
                    val handler = Handler(Looper.getMainLooper())
                    val onBody = AtomicBoolean(false)
                    val bodyKnown = AtomicBoolean(false)
                    val completed = AtomicBoolean(false)
                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            if (event.sensor.type == Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT) {
                                onBody.set((event.values.firstOrNull() ?: 0f) > 0.5f)
                                bodyKnown.set(true)
                            } else if (event.sensor.type == Sensor.TYPE_LIGHT) {
                                val value = event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return
                                if (completed.compareAndSet(false, true) && continuation.isActive) {
                                    manager.unregisterListener(this)
                                    continuation.resume(value to if (bodyKnown.get()) onBody.get() else null)
                                }
                            }
                        }
                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    continuation.invokeOnCancellation { handler.post { manager.unregisterListener(listener) } }
                    manager.registerListener(listener, light, SensorManager.SENSOR_DELAY_FASTEST, handler)
                    offBody?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
                }
            }
            if (measured == null) return LightSampleResult(null, null, sensorAvailable = true, timedOut = true)
            val (lux, worn) = measured
            val state = SunlightStore.update(app) { it.copy(latestLux = lux) }
            SunlightSyncRouter.publish(app, state, StateSource.WATCH)
            refreshWatchSurfaces(app)
            return LightSampleResult(lux, worn, sensorAvailable = true)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }
}

internal fun refreshWatchSurfaces(context: Context) {
    TileService.getUpdater(context).requestUpdate(SunlightTileService::class.java)
    ComplicationDataSourceUpdateRequester.create(context,
        ComponentName(context, SunlightComplicationService::class.java)).requestUpdateAll()
}
