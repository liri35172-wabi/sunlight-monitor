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
import com.suntime.wear.shared.EffectiveDaylight
import com.suntime.wear.shared.VitaminDEstimate
import com.suntime.wear.shared.SunlightStore

class SunProgressWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: android.content.Context, id: GlanceId) {
        val s = SunlightStore.read(context)
        val effectiveMin = s.effectiveDaylightSeconds / 60
        val percent = EffectiveDaylight.effectiveDaylightPercent(s.effectiveDaylightSeconds, s.goalMinutes)
        provideContent { Column(GlanceModifier.padding(16.dp)) {
            Text("今日日光 · ${s.modeLabel}")
            Text("有效日光 $effectiveMin / ${s.goalMinutes} 分钟")
            Text("$percent% · ${s.latestLux.toInt()} lx")
            Text("强光 ${s.brightSeconds / 60} 分钟")
            Text("维D估算 ${VitaminDEstimate.estimatedVitaminDPercent(s.effectiveMinutes, s.goalMinutes, s.uvi)}%（估）")
        } }
    }
}
class SunWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = SunProgressWidget() }
