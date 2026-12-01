package org.wabi.sunlight.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SunlightViewRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "org.wabi.sunlight.ACTION_STATE_UPDATED") return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { SunProgressWidget().updateAll(context.applicationContext) } finally { pending.finish() }
        }
    }
}
