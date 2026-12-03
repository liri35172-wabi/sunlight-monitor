package com.suntime.wear.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.suntime.wear.shared.*
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.Duration

class LightSampleWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val state = SunlightStore.read(applicationContext)
        if (com.suntime.wear.shared.SamplingPolicy.isHighFrequency(state.samplingIntervalMinutes)) return Result.success()
        SampleRunner.run(applicationContext, 15)
        return Result.success()
    }
}

/** Shared execution for standard WorkManager and experimental chained-alarm samples. */
internal object SampleRunner {
    suspend fun run(context: Context, intervalMinutes: Int): Boolean {
        val app = context.applicationContext
        val before = SunlightStore.read(app)
        val nowLocal = LocalDateTime.now()
        val sunrise = parseTime(before.sunrise) ?: LocalTime.of(6, 0)
        val sunset = parseTime(before.sunset) ?: LocalTime.of(18, 0)
        val localTime = nowLocal.toLocalTime()
        if (localTime.isBefore(sunrise) || !localTime.isBefore(sunset)) return false
        val interactive = (app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        // SampleRunner owns the single sync/refresh for automatic samples:
        // LightSampler only stores the reading here, without publishing again.
        val result = try { LightSampler.sampleOnce(app, publishAndRefresh = false) }
            catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true) }
        SamplingDebugLog.record(app, SamplingDebugSource.AUTOMATIC, interactive, result)
        val lux = result.lux ?: return false
        val now = System.currentTimeMillis()
        val prefs = app.getSharedPreferences("sample", Context.MODE_PRIVATE)
        val last = prefs.getLong("last", now)
        val zone = java.time.ZoneId.systemDefault()
        val lastLocal = java.time.Instant.ofEpochMilli(last).atZone(zone).toLocalDateTime()
        val sameDayAfterSunrise = lastLocal.toLocalDate() == nowLocal.toLocalDate() && !lastLocal.toLocalTime().isBefore(sunrise)
        val seconds = if (sameDayAfterSunrise) {
            ((now - last) / 1000).coerceAtLeast(0).coerceAtMost(com.suntime.wear.shared.SunlightMath.maxCreditSeconds(intervalMinutes))
        } else 0L
        val eligible = result.worn != false
        prefs.edit().putLong("last", now).apply()
        val updated = SunlightStore.addSample(app, lux, seconds, eligible)
        // The one publish/refresh for this automatic sample.
        SunlightSyncRouter.publish(app, updated, StateSource.WATCH)
        refreshWatchSurfaces(app)
        // Daily-deduped high-UV sunscreen reminder: strong outdoor light + known high UVI.
        if (updated.uvReminderEnabled && eligible && lux >= updated.thresholdLux) {
            val uvi = updated.uvi
            if (uvi != null && uvi >= 6.0) {
                val prefs = app.getSharedPreferences("sunlight_state", Context.MODE_PRIVATE)
                val today = nowLocal.toLocalDate().toString()
                if (prefs.getString("notified_uv_day", null) != today) {
                    val lvlText = when {
                        uvi < 8.0 -> "UV 偏高 · 出门建议涂防晒、戴帽或墨镜"
                        else -> "UV 很强 · 出门务必防晒，尽量避开正午暴晒"
                    }
                    val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("sunlight_uv", "防晒提醒", NotificationManager.IMPORTANCE_DEFAULT))
                    val title = "紫外线偏高（UV ${String.format(java.util.Locale.US, "%.1f", uvi)}），出门记得防晒"
                    nm.notify(21, NotificationCompat.Builder(app, "sunlight_uv")
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle(title)
                        .setContentText(lvlText)
                        .setAutoCancel(true)
                        .build())
                    prefs.edit().putString("notified_uv_day", today).apply()
                }
            }
        }
        maybeNotifyMilestones(app, updated, eligible, lux, nowLocal)
        return true
    }

    /** Daily-deduped milestone reminders: goal met (ID 18), weighted attainment reached (ID 19), over-exposure (ID 20). */
    private fun maybeNotifyMilestones(app: android.content.Context, state: SunState, eligible: Boolean, lux: Float, nowLocal: LocalDateTime) {
        if (!state.uvReminderEnabled) return
        val prefs = app.getSharedPreferences("sunlight_state", android.content.Context.MODE_PRIVATE)
        val today = nowLocal.toLocalDate().toString()
        val goalSec = state.goalMinutes.coerceAtLeast(1) * 60L
        val secs = state.sunlightSeconds
        fun getNm(id: String, name: String): NotificationManager {
            val nm = app.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT))
            return nm
        }
        fun once(key: String, id: Int, title: String, body: String) {
            val nm = getNm("sunlight_milestone", "里程碑提醒")
            nm.notify(id, NotificationCompat.Builder(app, "sunlight_milestone")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(body).setAutoCancel(true).build())
            prefs.edit().putString(key, today).apply()
        }
        if (secs >= goalSec && prefs.getString("notified_goal_day", null) != today) {
            once("notified_goal_day", 18, "晒够啦，今日目标已达成", "今天已检测 ${secs/60} / ${state.goalMinutes} 分钟")
        }
        val attainment = SunlightMath.weightedAttainmentPercent(secs, state.goalMinutes, state.uvi)
        if (attainment >= 100 && prefs.getString("notified_attainment_day", null) != today) {
            once("notified_attainment_day", 19, "加权达成度已达标", "今日加权达成度 100%，后续按需防晒")
        }
        if (secs >= goalSec * 2 && eligible && lux >= state.thresholdLux && prefs.getString("notified_overdo_day", null) != today) {
            once("notified_overdo_day", 20, "别晒过头啦，注意遮阳补水", "今日日照已远超目标，请适当休息")
        }
    }

    private fun parseTime(value: String?): LocalTime? = try {
        value?.let { LocalTime.parse(it.substringAfter('T').take(5)) }
    } catch (_: Exception) { null }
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
