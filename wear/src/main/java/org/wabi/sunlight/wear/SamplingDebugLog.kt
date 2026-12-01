package org.wabi.sunlight.wear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class SamplingDebugSource(val label: String) {
    AUTOMATIC("自动"), REMOTE("远程"), MANUAL("手动")
}

internal data class SamplingDebugEntry(
    val timestamp: Long,
    val source: String,
    val interactive: Boolean,
    val lux: Float?,
    val timedOut: Boolean,
    val sensorAvailable: Boolean
) {
    fun displayText(): String {
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
        val screen = if (interactive) "亮屏" else "息屏"
        val result = when {
            lux != null -> "${lux.toInt()} lx"
            timedOut -> "超时"
            !sensorAvailable -> "无传感器"
            else -> "无读数"
        }
        return "$time $source·$screen $result"
    }
}

/** Small device-local ring buffer; it is intentionally not part of synchronized sunlight state. */
internal object SamplingDebugLog {
    const val PREFERENCES = "sampling_debug_log"
    private const val RECORDS = "recent_records"
    private val lock = Any()

    fun read(context: Context): List<SamplingDebugEntry> = synchronized(lock) {
        val raw = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(RECORDS, null)
            ?: return@synchronized emptyList()
        runCatching {
            val json = JSONArray(raw)
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                SamplingDebugEntry(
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

    fun record(context: Context, source: SamplingDebugSource, interactive: Boolean, result: LightSampleResult) {
        synchronized(lock) {
            val entry = SamplingDebugEntry(
                timestamp = System.currentTimeMillis(),
                source = source.label,
                interactive = interactive,
                lux = result.lux,
                timedOut = result.timedOut,
                sensorAvailable = result.sensorAvailable
            )
            val recent = read(context).toMutableList().also { it.add(0, entry) }.take(5)
            val json = JSONArray()
            recent.forEach { value ->
                json.put(JSONObject().put("timestamp", value.timestamp).put("source", value.source)
                    .put("interactive", value.interactive).put("lux", value.lux ?: JSONObject.NULL)
                    .put("timedOut", value.timedOut).put("sensorAvailable", value.sensorAvailable))
            }
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(RECORDS, json.toString()).apply()
        }
    }
}
