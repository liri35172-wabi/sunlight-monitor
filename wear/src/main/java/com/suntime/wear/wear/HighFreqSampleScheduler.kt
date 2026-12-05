package com.suntime.wear.wear

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.suntime.wear.shared.SamplingDaylight
import com.suntime.wear.shared.SamplingPolicy
import com.suntime.wear.shared.SunlightStore
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Chains daylight-only alarms; Android may still defer inexact alarms during Doze. */
object HighFreqSampleScheduler {
    private const val REQUEST_CODE = 7315

    fun reconcile(context: Context) {
        val app = context.applicationContext
        // Callers must invoke this off the main thread — SunlightStore.read does
        // SharedPreferences IO and WorkManager.getInstance() initialises Room. WearActivity
        // now calls reconcile on Dispatchers.IO after the first frame.
        val interval = runCatching { SunlightStore.read(app) }
            .getOrDefault(com.suntime.wear.shared.SunState()).samplingIntervalMinutes
        if (SamplingPolicy.isHighFrequency(interval)) {
            runCatching { WorkManager.getInstance(app).cancelUniqueWork("sunlight_samples") }
            scheduleNext(app)
        } else {
            runCatching {
                cancelAlarm(app)
                WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                    "sunlight_samples", ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<LightSampleWorker>(15, TimeUnit.MINUTES).build()
                )
            }
        }
    }

    fun scheduleNext(context: Context) {
        val app = context.applicationContext
        val state = SunlightStore.read(app)
        val interval = state.samplingIntervalMinutes
        if (!SamplingPolicy.isHighFrequency(interval)) { cancelAlarm(app); return }
        val now = LocalDateTime.now()
        val next = SamplingDaylight.nextAlarm(now, interval, state.sunrise, state.sunset)
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = pendingIntent(app)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarm.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (_: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            else alarm.set(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    fun cancelAlarm(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pendingIntent(app))
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE, Intent(context, HighFreqSampleReceiver::class.java).setAction(ACTION_SAMPLE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    const val ACTION_SAMPLE = "com.suntime.wear.action.HIGH_FREQ_SAMPLE"
}

class HighFreqSampleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != HighFreqSampleScheduler.ACTION_SAMPLE) {
            HighFreqSampleScheduler.reconcile(context)
            return
        }
        val app = context.applicationContext
        val state = SunlightStore.read(app)
        if (!SamplingPolicy.isHighFrequency(state.samplingIntervalMinutes)) return
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val battery = app.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
                val interactive = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
                if (plugged == 0 && (interactive || SamplingPolicy.shouldReadWhenScreenOff(state.samplingIntervalMinutes, state.screenOffWakeEnabled))) {
                    SampleRunner.run(app, state.samplingIntervalMinutes)
                } else {
                    val reason = if (plugged != 0) "跳过·充电中" else "跳过·息屏未开"
                    SamplingDebugLog.record(app, SamplingDebugSource.AUTOMATIC, interactive, LightSampleResult(null, null, sensorAvailable = true, timedOut = false, failReason = reason))
                }
            } finally {
                HighFreqSampleScheduler.scheduleNext(app)
                pending.finish()
                scope.cancel()
            }
        }
    }
}

class SamplingScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = HighFreqSampleScheduler.reconcile(context)
}
