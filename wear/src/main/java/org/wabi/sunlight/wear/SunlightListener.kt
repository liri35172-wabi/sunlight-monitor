package org.wabi.sunlight.wear

import com.google.android.gms.wearable.*
import org.wabi.sunlight.shared.*

class SunlightListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) { events.forEach { e -> if(e.type == DataEvent.TYPE_CHANGED && e.dataItem.uri.path == SunlightSync.PATH) SunlightStore.update(this) { SunlightStore.fromMap(DataMapItem.fromDataItem(e.dataItem).dataMap) } } }
    override fun onMessageReceived(event: MessageEvent) { if(event.path == SunlightSync.PATH) SunlightStore.update(this) { SunlightStore.fromMap(DataMap.fromByteArray(event.data)) } }
}
