package org.wabi.sunlight.mobile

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
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import org.wabi.sunlight.shared.*
import java.net.URL
import java.time.LocalDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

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
            MaterialTheme { Surface(Modifier.fillMaxSize()) { Column(Modifier.systemBarsPadding().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("今日户外日照", style = MaterialTheme.typography.headlineMedium)
                Text("${state.sunlightSeconds / 60} / ${state.goalMinutes} 分钟", style = MaterialTheme.typography.headlineLarge)
                LinearProgressIndicator(progress = { (state.sunlightSeconds / 60f / state.goalMinutes).coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth())
                Text("手表最近光照：${state.latestLux.toInt()} lx · 阈值 ${state.thresholdLux} lx · ${if (state.luxAt > 0) SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(state.luxAt)) else "暂无时间"}")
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
                }) { Text(if (isMeasuring) "检测中…" else "立即检测") }
                if (phoneLuxResult.isNotBlank()) Text(phoneLuxResult, style = MaterialTheme.typography.bodySmall)
                if (watchSampleResult.isNotBlank()) Text(watchSampleResult, style = MaterialTheme.typography.bodySmall)
                Text("上次同步：${lastSyncAt?.let { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it)) } ?: "暂无"}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Button(onClick = {
                        syncMessage = "正在同步…"
                        SunlightSyncRouter.syncNow(this@MainActivity, SunlightStore.read(this@MainActivity), StateSource.MOBILE) { ok, message ->
                            lastSyncAt = CloudSyncClient.lastSuccessfulSyncAt(this@MainActivity)
                            state = SunlightStore.read(this@MainActivity)
                            syncMessage = message
                        }
                    }) { Text("立即同步") }
                    Text(syncMessage, style = MaterialTheme.typography.bodySmall)
                }
                Text("紫外线指数：${state.uvi?.let { String.format("%.1f", it) } ?: "等待定位更新"}")
                Text("日出 ${state.sunrise ?: "—"} · 日落 ${state.sunset ?: "—"}")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("日照趋势", style = MaterialTheme.typography.titleMedium)
                    FilterChip(selected = range == 7, onClick = { range = 7 }, label = { Text("7天") })
                    FilterChip(selected = range == 30, onClick = { range = 30 }, label = { Text("30天") })
                }
                SunTrend(range, SunlightStore.history(this@MainActivity, range), state.goalMinutes.toFloat())
                Text("阈值 ${state.thresholdLux} lx")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { state = SunlightStore.update(this@MainActivity) { it.copy(thresholdLux = (it.thresholdLux - 100).coerceAtLeast(300)) }.also { SunlightSyncRouter.publish(this@MainActivity,it) } }) { Text("阈值 −100") }
                    OutlinedButton(onClick = { state = SunlightStore.update(this@MainActivity) { it.copy(thresholdLux = (it.thresholdLux + 100).coerceAtMost(20000)) }.also { SunlightSyncRouter.publish(this@MainActivity,it) } }) { Text("阈值 +100") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { SunlightStore.update(this@MainActivity) { it.copy(goalMinutes = (it.goalMinutes - 5).coerceAtLeast(5)) }.also { state = it; SunlightSyncRouter.publish(this@MainActivity,it) } }) { Text("目标 −") }
                    Button(onClick = { SunlightStore.update(this@MainActivity) { it.copy(goalMinutes = it.goalMinutes + 5) }.also { state = it; SunlightSyncRouter.publish(this@MainActivity,it) } }) { Text("目标 +") }
                    Button(onClick = {
                        state = SunlightStore.read(this@MainActivity)
                        weatherMessage = "正在获取位置与天气…"
                        pendingWeatherResult = { weatherMessage = it }
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) refreshWeather { weatherMessage = it }
                        else locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }) { Text("更新天气") }
                }
                HorizontalDivider()
                Text("采样频率（可选）", style = MaterialTheme.typography.titleMedium)
                Text("默认每约 15 分钟测一次。选择 5 分钟或 3 分钟会更频繁地测量，也更耗电；只在日出到日落间安排，充电时跳过。系统省电可能推迟测量；没有精确提醒权限时会改用时间更不确定的提醒，所以间隔不是准点保证。", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = state.samplingIntervalMinutes == 15, onClick = {
                        state = SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = 15, screenOffWakeEnabled = false) }
                            .also { SunlightSyncRouter.publish(this@MainActivity, it, StateSource.MOBILE) }
                    }, label = { Text("15 分") })
                    FilterChip(selected = state.samplingIntervalMinutes == 5, onClick = {
                        state = SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = 5) }
                            .also { SunlightSyncRouter.publish(this@MainActivity, it, StateSource.MOBILE) }
                    }, label = { Text("5 分") })
                    FilterChip(selected = state.samplingIntervalMinutes == 3, onClick = {
                        state = SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = 3) }
                            .also { SunlightSyncRouter.publish(this@MainActivity, it, StateSource.MOBILE) }
                    }, label = { Text("3 分") })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("手表息屏时也尝试测量（默认关闭）", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.screenOffWakeEnabled && state.samplingIntervalMinutes != 15,
                        enabled = state.samplingIntervalMinutes != 15,
                        onCheckedChange = { enabled ->
                            state = SunlightStore.update(this@MainActivity) { it.copy(screenOffWakeEnabled = enabled) }
                                .also { SunlightSyncRouter.publish(this@MainActivity, it, StateSource.MOBILE) }
                        })
                }
                Text("开启后，手表息屏时会短暂尝试测量，但不会点亮屏幕或弹出界面；部分手表会在息屏时停用光线感应器，因此可能没有读数。此选项只在选择 3 分钟或 5 分钟时生效。设置会尝试同步到手表；若未连接，手表可能仍使用自己的设置。", style = MaterialTheme.typography.bodySmall)
                Text(weatherMessage, style = MaterialTheme.typography.bodySmall)
                Text("日照分钟为稀疏腕部光照采样的估算值，不等于 UV 剂量或医学建议。", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("备用云端同步（高级设置）", style = MaterialTheme.typography.titleMedium)
                "只有手表与手机无法使用配对同步、且你已自行准备云端服务时才需要这里。请填服务提供的 HTTPS 地址和访问口令；在手机和手表上分别保存同一组信息。信息各自加密保存在设备上，不会自动从手机复制到手表。"
                OutlinedTextField(value = cloudUrl, onValueChange = { cloudUrl = it }, label = { Text("云端服务 HTTPS 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cloudToken, onValueChange = { cloudToken = it }, label = { Text("云端访问口令（至少 32 个字符）") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        try {
                            CloudSyncClient.configure(this@MainActivity, cloudUrl, cloudToken)
                            cloudToken = ""
                            cloudMessage = "配置已加密保存在本手机；尚未测试连接。"
                        } catch (e: Exception) { cloudMessage = e.message ?: "配置无效" }
                    }) { Text("保存云配置") }
                }
                Text(cloudMessage, style = MaterialTheme.typography.bodySmall)
            } } }
        }
    }
    private suspend fun requestWatchSample(context: android.content.Context): String {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            return "无 GMS，手表远程测光不可用；手机对照读数仍保留"
        }
        val beforeLuxAt = SunlightStore.read(context).luxAt
        val startedAt = System.currentTimeMillis()
        return try {
            withTimeout(5_000L) {
                val nodes = Wearable.getNodeClient(context).connectedNodes.awaitCompat()
                if (nodes.isEmpty()) return@withTimeout "手表未连接；手机读数仍可查看"
                val channel = Channel<SunState>(Channel.CONFLATED)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context?, intent: Intent?) {
                        val latest = SunlightStore.read(context)
                        if (latest.luxAt > beforeLuxAt && latest.luxAt >= startedAt) channel.trySend(latest)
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
        }
    }
}

@Composable private fun SunTrend(days: Int, history: List<Pair<String, Long>>, goal: Float) {
    val values = history.map { it.second / 60f }
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(92.dp)) {
            val gap = if (days > 7) 2.dp.toPx() else 7.dp.toPx()
            val barWidth = ((size.width - gap * (days - 1)) / days).coerceAtLeast(1f)
            val maxValue = maxOf(goal, values.maxOrNull() ?: 0f, 1f)
            values.forEachIndexed { index, value ->
                if (value > 0f) {
                    val height = (value / maxValue * (size.height - 8.dp.toPx())).coerceAtLeast(2f)
                    drawRoundRect(color = if (value >= goal) Color(0xFF45A77A) else Color(0xFFB9D9C7),
                        topLeft = Offset(index * (barWidth + gap), size.height - height), size = androidx.compose.ui.geometry.Size(barWidth, height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                }
            }
            val y = size.height - (goal / maxValue * (size.height - 8.dp.toPx()))
            drawLine(Color(0xFFB7773A), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            drawLine(Color(0xFFBCC8C1), Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
        val tickIndices = if (days <= 7) history.indices.toList() else listOf(0, days / 4, days / 2, days * 3 / 4, days - 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            tickIndices.distinct().forEach { index ->
                Text(history.getOrNull(index)?.first?.takeLast(5) ?: "", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
