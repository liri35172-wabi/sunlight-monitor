package com.suntime.wear.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class SunlightMathTest {
    @Test fun creditsBrightOnWristSampleWithinOneInterval() {
        assertEquals(1_200L, SunlightMath.accumulate(300, 2_000f, 1_800, 900, true))
    }
    @Test fun doesNotCreditBelowThresholdOrOffWrist() {
        assertEquals(300L, SunlightMath.accumulate(300, 1_799f, 1_800, 900, true))
        assertEquals(300L, SunlightMath.accumulate(300, 2_000f, 1_800, 900, false))
    }
    @Test fun boundsIntervalsAndIgnoresNegativeTime() {
        assertEquals(900L, SunlightMath.accumulate(0, 2_000f, 1_800, 3_600, true))
        assertEquals(0L, SunlightMath.accumulate(-10, 2_000f, 1_800, -4, true))
    }

    @Test fun watchUpdateCannotEraseSameDaySunlightOrPhoneWeather() {
        val phone = SunState(day="2026-12-01", sunlightSeconds=900, latestLux=2200f, uvi=4.2,
            sunrise="06:20", sunset="17:10", updatedAt=300, sunlightAt=200, luxAt=250, weatherAt=280, settingsAt=100)
        val staleWatch = SunState(day="2026-12-01", sunlightSeconds=0, latestLux=900f, uvi=null,
            sunrise=null, sunset=null, updatedAt=400, sunlightAt=180, luxAt=350, weatherAt=400, settingsAt=90)
        val merged = mergeSunStates(phone, staleWatch, StateSource.WATCH)
        assertEquals(900L, merged.sunlightSeconds)
        assertEquals(900f, merged.latestLux)
        assertEquals(4.2, merged.uvi!!, 0.001)
        assertEquals("06:20", merged.sunrise)
    }

    @Test fun mobileWeatherAndNewSettingsMergeWithoutReplacingWatchLight() {
        val watch = SunState(day="2026-12-01", sunlightSeconds=1200, latestLux=2400f, uvi=2.0,
            sunrise="06:00", sunset="17:00", updatedAt=200, sunlightAt=190, luxAt=200, weatherAt=150, settingsAt=100)
        val mobile = SunState(day="2026-12-01", sunlightSeconds=0, latestLux=0f, uvi=6.0,
            sunrise="06:30", sunset="17:20", goalMinutes=45, thresholdLux=2000,
            updatedAt=300, sunlightAt=100, luxAt=100, weatherAt=300, settingsAt=250)
        val merged = mergeSunStates(watch, mobile, StateSource.MOBILE)
        assertEquals(1200L, merged.sunlightSeconds)
        assertEquals(2400f, merged.latestLux)
        assertEquals(6.0, merged.uvi!!, 0.001)
        assertEquals(45, merged.goalMinutes)
        assertEquals(2000, merged.thresholdLux)
    }

    @Test fun sameDaySunlightIsMonotonicAndSettingsUseTheirOwnTimestamp() {
        val current = SunState(day="2026-12-01", sunlightSeconds=1800, goalMinutes=40, thresholdLux=2000,
            updatedAt=500, sunlightAt=300, settingsAt=400)
        val stale = SunState(day="2026-12-01", sunlightSeconds=900, goalMinutes=30, thresholdLux=1800,
            updatedAt=600, sunlightAt=250, settingsAt=350)
        val merged = mergeSunStates(current, stale, StateSource.CLOUD)
        assertEquals(1800L, merged.sunlightSeconds)
        assertEquals(40, merged.goalMinutes)
        assertEquals(2000, merged.thresholdLux)
    }

    @Test fun samplingModeSelectionControlsAlarmAndScreenOffPolicy() {
        assertEquals(true, SamplingPolicy.isHighFrequency(3))
        assertEquals(true, SamplingPolicy.isHighFrequency(5))
        assertEquals(false, SamplingPolicy.isHighFrequency(15))
        assertEquals(true, SamplingPolicy.shouldReadWhenScreenOff(5, true))
        assertEquals(false, SamplingPolicy.shouldReadWhenScreenOff(3, false))
        assertEquals(false, SamplingPolicy.shouldReadWhenScreenOff(15, true))
    }

    @Test fun highFrequencyIntervalsUseBoundedCreditCaps() {
        assertEquals(180L, SunlightMath.maxCreditSeconds(3))
        assertEquals(300L, SunlightMath.maxCreditSeconds(5))
        assertEquals(900L, SunlightMath.maxCreditSeconds(15))
        assertEquals(180L, SunlightMath.accumulate(0, 2500f, 1800, 900, true, SunlightMath.maxCreditSeconds(3)))
        assertEquals(300L, SunlightMath.accumulate(0, 2500f, 1800, 900, true, SunlightMath.maxCreditSeconds(5)))
    }

    @Test fun daylightSchedulerUsesDaylightAndSkipsNightAfterSunset() {
        val date = java.time.LocalDate.of(2026, 12, 1)
        val rise = "06:30"
        val set = "17:15"
        assertEquals(date.atTime(6, 30), SamplingDaylight.nextAlarm(date.atTime(5, 59), 3, rise, set))
        assertEquals(date.atTime(12, 3), SamplingDaylight.nextAlarm(date.atTime(12, 0), 3, rise, set))
        assertEquals(date.plusDays(1).atTime(6, 30), SamplingDaylight.nextAlarm(date.atTime(17, 14), 5, rise, set))
        assertEquals(date.plusDays(1).atTime(6, 30), SamplingDaylight.nextAlarm(date.atTime(17, 15), 3, rise, set))
        assertEquals(date.atTime(17, 50), SamplingDaylight.nextAlarm(date.atTime(17, 45), 5, "06:00", "18:00"))
        assertEquals(date.plusDays(1).atTime(6, 0), SamplingDaylight.nextAlarm(date.atTime(17, 57), 5, "06:00", "18:00"))
    }

    @Test fun samplingPreferencesArePartOfTimestampedSettingsMerge() {
        val base = SunState(day="2026-12-01", updatedAt=100, settingsAt=100)
        val chosen = mergeSunStates(base, base.copy(updatedAt=200, settingsAt=200,
            samplingIntervalMinutes=3, screenOffWakeEnabled=true), StateSource.MOBILE)
        assertEquals(3, chosen.samplingIntervalMinutes)
        assertEquals(true, chosen.screenOffWakeEnabled)
        val stale = mergeSunStates(chosen, base.copy(updatedAt=300, settingsAt=150), StateSource.WATCH)
        assertEquals(3, stale.samplingIntervalMinutes)
        assertEquals(true, stale.screenOffWakeEnabled)
    }

    @Test fun weightedAttainmentPercentCapsAt100() {
        assertEquals(100, SunlightMath.weightedAttainmentPercent(1800, 30, null))
        assertEquals(50, SunlightMath.weightedAttainmentPercent(1800, 30, 0.5))
        assertEquals(80, SunlightMath.weightedAttainmentPercent(1800, 30, 2.0))
        assertEquals(75, SunlightMath.weightedAttainmentPercent(900, 30, 9.0))
        assertEquals(100, SunlightMath.weightedAttainmentPercent(1800, 30, 7.0))
        assertEquals(100, SunlightMath.weightedAttainmentPercent(1800, 30, 9.0))
        assertEquals(100, SunlightMath.weightedAttainmentPercent(7200, 30, 9.0))
        assertEquals(0, SunlightMath.weightedAttainmentPercent(0, 30, 5.0))
    }

    @Test fun samplingLogsMergeByTimestampNewestFirstAndCapped() {
        fun entry(ts: Long, lux: Float?) = SamplingLogEntry(ts, "自动", true, lux, false, true)
        val local = listOf(entry(100, 50f), entry(200, 100f))
        val incoming = listOf(entry(200, 999f), entry(300, 300f))
        val merged = mergeSamplingLogs(local, incoming)
        assertEquals(listOf(300L, 200L, 100L), merged.map { it.timestamp })
        assertEquals(999f, merged[1].lux!!)
        val many = (1..30).map { entry(it.toLong(), 1f) }
        assertEquals(20, mergeSamplingLogs(emptyList(), many).size)
        assertEquals(emptyList<SamplingLogEntry>(), mergeSamplingLogs(emptyList(), emptyList()))
    }

    @Test fun samplingLogsMergeAcrossSourcesWithoutLosingSunlightMonotonicity() {
        val local = SunState(day="2026-12-01", sunlightSeconds=900, samplingLogs=listOf(SamplingLogEntry(100, "自动", true, 2000f, false, true)))
        val incoming = SunState(day="2026-12-01", sunlightSeconds=0, samplingLogs=listOf(SamplingLogEntry(200, "自动", false, 300f, false, true)))
        val merged = mergeSunStates(local, incoming, StateSource.WATCH)
        assertEquals(900L, merged.sunlightSeconds)
        assertEquals(listOf(200L, 100L), merged.samplingLogs.map { it.timestamp })
    }

    @Test fun duplicateHistoryDaysCollapseToMaximumAndKeepNewestThirty() {
        val dates = (0..30).map { java.time.LocalDate.of(2026, 10, 1).plusDays(it.toLong()).toString() to it.toLong() }
        val rows = dates + listOf("2026-10-15" to 55L, "2026-10-15" to 40L)
        val result = deduplicateHistory(rows)
        assertEquals(30, result.size)
        assertEquals(55L, result.first { it.first == "2026-10-15" }.second)
        assertEquals("2026-10-02", result.first().first)
    }


    @Test fun effectiveDaylightLuxWeightEdges() {
        assertEquals(0f, EffectiveDaylight.luxWeight(0f))
        assertEquals(0f, EffectiveDaylight.luxWeight(249f))
        assertEquals(0f, EffectiveDaylight.luxWeight(-50f))
        assertEquals(0f, EffectiveDaylight.luxWeight(Float.NaN))
        assertEquals(0.5f, EffectiveDaylight.luxWeight(250f))
        assertEquals(0.5f, EffectiveDaylight.luxWeight(999f))
        assertEquals(1f, EffectiveDaylight.luxWeight(1000f))
        assertEquals(1f, EffectiveDaylight.luxWeight(5000f))
        assertEquals(false, EffectiveDaylight.isBright(999f))
        assertEquals(true, EffectiveDaylight.isBright(1000f))
        assertEquals(false, EffectiveDaylight.isBright(Float.NaN))
    }

    @Test fun effectiveDaylightCreditsAreIntervalCappedAndWeighted() {
        assertEquals(900L, EffectiveDaylight.accumulateEffective(0, 5000f, 900, true))
        assertEquals(450L, EffectiveDaylight.accumulateEffective(0, 500f, 900, true))
        assertEquals(0L, EffectiveDaylight.accumulateEffective(0, 100f, 900, true))
        assertEquals(0L, EffectiveDaylight.accumulateEffective(0, 5000f, 900, false))
        // a single sample cannot credit more than its interval
        assertEquals(900L, EffectiveDaylight.accumulateEffective(0, 5000f, 3600, true))
        assertEquals(180L, EffectiveDaylight.accumulateEffective(0, 5000f, 9999, true, 180))
        assertEquals(0L, EffectiveDaylight.accumulateEffective(0, 5000f, -10, true))
        // bright minutes are a separate measured fact
        assertEquals(900L, EffectiveDaylight.accumulateBright(0, 1500f, 900, true))
        assertEquals(0L, EffectiveDaylight.accumulateBright(0, 500f, 900, true))
        assertEquals(0L, EffectiveDaylight.accumulateBright(0, 5000f, 900, false))
    }

    @Test fun effectiveDaylightPercentCapsAt100WithoutUvi() {
        assertEquals(100, EffectiveDaylight.effectiveDaylightPercent(1800, 30))
        assertEquals(50, EffectiveDaylight.effectiveDaylightPercent(900, 30))
        assertEquals(100, EffectiveDaylight.effectiveDaylightPercent(7200, 30))
        assertEquals(0, EffectiveDaylight.effectiveDaylightPercent(0, 30))
        assertEquals(0, EffectiveDaylight.effectiveDaylightPercent(0, 0))
    }

    @Test fun daylightModePresetsAndDefaults() {
        assertEquals(45, DaylightMode.ADULT.presetGoalMinutes)
        assertEquals(100, DaylightMode.CHILD.presetGoalMinutes)
        assertEquals(45, DaylightMode.preset(DaylightMode.ADULT))
        assertEquals(100, DaylightMode.preset(DaylightMode.CHILD))
        assertEquals(DaylightMode.ADULT, DaylightMode.fromStored(null))
        assertEquals(DaylightMode.ADULT, DaylightMode.fromStored("unknown"))
        assertEquals(DaylightMode.CHILD, DaylightMode.fromStored("CHILD"))
        assertEquals(DaylightMode.ADULT, DaylightMode.fromStored("adult"))
        // fresh default state
        assertEquals(45, SunState().goalMinutes)
        assertEquals(DaylightMode.ADULT, SunState().mode)
        assertEquals("昼夜节律", SunState().modeLabel)
    }

    @Test fun daylightModeMigratesOldGoalAsAdultCustom() {
        // old state: goal 30, no mode field -> constructor default ADULT, goal preserved
        val old = SunState(day="2026-12-01", goalMinutes=30, updatedAt=100, settingsAt=100)
        assertEquals(DaylightMode.ADULT, old.mode)
        assertEquals(30, old.goalMinutes)
        // mode travels with settingsAt like goal
        val newer = SunState(day="2026-12-01", goalMinutes=100, daylightMode="CHILD", updatedAt=300, settingsAt=250)
        val merged = mergeSunStates(old, newer, StateSource.MOBILE)
        assertEquals("CHILD", merged.daylightMode)
        assertEquals(100, merged.goalMinutes)
        val stale = mergeSunStates(merged, old.copy(updatedAt=400, settingsAt=150), StateSource.WATCH)
        assertEquals("CHILD", stale.daylightMode)
        assertEquals(100, stale.goalMinutes)
    }

    @Test fun effectivePercentUsesModeTarget() {
        // adult 45 vs child 100: same effective seconds, different percent against their presets
        assertEquals(44, EffectiveDaylight.effectiveDaylightPercent(1200, DaylightMode.ADULT.presetGoalMinutes)) // 1200/(45*60)=44.4 -> 44
        assertEquals(20, EffectiveDaylight.effectiveDaylightPercent(1200, DaylightMode.CHILD.presetGoalMinutes)) // 1200/(100*60)=20
        val adult = SunState(goalMinutes=45, effectiveDaylightSeconds=2700)
        assertEquals(100, adult.effectivePercent)
        assertEquals(45, adult.effectiveMinutes)
        val child = SunState(goalMinutes=100, effectiveDaylightSeconds=2700, daylightMode="CHILD")
        assertEquals(45, child.effectivePercent)
        assertEquals("近视防控", child.modeLabel)
        // slider override after mode switch: value can differ from preset, mode stays
        val custom = child.copy(goalMinutes=80)
        assertEquals(56, custom.effectivePercent) // 2700/(80*60)=56.25 -> 56
    }

    @Test fun forecastUvSingleTriggerAndWeatherExpiry() {
        val now = 1_700_000_000_000L
        val fresh = now - 60_000L
        val stale = now - (ForecastUvPolicy.WEATHER_MAX_AGE_MS + 1)
        assertEquals(true, ForecastUvPolicy.isWeatherFresh(fresh, now))
        assertEquals(false, ForecastUvPolicy.isWeatherFresh(stale, now))
        assertEquals(false, ForecastUvPolicy.isWeatherFresh(0, now))
        assertEquals(true, ForecastUvPolicy.shouldTrigger(7.0, true, fresh, now, 600, 360, 1080))
        assertEquals(false, ForecastUvPolicy.shouldTrigger(7.0, true, stale, now, 600, 360, 1080)) // expired suppresses
        assertEquals(false, ForecastUvPolicy.shouldTrigger(7.0, false, fresh, now, 600, 360, 1080)) // switch off
        assertEquals(false, ForecastUvPolicy.shouldTrigger(5.0, true, fresh, now, 600, 360, 1080)) // below threshold
        assertEquals(false, ForecastUvPolicy.shouldTrigger(null, true, fresh, now, 600, 360, 1080))
        assertEquals(false, ForecastUvPolicy.shouldTrigger(7.0, true, fresh, now, 200, 360, 1080)) // before sunrise
        assertEquals(false, ForecastUvPolicy.shouldTrigger(7.0, true, fresh, now, 1100, 360, 1080)) // after sunset
        val title = ForecastUvPolicy.forecastTitle(7.3, fresh)
        assertEquals(true, title.contains("预报UV"))
        assertEquals(true, title.contains("7.3"))
    }

    @Test fun effectiveDaylightMergeIsMonotonicAndDayScoped() {
        val local = SunState(day="2026-12-01", effectiveDaylightSeconds=900, brightSeconds=600, effectiveAt=200, updatedAt=200)
        val incoming = SunState(day="2026-12-01", effectiveDaylightSeconds=300, brightSeconds=900, effectiveAt=300, updatedAt=300)
        val merged = mergeSunStates(local, incoming, StateSource.WATCH)
        assertEquals(900L, merged.effectiveDaylightSeconds)
        assertEquals(900L, merged.brightSeconds)
        val nextDay = SunState(day="2026-12-02", effectiveDaylightSeconds=0, brightSeconds=0, updatedAt=400)
        val rolled = mergeSunStates(merged, nextDay, StateSource.WATCH)
        assertEquals("2026-12-02", rolled.day)
        assertEquals(0L, rolled.effectiveDaylightSeconds)
        // stale previous-day packet must not roll the device back
        val stale = mergeSunStates(rolled, local, StateSource.WATCH)
        assertEquals("2026-12-02", stale.day)
        assertEquals(0L, stale.effectiveDaylightSeconds)
    }

    @Test fun vitaminDEstimateZeroMinutes() {
        assertEquals(0, VitaminDEstimate.estimatedVitaminDPercent(0, 45, 5.0))
        assertEquals(0, VitaminDEstimate.estimatedVitaminDPercent(-5, 45, 5.0))
    }
    @Test fun vitaminDEstimateGoalReachedMediumUvCapsVisualButRawIs100() {
        assertEquals(100, VitaminDEstimate.estimatedVitaminDPercent(45, 45, 5.0))
        assertEquals(100, VitaminDEstimate.estimatedVitaminDPercent(45, 45, 3.0))
    }
    @Test fun vitaminDEstimateLowUvDiscounts() {
        assertEquals(50, VitaminDEstimate.estimatedVitaminDPercent(45, 45, 0.5))
        assertEquals(80, VitaminDEstimate.estimatedVitaminDPercent(45, 45, 2.0))
    }
    @Test fun vitaminDEstimateHighUvButShortTime() {
        assertEquals(73, VitaminDEstimate.estimatedVitaminDPercent(22, 45, 9.0))
    }
    @Test fun vitaminDEstimateCanExceed100ForFun() {
        assertEquals(300, VitaminDEstimate.estimatedVitaminDPercent(90, 45, 9.0))
        assertEquals(513, VitaminDEstimate.estimatedVitaminDPercent(154, 45, 9.0))
        assertEquals(1.0f, VitaminDEstimate.jarFillFraction(513), 0.001f)
        assertEquals(0.5f, VitaminDEstimate.jarFillFraction(50), 0.001f)
    }
    @Test fun vitaminDEstimateMissingUvUsesOnePointZero() {
        assertEquals(100, VitaminDEstimate.estimatedVitaminDPercent(45, 45, null))
        assertEquals(100, VitaminDEstimate.estimatedVitaminDPercent(45, 45, Double.NaN))
    }
    @Test fun vitaminDEstimateIuIs600Conversion() {
        assertEquals(600, VitaminDEstimate.estimatedIu(45, 45, 5.0))
        assertEquals(624, VitaminDEstimate.estimatedIu(47, 45, 5.0))
        assertEquals(0, VitaminDEstimate.estimatedIu(0, 45, 5.0))
    }
    @Test fun vitaminDTitleStates() {
        assertEquals("还差一点", VitaminDEstimate.titleFor(50, 0.5f))
        assertEquals("维D满格", VitaminDEstimate.titleFor(104, 1.0f))
        assertEquals("别晒过头", VitaminDEstimate.titleFor(250, 1.5f))
        assertEquals("别晒过头", VitaminDEstimate.titleFor(120, 2.5f))
    }
}
