package com.suntime.wear.wear

import android.content.Context
import com.suntime.wear.shared.SamplingLogEntry
import com.suntime.wear.shared.SunlightStore
import com.suntime.wear.shared.SunlightSync
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class SamplingDebugSource(val label: String) {
    AUTOMATIC("自动"), REMOTE("远程"), MANUAL("手动")
}

internal fun SamplingLogEntry.displayText(): String {
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
    val screen = if (interactive) "亮屏" else "息屏"
    val luxValue = lux
    val result = when {
        luxValue != null -> "${luxValue.toInt()} lx"
        timedOut -> "超时"
        !sensorAvailable -> "无传感器"
        else -> "无读数"
    }
    return "$time $source·$screen $result"
}

/**
 * Watch sampling history. Records live in the shared [SunlightStore]
 * (samplingLogs) so they sync to the phone and the watch only shows
 * the latest one; the legacy device-local prefs are read once as a
 * migration fallback and still written for downgrade compatibility.
 */
internal object SamplingDebugLog {
    const val PREFERENCES = "sampling_debug_log"
    private const val RECORDS = "recent_records"
    private val lock = Any()

    fun read(context: Context): List<SamplingLogEntry> {
        val fromStore = runCatching { SunlightStore.read(context).samplingLogs }.getOrDefault(emptyList())
        if (fromStore.isNotEmpty()) return fromStore
        return synchronized(lock) {
            val raw = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(RECORDS, null)
                ?: return@synchronized emptyList()
            runCatching {
                val json = JSONArray(raw)
                (0 until json.length()).mapNotNull { index ->
                    val item = json.optJSONObject(index) ?: return@mapNotNull null
                    SamplingLogEntry(
                        timestamp = item.optLong("timestamp"),
                        source = item.optString("source", "自动"),
                        interactive = item.optBoolean("interactive"),
                        lux = if (item.isNull("lux")) null else item.optDouble("lux").toFloat(),
                        timedOut = item.optBoolean("timedOut"),
                        sensorAvailable = item.optBoolean("sensorAvailable", true)
                    )
                }
            }.getOrDefault(emptyList())
        }
    }

    fun record(context: Context, source: SamplingDebugSource, interactive: Boolean, result: LightSampleResult) {
        val app = context.applicationContext
        val entry = SamplingLogEntry(
            timestamp = System.currentTimeMillis(),
            source = source.label,
            interactive = interactive,
            lux = result.lux,
            timedOut = result.timedOut,
            sensorAvailable = result.sensorAvailable
        )
        val updated = runCatching { SunlightStore.mergeSamplingLogEntries(app, listOf(entry)) }
            .getOrElse { SunlightStore.read(app).copy(samplingLogs = listOf(entry) + SunlightStore.read(app).samplingLogs) }
        synchronized(lock) {
            val recent = updated.samplingLogs.take(5)
            val json = JSONArray()
            recent.forEach { value ->
                json.put(JSONObject().put("timestamp", value.timestamp).put("source", value.source)
                    .put("interactive", value.interactive).put("lux", value.lux ?: JSONObject.NULL)
                    .put("timedOut", value.timedOut).put("sensorAvailable", value.sensorAvailable))
            }
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(RECORDS, json.toString()).apply()
        }
        runCatching { SunlightSync.publishSamplingLog(app, updated.samplingLogs) }
    }
}
