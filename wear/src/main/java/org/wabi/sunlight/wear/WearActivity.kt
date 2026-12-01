package org.wabi.sunlight.wear

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.*
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.OutlinedButton
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextAlign
import org.wabi.sunlight.shared.*
import java.util.concurrent.TimeUnit

private val WatchBlack = Color(0xFF000000)
private val WatchWhite = Color(0xFFFFFFFF)

class WearActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        HighFreqSampleScheduler.reconcile(this)
        GoalReminderWorker.scheduleNext(this)
        setContent {
            var state by remember { mutableStateOf(SunlightStore.read(this)) }
            var cloudUrl by remember { mutableStateOf(CloudSyncClient.configuredBaseUrl(this) ?: "") }
            var cloudToken by remember { mutableStateOf("") }
            var cloudMessage by remember { mutableStateOf(if (CloudSyncClient.isConfigured(this)) "云配置已保存在手表" else "未配置云同步") }
            var syncMessage by remember { mutableStateOf("") }
            var isSampling by remember { mutableStateOf(false) }
            var sampleMessage by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            val listState = rememberScalingLazyListState()
            fun updateSampling(interval: Int, wake: Boolean = state.screenOffWakeEnabled) {
                state = SunlightStore.update(this@WearActivity) { it.copy(
                    samplingIntervalMinutes = interval,
                    screenOffWakeEnabled = interval != 15 && wake
                ) }
                SunlightSyncRouter.publish(this@WearActivity, state, StateSource.WATCH)
                HighFreqSampleScheduler.reconcile(this@WearActivity)
            }
            DisposableEffect(Unit) {
                val prefs = getSharedPreferences("sunlight_state", MODE_PRIVATE)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    state = SunlightStore.read(this@WearActivity)
                    if (key == "sampling_interval_minutes" || key == "screen_off_wake" || key == "sunrise" || key == "sunset") {
                        HighFreqSampleScheduler.reconcile(this@WearActivity)
                    }
                    androidx.wear.tiles.TileService.getUpdater(applicationContext).requestUpdate(SunlightTileService::class.java)
                    androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester.create(
                        applicationContext, android.content.ComponentName(applicationContext, SunlightComplicationService::class.java)
                    ).requestUpdateAll()
                    GoalReminderWorker.scheduleNext(applicationContext)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }

            MaterialTheme {
                Box(Modifier.fillMaxSize().background(WatchBlack)) {
                    ScalingLazyColumn(
                        state = listState,
                        flingBehavior = ScalingLazyColumnDefaults.snapFlingBehavior(listState),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 26.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        autoCentering = AutoCenteringParams(itemIndex = 0)
                    ) {
                        item {
                            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val stroke = 7.dp.toPx()
                                    val inset = stroke / 2
                                    drawArc(Color(0xFF343434), -90f, 360f, false,
                                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                                        style = Stroke(stroke, cap = StrokeCap.Round))
                                    val progress = (state.sunlightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    if (progress > 0f) drawArc(Color(0xFF63D6A0), -90f, 360f * progress, false,
                                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                                        style = Stroke(stroke, cap = StrokeCap.Round))
                                }
                                Text("${(state.sunlightSeconds / 60f / state.goalMinutes.coerceAtLeast(1) * 100).toInt()}%",
                                    color = WatchWhite, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        item {
                            Text("${state.sunlightSeconds / 60} / ${state.goalMinutes} 分钟",
                                color = WatchWhite, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        }
                        item {
                            Text("${state.latestLux.toInt()} lx", color = Color(0xFFB8C4C0),
                                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                        }
                        item {
                            Button(enabled = !isSampling, onClick = {
                                isSampling = true
                                sampleMessage = "正在检测…"
                                scope.launch {
                                    val result = try { LightSampler.sampleOnce(this@WearActivity) }
                                    catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true) }
                                    sampleMessage = when {
                                        !result.sensorAvailable -> "没有光线传感器"
                                        result.lux == null -> "没有有效读数（2.5 秒超时）"
                                        else -> "${result.lux.toInt()} lx · ${if (result.lux >= state.thresholdLux) "达到阈值" else "低于阈值"} · ${when (result.worn) { true -> "已佩戴"; false -> "未佩戴"; null -> "佩戴状态未知" }}"
                                    }
                                    state = SunlightStore.read(this@WearActivity)
                                    isSampling = false
                                }
                            }) { Text(if (isSampling) "检测中…" else "立即检测") }
                        }
                        if (sampleMessage.isNotBlank()) item {
                            Text(sampleMessage, color = Color(0xFFB8C4C0), style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center)
                        }
                        item { Text("向下滑动：设置", color = Color(0xFF8A9B95), style = MaterialTheme.typography.bodySmall) }
                        item { Text("日照设置", color = WatchWhite, style = MaterialTheme.typography.titleMedium) }
                        item { Text("每日目标：${state.goalMinutes} 分钟", color = WatchWhite, textAlign = TextAlign.Center) }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = (it.goalMinutes - 5).coerceAtLeast(5)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } }) { Text("目标 −") }
                                OutlinedButton(onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = it.goalMinutes + 5) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } }) { Text("目标 +") }
                            }
                        }
                        item { Text("光照阈值：${state.thresholdLux} lx", color = WatchWhite, textAlign = TextAlign.Center) }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(thresholdLux = (it.thresholdLux - 100).coerceAtLeast(300)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } }) { Text("阈值 −") }
                                OutlinedButton(onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(thresholdLux = (it.thresholdLux + 100).coerceAtMost(20000)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } }) { Text("阈值 +") }
                            }
                        }
                        item { Text("实验性功能：高精度采样", color = WatchWhite, style = MaterialTheme.typography.titleMedium) }
                        item { Text("高频模式用 AlarmManager 链式采样，仅日出至日落；充电时跳过。Android 省电模式可能延后闹钟，3/5 分钟不是准点保证，且更耗电。", color = Color(0xFFB8C4C0), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                OutlinedButton(onClick = { updateSampling(15) }) { Text(if (state.samplingIntervalMinutes == 15) "✓ 标准 · 15 分钟" else "标准 · 15 分钟") }
                                OutlinedButton(onClick = { updateSampling(5) }) { Text(if (state.samplingIntervalMinutes == 5) "✓ 高精度 · 5 分钟" else "高精度 · 5 分钟") }
                                OutlinedButton(onClick = { updateSampling(3) }) { Text(if (state.samplingIntervalMinutes == 3) "✓ 高精度 · 3 分钟" else "高精度 · 3 分钟") }
                            }
                        }
                        item {
                            OutlinedButton(enabled = state.samplingIntervalMinutes != 15, onClick = {
                                updateSampling(state.samplingIntervalMinutes, !state.screenOffWakeEnabled)
                            }) { Text("息屏短时采样：${if (state.screenOffWakeEnabled) "开" else "关"}") }
                        }
                        item { Text("息屏选项默认关闭；开启后高频闹钟会尝试用最长 3 秒 CPU 唤醒锁静默读传感器，不主动点亮屏幕，也不保证绕过息屏传感器限制。关闭时息屏高频任务跳过；本版不会弹后台界面或造成闪屏。", color = Color(0xFF8A9B95), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        item { Text("无 GMS 云同步", color = WatchWhite, style = MaterialTheme.typography.titleMedium) }
                        item { Text("在手机与手表分别填入同一 HTTPS 地址和 token。此配置只保存在本手表。", color = Color(0xFFB8C4C0), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        item {
                            WatchInput("HTTPS 服务根地址", cloudUrl, { cloudUrl = it }, KeyboardType.Uri)
                        }
                        item {
                            WatchInput("Bearer token（至少 32 字符）", cloudToken, { cloudToken = it }, KeyboardType.Password, true)
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    try {
                                        CloudSyncClient.configure(this@WearActivity, cloudUrl, cloudToken)
                                        cloudToken = ""
                                        cloudMessage = "已加密保存在手表；尚未测试连接。"
                                    } catch (e: Exception) { cloudMessage = e.message ?: "配置无效" }
                                }) { Text("保存") }
                                OutlinedButton(onClick = {
                                    syncMessage = "正在同步…"
                                    SunlightSyncRouter.syncNow(this@WearActivity, SunlightStore.read(this@WearActivity), StateSource.WATCH) { _, message ->
                                        state = SunlightStore.read(this@WearActivity)
                                        syncMessage = message
                                    }
                                }) { Text("立即同步") }
                            }
                        }
                        item { Text(cloudMessage, color = Color(0xFFB8C4C0), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        if (syncMessage.isNotBlank()) item { Text(syncMessage, color = Color(0xFFB8C4C0), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        item { Text("日照时间是稀疏光照采样估算，不是 UV 测量或医学建议。", color = Color(0xFF8A9B95), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchInput(label: String, value: String, onValueChange: (String) -> Unit, keyboardType: KeyboardType, secret: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color(0xFFB8C4C0), style = MaterialTheme.typography.labelSmall)
        BasicTextField(
            value = value, onValueChange = onValueChange, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = WatchWhite, fontSize = 14.sp),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF65736E), RoundedCornerShape(12.dp)).padding(10.dp)
        )
    }
}
