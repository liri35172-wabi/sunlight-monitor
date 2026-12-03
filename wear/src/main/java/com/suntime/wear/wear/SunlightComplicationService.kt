package com.suntime.wear.wear

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import com.suntime.wear.shared.SunlightStore

/** Watch-face complication; renders today's cached estimate, without requiring a phone connection. */
class SunlightComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val state = SunlightStore.read(this)
        val minutes = state.effectiveDaylightSeconds / 60
        val goal = state.goalMinutes.coerceAtLeast(1)
        val summary = "$minutes/${state.goalMinutes}m"
        val description = text("今日有效日光 $minutes 分钟，共 ${state.goalMinutes} 分钟目标 · ${state.modeLabel}")
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, WearActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val data: ComplicationData = when (request.complicationType) {
            androidx.wear.watchface.complications.data.ComplicationType.RANGED_VALUE ->
                RangedValueComplicationData.Builder(
                    (minutes.toFloat()).coerceAtMost(goal.toFloat()), 0f, goal.toFloat(), description
                ).setText(text(summary)).setTitle(text("日照")).setTapAction(tap).build()
            androidx.wear.watchface.complications.data.ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(text(summary), description)
                    .setTitle(text("日照"))
                    .setTapAction(tap)
                    .build()
            else -> return
        }
        listener.onComplicationData(data)
    }

    override fun getPreviewData(type: androidx.wear.watchface.complications.data.ComplicationType): ComplicationData? {
        val state = SunlightStore.read(this)
        val value = "${state.effectiveDaylightSeconds / 60}/${state.goalMinutes}m"
        val description = text("今日有效日光估算")
        return when (type) {
            androidx.wear.watchface.complications.data.ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(value), description).setTitle(text("日照")).build()
            androidx.wear.watchface.complications.data.ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                (state.effectiveDaylightSeconds / 60f).coerceAtMost(state.goalMinutes.coerceAtLeast(1).toFloat()), 0f,
                state.goalMinutes.coerceAtLeast(1).toFloat(), description
            ).setText(text(value)).setTitle(text("日照")).build()
            else -> null
        }
    }

    private fun text(value: String): ComplicationText = PlainComplicationText.Builder(value).build()
}
