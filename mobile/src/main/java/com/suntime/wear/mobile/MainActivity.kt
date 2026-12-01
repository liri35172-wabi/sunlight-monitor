package com.suntime.wear.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.work.*
import androidx.glance.appwidget.updateAll
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.channels.Channel
import com.suntime.wear.shared.*
import kotlin.math.roundToInt
import java.net.URL
import java.time.LocalDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

private val SunPrimary = Color(0xFFE07A2B)
private val SunPrimarySoft = Color(0xFFFFE3C2)
private val SunGreen = Color(0xFF2E9E6B)
private val SunCanvasColor = Color(0xFFF7F6F2)
private val SunTopColor = Color(0xFFFFF3DB)
private val SunGold = Color(0xFFF5B544)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SunCard(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF2F2721))
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun Metric(label: String, value: String, sub: String? = null, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8177))
        Text(value, style = MaterialTheme.typography.titleLarge, color = Color(0xFF2F2721), textAlign = TextAlign.Center, fontSize = 20.sp)
        if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8177), textAlign = TextAlign.Center)
    }
}

@Composable
private fun CompactSegmented(options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, Color(0xFFE2D9CC), RoundedCornerShape(14.dp)).background(Color(0xFFF4EFE8)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (isSelected) Color.White else Color.Transparent)
                    .clickable { onSelect(value) }.padding(horizontal = 8.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (isSelected) SunPrimary else Color(0xFF6F655B), textAlign = TextAlign.Center) }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private var pendingWeatherResult: ((String) -> Unit)? = null
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) refreshWeather { pendingWeatherResult?.invoke(it); pendingWeatherResult = null }
        else { pendingWeatherResult?.invoke("需要定位权限才能获取本地天气"); pendingWeatherResult = null }
    }
    private val noticePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) noticePermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sunlight_weather_refresh", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WeatherWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        )
        setContent { var state by remember { mutableStateOf(SunlightStore.read(this)) }; var range by remember { mutableIntStateOf(7) }
            val scope = rememberCoroutineScope()
            var isMeasuring by remember { mutableStateOf(false) }
            var phoneLuxResult by remember { mutableStateOf("") }
            var watchSampleResult by remember { mutableStateOf("") }
            var weatherMessage by remember { mutableStateOf("") }
            DisposableEffect(Unit) {
                val prefs = getSharedPreferences("sunlight_state", MODE_PRIVATE)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    state = SunlightStore.read(this@MainActivity)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            var lastSyncAt by remember { mutableStateOf(CloudSyncClient.lastSuccessfulSyncAt(this)) }
            var syncMessage by remember { mutableStateOf("") }
            var cloudUrl by remember { mutableStateOf(CloudSyncClient.configuredBaseUrl(this) ?: "") }
            var cloudToken by remember { mutableStateOf("") }
            var cloudMessage by remember { mutableStateOf(if (CloudSyncClient.isConfigured(this)) "此手机已保存云同步配置" else "尚未配置云同步") }
            var page by remember { mutableIntStateOf(0) }
            var expandedAdvanced by remember { mutableStateOf(false) }
            var goalDraft by remember(state.goalMinutes) { mutableFloatStateOf(state.goalMinutes.toFloat()) }
            var thresholdDraft by remember(state.thresholdLux) { mutableFloatStateOf(state.thresholdLux.toFloat()) }
            val lightColors = lightColorScheme(
                primary = SunPrimary,
                onPrimary = Color.White,
                primaryContainer = SunPrimarySoft,
                secondary = Color(0xFF8A5A2B),
                secondaryContainer = SunPrimarySoft,
                onSecondaryContainer = SunPrimary,
                tertiary = SunGreen,
                background = SunCanvasColor,
                surface = Color.White,
                surfaceVariant = Color(0xFFF1EDE5),
                outline = Color(0xFFDED8CE),
                onBackground = Color(0xFF2F2721),
                onSurface = Color(0xFF2F2721)
            )
            fun saveSettingAndPublish(next: SunState) {
                state = next
                SunlightSyncRouter.publish(this@MainActivity, next, StateSource.MOBILE)
            }
            MaterialTheme(colorScheme = lightColors) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SunTopColor, SunCanvasColor)))) {
                Scaffold(
                    containerColor = Color.Transparent,
                    bottomBar = {
                        NavigationBar(containerColor = Color.White) {
                            NavigationBarItem(selected = page == 0, onClick = { page = 0 }, icon = { Icon(Icons.Rounded.WbSunny, contentDescription = null) }, label = { Text("概览") })
                            NavigationBarItem(selected = page == 1, onClick = { page = 1 }, icon = { Icon(Icons.Rounded.Settings, contentDescription = null) }, label = { Text("设置") })
                        }
                    }
                ) { innerPadding ->
                    Surface(Modifier.fillMaxSize().padding(innerPadding), color = Color.Transparent) {
                        Column(Modifier.fillMaxSize().padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(if (page == 0) "日照概览" else "设置", style = MaterialTheme.typography.titleLarge, color = Color(0xFF2F2721), modifier = Modifier.padding(top = 4.dp))

                            if (page == 0) {
                                SunCard("日照进度", action = {
                                    TextButton(onClick = {
                                        syncMessage = "正在同步…"
                                        SunlightSyncRouter.syncNow(this@MainActivity, SunlightStore.read(this@MainActivity), StateSource.MOBILE) { ok, message ->
                                            lastSyncAt = CloudSyncClient.lastSuccessfulSyncAt(this@MainActivity)
                                            state = SunlightStore.read(this@MainActivity)
                                            syncMessage = message
                                        }
                                    }) { Text("同步") }
                                }) {
                                    val progress = (state.sunlightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val reached = progress >= 1f
                                    Box(Modifier.fillMaxWidth().height(176.dp), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(156.dp), contentAlignment = Alignment.Center) {
                                            Canvas(Modifier.fillMaxSize()) {
                                                val stroke = 14.dp.toPx()
                                                val inset = stroke / 2
                                                drawArc(Color(0xFFE9E4DA), -90f, 360f, false,
                                                    topLeft = Offset(inset, inset),
                                                    size = Size(size.width - stroke, size.height - stroke),
                                                    style = Stroke(stroke, cap = StrokeCap.Round))
                                                if (progress > 0f) drawArc(Brush.sweepGradient(listOf(SunGold, SunPrimary, SunGold)), -90f, 360f * progress, false,
                                                    topLeft = Offset(inset, inset),
                                                    size = Size(size.width - stroke, size.height - stroke),
                                                    style = Stroke(stroke, cap = StrokeCap.Round))
                                            }
                                        }
                                        Column(
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.Bottom) {
                                                Text("${state.sunlightSeconds / 60}", style = MaterialTheme.typography.headlineLarge, color = Color(0xFF2F2721), fontSize = 38.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                                Text(" 分钟", style = MaterialTheme.typography.titleMedium, color = Color(0xFF6F655B), modifier = Modifier.padding(bottom = 6.dp))
                                            }
                                            if (reached) {
                                                Text("今日已达标", style = MaterialTheme.typography.labelLarge, color = SunGreen)
                                            } else {
                                                Text("目标 ${state.goalMinutes} 分钟 · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = Color(0xFF6F655B))
                                            }
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFFFFF1DA), modifier = Modifier.fillMaxWidth()) {
                                        val cloudConfigured = CloudSyncClient.isConfigured(this@MainActivity)
                                        val luxTime = if (state.luxAt > 0) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.luxAt)) else "—"
                                        val syncTime = lastSyncAt?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) }
                                        val capsuleText = if (cloudConfigured && syncTime != null) "手表 ${state.latestLux.toInt()} lx · $luxTime · 同步 $syncTime" else "手表 ${state.latestLux.toInt()} lx · $luxTime"
                                        Text(
                                            capsuleText,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFF8A5A2B),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1
                                        )
                                    }
                                    if (syncMessage.isNotBlank()) Text(syncMessage, style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                }
                                SunCard("实时测光") {
                                    Button(enabled = !isMeasuring, onClick = {
                                        isMeasuring = true
                                        phoneLuxResult = "本机测光中…"
                                        watchSampleResult = "正在请求手表…"
                                        val local = scope.async {
                                            try { MobileLightSampler.sampleOnce(this@MainActivity) }
                                            catch (_: Exception) { PhoneLightSample(null, sensorAvailable = true, timedOut = true) }
                                        }
                                        val remote = scope.async { requestWatchSample(this@MainActivity) }
                                        scope.launch {
                                            val phone = local.await()
                                            phoneLuxResult = when {
                                                !phone.sensorAvailable -> "本机无光线传感器"
                                                phone.lux == null -> "本机无有效读数（1.5 秒超时）"
                                                else -> "手机对照：${phone.lux.toInt()} lx（仅本机显示）"
                                            }
                                            watchSampleResult = remote.await()
                                            isMeasuring = false
                                        }
                                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = SunPrimary)) { Text(if (isMeasuring) "检测中…" else "立即检测") }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = Color(0xFFFFF6E8)) {
                                            Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("手表实时", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8177))
                                                Text(watchSampleResult.ifBlank { "待检测" }, style = MaterialTheme.typography.bodySmall, color = Color(0xFF2F2721), textAlign = TextAlign.Center)
                                            }
                                        }
                                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = Color(0xFFF1F7F2)) {
                                            Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("手机对照", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8177))
                                                Text(phoneLuxResult.ifBlank { "待检测" }, style = MaterialTheme.typography.bodySmall, color = Color(0xFF2F2721), textAlign = TextAlign.Center)
                                            }
                                        }
                                    }
                                    if (syncMessage.isNotBlank() && watchSampleResult.isBlank() && !isMeasuring) Text(syncMessage, style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                }
                                SunCard("天气与日照窗口", action = {
                                    TextButton(onClick = {
                                        state = SunlightStore.read(this@MainActivity)
                                        weatherMessage = "正在获取位置与天气…"
                                        pendingWeatherResult = { weatherMessage = it }
                                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) refreshWeather { weatherMessage = it }
                                        else locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                    }) { Text("刷新天气") }
                                }) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                        Metric("当前 UV", state.uvi?.let { String.format(Locale.US, "%.1f", it) } ?: "等待定位", modifier = Modifier.weight(1f))
                                        Metric("日出", state.sunrise ?: "—", modifier = Modifier.weight(1f))
                                        Metric("日落", state.sunset ?: "—", modifier = Modifier.weight(1f))
                                    }
                                    SunArc(state.sunrise, state.sunset)
                                    UvStrip(state.uvi)
                                    if (weatherMessage.isNotBlank()) {
                                        val msg = weatherMessage
                                        LaunchedEffect(msg) {
                                            android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
                                            weatherMessage = ""
                                        }
                                    }
                                }
                                SunCard("日照趋势", action = {
                                    Box(Modifier.width(168.dp)) { CompactSegmented(listOf(7 to "7 天", 30 to "30 天"), range) { range = it } }
                                }) {
                                    Text("目标虚线为每日 ${state.goalMinutes} 分钟", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                    SunTrend(range, SunlightStore.history(this@MainActivity, range), state.goalMinutes.toFloat())
                                }
                            } else {
                                SunCard("目标与阈值") {
                                    Text("每日目标  ${goalDraft.toInt()} 分钟", style = MaterialTheme.typography.titleMedium, color = Color(0xFF2F2721))
                                    Slider(
                                        value = goalDraft,
                                        onValueChange = { goalDraft = ((it / 5f).roundToInt() * 5).coerceIn(5, 240).toFloat() },
                                        onValueChangeFinished = {
                                            goalDraft = ((goalDraft / 5f).roundToInt() * 5).coerceIn(5, 240).toFloat()
                                            val next = SunlightStore.update(this@MainActivity) { it.copy(goalMinutes = goalDraft.toInt()) }
                                            saveSettingAndPublish(next)
                                        },
                                        valueRange = 5f..240f,
                                        steps = 0,
                                        colors = SliderDefaults.colors(thumbColor = SunPrimary, activeTrackColor = SunPrimary, inactiveTrackColor = Color(0xFFE7DFD3))
                                    )
                                    Text("达标阈值  ${thresholdDraft.toInt()} lx", style = MaterialTheme.typography.titleMedium, color = Color(0xFF2F2721))
                                    Slider(
                                        value = thresholdDraft,
                                        onValueChange = { thresholdDraft = ((it / 100f).roundToInt() * 100).coerceIn(300, 20000).toFloat() },
                                        onValueChangeFinished = {
                                            thresholdDraft = ((thresholdDraft / 100f).roundToInt() * 100).coerceIn(300, 20000).toFloat()
                                            val next = SunlightStore.update(this@MainActivity) { it.copy(thresholdLux = thresholdDraft.toInt()) }
                                            saveSettingAndPublish(next)
                                        },
                                        valueRange = 300f..20000f,
                                        steps = 0,
                                        colors = SliderDefaults.colors(thumbColor = SunPrimary, activeTrackColor = SunPrimary, inactiveTrackColor = Color(0xFFE7DFD3))
                                    )
                                    Text("滑块松开后保存并尝试同步到手表。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                }
                                SunCard("防晒提醒") {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("高紫外线防晒提醒", style = MaterialTheme.typography.titleSmall, color = Color(0xFF2F2721))
                                            Text("UV ≥ 6.0 且在日出至日落之间时，每天最多提醒一次", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                        }
                                        Switch(
                                            checked = state.uvReminderEnabled,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(uvReminderEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = SunPrimary, uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFFD9D1C4))
                                        )
                                    }
                                }
                                SunCard("采样策略") {
                                    Text("采样间隔", style = MaterialTheme.typography.titleSmall, color = Color(0xFF2F2721))
                                    CompactSegmented(listOf(15 to "15 分", 5 to "5 分", 3 to "3 分"), state.samplingIntervalMinutes) { interval ->
                                        saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = interval, screenOffWakeEnabled = interval != 15 && it.screenOffWakeEnabled) })
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("息屏尝试测量", style = MaterialTheme.typography.titleSmall, color = Color(0xFF2F2721))
                                        Switch(
                                            checked = state.screenOffWakeEnabled && state.samplingIntervalMinutes != 15,
                                            enabled = state.samplingIntervalMinutes != 15,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(screenOffWakeEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = SunPrimary, uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFFD9D1C4))
                                        )
                                    }
                                    Text("默认约每 15 分钟测一次。5 分或 3 分更频繁也更耗电；只在日出到日落之间安排，充电时跳过。省电模式可能推迟测量，息屏传感器可能读不到数值。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                }
                                SunCard(if (expandedAdvanced) "备用云端同步（无 GMS）" else "高级设置：云端同步", action = {
                                    TextButton(onClick = { expandedAdvanced = !expandedAdvanced }) { Text(if (expandedAdvanced) "收起" else "展开") }
                                }) {
                                    if (!expandedAdvanced) {
                                        Text("默认收起的备用方案：只有手表与手机无法使用配对同步、且你已自行准备云端服务时才需要。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                    } else {
                                        Text("请填服务提供的 HTTPS 地址和访问口令；在手机和手表上分别保存同一组信息。信息各自加密保存在设备上，不会自动从手机复制到手表。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                        OutlinedTextField(value = cloudUrl, onValueChange = { cloudUrl = it }, label = { Text("云端服务 HTTPS 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                                        OutlinedTextField(value = cloudToken, onValueChange = { cloudToken = it }, label = { Text("云端访问口令（至少 32 个字符）") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                                        Button(onClick = {
                                            try {
                                                CloudSyncClient.configure(this@MainActivity, cloudUrl, cloudToken)
                                                cloudToken = ""
                                                cloudMessage = "配置已加密保存在本手机；尚未测试连接。"
                                            } catch (e: Exception) { cloudMessage = e.message ?: "配置无效" }
                                        }, colors = ButtonDefaults.buttonColors(containerColor = SunPrimary)) { Text("保存云配置") }
                                        Text(cloudMessage, style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177))
                                    }
                                }
                                Text("日照分钟为稀疏腕部光照采样估算，不是紫外线剂量或医学建议。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A8177), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                }
            }
        }
    }
    private suspend fun requestWatchSample(context: android.content.Context): String {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            return "无 GMS，手表远程测光不可用；手机对照读数仍保留"
        }
        val beforeLuxAt = SunlightStore.read(context).luxAt
        return try {
            withTimeout(5_000L) {
                val nodes = Wearable.getNodeClient(context).connectedNodes.awaitCompat()
                if (nodes.isEmpty()) return@withTimeout "手表未连接；手机读数仍可查看"
                val channel = Channel<SunState>(Channel.CONFLATED)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context?, intent: Intent?) {
                        val latest = SunlightStore.read(context)
                        // 跨设备时钟不能互相比较；只有收到比请求前更新的 luxAt 才说明是本次回传。
                        if (latest.luxAt > beforeLuxAt) channel.trySend(latest)
                    }
                }
                val filter = IntentFilter(SunlightStore.ACTION_STATE_UPDATED)
                androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
                try {
                    for (node in nodes) {
                        val delivered = Wearable.getMessageClient(context)
                            .sendMessage(node.id, "/sunlight/sample_now", byteArrayOf()).awaitCompat()
                        if (delivered <= 0) return@withTimeout "手表未接收测光请求；手机读数仍可查看"
                    }
                    val sample = channel.receive()
                    "手表已测得 ${sample.latestLux.toInt()} lx · ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(sample.luxAt))}"
                } finally {
                    context.unregisterReceiver(receiver)
                    channel.close()
                }
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            "手表检测超时（5 秒）；手机读数仍可查看"
        } catch (_: Exception) {
            "手表检测未完成；请确认已连接 Wear OS"
        }
    }

    private fun refreshWeather(onResult: (String) -> Unit = {}) {
        lifecycleScope.launch {
            try {
                val location = WeatherWorker.resolveLocation(this@MainActivity)
                    ?: throw IllegalStateException("暂时无法定位；请开启定位后重试")
                WeatherWorker.fetchAndSave(this@MainActivity, location.latitude, location.longitude)
                onResult("天气已更新")
            } catch (e: Exception) {
                onResult(e.message ?: "天气更新失败，请检查定位与网络")
            }
        }
    }
}

class WeatherWorker(c: android.content.Context, p: WorkerParameters) : CoroutineWorker(c,p) {
    override suspend fun doWork(): Result {
        return try {
            if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return Result.success()
            val location = resolveLocation(applicationContext) ?: return Result.retry()
            fetchAndSave(applicationContext, location.latitude, location.longitude)
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }

    companion object {
        fun lastKnownLocation(context: android.content.Context): android.location.Location? {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
            val manager = context.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
            return manager.getProviders(true).mapNotNull { provider -> try { manager.getLastKnownLocation(provider) } catch (_: SecurityException) { null } }
                .maxByOrNull { it.time }
        }

        suspend fun resolveLocation(context: android.content.Context): android.location.Location? {
            lastKnownLocation(context)?.let { return it }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
            return try {
                LocationServices.getFusedLocationProviderClient(context)
                    .getCurrentLocation(Priority.PRIORITY_LOW_POWER, CancellationTokenSource().token).awaitCompat()
            } catch (_: Exception) { null }
        }

        suspend fun fetchAndSave(context: android.content.Context, lat: Double, lon: Double) {
            val state = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=uv_index&daily=sunrise,sunset&timezone=auto&forecast_days=1"
                val json = JSONObject(URL(url).readText())
                SunlightStore.update(context) { it.copy(
                    uvi = json.getJSONObject("current").optDouble("uv_index"),
                    sunrise = json.getJSONObject("daily").getJSONArray("sunrise").getString(0).takeLast(5),
                    sunset = json.getJSONObject("daily").getJSONArray("sunset").getString(0).takeLast(5)
                ) }
            }
            SunProgressWidget().updateAll(context)
            SunlightSyncRouter.publish(context, state, StateSource.MOBILE)
            maybeNotifyUv(context, state)
        }

        /** Daily-deduped high-UV sunscreen reminder (ID 21), gated by user switch. */
        fun maybeNotifyUv(context: android.content.Context, state: SunState) {
            if (!state.uvReminderEnabled) return
            val uvi = state.uvi ?: return
            if (uvi < 6.0) return
            val rise = parseDayMinutes(state.sunrise) ?: return
            val set = parseDayMinutes(state.sunset) ?: return
            val nowMin = java.time.LocalTime.now().hour * 60 + java.time.LocalTime.now().minute
            if (nowMin < rise || nowMin >= set) return
            val prefs = context.getSharedPreferences("sunlight_state", android.content.Context.MODE_PRIVATE)
            val today = java.time.LocalDate.now().toString()
            if (prefs.getString("notified_uv_day", null) == today) return
            val lvl = uvLevel(uvi)
            val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("sunlight_uv", "防晒提醒", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val title = "紫外线偏高（UV ${String.format(java.util.Locale.US, "%.1f", uvi)}），出门记得防晒"
            nm.notify(21, androidx.core.app.NotificationCompat.Builder(context, "sunlight_uv")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(lvl.text)
                .setAutoCancel(true)
                .build())
            prefs.edit().putString("notified_uv_day", today).apply()
        }
    }
}


private fun parseDayMinutes(value: String?): Int? {
    if (value.isNullOrBlank()) return null
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h < 0 || h > 23 || m < 0 || m >= 60) return null
    return h * 60 + m
}

private data class UvLevel(val text: String, val bg: Color, val fg: Color)

private fun uvLevel(uvi: Double?): UvLevel = when {
    uvi == null -> UvLevel("暂无 UV 数据，点击刷新天气获取", Color(0xFFF0EEE9), Color(0xFF6F655B))
    uvi < 3.0 -> UvLevel("UV 较低 · 适合户外活动", Color(0xFFE3F2E6), Color(0xFF2E7D4F))
    uvi < 6.0 -> UvLevel("UV 中等 · 长时间户外建议适当遮阳", Color(0xFFFEF3C7), Color(0xFF92400E))
    uvi < 8.0 -> UvLevel("UV 偏高 · 出门建议涂防晒、戴帽或墨镜", Color(0xFFFFE3C2), Color(0xFF9A3412))
    else -> UvLevel("UV 很强 · 出门务必防晒，尽量避开正午暴晒", Color(0xFFFFDADA), Color(0xFF991B1B))
}

@Composable
private fun UvStrip(uvi: Double?) {
    val lvl = uvLevel(uvi)
    Surface(shape = RoundedCornerShape(14.dp), color = lvl.bg, modifier = Modifier.fillMaxWidth()) {
        Text(lvl.text, style = MaterialTheme.typography.bodySmall, color = lvl.fg, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
    }
}

@Composable
private fun SunArc(sunrise: String?, sunset: String?) {
    val sr = parseDayMinutes(sunrise)
    val ss = parseDayMinutes(sunset)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(86.dp).clipToBounds()) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2
            val cx = size.width / 2
            val baseY = size.height - 12.dp.toPx()
            val radius = minOf(size.width / 2 - 20.dp.toPx(), baseY - 10.dp.toPx()).coerceAtLeast(20f)
            drawArc(Color(0xFFE2D9CC), 180f, 180f, false,
                topLeft = Offset(cx - radius - inset, baseY - radius - inset),
                size = Size(radius * 2 + stroke, radius * 2 + stroke),
                style = Stroke(stroke, cap = StrokeCap.Round))
            val nowMin = java.time.LocalTime.now().hour * 60 + java.time.LocalTime.now().minute
            val fraction = if (sr != null && ss != null && ss > sr) {
                ((nowMin - sr).toFloat() / (ss - sr)).coerceIn(0f, 1f)
            } else null
            if (fraction != null && fraction > 0f) {
                drawArc(Brush.sweepGradient(listOf(SunGold, SunPrimary)), 180f, 180f * fraction, false,
                    topLeft = Offset(cx - radius - inset, baseY - radius - inset),
                    size = Size(radius * 2 + stroke, radius * 2 + stroke),
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                val angleRad = Math.toRadians((180.0 + 180.0 * fraction).toDouble())
                val sx = cx + (radius + 2.dp.toPx()) * kotlin.math.cos(angleRad).toFloat()
                val sy = baseY + (radius + 2.dp.toPx()) * kotlin.math.sin(angleRad).toFloat()
                drawCircle(SunPrimary, radius = 5.dp.toPx(), center = Offset(sx, sy))
            }
        }
        val label = when {
            sr == null || ss == null -> "暂无日出日落信息"
            java.time.LocalTime.now().hour * 60 + java.time.LocalTime.now().minute < sr -> "未日出"
            java.time.LocalTime.now().hour * 60 + java.time.LocalTime.now().minute >= ss -> "已日落"
            else -> "日出 $sunrise · 日落 $sunset"
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8177), textAlign = TextAlign.Center)
    }
}

@Composable private fun SunTrend(days: Int, history: List<Pair<String, Long>>, goal: Float) {
    val values = history.map { it.second / 60f }
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val gap = if (days > 7) 2.dp.toPx() else 7.dp.toPx()
            val barWidth = ((size.width - gap * (days - 1)) / days).coerceAtLeast(1f)
            val maxValue = maxOf(goal, values.maxOrNull() ?: 0f, 1f)
            val plotHeight = (size.height - 12.dp.toPx()).coerceAtLeast(0f)
            values.forEachIndexed { index, value ->
                if (value > 0f) {
                    val height = (value / maxValue * plotHeight).coerceAtLeast(2f)
                    drawRoundRect(
                        color = if (value >= goal) Color(0xFF2E9E6B) else Color(0xFFF59E0B),
                        topLeft = Offset(index * (barWidth + gap), size.height - height),
                        size = androidx.compose.ui.geometry.Size(barWidth, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Fill
                    )
                }
            }
            val y = size.height - (goal / maxValue * plotHeight)
            drawLine(Color(0xFFE07A2B), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
            drawLine(Color(0xFFD9D2C7), Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
        // Even when there are no readings, keep the date axis visible for orientation.
        val tickIndices = if (days <= 7) history.indices.toList() else listOf(0, days / 4, days / 2, days * 3 / 4, days - 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            tickIndices.distinct().forEach { index ->
                Text(history.getOrNull(index)?.first?.takeLast(5) ?: "", style = MaterialTheme.typography.labelSmall, fontSize = if (days > 7) 9.sp else 11.sp, color = Color(0xFF8A8177))
            }
        }
    }
}
