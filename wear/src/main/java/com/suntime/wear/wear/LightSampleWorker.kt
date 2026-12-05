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
        if (com.suntime.wear.shared.SamplingPolicy.isHighFrequency(state.samplingIntervalMinutes)) {
            SamplingDebugLog.recordSkipLocal(applicationContext, "跳过·高频模式周期任务", (applicationContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive)
            return Result.success()
        }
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
        val interactive = (app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        if (localTime.isBefore(sunrise) || !localTime.isBefore(sunset)) {
            SamplingDebugLog.recordSkipLocal(app, "跳过·夜间（日出前/日落后）", interactive)
            return false
        }
        // SampleRunner owns the single sync/refresh for automatic samples:
        // LightSampler only stores the reading here, without publishing again.
        val result = try { LightSampler.sampleOnce(app, publishAndRefresh = false) }
            catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true, failReason = "采样异常") }
        SamplingDebugLog.record(app, SamplingDebugSource.AUTOMATIC, interactive, result)
        if (result.lux == null) return false
        creditSample(app, result, intervalMinutes)
        return true
    }

    /**
     * Shared credit step for every valid watch reading (automatic, watch-manual,
     * phone-triggered remote): addSample with interval-capped credit, then ONE
     * state publish. Manual taps reuse the same "last" anchor, so repeated taps
     * credit only the elapsed time since the previous reading, never a full
     * interval per tap. Night readings refresh latestLux but credit nothing.
     */
    internal suspend fun creditSample(context: Context, result: LightSampleResult, intervalMinutes: Int): SunState? {
        val app = context.applicationContext
        val lux = result.lux ?: return null
        val before = SunlightStore.read(app)
        val now = System.currentTimeMillis()
        val nowLocal = LocalDateTime.now()
        val sunrise = parseTime(before.sunrise) ?: LocalTime.of(6, 0)
        val sunset = parseTime(before.sunset) ?: LocalTime.of(18, 0)
        val daytime = !nowLocal.toLocalTime().isBefore(sunrise) && nowLocal.toLocalTime().isBefore(sunset)
        val seconds = if (daytime) {
            val prefs = app.getSharedPreferences("sample", Context.MODE_PRIVATE)
            val last = prefs.getLong("last", now)
            val zone = java.time.ZoneId.systemDefault()
            val lastLocal = java.time.Instant.ofEpochMilli(last).atZone(zone).toLocalDateTime()
            val sameDayAfterSunrise = lastLocal.toLocalDate() == nowLocal.toLocalDate() && !lastLocal.toLocalTime().isBefore(sunrise)
            val credit = if (sameDayAfterSunrise) {
                ((now - last) / 1000).coerceAtLeast(0).coerceAtMost(com.suntime.wear.shared.SunlightMath.maxCreditSeconds(intervalMinutes))
            } else 0L
            prefs.edit().putLong("last", now).apply()
            credit
        } else 0L
        val eligible = daytime && result.worn != false
        val updated = SunlightStore.addSample(app, lux, seconds, eligible)
        // The one publish/refresh for this reading.
        SunlightSyncRouter.publish(app, updated, StateSource.WATCH)
        refreshWatchSurfaces(app)
        // Forecast-UV trigger converged to mobile (single daily trigger); watch does not
        // trigger it — forecast context only, no duplicate notification.
        maybeNotifyMilestones(app, updated, eligible, lux, nowLocal)
        return updated
    }

    /** Daily-deduped milestone reminders: effective goal met (ID 18), over-exposure (ID 20). Each at most once/day. */
    private fun maybeNotifyMilestones(app: android.content.Context, state: SunState, eligible: Boolean, lux: Float, nowLocal: LocalDateTime) {
        if (!state.uvReminderEnabled) return
        val prefs = app.getSharedPreferences("sunlight_state", android.content.Context.MODE_PRIVATE)
        val today = nowLocal.toLocalDate().toString()
        val goalSec = state.goalMinutes.coerceAtLeast(1) * 60L
        val secs = state.effectiveDaylightSeconds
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
            once("notified_goal_day", 18, "今天的光攒够了", "已经攒了 ${secs/60} 分钟，${state.modeLabel}")
        }
        if (secs >= goalSec * 2 && eligible && lux >= EffectiveDaylight.BRIGHT_LUX && prefs.getString("notified_overdo_day", null) != today) {
            once("notified_overdo_day", 20, "别晒过头啦，注意遮阳补水", "今天的光已经多多了，歇一会儿吧")
        }
    }

    private fun parseTime(value: String?): LocalTime? = try {
        value?.let { LocalTime.parse(it.substringAfter('T').take(5)) }
    } catch (_: Exception) { null }
}

class GoalReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val s = SunlightStore.read(applicationContext)
        val prefs = applicationContext.getSharedPreferences("sunlight_state", Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        if (s.effectiveDaylightSeconds / 60 < s.goalMinutes && prefs.getString("notified_goal_reminder_day", null) != today) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("sunlight_goal", "日照目标", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(17, NotificationCompat.Builder(applicationContext, "sunlight_goal").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("今天的有效日光还差一点").setContentText("已经攒了 ${s.effectiveDaylightSeconds/60} 分钟，还差 ${s.goalMinutes - (s.effectiveDaylightSeconds / 60).toInt()} 分钟到目标")
                .setAutoCancel(true).build())
            prefs.edit().putString("notified_goal_reminder_day", today).apply()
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
            // WorkManager init (Room) can block / throw on a cold main thread — never let a
            // scheduling failure crash the caller (WearActivity now schedules on IO anyway).
            runCatching { androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(key, androidx.work.ExistingWorkPolicy.KEEP, request) }
        }
    }
}
