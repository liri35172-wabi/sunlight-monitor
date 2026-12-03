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
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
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

private val CanvasColor = Color(0xFFF5F6F8)
private val Ink = Color(0xFF111111)
private val Muted = Color(0xFF8E8E93)
private val SunAccent = Color(0xFFF5B82E)
private val Track = Color(0xFFE8EAEF)
private val Leaf = Color(0xFF34C759)
private val WarnOrange = Color(0xFFFF6B35)
private val WarnRed = Color(0xFFE53935)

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
        elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp))
}

@Composable
private fun CompactSegmented(options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Track),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (isSelected) Color.White else Color.Transparent)
                    .clickable { onSelect(value) }.padding(horizontal = 8.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (isSelected) Ink else Muted, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp, textAlign = TextAlign.Center) }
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
            var page by remember { mutableIntStateOf(0) }
            var prevPage by remember { mutableIntStateOf(0) }
            val scrollState = rememberScrollState()
            LaunchedEffect(page) { scrollState.scrollTo(0) }
            var showSheet by remember { mutableStateOf(false) }
            val sheetState = rememberModalBottomSheetState()
            BackHandler(enabled = page == 2) { page = prevPage }
            BackHandler(enabled = page == 1) { page = 0 }
            fun openAbout() { prevPage = page; page = 2 }
            DisposableEffect(Unit) {
                val prefs = getSharedPreferences("sunlight_state", MODE_PRIVATE)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    state = SunlightStore.read(this@MainActivity)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            var lastSyncAt by remember { mutableStateOf(CloudSyncClient.lastSuccessfulSyncAt(this)) }
            var cloudUrl by remember { mutableStateOf(CloudSyncClient.configuredBaseUrl(this) ?: "") }
            var cloudToken by remember { mutableStateOf("") }
            var cloudMessage by remember { mutableStateOf(if (CloudSyncClient.isConfigured(this)) "已保存" else "") }
            var expandedAdvanced by remember { mutableStateOf(false) }
            var goalDraft by remember(state.goalMinutes) { mutableFloatStateOf(state.goalMinutes.toFloat()) }
            var thresholdDraft by remember(state.thresholdLux) { mutableFloatStateOf(state.thresholdLux.toFloat()) }
            val lightColors = lightColorScheme(
                primary = SunAccent,
                onPrimary = Color.White,
                primaryContainer = Color(0xFFFFF0C4),
                secondary = Ink,
                secondaryContainer = Color(0xFFFFF0C4),
                onSecondaryContainer = Ink,
                tertiary = Leaf,
                background = CanvasColor,
                surface = Color.White,
                onBackground = Ink,
                onSurface = Ink
            )
            fun saveSettingAndPublish(next: SunState) {
                state = next
                SunlightSyncRouter.publish(this@MainActivity, next, StateSource.MOBILE)
            }
            fun doSync() {
                SunlightSyncRouter.syncNow(this@MainActivity, SunlightStore.read(this@MainActivity), StateSource.MOBILE) { _, message ->
                    lastSyncAt = CloudSyncClient.lastSuccessfulSyncAt(this@MainActivity)
                    state = SunlightStore.read(this@MainActivity)
                    android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            fun doRefreshWeather() {
                state = SunlightStore.read(this@MainActivity)
                pendingWeatherResult = { }
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) refreshWeather { msg -> android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show() }
                else locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            MaterialTheme(colorScheme = lightColors) {
                Box(Modifier.fillMaxSize().background(CanvasColor)) {
                Scaffold(
                    containerColor = CanvasColor,
                    bottomBar = {
                        if (page != 2) {
                        NavigationBar(containerColor = Color.White) {
                            NavigationBarItem(selected = page == 0, onClick = { page = 0 }, icon = { Icon(Icons.Rounded.WbSunny, contentDescription = null) }, label = { Text("概览") })
                            NavigationBarItem(selected = page == 1, onClick = { page = 1 }, icon = { Icon(Icons.Rounded.Settings, contentDescription = null) }, label = { Text("设置") })
                        }
                        }
                    }
                ) { innerPadding ->
                    Surface(Modifier.fillMaxSize().padding(innerPadding), color = CanvasColor) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (page == 2) {
                                    IconButton(onClick = { page = prevPage }) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Ink) }
                                    Text("关于今日日光", style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                                } else {
                                    Column(Modifier.weight(1f)) {
                                        Text(if (page == 0) "今日日光" else "设置", style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                                        if (page == 0) Text(java.time.LocalDate.now().toString(), style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                    }
                                    if (page == 0) {
                                        IconButton(onClick = { doSync() }) { Icon(Icons.Rounded.Sync, contentDescription = "同步", tint = Ink) }
                                    }
                                }
                            }

                            if (page == 0) {
                                val effectiveMin = state.effectiveDaylightSeconds / 60
                                val brightMin = state.brightSeconds / 60
                                val effectivePercent = EffectiveDaylight.effectiveDaylightPercent(state.effectiveDaylightSeconds, state.goalMinutes)
                                val progress = (state.effectiveDaylightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val reached = state.effectiveDaylightSeconds >= state.goalMinutes * 60L
                                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(196.dp), contentAlignment = Alignment.Center) {
                                        Canvas(Modifier.fillMaxSize()) {
                                            val stroke = 18.dp.toPx()
                                            val inset = stroke / 2
                                            drawArc(Track, -90f, 360f, false,
                                                topLeft = Offset(inset, inset),
                                                size = Size(size.width - stroke, size.height - stroke),
                                                style = Stroke(stroke, cap = StrokeCap.Round))
                                            if (progress > 0f) drawArc(if (reached) Leaf else SunAccent, -90f, 360f * progress, false,
                                                topLeft = Offset(inset, inset),
                                                size = Size(size.width - stroke, size.height - stroke),
                                                style = Stroke(stroke, cap = StrokeCap.Round))
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = SunAccent, modifier = Modifier.size(20.dp))
                                            Row(verticalAlignment = Alignment.Bottom) {
                                                Text("$effectiveMin", style = MaterialTheme.typography.headlineLarge, color = Ink, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
                                                Text(" 分钟", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 6.dp))
                                            }
                                            Text("目标 ${state.goalMinutes} 分钟 · ${state.modeLabel}", style = MaterialTheme.typography.bodySmall, fontSize = 12.sp, color = Muted)
                                            Text(if (effectivePercent >= 100) "今日目标进度 100%" else "今日目标进度 $effectivePercent%", style = MaterialTheme.typography.labelSmall, fontSize = 11.sp, color = if (reached) Leaf else Muted)
                                        }
                                    }
                                }
                                Surface(shape = CircleShape, color = Color.White, modifier = Modifier.fillMaxWidth().clickable { showSheet = true }) {
                                    Text(
                                        "当前 ${state.latestLux.toInt()} lx · 实时测光 ›",
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                                        style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                        color = Ink,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Text("≥1000 lux 强光 $brightMin 分钟 · 250–999 lux 部分计 0.5（待标定）", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 11.sp, lineHeight = 14.sp)
                                val durationRatio = state.effectiveDaylightSeconds.toFloat() / (state.goalMinutes.coerceAtLeast(1) * 60f)
                                val weatherIsFreshNow = ForecastUvPolicy.isWeatherFresh(state.weatherAt, System.currentTimeMillis())
                                val currentUvi = if (weatherIsFreshNow) state.uvi else null
                                val uvText = currentUvi?.let { String.format(Locale.US, "%.1f", it) } ?: "—"
                                val riseMin = parseDayMinutes(state.sunrise) ?: (6 * 60)
                                val setMin = parseDayMinutes(state.sunset) ?: (18 * 60)
                                val nowLocal = java.time.LocalTime.now()
                                val nowMin = nowLocal.hour * 60 + nowLocal.minute
                                val adviceTitle: String
                                val adviceColor: Color
                                val adviceBody: String
                                when {
                                    nowMin < riseMin -> {
                                        adviceTitle = "等待日出"; adviceColor = Ink
                                        adviceBody = "太阳尚未升起，预计 ${state.sunrise ?: "06:00"} 日出。"
                                    }
                                    nowMin >= setMin -> {
                                        if (durationRatio >= 1f) {
                                            adviceTitle = "今日日光已达标"; adviceColor = Leaf
                                            adviceBody = "今天已获取充足户外光线，晚上好好休息吧。"
                                        } else {
                                            adviceTitle = "今日日光已结束"; adviceColor = Muted
                                            adviceBody = "太阳已落山，明天白天记得多去户外走走。"
                                        }
                                    }
                                    durationRatio >= 2f -> {
                                        adviceTitle = "别晒过头"; adviceColor = WarnOrange
                                        adviceBody = "今日有效日光已远超目标，继续户外请注意遮阳防晒。"
                                    }
                                    (currentUvi ?: 0.0) >= 6.0 -> {
                                        adviceTitle = "预报UV偏高"; adviceColor = WarnRed
                                        adviceBody = "预报值 $uvText，出家门请做好防晒，避免正午暴晒。"
                                    }
                                    durationRatio >= 1f -> {
                                        adviceTitle = "今日目标已达成"; adviceColor = Leaf
                                        adviceBody = "有效日光分钟已达目标，后续外出按需防晒即可。"
                                    }
                                    else -> {
                                        adviceTitle = "适合户外采光"; adviceColor = Ink
                                        adviceBody = when {
                                            currentUvi == null -> if (!weatherIsFreshNow && state.weatherAt > 0L) "天气预报已过期（超过6小时），刷新后查看预报UV；今天适合户外活动，记得按需补充水分。" else "今天适合户外活动，记得按需补充水分。"
                                            currentUvi < 3.0 -> "预报UV较低，适合户外活动。"
                                            currentUvi < 6.0 -> "预报UV中等，长时间户外建议适当遮阳。"
                                            else -> "预报UV偏高，外出请做好防晒。"
                                        }
                                    }
                                }
                                val weatherUpdatedLabel = if (state.weatherAt > 0) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.weatherAt)) else null
                                val weatherAgeMinutes = if (state.weatherAt > 0) ((System.currentTimeMillis() - state.weatherAt) / 60000L).toInt() else -1
                                val weatherFreshText = when {
                                    state.weatherAt <= 0 -> "暂无天气数据"
                                    weatherAgeMinutes < 0 -> "暂无天气数据"
                                    weatherAgeMinutes < 60 -> "刚刚更新"
                                    weatherAgeMinutes >= 360 -> "数据已超过6小时，请刷新"
                                    else -> "${weatherAgeMinutes / 60}小时前更新"
                                }
                                val weatherIsStale = weatherFreshText.contains("超过")
                                SunCard("日照建议", action = {
                                    IconButton(onClick = { doRefreshWeather() }) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = Ink) }
                                }) {
                                    Text(adviceTitle, style = MaterialTheme.typography.titleMedium, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = adviceColor)
                                    Text(adviceBody, style = MaterialTheme.typography.bodyMedium, color = Ink, lineHeight = 20.sp)
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Track))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("预报UV", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 11.sp)
                                            Text(uvText, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("日出", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 11.sp)
                                            Text(state.sunrise ?: "—", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("日落", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 11.sp)
                                            Text(state.sunset ?: "—", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            if (weatherUpdatedLabel != null) "预报快照 $weatherUpdatedLabel · Open-Meteo 当前值（插值到现在）· 自动每6小时 · $weatherFreshText" else "暂无天气数据",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (weatherIsStale) WarnOrange else Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                                SunCard("采样记录", action = {
                                    Text(if (state.samplingLogs.isEmpty()) "暂无" else "${state.samplingLogs.size} 条", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                }) {
                                    if (state.samplingLogs.isEmpty()) {
                                        Text("暂无记录，等待手表采样同步后自动出现。", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                                    } else {
                                        state.samplingLogs.take(10).forEachIndexed { idx, entry ->
                                            val timeLabel = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.timestamp))
                                            val screenLabel = if (entry.interactive) "亮屏" else "息屏"
                                            val lux = entry.lux
                                            val sourceLabel = if (entry.source == "远程") "手机触发" else entry.source
                                            val statusLabel = when {
                                                lux != null && lux < 250f -> "${lux.toInt()} lx · 过暗"
                                                lux != null -> "${lux.toInt()} lx" + if (lux >= state.thresholdLux) " · 达标" else " · 未达标"
                                                entry.timedOut -> "超时·${entry.failReason.ifBlank { "传感器无回调" }}"
                                                !entry.sensorAvailable -> "无传感器"
                                                else -> entry.failReason.ifBlank { "无读数" }
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(timeLabel, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                    Text("$sourceLabel · $screenLabel", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                                }
                                                Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = if (statusLabel.contains("达标") && !statusLabel.contains("未达标")) Leaf else Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            if (idx < minOf(9, state.samplingLogs.size - 1)) Box(Modifier.fillMaxWidth().height(1.dp).background(Track))
                                        }
                                    }
                                }
                                SunCard("日照趋势", action = {
                                    Box(Modifier.width(168.dp)) { CompactSegmented(listOf(7 to "7天", 30 to "30天"), range) { range = it } }
                                }) {
                                    SunTrend(range, SunlightStore.history(this@MainActivity, range), state.goalMinutes.toFloat())
                                }
                                Spacer(Modifier.height(12.dp))
                            } else if (page == 1) {
                                SectionLabel("日照目标")
                                SunCard("模式与目标") {
                                    Text("目标模式（产品预设，可切换）", style = MaterialTheme.typography.titleMedium, color = Ink, fontSize = 15.sp)
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Track),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        DaylightMode.values().forEach { mode ->
                                            val isSelected = state.mode == mode
                                            Box(
                                                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (isSelected) Color.White else Color.Transparent)
                                                    .clickable {
                                                        val next = SunlightStore.update(this@MainActivity) { it.copy(daylightMode = mode.stored, goalMinutes = DaylightMode.preset(mode)) }
                                                        saveSettingAndPublish(next)
                                                    }.padding(horizontal = 8.dp, vertical = 12.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(mode.label, style = MaterialTheme.typography.labelLarge, color = if (isSelected) Ink else Muted, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp, textAlign = TextAlign.Center)
                                                    Text("${mode.presetGoalMinutes} 分钟", style = MaterialTheme.typography.labelSmall, color = if (isSelected) Muted else Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
                                                }
                                            }
                                        }
                                    }
                                    Text("成人默认45分钟、儿童默认100分钟是产品预设（非科学阈值）；切换模式会把目标设为该预设，之后可自由用滑杆覆盖（模式保持，数值为自定义）。当前：${state.modeLabel} · ${state.goalMinutes} 分钟", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("每日目标（可自定义覆盖）", style = MaterialTheme.typography.titleMedium, color = Ink, fontSize = 15.sp)
                                        Text("${goalDraft.toInt()} 分钟", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    }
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
                                        colors = SliderDefaults.colors(thumbColor = SunAccent, activeTrackColor = SunAccent, inactiveTrackColor = Track)
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("达标阈值", style = MaterialTheme.typography.titleMedium, color = Ink, fontSize = 15.sp)
                                        Text("${thresholdDraft.toInt()} lx", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    }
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
                                        colors = SliderDefaults.colors(thumbColor = SunAccent, activeTrackColor = SunAccent, inactiveTrackColor = Track)
                                    )
                                }
                                SectionLabel("防晒提醒")
                                SunCard("防晒提醒") {
                                    Row(Modifier.fillMaxWidth().heightIn(56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("预报UV防晒提醒", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp)
                                            Text("预报UV偏高时每天最多提醒一次（预报口吻）", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        }
                                        Switch(
                                            checked = state.uvReminderEnabled,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(uvReminderEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = SunAccent, uncheckedThumbColor = Color.White, uncheckedTrackColor = Track)
                                        )
                                    }
                                }
                                SectionLabel("采样策略")
                                SunCard("采样策略") {
                                    Text("采样间隔", style = MaterialTheme.typography.titleSmall, color = Ink)
                                    CompactSegmented(listOf(15 to "15 分", 5 to "5 分", 3 to "3 分"), state.samplingIntervalMinutes) { interval ->
                                        saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = interval, screenOffWakeEnabled = interval != 15 && it.screenOffWakeEnabled) })
                                    }
                                    Row(Modifier.fillMaxWidth().heightIn(56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("息屏尝试测量", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp)
                                            Text("高频采样时息屏短时读取", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        }
                                        Switch(
                                            checked = state.screenOffWakeEnabled && state.samplingIntervalMinutes != 15,
                                            enabled = state.samplingIntervalMinutes != 15,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(screenOffWakeEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = SunAccent, uncheckedThumbColor = Color.White, uncheckedTrackColor = Track)
                                        )
                                    }
                                }
                                SectionLabel("高级设置")
                                SunCard(if (expandedAdvanced) "备用云端同步（无 GMS）" else "高级设置：云端同步", action = {
                                    TextButton(onClick = { expandedAdvanced = !expandedAdvanced }) { Text(if (expandedAdvanced) "收起" else "展开") }
                                }) {
                                    if (expandedAdvanced) {
                                        OutlinedTextField(value = cloudUrl, onValueChange = { cloudUrl = it }, label = { Text("云端服务 HTTPS 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                                        OutlinedTextField(value = cloudToken, onValueChange = { cloudToken = it }, label = { Text("云端访问口令") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                                        Button(onClick = {
                                            try {
                                                CloudSyncClient.configure(this@MainActivity, cloudUrl, cloudToken)
                                                cloudToken = ""
                                                cloudMessage = "已保存"
                                            } catch (e: Exception) { cloudMessage = e.message ?: "配置无效" }
                                        }, colors = ButtonDefaults.buttonColors(containerColor = SunAccent)) { Text("保存云配置") }
                                        Text(cloudMessage, style = MaterialTheme.typography.bodySmall, color = Muted)
                                    }
                                }
                                SectionLabel("关于")
                                Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth().clickable { openAbout() }) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Rounded.Info, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("关于今日日光", style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                                            Text("口径、来源与免责", style = MaterialTheme.typography.labelSmall, fontSize = 12.sp, color = Muted)
                                        }
                                        Text("›", style = MaterialTheme.typography.titleLarge, color = Muted, fontSize = 20.sp)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            } else {
                                AboutContent()
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
                if (showSheet) {
                    ModalBottomSheet(onDismissRequest = { showSheet = false }, sheetState = sheetState) {
                        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("实时测光", style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.Bold)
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
                                        phone.lux == null -> "本机无有效读数"
                                        else -> "${phone.lux.toInt()} lx"
                                    }
                                    watchSampleResult = remote.await()
                                    isMeasuring = false
                                }
                            }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = SunAccent)) { Text(if (isMeasuring) "检测中…" else "立即检测") }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = CanvasColor) {
                                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("手表实时", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        Text(watchSampleResult.ifBlank { "待检测" }, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                    }
                                }
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = CanvasColor) {
                                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("手机对照", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        Text(phoneLuxResult.ifBlank { "待检测" }, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                    }
                                }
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
            return "无 GMS，手表测光（手机触发）不可用；手机读数仍保留"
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
                    "手表已测得 ${sample.latestLux.toInt()} lx"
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

        /** Single daily forecast-UV trigger (mobile-owned; watch does not trigger). 预报UV wording, 6h-expiry suppression. */
        fun maybeNotifyUv(context: android.content.Context, state: SunState) {
            val nowMillis = System.currentTimeMillis()
            val rise = parseDayMinutes(state.sunrise)
            val set = parseDayMinutes(state.sunset)
            val nowLocal = java.time.LocalTime.now()
            val nowMin = nowLocal.hour * 60 + nowLocal.minute
            if (!ForecastUvPolicy.shouldTrigger(state.uvi, state.uvReminderEnabled, state.weatherAt, nowMillis, nowMin, rise, set)) return
            val uvi = state.uvi ?: return
            val prefs = context.getSharedPreferences("sunlight_state", android.content.Context.MODE_PRIVATE)
            val today = java.time.LocalDate.now().toString()
            if (prefs.getString("notified_forecast_uv_day", null) == today) return
            val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("sunlight_uv", "预报UV防晒提醒", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val title = ForecastUvPolicy.forecastTitle(uvi, state.weatherAt)
            nm.notify(21, androidx.core.app.NotificationCompat.Builder(context, "sunlight_uv")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText("预报（非实测UV）：出门建议涂防晒、戴帽或墨镜")
                .setAutoCancel(true)
                .build())
            prefs.edit().putString("notified_forecast_uv_day", today).apply()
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
    uvi == null -> UvLevel("暂无预报UV数据，点击刷新天气获取", Color(0xFFF0EEE9), Color(0xFF6F655B))
    uvi < 3.0 -> UvLevel("预报UV较低 · 适合户外活动", Color(0xFFE3F2E6), Color(0xFF2E7D4F))
    uvi < 6.0 -> UvLevel("预报UV中等 · 长时间户外建议适当遮阳", Color(0xFFFEF3C7), Color(0xFF92400E))
    uvi < 8.0 -> UvLevel("预报UV偏高 · 出门建议涂防晒、戴帽或墨镜", Color(0xFFFFE3C2), Color(0xFF9A3412))
    else -> UvLevel("预报UV很高 · 出门务必防晒，尽量避开正午暴晒", Color(0xFFFFDADA), Color(0xFF991B1B))
}

@Composable
private fun AboutContent() {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(20.dp)).background(CanvasColor)) {
                Canvas(Modifier.fillMaxSize()) {
                    val sunCx = size.width * 0.5f
                    val sunCy = size.height * 0.38f
                    val sunR = 22.dp.toPx()
                    val grassY = size.height * 0.78f
                    for (i in 0 until 8) {
                        val a = (i * 45).toDouble() * kotlin.math.PI / 180.0
                        val x1 = sunCx + (sunR + 6.dp.toPx()) * kotlin.math.cos(a).toFloat()
                        val y1 = sunCy + (sunR + 6.dp.toPx()) * kotlin.math.sin(a).toFloat()
                        val x2 = sunCx + (sunR + 16.dp.toPx()) * kotlin.math.cos(a).toFloat()
                        val y2 = sunCy + (sunR + 16.dp.toPx()) * kotlin.math.sin(a).toFloat()
                        drawLine(SunAccent, Offset(x1, y1), Offset(x2, y2), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                    }
                    drawCircle(SunAccent, radius = sunR, center = Offset(sunCx, sunCy))
                    drawRoundRect(Track, topLeft = Offset(0f, grassY), size = Size(size.width, size.height - grassY), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                }
            }
            AboutSection("为什么关注每日日光", "自然光帮助调节昼夜节律、情绪与精力，规律的白天光线有助于作息更稳定。", listOf("规律接触白天光线，作息更稳定", "提升白天精神状态", "为户外活动提供时段参考"))
            AboutSection("这款应用实际测到什么", "手表只测到三样：腕部环境光照度（近似可见光 lux）、时间、位置算出的日出日落。紫外线、皮肤剂量、眼部照度都不在手表传感器里。天气里的紫外线指数是 Open-Meteo 的 current=uv_index：模型把逐小时预报插值到当前时刻，每次拉取都是一张新快照，数值会随时间漂移，所以每次手动刷新看到的值都会变；自动每6小时刷新一次。不是手腕测到的。", listOf("测到的：腕部照度分档累积（实测）", "预报的：UVI、日出日落（天气预报背景）", "不进累积：预报UV永远不参与有效分钟计算"))
            AboutSection("有效日光分钟的公式", "有效分钟 = 每次采样按照度分档加权、且不超过采样间隔的累积：小于250 lux记0，250–999 lux记一半（0.5），≥1000 lux记全额。单次最多记一个采样间隔（且≤900秒）。≥1000 lux的分钟另存为强光分钟作为实测事实。", listOf("0.5是产品占位值（待Galaxy Watch 7字段标定），不是科学阈值", "250/1000是数量级对齐（昼夜节律/近视研究量级），不是已验证生物学分界", "同样照度下，预报UV不同得分相同（无UV乘数）"))
            AboutSection("双模式目标（产品预设，非科学阈值）", "成人模式默认45分钟（月夜节律，30–60区间），儿童模式默认100分钟（近视防控，80–120区间）。切换模式会把目标设为该预设，之后可用滑杆覆盖（模式保持，数值为自定义）。100%只表示有效分钟到达预设目标，不等于健康需要量。", listOf("成人默认45分钟 · 儿童默认100分钟", "切换即设预设，可再手动改", "经确认后我会继续把有效分钟换成主指标"))
            AboutSection("预报UV与防晒", "预报UV偏高可每天提醒一次（预报口吻，标注更新时间），天气超过6小时过期则不提醒。提醒不是实测值：云层会让实际UV远低于预报。每日提醒收敛为手机统一触发一次，手表不再重复触发。", listOf("满6小时自动降级：过期不报具体数字", "预报只用于防晒预期，不用于累积计算", "出门请涂防晒、戴帽、戴墨镜"))
            AboutSection("估算边界与注意事项", "有效分钟是点采样估算，仅供参考，非医学建议。", listOf("衣袖遮挡会偏低，室内近窗可能误记", "15分钟采样会漏掉短晒；单次最多记一个间隔", "系统省电/Doze可能延迟采样", "来源：CIE 209（UVI定义）、Brown et al. 2022、Open-Meteo文档"))
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String, bullets: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Ink)
        Text(body, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp, color = Ink)
        bullets.forEach { Text("· $it", style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp, color = Ink) }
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
                        color = if (value >= goal) Leaf else SunAccent,
                        topLeft = Offset(index * (barWidth + gap), size.height - height),
                        size = androidx.compose.ui.geometry.Size(barWidth, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Fill
                    )
                }
            }
            val y = size.height - (goal / maxValue * plotHeight)
            drawLine(Color(0xFFD1D5DB), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
            drawLine(Track, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.dp.toPx())
        }
        val tickIndices = if (days <= 7) history.indices.toList() else listOf(0, days / 4, days / 2, days * 3 / 4, days - 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            tickIndices.distinct().forEach { index ->
                Text(history.getOrNull(index)?.first?.takeLast(5) ?: "", style = MaterialTheme.typography.labelSmall, fontSize = if (days > 7) 10.sp else 12.sp, color = Muted)
            }
        }
    }
}
