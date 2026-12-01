package org.wabi.sunlight.wear

import com.google.android.gms.wearable.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.wabi.sunlight.shared.*

class SunlightListener : WearableListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
    override fun onDataChanged(events: DataEventBuffer) {
        events.forEach { event ->
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == SunlightSync.PATH) {
                SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMapItem.fromDataItem(event.dataItem).dataMap), StateSource.MOBILE)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            SunlightSync.PATH -> SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMap.fromByteArray(event.data)), StateSource.MOBILE)
            "/sunlight/sample_now" -> serviceScope.launch { LightSampler.sampleOnce(applicationContext) }
        }
    }

}
