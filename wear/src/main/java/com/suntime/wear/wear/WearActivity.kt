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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.suntime.wear.shared.*
import java.util.concurrent.TimeUnit

private val WatchBlack = Color(0xFF000000)
private val WatchWhite = Color(0xFFFFFFFF)

private val WatchMorningGreen = Color(0xFF00A862)
private val WatchSunAmber = WatchMorningGreen
private val WatchSunOrange = WatchMorningGreen
private val WatchSunGreen = WatchMorningGreen
private val WatchWarmYellow = Color(0xFFFFC94D)
private val WatchJarOutline = Color(0xFF3A4A44)
private val WatchCardColor = Color(0xFF141A16)
private val WatchCardOutline = Color(0xFF2A2A2A)
private val WatchMuted = Color(0xFFB8C4C0)
private val WatchMutedDark = Color(0xFF8A9B95)

private val WatchSunColorScheme = ColorScheme(
    primary = WatchSunOrange,
    primaryDim = WatchSunOrange,
    primaryContainer = Color(0xFF0E3B26),
    onPrimary = WatchWhite,
    onPrimaryContainer = WatchWhite,
    secondary = WatchSunAmber,
    secondaryContainer = WatchCardColor,
    onSecondary = WatchWhite,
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



@Composable
private fun VitaminJar(fill: Float, percent: Int) {
    val warm = WatchWarmYellow
    Canvas(Modifier.size(width = 116.dp, height = 156.dp)) {
        val jarW = size.width
        val jarH = size.height
        if (jarW <= 0f || jarH <= 0f) return@Canvas
        val corner = minOf(20.dp.toPx(), minOf(jarW, jarH) / 2f)
        val liquidH = (jarH * fill.coerceIn(0f, 1f))
        val jarPath = Path().apply {
            addRoundRect(RoundRect(androidx.compose.ui.geometry.Rect(0f, 0f, jarW, jarH), CornerRadius(corner)))
        }
        // glass background
        drawPath(jarPath, color = Color(0xFF101613))
        if (liquidH > 1f) {
            val top = jarH - liquidH
            val inset = 3.dp.toPx()
            // liquid: rectangle inset from jar sides so the rounded outline stays visible; bottom corners rounded via jarPath stroke drawn later
            val liquidPath = Path().apply {
                moveTo(inset, top)
                lineTo(jarW - inset, top)
                lineTo(jarW - inset, jarH - corner)
                quadraticBezierTo(jarW - inset, jarH - inset, jarW - inset - corner * 0.6f, jarH - inset)
                lineTo(inset + corner * 0.6f, jarH - inset)
                quadraticBezierTo(inset, jarH - inset, inset, jarH - corner)
                close()
            }
            drawPath(
                liquidPath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF35D98A), Color(0xFF00A862)),
                    startY = top,
                    endY = jarH
                )
            )
            // sunny bubbles / light dots in the liquid
            drawCircle(warm.copy(alpha = 0.85f), radius = 5.dp.toPx(), center = androidx.compose.ui.geometry.Offset(jarW * 0.32f, top + liquidH * 0.28f))
            drawCircle(Color.White.copy(alpha = 0.75f), radius = 3.dp.toPx(), center = androidx.compose.ui.geometry.Offset(jarW * 0.62f, top + liquidH * 0.52f))
            drawCircle(warm.copy(alpha = 0.55f), radius = 4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(jarW * 0.48f, top + liquidH * 0.74f))
            // surface glow
            drawLine(warm.copy(alpha = 0.8f), androidx.compose.ui.geometry.Offset(inset + 6.dp.toPx(), top), androidx.compose.ui.geometry.Offset(jarW - inset - 6.dp.toPx(), top), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
        drawPath(jarPath, color = WatchJarOutline, style = Stroke(2.dp.toPx()))
        // lid shine
        drawLine(Color.White.copy(alpha = 0.35f), androidx.compose.ui.geometry.Offset(jarW * 0.2f, 8.dp.toPx()), androidx.compose.ui.geometry.Offset(jarW * 0.42f, 8.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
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
        // Do NOT run Store.read / WorkManager / Alarm scheduling synchronously here:
        // setContent must publish the first frame before any WorkManager init (Room DB)
        // or Store IO runs, otherwise the system splash (Launcher icon page) never clears
        // and the watch exits on ANR/crash. Scheduling now runs on Dispatchers.IO after
        // the first frame (see below).
        setContent {
            // Async initial load: produceState reads the Store ONCE on Dispatchers.IO
            // after the first frame. Placeholder SunState() needs no IO, so Compose can
            // draw immediately; the single snapshot replaces it when IO finishes.
            val initialState = produceState(initialValue = SunState(), Unit) {
                value = runCatching {
                    withContext(Dispatchers.IO) { SunlightStore.read(this@WearActivity) }
                }.getOrDefault(SunState())
            }
            var state by remember { mutableStateOf(SunState()) }
            LaunchedEffect(initialState.value) { state = initialState.value }
            var cloudUrl by remember { mutableStateOf("") }
            var cloudToken by remember { mutableStateOf("") }
            var cloudMessage by remember { mutableStateOf("还没配云同步") }
            var syncMessage by remember { mutableStateOf("") }
            var isSampling by remember { mutableStateOf(false) }
            var sampleMessage by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            // Cloud prefs once on IO (no second Store read; sampling log now comes
            // from state.samplingLogs of the single snapshot above).
            LaunchedEffect(Unit) {
                runCatching {
                    val url = withContext(Dispatchers.IO) { CloudSyncClient.configuredBaseUrl(this@WearActivity) }
                    cloudUrl = url ?: ""
                    val configured = withContext(Dispatchers.IO) { CloudSyncClient.isConfigured(this@WearActivity) }
                    cloudMessage = if (configured) "存好了" else "还没配云同步"
                }
            }
            // Background scheduling after the first frame; runCatching so WorkManager
            // init failures never crash launch.
            LaunchedEffect(Unit) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        runCatching { HighFreqSampleScheduler.reconcile(this@WearActivity) }
                        runCatching { GoalReminderWorker.scheduleNext(this@WearActivity) }
                    }
                }
            }
            fun updateSampling(interval: Int, wake: Boolean = state.screenOffWakeEnabled) {
                state = SunlightStore.update(this@WearActivity) { it.copy(
                    samplingIntervalMinutes = interval,
                    screenOffWakeEnabled = interval != 15 && wake
                ) }
                SunlightSyncRouter.publish(this@WearActivity, state, StateSource.WATCH)
                HighFreqSampleScheduler.reconcile(this@WearActivity)
            }
            // Prefs listener: IO only. Tile/Complication/Goal IPC removed here —
            // SunlightViewRefreshReceiver (ACTION_STATE_UPDATED broadcast) already covers
            // TileService/Complication/GoalReminder scheduling, so doing it on the main
            // thread here only blocked the first frame. Any apply() write now reloads
            // state on Dispatchers.IO and reconciles the sampling schedule off main.
            DisposableEffect(Unit) {
                val prefs = getSharedPreferences("sunlight_state", MODE_PRIVATE)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    scope.launch(Dispatchers.IO) {
                        val next = runCatching { SunlightStore.read(this@WearActivity) }.getOrNull() ?: return@launch
                        if (key == "sampling_interval_minutes" || key == "screen_off_wake" || key == "sunrise" || key == "sunset") {
                            runCatching { HighFreqSampleScheduler.reconcile(this@WearActivity) }
                        }
                        withContext(Dispatchers.Main) { state = next }
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            // Sampling history in Settings now comes from state.samplingLogs (the
            // single Store snapshot above) instead of a second SamplingDebugLog.read()
            // -> SunlightStore.read() pass on the main thread.

            var showSettings by remember { mutableStateOf(false) }
            var showJar by remember { mutableStateOf(false) }
            var expandedCloud by remember { mutableStateOf(false) }
            BackHandler(enabled = showSettings) { showSettings = false }
            BackHandler(enabled = showJar && !showSettings) { showJar = false }
            MaterialTheme(colorScheme = WatchSunColorScheme) {
                Box(
                    Modifier.fillMaxSize()
                        .background(WatchBlack)
                ) {
                    if (!showSettings) {
                        val effectiveMin = state.effectiveDaylightSeconds / 60
                        val progress = (state.effectiveDaylightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val reached = progress >= 1f
                        // Forecast UV for the shared Vit D estimate: only when weather is fresh, else null (weight 1.0)
                        val wearUvi = if (ForecastUvPolicy.isWeatherFresh(state.weatherAt, System.currentTimeMillis())) state.uvi else null
                        val vitaminDPercent = VitaminDEstimate.estimatedVitaminDPercent(state.effectiveMinutes, state.goalMinutes, wearUvi)
                        val vitaminDIu = VitaminDEstimate.estimatedIu(state.effectiveMinutes, state.goalMinutes, wearUvi)
                        val vitaminDFill = VitaminDEstimate.jarFillFraction(vitaminDPercent)
                        val vitaminDTitle = VitaminDEstimate.titleFor(vitaminDPercent, progress)
                        if (!showJar) {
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
                                        if (reached) Text("今天达成了", color = WatchSunGreen, style = MaterialTheme.typography.labelSmall)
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
                                    sampleMessage = "手放平，1 秒后开始测…"
                                    scope.launch {
                                        delay(1_000L)
                                        val result = try { LightSampler.sampleOnce(this@WearActivity, publishAndRefresh = false) }
                                        catch (_: Exception) { LightSampleResult(null, null, sensorAvailable = true, timedOut = true) }
                                        SamplingDebugLog.record(applicationContext, SamplingDebugSource.MANUAL, interactive = true, result)
                                        // Manual readings credit like automatic ones (interval-capped) and publish once.
                                        SampleRunner.creditSample(this@WearActivity, result, SunlightStore.read(this@WearActivity).samplingIntervalMinutes)
                                        sampleMessage = when {
                                            !result.sensorAvailable -> "这块表没有光线传感器"
                                            result.lux == null -> "没读到读数，传感器可能被挡住了或在息屏"
                                            result.lux < 250f -> "现在光线很弱，刚测到 ${result.lux.toInt()} lx，这会儿先不计时间" + if (result.worn == false) "，手表没戴着" else ""
                                            else -> "刚测到 ${result.lux.toInt()} lx" + if (result.lux >= state.thresholdLux) "，亮度够了" else "，亮度还差一点" + if (result.worn == false) "，手表没戴着" else ""
                                        }
                                        state = SunlightStore.read(this@WearActivity)
                                        isSampling = false
                                    }
                                }) { Text(if (isSampling) "正在测…" else "立即检测") }
                                if (sampleMessage.isNotBlank()) Text(sampleMessage, color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                OutlinedButton(onClick = { showJar = true }) { Text("维D估算罐") }
                                OutlinedButton(onClick = { showSettings = true }) { Text("设置") }
                            }
                        }
                        } else {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 30.dp, vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(vitaminDTitle, color = WatchWhite, style = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), textAlign = TextAlign.Center)
                                VitaminJar(fill = vitaminDFill, percent = vitaminDPercent)
                                Text("$vitaminDPercent%", color = WatchWhite, style = MaterialTheme.typography.titleLarge.copy(fontSize = 28.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), textAlign = TextAlign.Center)
                                Text("≈$vitaminDIu IU 维D估算（估）", color = WatchWarmYellow, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                                Text("已晒 $effectiveMin 分钟 · 参考估算", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                Text("罐满 100% 停住，数字继续往上走", color = WatchMutedDark, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                OutlinedButton(onClick = { showJar = false }) { Text("回今日页") }
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            WatchSection("目标模式") {
                                Text("当前预设 ${DaylightMode.preset(state.mode)} 分钟（产品预设，非医学标准）", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                WatchFullButton(if (state.mode == DaylightMode.ADULT) "✓ 昼夜节律 · 45 分钟" else "昼夜节律 · 45 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(daylightMode = DaylightMode.ADULT.stored, goalMinutes = DaylightMode.preset(DaylightMode.ADULT)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                WatchFullButton(if (state.mode == DaylightMode.CHILD) "✓ 近视防控 · 100 分钟" else "近视防控 · 100 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(daylightMode = DaylightMode.CHILD.stored, goalMinutes = DaylightMode.preset(DaylightMode.CHILD)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                Text("昼夜节律：晨间光照帮助校准生物钟，白天节奏更稳。", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                Text("近视防控：户外时长与近视防控方向，100 分钟是产品预设（非医学标准）。", color = WatchMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                Text("每天目标 ${state.goalMinutes} 分钟", color = WatchWhite, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                WatchFullButton("目标减少 5 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = (it.goalMinutes - 5).coerceAtLeast(5)) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                WatchFullButton("目标增加 5 分钟", onClick = { state = SunlightStore.update(this@WearActivity) { it.copy(goalMinutes = it.goalMinutes + 5) }.also { SunlightSyncRouter.publish(this@WearActivity, it, StateSource.WATCH) } })
                                Text("切换即设为该预设；之后可用加减微调（模式保持）。", color = WatchMutedDark, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                            WatchSection("光照阈值") {
                                Text("光线亮过 ${state.thresholdLux} lx 才记时间", color = WatchWhite, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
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
                                val latest = state.samplingLogs.firstOrNull()
                                Text(latest?.displayText() ?: "还没记录", color = WatchMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                                Text("详细记录在手机上看", color = WatchMutedDark, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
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
                                        } catch (e: Exception) { cloudMessage = e.message ?: "配置不太对，看看地址和口令" }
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
