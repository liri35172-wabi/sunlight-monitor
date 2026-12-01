package org.wabi.sunlight.shared

import android.content.Context
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject


object SunlightMath {
    /** Adds at most one sampling interval; this remains an estimate, not measured UV exposure. */
    fun accumulate(currentSeconds: Long, lux: Float, thresholdLux: Int, intervalSeconds: Long, eligible: Boolean): Long {
        val credited = if (eligible && lux >= thresholdLux) intervalSeconds.coerceIn(0, 900) else 0L
        return currentSeconds.coerceAtLeast(0) + credited
    }
}

/** Shared persisted state. Duration is an estimate from sparse wrist-light samples, not a UV dose. */
data class SunState(
    val day: String = LocalDate.now().toString(),
    val sunlightSeconds: Long = 0,
    val goalMinutes: Int = 30,
    val thresholdLux: Int = 1800,
    val latestLux: Float = 0f,
    val uvi: Double? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
    val updatedAt: Long = 0L
)

object SunlightStore {
    private const val PREFS = "sunlight_state"
    fun read(context: Context): SunState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val previousDay = p.getString("day", today) ?: today
        if (previousDay != today) {
            val history = try { JSONArray(p.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
            if (previousDay.isNotBlank()) history.put(JSONObject().put("day", previousDay).put("seconds", p.getLong("seconds", 0)))
            val trimmed = JSONArray()
            for (i in (history.length() - 30).coerceAtLeast(0) until history.length()) trimmed.put(history.getJSONObject(i))
            p.edit().putString("history", trimmed.toString()).putString("day", today).putLong("seconds", 0).apply()
        }
        return SunState(day = p.getString("day", today) ?: today,
            sunlightSeconds = p.getLong("seconds", 0), goalMinutes = p.getInt("goal", 30),
            thresholdLux = p.getInt("threshold", 1800), latestLux = p.getFloat("lux", 0f),
            uvi = if (p.contains("uvi")) p.getFloat("uvi", 0f).toDouble() else null,
            sunrise = p.getString("sunrise", null), sunset = p.getString("sunset", null),
            updatedAt = p.getLong("updated", 0))
    }
    fun update(context: Context, transform: (SunState) -> SunState): SunState {
        val next = transform(read(context))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("day", next.day).putLong("seconds", next.sunlightSeconds)
            .putInt("goal", next.goalMinutes).putInt("threshold", next.thresholdLux)
            .putFloat("lux", next.latestLux).apply {
                next.uvi?.let { putFloat("uvi", it.toFloat()) } ?: remove("uvi")
                putString("sunrise", next.sunrise).putString("sunset", next.sunset)
                putLong("updated", next.updatedAt)
            }.apply()
        saveTodayHistory(context, next)
        return next
    }
    private fun saveTodayHistory(context: Context, state: SunState) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = try { JSONArray(p.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val cleaned = JSONArray()
        for (i in 0 until history.length()) { val item = history.getJSONObject(i); if (item.optString("day") != state.day) cleaned.put(item) }
        cleaned.put(JSONObject().put("day", state.day).put("seconds", state.sunlightSeconds))
        val trimmed = JSONArray()
        for (i in (cleaned.length() - 30).coerceAtLeast(0) until cleaned.length()) trimmed.put(cleaned.getJSONObject(i))
        p.edit().putString("history", trimmed.toString()).apply()
    }
    fun history(context: Context, days: Int): List<Pair<String, Long>> {
        read(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rows = try { JSONArray(p.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val values = mutableMapOf<String, Long>()
        for (i in 0 until rows.length()) { val item = rows.getJSONObject(i); values[item.optString("day")] = item.optLong("seconds") }
        val today = LocalDate.now()
        return (days - 1 downTo 0).map { offset -> val date = today.minusDays(offset.toLong()).toString(); date to (values[date] ?: 0L) }
    }
    fun addSample(context: Context, lux: Float, seconds: Long, eligible: Boolean): SunState =
        update(context) { old -> old.copy(latestLux = lux,
            sunlightSeconds = old.sunlightSeconds + if (eligible && lux >= old.thresholdLux) seconds.coerceIn(0, 900) else 0,
            updatedAt = System.currentTimeMillis()) }

    fun toMap(s: SunState) = DataMap().apply {
        putString("day", s.day); putLong("seconds", s.sunlightSeconds); putInt("goal", s.goalMinutes)
        putInt("threshold", s.thresholdLux); putFloat("lux", s.latestLux); putLong("updated", s.updatedAt)
        s.uvi?.let { putDouble("uvi", it) }; s.sunrise?.let { putString("sunrise", it) }; s.sunset?.let { putString("sunset", it) }
    }
    fun fromMap(m: DataMap) = SunState(m.getString("day") ?: LocalDate.now().toString(), m.getLong("seconds"),
        m.getInt("goal", 30), m.getInt("threshold", 1800), m.getFloat("lux"),
        if (m.containsKey("uvi")) m.getDouble("uvi") else null, m.getString("sunrise"), m.getString("sunset"), m.getLong("updated"))
}

/** Data Layer works when both devices have Google Play services and are paired. */
object SunlightSync {
    const val PATH = "/sunlight/state"
    fun publish(context: Context, state: SunState) {
        val req = PutDataMapRequest.create(PATH).apply { dataMap.putAll(SunlightStore.toMap(state)) }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(req)
        Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
            val bytes = SunlightStore.toMap(state).toByteArray()
            nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, PATH, bytes) }
        }
    }
    fun accept(context: Context, map: DataMap) { SunlightStore.update(context) { SunlightStore.fromMap(map) } }
}
