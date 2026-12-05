package com.suntime.wear.shared

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.json.JSONArray
import kotlin.math.roundToInt
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

object SamplingPolicy {
    fun isHighFrequency(intervalMinutes: Int): Boolean = intervalMinutes == 3 || intervalMinutes == 5
    fun shouldReadWhenScreenOff(intervalMinutes: Int, screenOffWakeEnabled: Boolean): Boolean =
        isHighFrequency(intervalMinutes) && screenOffWakeEnabled
}

object SunlightMath {
    /** Adds at most one sampling interval; an estimate, not measured UV exposure. */
    fun maxCreditSeconds(intervalMinutes: Int): Long = when (intervalMinutes) {
        3 -> 180L
        5 -> 300L
        else -> 900L
    }

    fun accumulate(currentSeconds: Long, lux: Float, thresholdLux: Int, intervalSeconds: Long, eligible: Boolean, maxSeconds: Long = 900L): Long {
        val credited = if (eligible && lux >= thresholdLux) intervalSeconds.coerceIn(0, maxSeconds.coerceIn(0, 900)) else 0L
        return currentSeconds.coerceAtLeast(0) + credited
    }

    @Deprecated("Use EffectiveDaylight.effectiveDaylightPercent; kept only for backward-compatible reads of old states.")
    /**
     * Neutral relative daylight attainment: daylight minutes weighted by UV tier (0.5-1.5)
     * divided by the daily target, capped at 100% for display.
     * UVI is erythema-weighted irradiance (CIE 209), not a vitamin D dose; the tiers are a
     * retained product approximation for a relative index only, not a validated vitamin D model.
     * It does not account for exposed skin area, clothing, glass, sunscreen or skin type, and
     * synthesis shows a plateau with large individual differences, so there is no single
     * saturation point. High UV gets no extra weighting beyond the tiers as a product trade-off
     * to avoid overestimation, not a scientific threshold.
     */
    fun weightedAttainmentPercent(sunlightSeconds: Long, goalMinutes: Int, uvi: Double?): Int {
        val base = sunlightSeconds.coerceAtLeast(0).toFloat() / (goalMinutes.coerceAtLeast(1) * 60f)
        val w = when {
            uvi == null -> 1.0f
            uvi < 1.0 -> 0.5f
            uvi < 3.0 -> 0.8f
            uvi < 6.0 -> 1.0f
            uvi < 8.0 -> 1.25f
            else -> 1.5f
        }
        return (base * w * 100f).roundToInt().coerceIn(0, 100)
    }
}

/**
 * Honest daylight metric derived from measured wrist lux only. No UVI multiplier.
 *
 * Product parameters to validate, NOT scientific thresholds:
 * - below [PARTIAL_LUX] lux (250) credits nothing: ordinary indoor light is not daylight.
 *   The 250 lux order-of-magnitude aligns with circadian daytime recommendations
 *   (melanopic EDI >= 250 lux at the eye in daytime, Brown et al. 2022), but a wrist
 *   sensor is not eye-level melanopic EDI, so this is a starting product value.
 * - [PARTIAL_LUX]..[BRIGHT_LUX] credits [PARTIAL_WEIGHT] (0.5): partial credit only.
 * - at/above [BRIGHT_LUX] lux (1000) credits 1.0 and counts as a bright minute:
 *   1000 lux is the order of magnitude used in myopia/outdoor-light studies as
 *   "bright", but it is not a proven biological switch.
 * Exact cutoffs and the 0.5 partial weight must be field-calibrated; they are
 * conventions for a relative index, not measured dose.
 * A sample may credit at most its sampling interval (capped at 900s by callers).
 */
object EffectiveDaylight {
    const val PARTIAL_LUX = 250f
    const val BRIGHT_LUX = 1000f
    const val PARTIAL_WEIGHT = 0.5f

    fun luxWeight(lux: Float): Float = when {
        lux.isNaN() || lux < PARTIAL_LUX -> 0f
        lux < BRIGHT_LUX -> PARTIAL_WEIGHT
        else -> 1f
    }

    fun isBright(lux: Float): Boolean = !lux.isNaN() && lux >= BRIGHT_LUX

    fun creditSeconds(lux: Float, intervalSeconds: Long, eligible: Boolean, maxSeconds: Long = 900L): Long {
        if (!eligible) return 0L
        val capped = intervalSeconds.coerceIn(0L, maxSeconds.coerceIn(0L, 900L))
        return (capped.toFloat() * luxWeight(lux)).roundToInt().toLong()
    }

    fun accumulateEffective(currentSeconds: Long, lux: Float, intervalSeconds: Long, eligible: Boolean, maxSeconds: Long = 900L): Long =
        currentSeconds.coerceAtLeast(0L) + creditSeconds(lux, intervalSeconds, eligible, maxSeconds)

    fun accumulateBright(currentSeconds: Long, lux: Float, intervalSeconds: Long, eligible: Boolean, maxSeconds: Long = 900L): Long {
        val capped = intervalSeconds.coerceIn(0L, maxSeconds.coerceIn(0L, 900L))
        return currentSeconds.coerceAtLeast(0L) + if (eligible && isBright(lux)) capped else 0L
    }

    fun effectiveDaylightPercent(effectiveSeconds: Long, goalMinutes: Int): Int {
        val base = effectiveSeconds.coerceAtLeast(0L).toFloat() / (goalMinutes.coerceAtLeast(1) * 60f)
        return (base * 100f).roundToInt().coerceIn(0, 100)
    }

    fun effectiveMinutes(effectiveSeconds: Long): Int = (effectiveSeconds.coerceAtLeast(0L) / 60L).toInt()
    fun brightMinutes(brightSeconds: Long): Int = (brightSeconds.coerceAtLeast(0L) / 60L).toInt()
}

/**
 * Playful reference estimate for vitamin D, NOT a measurement and NOT a medical dose.
 * Model (same function used by mobile, watch and widget):
 * percent = effectiveMinutes / goalMinutes * forecastUvWeight * 100
 * forecastUvi is a forecast, never a wrist measurement. The weight tiers reuse the
 * retained product approximation; exposed skin, clothing, glass, sunscreen, skin type,
 * age, shade and clouds are all assumed standard and can shift the real amount a lot.
 * Percent is intentionally uncapped (serial fun, e.g. 513%) while visuals cap the
 * fill at 100%. IU shown in UI is only 600 * percent / 100, a conversion of a
 * 600 daily reference value, not a lab result.
 */
object VitaminDEstimate {
    fun forecastUvWeight(forecastUvi: Double?): Float = when {
        forecastUvi == null || forecastUvi.isNaN() -> 1.0f
        forecastUvi < 1.0 -> 0.5f
        forecastUvi < 3.0 -> 0.8f
        forecastUvi < 6.0 -> 1.0f
        forecastUvi < 8.0 -> 1.25f
        else -> 1.5f
    }

    fun estimatedVitaminDPercent(effectiveMinutes: Int, goalMinutes: Int, forecastUvi: Double?): Int {
        if (effectiveMinutes <= 0) return 0
        val base = effectiveMinutes.toFloat() / goalMinutes.coerceAtLeast(1).toFloat()
        val raw = base * forecastUvWeight(forecastUvi) * 100f
        if (!raw.isFinite()) return 0
        return raw.roundToInt().coerceIn(0, 9999)
    }

    fun estimatedIu(effectiveMinutes: Int, goalMinutes: Int, forecastUvi: Double?): Int {
        val pct = estimatedVitaminDPercent(effectiveMinutes, goalMinutes, forecastUvi)
        return (600f * pct / 100f).roundToInt().coerceAtLeast(0)
    }

    fun jarFillFraction(percent: Int): Float = (percent / 100f).coerceIn(0f, 1f)

    fun titleFor(percent: Int, durationRatio: Float): String = when {
        percent >= 200 || durationRatio >= 2f -> "别晒过头"
        percent >= 100 -> "维D满格"
        else -> "还差一点"
    }
}

/**
 * O1 locked: dual mode, switchable. Presets are explicit PRODUCT CHOICES, not science.
 * Display labels are use-based (昼夜节律/近视防控), not people labels. Stored values
 * stay ADULT/CHILD so existing installs and sync keep working unchanged; only `label` changed.
 * - ADULT (昼夜节律, default): 45 effective minutes (circadian reference, 30-60 range discussed).
 * - CHILD (近视防控): 100 effective minutes (outdoor-time / myopia-prevention direction, 80-120 range discussed).
 * Changing mode sets goalMinutes to that preset; afterwards the slider can override freely
 * (mode stays, value is custom). Old states without the field load as ADULT with their
 * stored goalMinutes preserved.
 */
enum class DaylightMode(val stored: String, val presetGoalMinutes: Int, val label: String) {
    ADULT("ADULT", 45, "昼夜节律"),
    CHILD("CHILD", 100, "近视防控");

    companion object {
        fun fromStored(value: String?): DaylightMode =
            values().firstOrNull { it.stored.equals(value, ignoreCase = true) } ?: ADULT
        fun preset(mode: DaylightMode): Int = mode.presetGoalMinutes
    }
}

/**
 * O2 locked: forecast UV reminder retained but downgraded.
 * - At most one daily trigger, title/body must say 预报UV, never present as measured dose.
 * - Weather-expiry degradation: weather older than 6h is stale; suppress trigger + show warning.
 * Pure helpers so unit tests can pin the single-trigger/expiry logic; call sites add day dedup.
 */
object ForecastUvPolicy {
    const val WEATHER_MAX_AGE_MS: Long = 6L * 60L * 60L * 1000L
    const val TRIGGER_UV_THRESHOLD = 6.0

    fun isWeatherFresh(weatherAt: Long, nowMillis: Long): Boolean =
        weatherAt > 0L && (nowMillis - weatherAt) in 0..WEATHER_MAX_AGE_MS

    fun shouldTrigger(uvi: Double?, uvReminderEnabled: Boolean, weatherAt: Long, nowMillis: Long, minutesOfDay: Int?, sunriseMinutes: Int?, sunsetMinutes: Int?): Boolean {
        if (!uvReminderEnabled) return false
        val u = uvi ?: return false
        if (u < TRIGGER_UV_THRESHOLD) return false
        if (!isWeatherFresh(weatherAt, nowMillis)) return false
        if (minutesOfDay != null && sunriseMinutes != null && sunsetMinutes != null) {
            if (minutesOfDay < sunriseMinutes || minutesOfDay >= sunsetMinutes) return false
        }
        return true
    }

    /** Forecast wording with update time; never a measured-dose claim. */
    fun forecastTitle(uvi: Double, weatherAt: Long): String {
        val time = java.time.Instant.ofEpochMilli(weatherAt).atZone(java.time.ZoneId.systemDefault())
        val hhmm = String.format(java.util.Locale.US, "%02d:%02d", time.hour, time.minute)
        return "预报UV偏高（${String.format(java.util.Locale.US, "%.1f", uvi)}，${hhmm} 的预报），出门带上防晒"
    }
}

/** Pure local-time daylight boundary used by the alarm scheduler and unit tests. */
object SamplingDaylight {
    fun parse(value: String?, fallback: LocalTime): LocalTime = try {
        value?.let { LocalTime.parse(it.substringAfter('T').take(5)) } ?: fallback
    } catch (_: Exception) { fallback }

    /** Returns the next eligible chained alarm; outside daylight it lands at sunrise. */
    fun nextAlarm(now: LocalDateTime, intervalMinutes: Int, sunrise: String?, sunset: String?): LocalDateTime {
        val rise = parse(sunrise, LocalTime.of(6, 0))
        val set = parse(sunset, LocalTime.of(18, 0))
        val todayRise = now.toLocalDate().atTime(rise)
        val todaySet = now.toLocalDate().atTime(set)
        if (now.isBefore(todayRise)) return todayRise
        if (!now.isBefore(todaySet)) return now.toLocalDate().plusDays(1).atTime(rise)
        val candidate = now.plusMinutes(intervalMinutes.coerceIn(3, 15).toLong())
        return if (candidate.isBefore(todaySet)) candidate else now.toLocalDate().plusDays(1).atTime(rise)
    }
}

enum class StateSource { WATCH, MOBILE, CLOUD }

/** One watch sampling attempt, synced to the phone for history viewing. */
data class SamplingLogEntry(
    val timestamp: Long,
    val source: String,
    val interactive: Boolean,
    val lux: Float?,
    val timedOut: Boolean,
    val sensorAvailable: Boolean,
    val failReason: String = "",
    val wakeRetried: Boolean = false
)

/**
 * Union of sampling logs by timestamp (incoming wins on a duplicate),
 * newest first, capped. Duplicate timestamps are the same attempt
 * delivered over two transports, so they must never double-count.
 */
fun mergeSamplingLogs(local: List<SamplingLogEntry>, incoming: List<SamplingLogEntry>, cap: Int = 20): List<SamplingLogEntry> {
    val byTime = linkedMapOf<Long, SamplingLogEntry>()
    local.forEach { byTime[it.timestamp] = it }
    incoming.forEach { byTime[it.timestamp] = it }
    return byTime.values.sortedByDescending { it.timestamp }.take(cap)
}

fun encodeSamplingLogs(logs: List<SamplingLogEntry>): String {
    val json = JSONArray()
    logs.forEach { value ->
        json.put(JSONObject().put("timestamp", value.timestamp).put("source", value.source)
            .put("interactive", value.interactive).put("lux", value.lux ?: JSONObject.NULL)
            .put("timedOut", value.timedOut).put("sensorAvailable", value.sensorAvailable).put("failReason", value.failReason).put("wakeRetried", value.wakeRetried))
    }
    return json.toString()
}

fun decodeSamplingLogs(raw: String?): List<SamplingLogEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val json = JSONArray(raw)
        (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val timestamp = item.optLong("timestamp")
            if (timestamp <= 0L) return@mapNotNull null
            SamplingLogEntry(
                timestamp = timestamp,
                source = item.optString("source", "自动").ifBlank { "自动" },
                interactive = item.optBoolean("interactive"),
                lux = if (item.isNull("lux")) null else item.optDouble("lux").toFloat(),
                timedOut = item.optBoolean("timedOut"),
                sensorAvailable = item.optBoolean("sensorAvailable", true),
                failReason = item.optString("failReason", ""),
                wakeRetried = item.optBoolean("wakeRetried", false)
            )
        }
    }.getOrDefault(emptyList())
}

/** Collapses legacy duplicate days, keeping the highest recorded total and latest 30 dates. */
fun deduplicateHistory(entries: List<Pair<String, Long>>): List<Pair<String, Long>> = entries
    .filter { it.first.isNotBlank() }
    .groupBy { it.first }
    .map { (day, rows) -> day to rows.maxOf { it.second.coerceAtLeast(0L) } }
    .sortedBy { it.first }
    .takeLast(30)

data class SunState(
    val day: String = LocalDate.now().toString(),
    val sunlightSeconds: Long = 0,
    val goalMinutes: Int = 45,
    val thresholdLux: Int = 1800,
    val latestLux: Float = 0f,
    val uvi: Double? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
    val updatedAt: Long = 0L,
    val sunlightAt: Long = 0L,
    val luxAt: Long = 0L,
    val weatherAt: Long = 0L,
    val settingsAt: Long = 0L,
    /** 15=standard WorkManager, 5/3=experimental AlarmManager interval. */
    val samplingIntervalMinutes: Int = 15,
    val screenOffWakeEnabled: Boolean = false,
    val uvReminderEnabled: Boolean = true,
    /** Recent watch sampling attempts, newest first; rides state sync so the phone can show history. */
    val samplingLogs: List<SamplingLogEntry> = emptyList(),
    /** Phase 0 honest metric (measured wrist lux only, no UVI). Additive; old fields untouched. */
    val effectiveDaylightSeconds: Long = 0,
    val brightSeconds: Long = 0,
    val effectiveAt: Long = 0L,
    /** O1 dual mode; stored as ADULT/CHILD, defaults to ADULT. Mode travels with settingsAt. */
    val daylightMode: String = DaylightMode.ADULT.stored
) {
    val mode: DaylightMode get() = DaylightMode.fromStored(daylightMode)
    val modeLabel: String get() = mode.label
    val effectiveMinutes: Int get() = EffectiveDaylight.effectiveMinutes(effectiveDaylightSeconds)
    val brightMinutes: Int get() = EffectiveDaylight.brightMinutes(brightSeconds)
    val effectivePercent: Int get() = EffectiveDaylight.effectiveDaylightPercent(effectiveDaylightSeconds, goalMinutes)
    val vitaminDEstimatePercent: Int get() = VitaminDEstimate.estimatedVitaminDPercent(effectiveMinutes, goalMinutes, uvi)
    val vitaminDEstimateIu: Int get() = VitaminDEstimate.estimatedIu(effectiveMinutes, goalMinutes, uvi)
}

/**
 * Conflict policy: same-day accumulated sunlight is monotonic (max); settings/weather/light
 * each carry their own freshness timestamp so updates to one domain cannot erase another.
 * Wear is authoritative for sampled light and accumulated sunlight; mobile is authoritative
 * for weather. Settings use the latest settingsAt timestamp, with updatedAt as legacy fallback.
 */
fun mergeSunStates(local: SunState, incoming: SunState, source: StateSource): SunState {
    val lSunAt = local.sunlightAt.takeIf { it > 0 } ?: local.updatedAt
    val rSunAt = incoming.sunlightAt.takeIf { it > 0 } ?: incoming.updatedAt
    val lLuxAt = local.luxAt.takeIf { it > 0 } ?: local.updatedAt
    val rLuxAt = incoming.luxAt.takeIf { it > 0 } ?: incoming.updatedAt
    val lWeatherAt = local.weatherAt.takeIf { it > 0 } ?: local.updatedAt
    val rWeatherAt = incoming.weatherAt.takeIf { it > 0 } ?: incoming.updatedAt
    val lSettingsAt = local.settingsAt.takeIf { it > 0 } ?: local.updatedAt
    val rSettingsAt = incoming.settingsAt.takeIf { it > 0 } ?: incoming.updatedAt
    val lEffectiveAt = local.effectiveAt.takeIf { it > 0 } ?: local.updatedAt
    val rEffectiveAt = incoming.effectiveAt.takeIf { it > 0 } ?: incoming.updatedAt

    if (incoming.day != local.day) {
        // Do not let delayed packets roll a device back to a previous date.
        val incomingIsNewerDay = incoming.day > local.day
        val chosenDayState = if (incomingIsNewerDay) incoming else local
        val acceptIncomingWeather = incomingIsNewerDay && source in setOf(StateSource.MOBILE, StateSource.CLOUD) && rWeatherAt >= lWeatherAt
        val acceptIncomingLight = incomingIsNewerDay && source == StateSource.WATCH && rLuxAt >= lLuxAt
        val chooseSettings = rSettingsAt > lSettingsAt
        return chosenDayState.copy(
            effectiveDaylightSeconds = chosenDayState.effectiveDaylightSeconds,
            brightSeconds = chosenDayState.brightSeconds,
            effectiveAt = if (incomingIsNewerDay) rEffectiveAt else lEffectiveAt,
            samplingLogs = mergeSamplingLogs(local.samplingLogs, incoming.samplingLogs),
            latestLux = if (acceptIncomingLight) incoming.latestLux else local.latestLux,
            luxAt = if (acceptIncomingLight) rLuxAt else lLuxAt,
            uvi = if (acceptIncomingWeather) incoming.uvi else local.uvi,
            sunrise = if (acceptIncomingWeather) incoming.sunrise else local.sunrise,
            sunset = if (acceptIncomingWeather) incoming.sunset else local.sunset,
            weatherAt = if (acceptIncomingWeather) rWeatherAt else lWeatherAt,
            sunlightSeconds = if (incomingIsNewerDay) incoming.sunlightSeconds else local.sunlightSeconds,
            sunlightAt = if (incomingIsNewerDay) rSunAt else lSunAt,
            goalMinutes = if (chooseSettings) incoming.goalMinutes else local.goalMinutes,
            thresholdLux = if (chooseSettings) incoming.thresholdLux else local.thresholdLux,
            daylightMode = if (chooseSettings) incoming.daylightMode else local.daylightMode,
            settingsAt = maxOf(lSettingsAt, rSettingsAt),
            samplingIntervalMinutes = if (chooseSettings) incoming.samplingIntervalMinutes else local.samplingIntervalMinutes,
            screenOffWakeEnabled = if (chooseSettings) incoming.screenOffWakeEnabled else local.screenOffWakeEnabled,
            uvReminderEnabled = if (chooseSettings) incoming.uvReminderEnabled else local.uvReminderEnabled,
            updatedAt = maxOf(local.updatedAt, incoming.updatedAt)
        )
    }

    val watchMaySupplyLight = source == StateSource.WATCH || (source == StateSource.CLOUD && rLuxAt >= lLuxAt)
    val mobileMaySupplyWeather = source == StateSource.MOBILE || source == StateSource.CLOUD
    val chooseWeather = mobileMaySupplyWeather && rWeatherAt >= lWeatherAt
    val chooseLux = watchMaySupplyLight && rLuxAt >= lLuxAt
    val chooseSettings = rSettingsAt > lSettingsAt
    val chosenSeconds = maxOf(local.sunlightSeconds, incoming.sunlightSeconds)
    val chosenEffective = maxOf(local.effectiveDaylightSeconds, incoming.effectiveDaylightSeconds)
    val chosenBright = maxOf(local.brightSeconds, incoming.brightSeconds)
    return local.copy(
        samplingLogs = mergeSamplingLogs(local.samplingLogs, incoming.samplingLogs),
        effectiveDaylightSeconds = chosenEffective,
        brightSeconds = chosenBright,
        effectiveAt = if (incoming.effectiveDaylightSeconds > local.effectiveDaylightSeconds) rEffectiveAt else maxOf(lEffectiveAt, rEffectiveAt),
        sunlightSeconds = chosenSeconds,
        sunlightAt = if (incoming.sunlightSeconds > local.sunlightSeconds) rSunAt else maxOf(lSunAt, rSunAt),
        latestLux = if (chooseLux) incoming.latestLux else local.latestLux,
        luxAt = if (chooseLux) maxOf(lLuxAt, rLuxAt) else lLuxAt,
        uvi = if (chooseWeather) incoming.uvi else local.uvi,
        sunrise = if (chooseWeather) incoming.sunrise else local.sunrise,
        sunset = if (chooseWeather) incoming.sunset else local.sunset,
        weatherAt = if (chooseWeather) maxOf(lWeatherAt, rWeatherAt) else lWeatherAt,
        goalMinutes = if (chooseSettings) incoming.goalMinutes else local.goalMinutes,
        thresholdLux = if (chooseSettings) incoming.thresholdLux else local.thresholdLux,
        daylightMode = if (chooseSettings) incoming.daylightMode else local.daylightMode,
        settingsAt = maxOf(lSettingsAt, rSettingsAt),
        samplingIntervalMinutes = if (chooseSettings) incoming.samplingIntervalMinutes else local.samplingIntervalMinutes,
        screenOffWakeEnabled = if (chooseSettings) incoming.screenOffWakeEnabled else local.screenOffWakeEnabled,
            uvReminderEnabled = if (chooseSettings) incoming.uvReminderEnabled else local.uvReminderEnabled,
        updatedAt = maxOf(local.updatedAt, incoming.updatedAt)
    )
}

object SunlightStore {
    private const val PREFS = "sunlight_state"
    const val ACTION_STATE_UPDATED = "com.suntime.wear.ACTION_STATE_UPDATED"

    private fun notifyViews(context: Context) {
        context.applicationContext.sendBroadcast(Intent(ACTION_STATE_UPDATED).setPackage(context.packageName))
    }
    private val lock = Any()

    // Cross-day rollover (writeHistory + persist + notifyViews) runs on this daemon
    // single-thread executor so read() never does JSON/history work or broadcast IPC
    // on the caller's (main) thread. Guarded pending state coalesces repeated reads
    // before the background pass runs, and the pass re-checks under lock so it never
    // overwrites a later update() that already persisted today's state.
    private val rolloverExecutor = Executors.newSingleThreadExecutor(ThreadFactory { task ->
        Thread(task, "SunTime-Rollover").apply { isDaemon = true }
    })
    @Volatile private var rolloverPendingDay: String? = null
    @Volatile private var rolloverPendingState: SunState? = null

    fun read(context: Context): SunState = synchronized(lock) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val previousDay = p.getString("day", today) ?: today
        if (previousDay != today) {
            // Repeated reads before the background rollover lands share one snapshot.
            val pending = rolloverPendingState
            if (rolloverPendingDay == today && pending != null) return@synchronized pending
            val old = readRaw(p, today)
            val next = old.copy(
                day = today, sunlightSeconds = 0, sunlightAt = 0, latestLux = 0f, luxAt = 0, effectiveDaylightSeconds = 0, brightSeconds = 0, effectiveAt = 0,
                uvi = null, sunrise = null, sunset = null, weatherAt = 0, updatedAt = System.currentTimeMillis()
            )
            rolloverPendingDay = today
            rolloverPendingState = next
            val app = context.applicationContext
            val prevDay = previousDay
            val prevSeconds = p.getLong("seconds", 0)
            // Move cross-day writeHistory+persist+notifyViews off the caller thread.
            // persist() already uses apply(); this also moves JSON/history work and the
            // broadcast IPC off the first-frame path. The pass re-checks under lock so a
            // later update() that already wrote today's state is not overwritten.
            rolloverExecutor.execute {
                runCatching {
                    synchronized(lock) {
                        val pp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        val curDay = pp.getString("day", today) ?: today
                        val history = readHistory(pp)
                        if (prevDay.isNotBlank()) history[prevDay] = maxOf(history[prevDay] ?: 0L, prevSeconds)
                        writeHistory(pp, history)
                        if (curDay != today) {
                            val cur = readRaw(pp, today)
                            val newState = cur.copy(
                                day = today, sunlightSeconds = 0, sunlightAt = 0, latestLux = 0f, luxAt = 0, effectiveDaylightSeconds = 0, brightSeconds = 0, effectiveAt = 0,
                                uvi = null, sunrise = null, sunset = null, weatherAt = 0, updatedAt = System.currentTimeMillis()
                            )
                            persist(pp, newState)
                        }
                        notifyViews(app)
                    }
                }
                rolloverPendingDay = null
                rolloverPendingState = null
            }
            return@synchronized next
        }
        readRaw(p, today)
    }

    fun update(context: Context, transform: (SunState) -> SunState): SunState = synchronized(lock) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = read(context)
        val transformed = transform(old)
        val now = System.currentTimeMillis()
        val next = transformed.copy(
            updatedAt = now,
            sunlightAt = when {
                transformed.sunlightAt != old.sunlightAt -> transformed.sunlightAt
                transformed.sunlightSeconds != old.sunlightSeconds -> now
                else -> old.sunlightAt.takeIf { it > 0 } ?: old.updatedAt
            },
            // A valid lux reading always advances luxAt, even when the value itself
            // is unchanged. Callers may pass an explicit luxAt (as LightSampler does);
            // otherwise a changed lux value is stamped with now.
            luxAt = when {
                transformed.luxAt != old.luxAt -> transformed.luxAt
                transformed.latestLux != old.latestLux -> now
                else -> old.luxAt.takeIf { it > 0 } ?: old.updatedAt
            },
            effectiveAt = when {
                transformed.effectiveAt != old.effectiveAt -> transformed.effectiveAt
                transformed.effectiveDaylightSeconds != old.effectiveDaylightSeconds || transformed.brightSeconds != old.brightSeconds -> now
                else -> old.effectiveAt.takeIf { it > 0 } ?: old.updatedAt
            },
            weatherAt = when {
                transformed.weatherAt != old.weatherAt -> transformed.weatherAt
                transformed.uvi != old.uvi || transformed.sunrise != old.sunrise || transformed.sunset != old.sunset -> now
                else -> old.weatherAt.takeIf { it > 0 } ?: old.updatedAt
            },
            settingsAt = when {
                transformed.settingsAt != old.settingsAt -> transformed.settingsAt
                transformed.goalMinutes != old.goalMinutes || transformed.thresholdLux != old.thresholdLux || transformed.samplingIntervalMinutes != old.samplingIntervalMinutes || transformed.screenOffWakeEnabled != old.screenOffWakeEnabled || transformed.uvReminderEnabled != old.uvReminderEnabled || transformed.daylightMode != old.daylightMode -> now
                else -> old.settingsAt.takeIf { it > 0 } ?: old.updatedAt
            }
        )
        persist(p, next)
        saveTodayHistory(p, next)
        notifyViews(context)
        next
    }

    /** Merge a remote/device packet without restamping its source timestamps as a local edit. */
    fun mergeIncoming(context: Context, incoming: SunState, source: StateSource): SunState = synchronized(lock) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val local = read(context)
        val merged = mergeSunStates(local, incoming, source)
        if (merged != local) {
            persist(p, merged)
            saveTodayHistory(p, merged)
            notifyViews(context)
        }
        merged
    }

    private fun readRaw(p: SharedPreferences, today: String): SunState {
        val updated = p.getLong("updated", 0)
        return SunState(
            day = p.getString("day", today) ?: today,
            sunlightSeconds = p.getLong("seconds", 0), goalMinutes = p.getInt("goal", 45),
            thresholdLux = p.getInt("threshold", 1800), latestLux = p.getFloat("lux", 0f),
            uvi = if (p.contains("uvi")) p.getFloat("uvi", 0f).toDouble() else null,
            sunrise = p.getString("sunrise", null), sunset = p.getString("sunset", null), updatedAt = updated,
            sunlightAt = p.getLong("sunlight_at", updated), luxAt = p.getLong("lux_at", updated),
            weatherAt = p.getLong("weather_at", updated), settingsAt = p.getLong("settings_at", updated),
            samplingIntervalMinutes = p.getInt("sampling_interval_minutes", 15),
            screenOffWakeEnabled = p.getBoolean("screen_off_wake", false),
            uvReminderEnabled = p.getBoolean("uv_reminder_enabled", true),
            samplingLogs = decodeSamplingLogs(p.getString("sampling_logs", null)),
            effectiveDaylightSeconds = p.getLong("effective_seconds", 0),
            brightSeconds = p.getLong("bright_seconds", 0),
            effectiveAt = p.getLong("effective_at", updated),
            daylightMode = p.getString("daylight_mode", DaylightMode.ADULT.stored) ?: DaylightMode.ADULT.stored
        )
    }

    private fun persist(p: SharedPreferences, state: SunState) {
        p.edit().putString("day", state.day).putLong("seconds", state.sunlightSeconds)
            .putInt("goal", state.goalMinutes).putInt("threshold", state.thresholdLux)
            .putFloat("lux", state.latestLux).putLong("updated", state.updatedAt)
            .putLong("sunlight_at", state.sunlightAt).putLong("lux_at", state.luxAt)
            .putLong("weather_at", state.weatherAt).putLong("settings_at", state.settingsAt).apply {
                state.uvi?.let { putFloat("uvi", it.toFloat()) } ?: remove("uvi")
                putString("sunrise", state.sunrise).putString("sunset", state.sunset)
                putInt("sampling_interval_minutes", state.samplingIntervalMinutes)
                putBoolean("screen_off_wake", state.screenOffWakeEnabled)
                putBoolean("uv_reminder_enabled", state.uvReminderEnabled)
                putLong("effective_seconds", state.effectiveDaylightSeconds)
                putLong("bright_seconds", state.brightSeconds)
                putLong("effective_at", state.effectiveAt)
                putString("daylight_mode", state.daylightMode)
                putString("sampling_logs", encodeSamplingLogs(state.samplingLogs))
            }.apply()
    }

    private fun readHistory(p: SharedPreferences): LinkedHashMap<String, Long> {
        val rows = try { JSONArray(p.getString("history", "[]")) } catch (_: Exception) { JSONArray() }
        val entries = (0 until rows.length()).mapNotNull { i ->
            val item = rows.optJSONObject(i) ?: return@mapNotNull null
            val day = item.optString("day")
            if (day.isBlank()) null else day to item.optLong("seconds", 0L)
        }
        return LinkedHashMap(deduplicateHistory(entries).associate { it.first to it.second })
    }

    private fun writeHistory(p: SharedPreferences, rows: LinkedHashMap<String, Long>) {
        val json = JSONArray()
        rows.entries.sortedBy { it.key }.takeLast(30).forEach { json.put(JSONObject().put("day", it.key).put("seconds", it.value)) }
        p.edit().putString("history", json.toString()).apply()
    }

    private fun saveTodayHistory(p: SharedPreferences, state: SunState) {
        val history = readHistory(p)
        history[state.day] = maxOf(history[state.day] ?: 0L, state.sunlightSeconds)
        writeHistory(p, history)
    }

    fun history(context: Context, days: Int): List<Pair<String, Long>> {
        read(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = readHistory(p)
        val today = LocalDate.now()
        return (days - 1 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong()).toString()
            date to (values[date] ?: 0L)
        }
    }

    /** Merge sampling-log entries delivered over the dedicated log path, without touching sunlight/settings. */
    fun mergeSamplingLogEntries(context: Context, incoming: List<SamplingLogEntry>): SunState = synchronized(lock) {
        if (incoming.isEmpty()) return@synchronized read(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val local = read(context)
        val mergedLogs = mergeSamplingLogs(local.samplingLogs, incoming)
        if (mergedLogs == local.samplingLogs) return@synchronized local
        val merged = local.copy(samplingLogs = mergedLogs, updatedAt = System.currentTimeMillis())
        persist(p, merged)
        notifyViews(context)
        merged
    }

    fun addSample(context: Context, lux: Float, seconds: Long, eligible: Boolean): SunState =
        update(context) { old ->
            val capped = seconds.coerceIn(0, SunlightMath.maxCreditSeconds(old.samplingIntervalMinutes))
            old.copy(latestLux = lux,
                sunlightSeconds = old.sunlightSeconds + if (eligible && lux >= old.thresholdLux) capped else 0,
                effectiveDaylightSeconds = EffectiveDaylight.accumulateEffective(old.effectiveDaylightSeconds, lux, capped, eligible, capped),
                brightSeconds = EffectiveDaylight.accumulateBright(old.brightSeconds, lux, capped, eligible, capped))
        }

    fun toMap(s: SunState) = DataMap().apply {
        putString("day", s.day); putLong("seconds", s.sunlightSeconds); putInt("goal", s.goalMinutes)
        putInt("threshold", s.thresholdLux); putFloat("lux", s.latestLux); putLong("updated", s.updatedAt)
        putLong("sunlightAt", s.sunlightAt); putLong("luxAt", s.luxAt)
        putLong("weatherAt", s.weatherAt); putLong("settingsAt", s.settingsAt)
        putInt("samplingIntervalMinutes", s.samplingIntervalMinutes); putBoolean("screenOffWakeEnabled", s.screenOffWakeEnabled); putBoolean("uvReminderEnabled", s.uvReminderEnabled)
        putString("samplingLogsJson", encodeSamplingLogs(s.samplingLogs))
        putLong("effectiveSeconds", s.effectiveDaylightSeconds); putLong("brightSeconds", s.brightSeconds); putLong("effectiveAt", s.effectiveAt)
        putString("daylightMode", s.daylightMode)
        s.uvi?.let { putDouble("uvi", it) }; s.sunrise?.let { putString("sunrise", it) }; s.sunset?.let { putString("sunset", it) }
    }

    fun fromMap(m: DataMap) = SunState(
        day = m.getString("day") ?: LocalDate.now().toString(), sunlightSeconds = m.getLong("seconds"),
        goalMinutes = m.getInt("goal", 45), thresholdLux = m.getInt("threshold", 1800), latestLux = m.getFloat("lux"),
        uvi = if (m.containsKey("uvi")) m.getDouble("uvi") else null, sunrise = m.getString("sunrise"), sunset = m.getString("sunset"),
        updatedAt = m.getLong("updated"), sunlightAt = m.getLong("sunlightAt", m.getLong("updated")),
        luxAt = m.getLong("luxAt", m.getLong("updated")), weatherAt = m.getLong("weatherAt", m.getLong("updated")),
        settingsAt = m.getLong("settingsAt", m.getLong("updated")),
        samplingIntervalMinutes = m.getInt("samplingIntervalMinutes", 15),
        screenOffWakeEnabled = m.getBoolean("screenOffWakeEnabled", false),
        uvReminderEnabled = m.getBoolean("uvReminderEnabled", true),
        samplingLogs = if (m.containsKey("samplingLogsJson")) decodeSamplingLogs(m.getString("samplingLogsJson")) else emptyList(),
        effectiveDaylightSeconds = m.getLong("effectiveSeconds", 0),
        brightSeconds = m.getLong("brightSeconds", 0),
        effectiveAt = m.getLong("effectiveAt", m.getLong("updated")),
        daylightMode = m.getString("daylightMode") ?: DaylightMode.ADULT.stored
    )
}

/** Data Layer works when both devices have Google Play services and are paired. */
object SunlightSync {
    const val PATH = "/sunlight/state"
    const val SAMPLING_LOG_PATH = "/sunlight/sampling_log"
    fun publish(context: Context, state: SunState): com.google.android.gms.tasks.Task<com.google.android.gms.wearable.DataItem> {
        val req = PutDataMapRequest.create(PATH).apply { dataMap.putAll(SunlightStore.toMap(state)) }.asPutDataRequest().setUrgent()
        return Wearable.getDataClient(context).putDataItem(req)
    }
    /** Dedicated log path so a fresh batch of records reaches the phone even when the state payload is unchanged. */
    fun publishSamplingLog(context: Context, logs: List<SamplingLogEntry>): com.google.android.gms.tasks.Task<com.google.android.gms.wearable.DataItem> {
        val req = PutDataMapRequest.create(SAMPLING_LOG_PATH).apply {
            dataMap.putString("logsJson", encodeSamplingLogs(logs))
            dataMap.putLong("updated", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        return Wearable.getDataClient(context).putDataItem(req)
    }
}
