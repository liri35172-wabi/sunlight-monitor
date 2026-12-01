package org.wabi.sunlight.mobile

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import org.wabi.sunlight.shared.SunlightStore

class SunlightListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { event -> if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == "/sunlight/state") {
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            SunlightStore.update(this) { SunlightStore.fromMap(map) }
        } }
    }
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/sunlight/state") SunlightStore.update(this) { SunlightStore.fromMap(com.google.android.gms.wearable.DataMap.fromByteArray(event.data)) }
    }
}
