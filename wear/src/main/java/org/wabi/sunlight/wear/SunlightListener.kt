package org.wabi.sunlight.wear

import com.google.android.gms.wearable.*
import org.wabi.sunlight.shared.*

class SunlightListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { event ->
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == SunlightSync.PATH) {
                SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMapItem.fromDataItem(event.dataItem).dataMap), StateSource.MOBILE)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == SunlightSync.PATH) {
            SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMap.fromByteArray(event.data)), StateSource.MOBILE)
        }
    }

}
