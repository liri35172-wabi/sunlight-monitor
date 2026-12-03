package com.suntime.wear.mobile

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.suntime.wear.shared.StateSource
import com.suntime.wear.shared.SunlightStore

class SunlightListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { event ->
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == com.suntime.wear.shared.SunlightSync.SAMPLING_LOG_PATH) {
                val logs = com.suntime.wear.shared.decodeSamplingLogs(DataMapItem.fromDataItem(event.dataItem).dataMap.getString("logsJson"))
                if (logs.isNotEmpty()) SunlightStore.mergeSamplingLogEntries(this, logs)
            }
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == "/sunlight/state") {
                SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMapItem.fromDataItem(event.dataItem).dataMap), StateSource.WATCH)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == com.suntime.wear.shared.SunlightSync.SAMPLING_LOG_PATH) {
            val logs = com.suntime.wear.shared.decodeSamplingLogs(DataMap.fromByteArray(event.data).getString("logsJson"))
            if (logs.isNotEmpty()) SunlightStore.mergeSamplingLogEntries(this, logs)
            return
        }
        if (event.path == "/sunlight/state") {
            SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMap.fromByteArray(event.data)), StateSource.WATCH)
        }
    }

}
