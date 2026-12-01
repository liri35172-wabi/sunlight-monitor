package org.wabi.sunlight.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

class SunlightViewRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "org.wabi.sunlight.ACTION_STATE_UPDATED") return
        TileService.getUpdater(context.applicationContext).requestUpdate(SunlightTileService::class.java)
        ComplicationDataSourceUpdateRequester.create(context.applicationContext,
            android.content.ComponentName(context.applicationContext, SunlightComplicationService::class.java)).requestUpdateAll()
        GoalReminderWorker.scheduleNext(context.applicationContext)
    }
}
