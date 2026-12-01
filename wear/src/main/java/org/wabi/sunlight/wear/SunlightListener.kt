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
                val before = SunlightStore.read(this)
                val after = SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMapItem.fromDataItem(event.dataItem).dataMap), StateSource.MOBILE)
                if (before.samplingIntervalMinutes != after.samplingIntervalMinutes || before.screenOffWakeEnabled != after.screenOffWakeEnabled || before.sunrise != after.sunrise || before.sunset != after.sunset) HighFreqSampleScheduler.reconcile(this)
            }
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            SunlightSync.PATH -> {
                val before = SunlightStore.read(this)
                val after = SunlightStore.mergeIncoming(this, SunlightStore.fromMap(DataMap.fromByteArray(event.data)), StateSource.MOBILE)
                if (before.samplingIntervalMinutes != after.samplingIntervalMinutes || before.screenOffWakeEnabled != after.screenOffWakeEnabled || before.sunrise != after.sunrise || before.sunset != after.sunset) HighFreqSampleScheduler.reconcile(this)
            }
            "/sunlight/sample_now" -> serviceScope.launch {
                val interactive = (getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
                val result = try { LightSampler.sampleOnce(applicationContext) }
                    catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true) }
                SamplingDebugLog.record(applicationContext, SamplingDebugSource.REMOTE, interactive, result)
            }
        }
    }

}
