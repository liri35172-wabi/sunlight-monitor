package com.suntime.wear.wear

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
import com.suntime.wear.shared.StateSource
import com.suntime.wear.shared.SunlightStore
import com.suntime.wear.shared.SunlightSyncRouter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** One short read; always unregisters sensors and releases the bounded CPU wake lock. */
data class LightSampleResult(
    val lux: Float?, val worn: Boolean?, val sensorAvailable: Boolean, val timedOut: Boolean = false,
    val failReason: String = "",
    val wakeRetried: Boolean = false
)

object LightSampler {
    private const val SAMPLE_TIMEOUT_MS = 2_500L
    private const val WAKE_LOCK_MAX_MS = 3_000L
    private const val OFFBODY_GRACE_MS = 400L

    suspend fun sampleOnce(context: Context, publishAndRefresh: Boolean = true): LightSampleResult {
        val first = sampleOnceRaw(context, publishAndRefresh)
        // Wake-once retry: a screen-off timeout often means the sensor was
        // dormant, not that it is dark. Light the dim wake screen once and
        // retry a single time. Only when a retry is warranted; never loops.
        if (!shouldWakeRetry(context, first)) return first
        try { DimWakeGate.wakeOnce(context) } catch (_: Exception) { return first }
        val second = sampleOnceRaw(context, publishAndRefresh)
        return when {
            second.lux != null -> second.copy(wakeRetried = true)
            second.timedOut -> second.copy(
                wakeRetried = true,
                failReason = "唤醒重测后仍没读到"
            )
            second.sensorAvailable -> second.copy(wakeRetried = true)
            else -> second.copy(wakeRetried = true)
        }
    }

    private fun shouldWakeRetry(context: Context, first: LightSampleResult): Boolean {
        if (first.lux != null || !first.timedOut || !first.sensorAvailable) return false
        val app = context.applicationContext
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) return false
        // Keep the existing guards: daylight window only, never while charging.
        val state = try { SunlightStore.read(app) } catch (_: Exception) { return false }
        val now = java.time.LocalDateTime.now().toLocalTime()
        val sunrise = parseTimeOfDay(state.sunrise) ?: java.time.LocalTime.of(6, 0)
        val sunset = parseTimeOfDay(state.sunset) ?: java.time.LocalTime.of(18, 0)
        if (now.isBefore(sunrise) || !now.isBefore(sunset)) return false
        val battery = app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val plugged = battery?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        if (plugged != 0) return false
        return true
    }

    private fun parseTimeOfDay(value: String?): java.time.LocalTime? = try {
        value?.let { java.time.LocalTime.parse(it.substringAfter('T').take(5)) }
    } catch (_: Exception) { null }

    private suspend fun sampleOnceRaw(context: Context, publishAndRefresh: Boolean = true): LightSampleResult {
        val app = context.applicationContext
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SunTime:LightSample")
        wakeLock.acquire(WAKE_LOCK_MAX_MS)
        try {
            val manager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val light = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
                ?: return LightSampleResult(null, null, sensorAvailable = false, failReason = "这块表没有光线传感器")
            val offBody = manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
            val measured = withTimeoutOrNull(SAMPLE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Pair<Float, Boolean?>?> { continuation ->
                    val handler = Handler(Looper.getMainLooper())
                    val onBody = AtomicBoolean(false)
                    val bodyKnown = AtomicBoolean(false)
                    val completed = AtomicBoolean(false)
                    val pendingLux = java.util.concurrent.atomic.AtomicReference<Float?>(null)
                    lateinit var listener: SensorEventListener
                    var delayedResume: Runnable? = null
                    fun finish() {
                        val lux = pendingLux.get() ?: return
                        if (!completed.compareAndSet(false, true)) return
                        if (!continuation.isActive) return
                        delayedResume?.let(handler::removeCallbacks)
                        manager.unregisterListener(listener)
                        continuation.resume(lux to if (bodyKnown.get()) onBody.get() else null)
                    }
                    listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            if (event.sensor.type == Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT) {
                                onBody.set((event.values.firstOrNull() ?: 0f) > 0.5f)
                                bodyKnown.set(true)
                                if (pendingLux.get() != null) finish()
                            } else if (event.sensor.type == Sensor.TYPE_LIGHT) {
                                val value = event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: return
                                if (pendingLux.get() != null || completed.get()) return
                                pendingLux.set(value)
                                if (offBody == null || bodyKnown.get()) {
                                    finish()
                                } else {
                                    // Off-body sensor exists but has not reported yet: give it
                                    // up to 400 ms to become ready before returning "unknown".
                                    val runnable = Runnable { finish() }
                                    delayedResume = runnable
                                    handler.postDelayed(runnable, OFFBODY_GRACE_MS)
                                }
                            }
                        }
                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    continuation.invokeOnCancellation {
                        delayedResume?.let(handler::removeCallbacks)
                        handler.post { manager.unregisterListener(listener) }
                    }
                    // Register off-body first so its initial state arrives before the
                    // first light reading is acted on.
                    offBody?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
                    manager.registerListener(listener, light, SensorManager.SENSOR_DELAY_FASTEST, handler)
                }
            }
            if (measured == null) return LightSampleResult(null, null, sensorAvailable = true, timedOut = true, failReason = "传感器没回音")
            val (lux, worn) = measured
            // Force luxAt forward for every valid reading, even when lux is unchanged,
            // so the phone can tell a fresh return from the previous value.
            val now = System.currentTimeMillis()
            val state = SunlightStore.update(app) { it.copy(latestLux = lux, luxAt = now) }
            if (publishAndRefresh) {
                SunlightSyncRouter.publish(app, state, StateSource.WATCH)
                refreshWatchSurfaces(app)
            }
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
