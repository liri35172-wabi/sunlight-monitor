package com.suntime.wear.wear

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.*
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.OutlinedButton
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.suntime.wear.shared.*
import java.util.concurrent.TimeUnit

private val WatchBlack = Color(0xFF000000)
private val WatchWhite = Color(0xFFFFFFFF)

private val WatchSunAmber = Color(0xFFF59E0B)
private val WatchSunOrange = Color(0xFFE07A2B)
private val WatchSunGreen = Color(0xFF2E9E6B)
private val WatchCardColor = Color(0xFF1A1A1A)
private val WatchCardOutline = Color(0xFF2A2A2A)
private val WatchMuted = Color(0xFFB8C4C0)
private val WatchMutedDark = Color(0xFF8A9B95)

private val WatchSunColorScheme = ColorScheme(
    primary = WatchSunOrange,
    primaryDim = WatchSunOrange,
    primaryContainer = WatchSunAmber,
    onPrimary = WatchWhite,
    onPrimaryContainer = WatchBlack,
    secondary = WatchSunAmber,
    secondaryContainer = WatchCardColor,
    onSecondary = WatchBlack,
    onSecondaryContainer = WatchWhite,
    tertiary = WatchSunGreen,
    background = WatchBlack,
    onBackground = WatchWhite,
    surfaceContainer = WatchCardColor,
    surfaceContainerHigh = WatchCardColor,
    surfaceContainerLow = WatchCardColor,
    onSurface = WatchWhite,
    onSurfaceVariant = WatchMuted,
    outline = WatchCardOutline
)

@Composable
private fun WatchSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = WatchWhite, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.padding(start = 2.dp))
        content()
    }
}

/** One full-width control per row: no side-by-side pills, no truncation. */
@Composable
private fun WatchFullButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, textAlign = TextAlign.Center)
    }
}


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
            var sampleLog by remember { mutableStateOf(SamplingDebugLog.read(this)) }
            val scope = rememberCoroutineScope()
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
            DisposableEffect(Unit) {
                val prefs = getSharedPreferences(SamplingDebugLog.PREFERENCES, MODE_PRIVATE)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    sampleLog = SamplingDebugLog.read(this@WearActivity)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }

            var showSettings by remember { mutableStateOf(false) }
            var expandedCloud by remember { mutableStateOf(false) }
            BackHandler(enabled = showSettings) { showSettings = false }
            MaterialTheme(colorScheme = WatchSunColorScheme) {
                Box(
                    Modifier.fillMaxSize()
                        .background(WatchBlack)
                ) {
                    if (!showSettings) {
                        val effectiveMin = state.effectiveDaylightSeconds / 60
                        val progress = (state.effectiveDaylightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val reached = progress >= 1f
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 30.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Top
                            ) {
                                Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        val stroke = 7.dp.toPx()
                                        val inset = stroke / 2
                                        drawArc(Color(0xFF343434), -90f, 360f, false,
                                            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                                            style = Stroke(stroke, cap = StrokeCap.Round))
                                        if (progress > 0f) drawArc(if (reached) WatchSunGreen else WatchSunAmber, -90f, 360f * progress, false,
                                            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                                            style = Stroke(stroke, cap = StrokeCap.Round))
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${(progress * 100).toInt()}%", color = WatchWhite, style = MaterialTheme.typography.titleLarge)
                                        if (reached) Text("已达标", color = WatchSunGreen, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text("有效日光 $effectiveMin / ${state.goalMinutes} 分钟", color = WatchWhite, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
                                Text("${state.modeLabel} · 强光 ${state.brightSeconds / 60} 分钟", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                Text("有效日光：≥1000 全额 · 250–999 记 0.5 · <250 不计", color = WatchMutedDark, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                Text("${state.latestLux.toInt()} lx", color = WatchSunAmber, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !isSampling, onClick = {
                                    isSampling = true
                                    sampleMessage = "请移开手指，1 秒后检测…"
                                    scope.launch {
                                        delay(1_000L)
                                        val result = try { LightSampler.sampleOnce(this@WearActivity, publishAndRefresh = false) }
                                        catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true) }
                                        SamplingDebugLog.record(applicationContext, SamplingDebugSource.MANUAL, interactive = true, result)
                                        // Manual readings credit like automatic ones (interval-capped) and publish once.
                                        SampleRunner.creditSample(this@WearActivity, result, SunlightStore.read(this@WearActivity).samplingIntervalMinutes)
                                        sampleMessage = when {
                                            !result.sensorAvailable -> "没有光线传感器"
                                            result.lux == null -> "没有有效读数（${result.failReason.ifBlank { "2.5 秒超时" }}）"
                                            result.lux < 250f -> "${result.lux.toInt()} lx · 过暗 · ${when (result.worn) { true -> "已佩戴"; false -> "未佩戴"; null -> "佩戴未知" }}"
                                            else -> "${result.lux.toInt()} lx · ${if (result.lux >= state.thresholdLux) "达标" else "未达标"} · ${when (result.worn) { true -> "已佩戴"; false -> "未佩戴"; null -> "佩戴未知" }}"
                                        }
                                        state = SunlightStore.read(this@WearActivity)
                                        isSampling = false
                                    }
                                }) { Text(if (isSampling) "检测中…" else "立即检测") }
                                if (sampleMessage.isNotBlank()) Text(sampleMessage, color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                OutlinedButton(onClick = { showSettings = true }) { Text("设置") }
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            WatchSection("目标模式") {
                                Text("当前预设 ${DaylightMode.preset(state.mode)} 分钟（产品预设，非科学阈值）", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                WatchFullButton(if (state.mode == DaylightMode.ADULT) "✓ 成人模式 · 45 分钟" else "成人模式 · 45 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(daylightMode = DaylightMode.ADULT.stored, goalMinutes = DaylightMode.preset(DaylightMode.ADULT)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                WatchFullButton(if (state.mode == DaylightMode.CHILD) "✓ 儿童模式 · 100 分钟" else "儿童模式 · 100 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(daylightMode = DaylightMode.CHILD.stored, goalMinutes = DaylightMode.preset(DaylightMode.CHILD)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                Text("成人：昼夜节律参考，晨间光照帮助校准生物钟。", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                Text("儿童：户外时长与近视防控方向，100 分钟是产品预设（非医学标准）。", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                Text("每天目标 ${state.goalMinutes} 分钟", color = WatchWhite, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                WatchFullButton("目标减少 5 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = (it.goalMinutes - 5).coerceAtLeast(5)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                WatchFullButton("目标增加 5 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = it.goalMinutes + 5) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                Text("切换即设为该预设；之后可用加减微调（模式保持）。", color = WatchMutedDark, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                            WatchSection("光照阈值") {
                                Text("超过 ${state.thresholdLux} lx 记时间", color = WatchWhite, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                WatchFullButton("阈值减少 100", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(thresholdLux = (it.thresholdLux - 100).coerceAtLeast(300)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                WatchFullButton("阈值增加 100", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(thresholdLux = (it.thresholdLux + 100).coerceAtMost(20000)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                            }
                            WatchSection("防晒提醒") {
                                WatchFullButton("高紫外线防晒提醒：${if (state.uvReminderEnabled) "开" else "关"}", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(uvReminderEnabled = !it.uvReminderEnabled) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                Text("预报UV偏高时由手机每天最多提醒一次（预报口吻）；手表不重复触发", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                            WatchSection("采样频率") {
                                WatchFullButton(if (state.samplingIntervalMinutes == 15) "✓ 标准 · 15 分钟" else "标准 · 15 分钟", onClick = { updateSampling(15) })
                                WatchFullButton(if (state.samplingIntervalMinutes == 5) "✓ 高精度 · 5 分钟" else "高精度 · 5 分钟", onClick = { updateSampling(5) })
                                WatchFullButton(if (state.samplingIntervalMinutes == 3) "✓ 高精度 · 3 分钟" else "高精度 · 3 分钟", onClick = { updateSampling(3) })
                                WatchFullButton("息屏短时采样：${if (state.screenOffWakeEnabled) "开" else "关"}", enabled = state.samplingIntervalMinutes != 15, onClick = { updateSampling(state.samplingIntervalMinutes, !state.screenOffWakeEnabled) })
                                Text("默认约每 15 分钟测一次。5 分或 3 分更频繁也更耗电，省电模式可能推迟；息屏传感器可能读不到数值。", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                            WatchSection("最近采样记录") {
                                val latest = sampleLog.firstOrNull()
                                Text(latest?.displayText() ?: "暂无采样记录", color = WatchMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                Text("详细记录请在手机查看", color = WatchMutedDark, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                            }
                            WatchSection("备用云端同步") {
                                WatchFullButton(if (expandedCloud) "收起云同步设置" else "展开云同步设置", onClick = { expandedCloud = !expandedCloud })
                                if (!expandedCloud) {
                                    Text("无 GMS 时的备用方案；没有现成云端服务可保持收起。", color = WatchMutedDark, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                } else {
                                    Text("只有配对同步不可用且已准备云端服务时才需要设置。两台设备分别保存同一地址和口令，信息只保存在本手表。", color = WatchMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                    WatchInput("云端服务 HTTPS 地址", cloudUrl, { cloudUrl = it }, KeyboardType.Uri)
                                    WatchInput("云端访问口令（至少 32 个字符）", cloudToken, { cloudToken = it }, KeyboardType.Password, true)
                                    WatchFullButton("保存云配置", onClick = {
                                        try {
                                            CloudSyncClient.configure(this@WearActivity, cloudUrl, cloudToken)
                                            cloudToken = ""
                                            cloudMessage = "已加密保存在手表；尚未测试连接。"
                                        } catch (e: Exception) { cloudMessage = e.message ?: "配置无效" }
                                    })
                                    WatchFullButton("立即同步", onClick = {
                                        syncMessage = "正在同步…"
                                        SunlightSyncRouter.syncNow(this@WearActivity, SunlightStore.read(this@WearActivity), StateSource.WATCH) { _, message ->
                                            state = SunlightStore.read(this@WearActivity)
                                            syncMessage = message
                                        }
                                    })
                                    Text(cloudMessage, color = WatchMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                    if (syncMessage.isNotBlank()) Text(syncMessage, color = WatchMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            val wearVersion = run {
                                    val ctx = LocalContext.current
                                    try { val pm = ctx.packageManager; val info = if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0)) else @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, 0); info.versionName ?: "0.1.0" } catch (_: Exception) { "0.1.0" }
                                }
                                Text("SunTime 版本 $wearVersion · github.com/liri35172-wabi/sunlight-monitor", color = WatchMutedDark, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                Text("日照时间是稀疏光照采样估算，不是 UV 测量或医学建议。", color = WatchMutedDark, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                        }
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
