package com.suntime.wear.mobile

import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.compose.ui.unit.dp
import com.suntime.wear.shared.SunlightMath
import com.suntime.wear.shared.SunlightStore

class SunProgressWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: android.content.Context, id: GlanceId) {
        val s = SunlightStore.read(context)
        provideContent { Column(GlanceModifier.padding(12.dp)) {
            Text("日照概览")
            Text("已检测 ${s.sunlightSeconds / 60} / ${s.goalMinutes} 分钟")
            Text("${(s.sunlightSeconds / 60f / s.goalMinutes * 100).toInt().coerceIn(0,100)}% · ${s.latestLux.toInt()} lx")
            Text("维D估算 ${SunlightMath.estimatedVitaminDPercent(s.sunlightSeconds, s.goalMinutes, s.uvi)}%")
        } }
    }
}
class SunWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = SunProgressWidget() }
