package org.wabi.sunlight.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.delay
import org.wabi.sunlight.shared.*
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class LightSampleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manager = applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val light = manager.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return Result.success()
        val offBody = manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
        val lux = AtomicReference<Float?>(null)
        val onBody = AtomicBoolean(offBody == null)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_LIGHT) event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0f }?.let(lux::set)
                if (event.sensor.type == Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT) onBody.set((event.values.firstOrNull() ?: 0f) > 0.5f)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        manager.registerListener(listener, light, SensorManager.SENSOR_DELAY_NORMAL)
        offBody?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        try { delay(1200) } finally { manager.unregisterListener(listener) }
        val sampledLux = lux.get() ?: return Result.success()
        val now = System.currentTimeMillis(); val prefs = applicationContext.getSharedPreferences("sample", Context.MODE_PRIVATE)
        val last = prefs.getLong("last", now)
        val s = SunlightStore.read(applicationContext)
        val t = LocalTime.now()
        val sunrise = parseTime(s.sunrise) ?: LocalTime.of(6,0); val sunset = parseTime(s.sunset) ?: LocalTime.of(18,0)
        val daylight = !t.isBefore(sunrise) && t.isBefore(sunset)
        val eligible = daylight && onBody.get()
        prefs.edit().putLong("last", now).apply()
        val updated = SunlightStore.addSample(applicationContext, sampledLux, ((now-last)/1000).coerceIn(0,900), eligible)
        SunlightSyncRouter.publish(applicationContext, updated, StateSource.WATCH)
        androidx.wear.tiles.TileService.getUpdater(applicationContext).requestUpdate(SunlightTileService::class.java)
        androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
            .create(applicationContext, android.content.ComponentName(applicationContext, SunlightComplicationService::class.java))
            .requestUpdateAll()
        return Result.success()
    }
    private fun parseTime(value: String?): LocalTime? = try { value?.let { LocalTime.parse(it.substringAfter('T').take(5), DateTimeFormatter.ofPattern("H:mm")) } } catch (_: Exception) { null }
}

class GoalReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = SunlightStore.read(applicationContext)
        if (s.sunlightSeconds / 60 < s.goalMinutes) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("sunlight_goal", "日照目标", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(17, NotificationCompat.Builder(applicationContext, "sunlight_goal").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("今天的日照目标还差一点").setContentText("${s.sunlightSeconds/60} / ${s.goalMinutes} 分钟")
                .setAutoCancel(true).build())
        }
        scheduleNext(applicationContext)
        return Result.success()
    }
    companion object {
        fun scheduleNext(context: Context) {
            val now = LocalDateTime.now()
            val state = SunlightStore.read(context)
            val sunset = try { state.sunset?.let { LocalTime.parse(it.take(5)) } } catch (_: Exception) { null }
            val reminderTime = (sunset ?: LocalTime.of(17, 0)).minusHours(2).coerceAtLeast(LocalTime.of(15, 0))
            var at = now.toLocalDate().atTime(reminderTime)
            if (!at.isAfter(now)) at = at.plusDays(1)
            val delay = Duration.between(now, at).toMillis().coerceAtLeast(1000)
            val request = androidx.work.OneTimeWorkRequestBuilder<GoalReminderWorker>()
                .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS).build()
            val key = "sunlight_goal_check_${at.toLocalDate()}"
            androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(key, androidx.work.ExistingWorkPolicy.KEEP, request)
        }
    }
}
