package org.wabi.sunlight.mobile

import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.compose.ui.unit.dp
import org.wabi.sunlight.shared.SunlightStore

class SunProgressWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: android.content.Context, id: GlanceId) {
        val s = SunlightStore.read(context)
        provideContent { Column(GlanceModifier.padding(12.dp)) {
            Text("今日户外日照")
            Text("${s.sunlightSeconds / 60} / ${s.goalMinutes} 分钟")
            Text("${(s.sunlightSeconds / 60f / s.goalMinutes * 100).toInt().coerceIn(0,100)}% · ${s.latestLux.toInt()} lx")
        } }
    }
}
class SunWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = SunProgressWidget() }
