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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.channels.Channel
import com.suntime.wear.shared.*
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI
import java.net.URL
import java.time.LocalDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

private val CanvasColor = Color(0xFFF5F3EE)
private val Ink = Color(0xFF14181A)
private val Muted = Color(0xFF6B7280)
private val MorningGreen = Color(0xFF00A862)
private val SunAccent = MorningGreen
private val Track = Color(0xFFE6E9E2)
private val Leaf = MorningGreen
private val SubCard = Color(0xFFEFF2EC)
private val GreenTint = Color(0xFFE6F5EC)
private val WarnOrange = Color(0xFFFF6B35)
private val WarnRed = Color(0xFFE53935)

@Composable
private fun IconChip(icon: ImageVector, containerColor: Color, iconColor: Color = Color.White) {
    Surface(shape = CircleShape, color = containerColor, modifier = Modifier.size(44.dp).shadow(3.dp, CircleShape)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SunCard(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    icon: ImageVector? = null,
    chipColor: Color = SunAccent,
    containerColor: Color = Color.White,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.White, Color(0xFFF7FBF8)))).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (icon != null) IconChip(icon = icon, containerColor = GreenTint, iconColor = MorningGreen)
                Text(title, style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp))
}

private fun motionSpec(): androidx.compose.animation.core.TweenSpec<androidx.compose.ui.unit.Dp> = tween(durationMillis = 280, easing = FastOutSlowInEasing)

// Single height-animation source for all expand/collapse: 280ms FastOutSlowIn (<=300ms),
// expandVertically + fade. Parent cards must NOT also use animateContentSize.
private fun expandEnter() = expandVertically(animationSpec = tween(280, easing = FastOutSlowInEasing)) + fadeIn(animationSpec = tween(200, easing = FastOutSlowInEasing))
private fun expandExit() = shrinkVertically(animationSpec = tween(280, easing = FastOutSlowInEasing)) + fadeOut(animationSpec = tween(200, easing = FastOutSlowInEasing))

@Composable
private fun AppVersionText(): String {
    val ctx = LocalContext.current
    return remember {
        try {
            val pm = ctx.packageManager
            val info = if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, 0)
            "${info.versionName ?: "0.1.0"} · 构建 ${info.longVersionCode}"
        } catch (_: Exception) { "0.1.0" }
    }
}

@Composable
private fun InfoHint(title: String, body: () -> String) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = MorningGreen, modifier = Modifier.size(18.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (expanded) "收起" else "展开看看", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
        }
        // body() is only evaluated here, i.e. while expanded/animating; AnimatedVisibility
        // does not compose this content while collapsed. expandVertically clips by default,
        // keeping the text inside the rounded card during the height animation.
        AnimatedVisibility(
            visible = expanded,
            enter = expandEnter(),
            exit = expandExit()
        ) {
            Text(body(), style = MaterialTheme.typography.bodySmall, color = Ink, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp))
        }
    }
}

@Composable
private fun AdvancedCloudCard() {
    // Expand + cloud-field state lives with the card (not in MainActivity setContent),
    // so toggling only recomposes this card instead of the whole screen.
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var cloudUrl by remember { mutableStateOf(CloudSyncClient.configuredBaseUrl(context) ?: "") }
    var cloudToken by remember { mutableStateOf("") }
    var cloudMessage by remember { mutableStateOf(if (CloudSyncClient.isConfigured(context)) "存好了" else "") }
    SunCard(
        if (expanded) "备用云同步" else "高级设置：云端同步",
        icon = Icons.Outlined.Info,
        action = {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开") }
        }
    ) {
        // Fields initialise only while expanded/animating (AnimatedVisibility does not
        // compose collapsed content), instead of an abrupt mount on toggle.
        AnimatedVisibility(expanded, enter = expandEnter(), exit = expandExit()) {
            AdvancedCloudFields(
                cloudUrl = cloudUrl,
                cloudToken = cloudToken,
                cloudMessage = cloudMessage,
                onUrlChange = { cloudUrl = it },
                onTokenChange = { cloudToken = it },
                onSave = {
                    try {
                        CloudSyncClient.configure(context, cloudUrl, cloudToken)
                        cloudToken = ""
                        cloudMessage = "存好了"
                    } catch (e: Exception) {
                        cloudMessage = e.message ?: "配置不太对，看看地址和口令"
                    }
                }
            )
        }
    }
}

@Composable
private fun AdvancedCloudFields(
    cloudUrl: String,
    cloudToken: String,
    cloudMessage: String,
    onUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onSave: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(value = cloudUrl, onValueChange = onUrlChange, label = { Text("云端服务 HTTPS 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        OutlinedTextField(value = cloudToken, onValueChange = onTokenChange, label = { Text("云端访问口令") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        Button(onClick = onSave, colors = ButtonDefaults.buttonColors(containerColor = MorningGreen)) { Text("保存云配置") }
        Text(cloudMessage, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

@Composable
private fun CompactSegmented(options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Track).padding(4.dp)
    ) {
        val segW = maxWidth / options.size
        val selIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
        val indicatorX by animateDpAsState(targetValue = segW * selIndex, animationSpec = motionSpec(), label = "segIndicator")
        Box(
            Modifier.offset(x = indicatorX).fillMaxHeight().width(segW)
                .shadow(2.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(MorningGreen)
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            options.forEach { (value, label) ->
                val isSelected = selected == value
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).clickable { onSelect(value) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (isSelected) Color.White else Muted, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    private var pendingWeatherResult: ((String) -> Unit)? = null
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) refreshWeather { pendingWeatherResult?.invoke(it); pendingWeatherResult = null }
        else { pendingWeatherResult?.invoke("要定位权限才能拿到本地天气"); pendingWeatherResult = null }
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
            var isSyncing by remember { mutableStateOf(false) }
            var phoneLuxResult by remember { mutableStateOf("") }
            var watchSampleResult by remember { mutableStateOf("") }
            var weatherMessage by remember { mutableStateOf("") }
            var isWeatherRefreshing by remember { mutableStateOf(false) }
            val appVersion = AppVersionText()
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
            var goalDraft by remember(state.goalMinutes) { mutableFloatStateOf(state.goalMinutes.toFloat()) }
            var thresholdDraft by remember(state.thresholdLux) { mutableFloatStateOf(state.thresholdLux.toFloat()) }
            val lightColors = lightColorScheme(
                primary = SunAccent,
                onPrimary = Color.White,
                primaryContainer = GreenTint,
                secondary = Ink,
                secondaryContainer = GreenTint,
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
                if (isSyncing) return
                isSyncing = true
                scope.launch {
                    var pullOk = false
                    var pullHint = ""
                    try {
                        pullHint = requestWatchState(this@MainActivity)
                        pullOk = pullHint.contains("拉回来了") || pullHint.contains("已经一样了")
                    } catch (_: Exception) {
                        pullHint = "手表那边暂时没回音"
                    }
                    SunlightSyncRouter.syncNow(this@MainActivity, SunlightStore.read(this@MainActivity), StateSource.MOBILE) { _, message ->
                        lastSyncAt = CloudSyncClient.lastSuccessfulSyncAt(this@MainActivity)
                        state = SunlightStore.read(this@MainActivity)
                        isSyncing = false
                        val finalMessage = if (pullOk && (message.contains("开始同步") || message.contains("好了"))) {
                            "手表数据拉回来了，也把手机设置推出去了"
                        } else if (pullOk) {
                            message
                        } else {
                            message
                        }
                        android.widget.Toast.makeText(this@MainActivity, finalMessage, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            fun doRefreshWeather() {
                state = SunlightStore.read(this@MainActivity)
                pendingWeatherResult = { }
                isWeatherRefreshing = true
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) refreshWeather { msg -> isWeatherRefreshing = false; android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show() }
                else { isWeatherRefreshing = false; locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
            }
            MaterialTheme(colorScheme = lightColors) {
                Box(Modifier.fillMaxSize().background(CanvasColor)) {
                Scaffold(
                    containerColor = CanvasColor,
                    bottomBar = {
                        if (page != 2) {
                        Box(
                            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, CanvasColor)))
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Surface(shape = RoundedCornerShape(28.dp), color = Color.White, modifier = Modifier.fillMaxWidth(), shadowElevation = 6.dp) {
                                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                    listOf(
                                        Triple(Icons.Filled.WbSunny to Icons.Outlined.WbSunny, "概览", (page == 0) to { page = 0 }),
                                        Triple(Icons.Filled.Settings to Icons.Outlined.Settings, "设置", (page == 1) to { page = 1 })
                                    ).forEach { (iconPair, label, pair) ->
                                        val (selected, onClick) = pair
                                        val icon = if (selected) iconPair.first else iconPair.second
                                        Box(
                                            Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                                                .background(if (selected) GreenTint else Color.Transparent)
                                                .clickable { onClick() }.padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Icon(icon, contentDescription = null, tint = if (selected) MorningGreen else Muted, modifier = Modifier.size(22.dp))
                                                Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) MorningGreen else Muted, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                ) { innerPadding ->
                    Surface(Modifier.fillMaxSize().padding(innerPadding), color = CanvasColor) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (page == 2) {
                                    IconButton(onClick = { page = prevPage }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = MorningGreen) }
                                    Text("关于今日日光", style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                                } else {
                                    Column(Modifier.weight(1f)) {
                                        Text(if (page == 0) "今日日光" else "设置", style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (page == 0) Text(java.time.LocalDate.now().toString(), style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                    }
                                    if (page == 0) {
                                        Surface(shape = CircleShape, color = Color.White, modifier = Modifier.size(44.dp).clickable { doSync() }) {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Icon(Icons.Outlined.Sync, contentDescription = "同步", tint = MorningGreen, modifier = Modifier.size(22.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            if (page == 0) {
                                val effectiveMin = state.effectiveDaylightSeconds / 60
                                val brightMin = state.brightSeconds / 60
                                val effectivePercent = EffectiveDaylight.effectiveDaylightPercent(state.effectiveDaylightSeconds, state.goalMinutes)
                                val progress = (state.effectiveDaylightSeconds / 60f / state.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val reached = state.effectiveDaylightSeconds >= state.goalMinutes * 60L
                                val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(800, easing = FastOutSlowInEasing), label = "ring")
                                val heroUvi = if (ForecastUvPolicy.isWeatherFresh(state.weatherAt, System.currentTimeMillis())) state.uvi else null
                                val heroStatus: String = when {
                                    reached && (heroUvi ?: 0.0) >= 6.0 -> "目标达成啦，继续晒记得防晒"
                                    reached && (heroUvi ?: 0.0) >= 3.0 -> "目标达成啦，想晒就撑个遮阳"
                                    reached -> "目标达成啦，放心歇一会儿"
                                    state.latestLux < 250f -> "现在光线很弱，先不计时"
                                    state.latestLux >= 1000f -> "光线够亮，正在帮你攒分钟"
                                    else -> "光线还行，慢慢攒着"
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(28.dp)),
                                    shape = RoundedCornerShape(28.dp),
                                    colors = CardDefaults.cardColors(containerColor = Color.White),
                                    elevation = CardDefaults.cardElevation(0.dp)
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6F5EC)))).padding(20.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Surface(shape = CircleShape, color = MorningGreen, modifier = Modifier.size(48.dp).shadow(4.dp, CircleShape)) { Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF2ECC8A), MorningGreen))), contentAlignment = Alignment.Center) { Icon(Icons.Filled.WbSunny, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp)) } }
                                            Text("今日有效日光", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                            Surface(shape = CircleShape, color = GreenTint) {
                                                Text(state.modeLabel, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = MorningGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Box(Modifier.fillMaxWidth().height(224.dp), contentAlignment = Alignment.Center) {
                                            Canvas(Modifier.fillMaxSize()) {
                                                // soft halo blobs (same hue, breathing background)
                                                drawCircle(Color(0x1A00A862), radius = size.minDimension * 0.95f, center = Offset(size.width * 0.93f, size.height * 0.16f))
                                                drawCircle(Color(0x2600A862), radius = size.minDimension * 0.58f, center = Offset(size.width * 0.88f, size.height * 0.20f))
                                                drawCircle(Color(0x1400A862), radius = 100f, center = Offset(size.width * 0.06f, size.height * 0.90f))
                                                // sun trajectory: dashed upper arc across the card, sunrise to sunset
                                                val sunInset = 4.dp.toPx()
                                                drawArc(
                                                    Color(0xFF9ED8BC), 180f, 180f, false,
                                                    topLeft = Offset(sunInset, sunInset),
                                                    size = Size(size.width - sunInset * 2, size.height - sunInset * 2),
                                                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                                                )
                                                // horizon ticks at both ends of the sun path
                                                drawCircle(Color(0xFF9ED8BC), radius = 4.dp.toPx(), center = Offset(sunInset + 2.5.dp.toPx(), size.height / 2))
                                                drawCircle(Color(0xFF9ED8BC), radius = 4.dp.toPx(), center = Offset(size.width - sunInset - 2.5.dp.toPx(), size.height / 2))
                                            }
                                            Box(Modifier.size(192.dp), contentAlignment = Alignment.Center) {
                                                Canvas(Modifier.fillMaxSize()) {
                                                    val c = center
                                                    val r = size.minDimension / 2f
                                                    // soft sun disc behind the number
                                                    drawCircle(Color(0xFFE6F5EC), radius = r - 2.dp.toPx(), center = c)
                                                    drawCircle(Color.White.copy(alpha = 0.55f), radius = r - 18.dp.toPx(), center = c)
                                                    // outer glow + thin track + progress: layered, not one thick donut
                                                    val glowStroke = 16.dp.toPx()
                                                    val trackStroke = 10.dp.toPx()
                                                    val glowInset = glowStroke / 2 + 2.dp.toPx()
                                                    val trackInset = 14.dp.toPx() + trackStroke / 2
                                                    drawArc(Color(0x2400A862), -90f, 360f, false,
                                                        topLeft = Offset(glowInset, glowInset),
                                                        size = Size(size.width - glowInset * 2, size.height - glowInset * 2),
                                                        style = Stroke(glowStroke, cap = StrokeCap.Round))
                                                    drawArc(Color(0xFFE0EFE6), -90f, 360f, false,
                                                        topLeft = Offset(trackInset, trackInset),
                                                        size = Size(size.width - trackInset * 2, size.height - trackInset * 2),
                                                        style = Stroke(trackStroke, cap = StrokeCap.Round))
                                                    if (animatedProgress > 0f) drawArc(MorningGreen, -90f, 360f * animatedProgress, false,
                                                        topLeft = Offset(trackInset, trackInset),
                                                        size = Size(size.width - trackInset * 2, size.height - trackInset * 2),
                                                        style = Stroke(trackStroke, cap = StrokeCap.Round))
                                                    // tick marks around the disc
                                                    val tickR1 = r - 26.dp.toPx()
                                                    val tickR2 = r - 20.dp.toPx()
                                                    for (i in 0 until 12) {
                                                        val a = i * 30.0 * PI / 180.0
                                                        drawLine(
                                                            Color(0x9900A862),
                                                            Offset(c.x + (tickR1 * cos(a)).toFloat(), c.y + (tickR1 * sin(a)).toFloat()),
                                                            Offset(c.x + (tickR2 * cos(a)).toFloat(), c.y + (tickR2 * sin(a)).toFloat()),
                                                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                                                        )
                                                    }
                                                    // sun dot at the progress head
                                                    if (animatedProgress > 0f) {
                                                        val ang = (-90.0 + 360.0 * animatedProgress) * PI / 180.0
                                                        val rr = (size.minDimension / 2f - trackInset)
                                                        val dot = Offset(c.x + (rr * cos(ang)).toFloat(), c.y + (rr * sin(ang)).toFloat())
                                                        drawCircle(Color(0x3300A862), radius = 15.dp.toPx(), center = dot)
                                                        drawCircle(MorningGreen, radius = 8.dp.toPx(), center = dot)
                                                        drawCircle(Color.White, radius = 3.dp.toPx(), center = dot)
                                                    }
                                                }
                                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Row(verticalAlignment = Alignment.Bottom) {
                                                        Text("$effectiveMin", style = MaterialTheme.typography.headlineLarge, color = Ink, fontSize = 56.sp, fontWeight = FontWeight.ExtraBold)
                                                        Text(" 分钟", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 9.dp))
                                                    }
                                                    Text("目标 ${state.goalMinutes} 分钟", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, color = Ink, fontWeight = FontWeight.SemiBold)
                                                    Surface(shape = RoundedCornerShape(12.dp), color = GreenTint) {
                                                        Text(if (effectivePercent >= 100) "已完成 100%" else "已完成 $effectivePercent%", modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MorningGreen)
                                                    }
                                                }
                                            }
                                        }
                                        Text(heroStatus, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Button(
                                            onClick = { showSheet = true },
                                            modifier = Modifier.fillMaxWidth().height(52.dp),
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MorningGreen)
                                        ) { Text("立即测一次", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                                        InfoHint("怎么算的？") { "每次采样按照度分档加权累积：光线很弱不计，中间档记一半（未校准占位，待真机标定），亮光记全额。单次最多记一个采样间隔，且不乘预报，不会虚高。今天强光 $brightMin 分钟。" }
                                    }
                                }
                                val vitaminDPercent = VitaminDEstimate.estimatedVitaminDPercent(state.effectiveMinutes, state.goalMinutes, heroUvi)
                                val vitaminDIu = VitaminDEstimate.estimatedIu(state.effectiveMinutes, state.goalMinutes, heroUvi)
                                val vitaminDFill = VitaminDEstimate.jarFillFraction(vitaminDPercent)
                                val vitaminDRatio = state.effectiveDaylightSeconds.toFloat() / (state.goalMinutes.coerceAtLeast(1) * 60f)
                                val vitaminDTitle = VitaminDEstimate.titleFor(vitaminDPercent, vitaminDRatio)
                                SunCard("维D估算", icon = Icons.Outlined.WbSunny, action = {
                                    Surface(shape = RoundedCornerShape(12.dp), color = GreenTint) {
                                        Text("参考估算", modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall, color = MorningGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }) {
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("$vitaminDPercent%", style = MaterialTheme.typography.headlineLarge, color = Ink, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold)
                                        Text(vitaminDTitle, style = MaterialTheme.typography.titleMedium, color = MorningGreen, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
                                        Spacer(Modifier.weight(1f))
                                        Text("≈$vitaminDIu IU 维D估算（估）", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Track)) {
                                        Box(Modifier.fillMaxWidth(vitaminDFill).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MorningGreen))
                                    }
                                    Text(when { vitaminDPercent >= 200 -> "估着晒得有点多了，歇会儿吧" ; vitaminDPercent >= 100 -> "今天这点太阳，估着够晒了" ; else -> "还差一点，出去待会儿" }, style = MaterialTheme.typography.bodyMedium, color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                                    Text("已晒 ${state.effectiveMinutes} 分钟 · IU 只是 600 这个日参考值的换算，不是血检", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
                                }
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
                                        adviceBody = when {
                                            (currentUvi ?: 0.0) >= 6.0 -> "已达目标，预报UV偏高，后续外出记得防晒。"
                                            (currentUvi ?: 0.0) >= 3.0 -> "已达目标，预报UV中等，后续外出适当遮阳就好。"
                                            currentUvi == null -> "已达目标，UV预报还没拉到，外出按体感来。"
                                            else -> "已达目标，预报UV较低，后续想晒就放心去。"
                                        }
                                    }
                                    else -> {
                                        adviceTitle = "适合户外采光"; adviceColor = Ink
                                        adviceBody = when {
                                            currentUvi == null -> if (!weatherIsFreshNow && state.weatherAt > 0L) "天气预报有点旧了，刷新一下再看；今天适合户外活动，记得按需补充水分。" else "今天适合户外活动，记得按需补充水分。"
                                            currentUvi < 3.0 -> "预报UV较低，适合户外活动。"
                                            currentUvi < 6.0 -> "预报UV中等，长时间户外建议适当遮阳。"
                                            else -> "预报UV偏高，外出请做好防晒。"
                                        }
                                    }
                                }
                                val weatherUpdatedLabel = if (state.weatherAt > 0) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(state.weatherAt)) else null
                                val weatherAgeMinutes = if (state.weatherAt > 0) ((System.currentTimeMillis() - state.weatherAt) / 60000L).toInt() else -1
                                val weatherFreshText = when {
                                    state.weatherAt <= 0 -> "天气还没拉到"
                                    weatherAgeMinutes < 0 -> "天气还没拉到"
                                    weatherAgeMinutes < 60 -> "刚刚更新"
                                    weatherAgeMinutes >= 360 -> "预报有点旧了，刷新一下吧"
                                    else -> "${weatherAgeMinutes / 60}小时前更新"
                                }
                                val weatherIsStale = weatherAgeMinutes >= 360
                                SunCard("今日建议", icon = Icons.Outlined.WbSunny, action = {
                                    Surface(shape = RoundedCornerShape(12.dp), color = GreenTint) {
                                        Text(
                                            if (weatherUpdatedLabel != null) "预报 · $weatherFreshText" else "预报 · 还没拉到",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (weatherIsStale) WarnOrange else Muted,
                                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    IconButton(onClick = { doRefreshWeather() }) {
                                        if (isWeatherRefreshing) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MorningGreen)
                                        else Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = MorningGreen)
                                    }
                                }) {
                                    Text(adviceTitle, style = MaterialTheme.typography.titleMedium, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = adviceColor)
                                    Text(adviceBody, style = MaterialTheme.typography.bodyMedium, color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(uvText, style = MaterialTheme.typography.headlineLarge, color = Ink, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold)
                                        Text("预报", style = MaterialTheme.typography.titleSmall, color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
                                        Spacer(Modifier.weight(1f))
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("日出 ${state.sunrise ?: "—"}", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                            Text("日落 ${state.sunset ?: "—"}", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Text(when { (currentUvi ?: 0.0) >= 6.0 -> "天气预报，不是手腕实测，UV偏高时记得防晒。" ; (currentUvi ?: 0.0) >= 3.0 -> "天气预报，不是手腕实测，UV中等时适当遮阳。" ; else -> "天气预报，不是手腕实测，UV低时放心户外采光。" }, style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                                SunCard("采样记录", icon = Icons.Outlined.QueryStats, action = {
                                    Surface(shape = RoundedCornerShape(12.dp), color = GreenTint) {
                                        Text(if (state.samplingLogs.isEmpty()) "还没记录" else "${state.samplingLogs.size} 条", modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }) {
                                    if (state.samplingLogs.isEmpty()) {
                                        Text("还没记录，手表测完会自动同步过来。", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                                    } else {
                                        state.samplingLogs.take(10).forEachIndexed { idx, entry ->
                                            val timeLabel = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.timestamp))
                                            val screenLabel = if (entry.interactive) "亮屏" else "息屏"
                                            val lux = entry.lux
                                            val sourceLabel = (if (entry.source == "远程") "手机触发" else entry.source) + if (entry.wakeRetried) "·唤醒重测" else ""
                                            val statusLabel = when {
                                                lux != null && lux < 250f -> "光线很弱 ${lux.toInt()} lx"
                                                lux != null -> "${lux.toInt()} lx" + if (lux >= state.thresholdLux) "，亮度够了" else "，亮度还差一点"
                                                entry.timedOut -> "没读到，${entry.failReason.ifBlank { "传感器没回音" }}"
                                                !entry.sensorAvailable -> "没有光线传感器"
                                                else -> "没读到读数"
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(timeLabel, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                    Text("$sourceLabel · $screenLabel", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                                }
                                                val dotColor = when {
                                                    statusLabel.contains("亮度够了") -> Leaf
                                                    statusLabel.contains("光线很弱") -> SunAccent
                                                    statusLabel.contains("没读到") || statusLabel.contains("没有") -> Color(0xFF9AA3AD)
                                                    else -> Ink
                                                }
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                                                    Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                            if (idx < minOf(9, state.samplingLogs.size - 1)) Spacer(Modifier.height(6.dp))
                                        }
                                    }
                                }
                                SunCard("日照趋势", icon = Icons.AutoMirrored.Outlined.ShowChart, action = {
                                    Box(Modifier.width(168.dp)) { CompactSegmented(listOf(7 to "7天", 30 to "30天"), range) { range = it } }
                                }) {
                                    SunTrend(range, SunlightStore.history(this@MainActivity, range), state.goalMinutes.toFloat())
                                }
                                Spacer(Modifier.height(12.dp))
                            } else if (page == 1) {
                                SectionLabel("日照目标")
                                SunCard("模式与目标", icon = Icons.Outlined.WbSunny) {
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
                                                    Text("${mode.presetGoalMinutes} 分钟", style = MaterialTheme.typography.labelSmall, color = if (isSelected) Muted else Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        if (state.mode == DaylightMode.ADULT) "昼夜节律：晨间和白天稳定的光照帮助校准生物钟、白天更清醒。45 分钟是产品预设（非医学标准）。"
                                        else "近视防控：白天户外充足光照、减少长时间连轴近距离用眼有帮助，不只限于儿童，长期近距离用眼的成人同样适用。指南常见目标约每天 2 小时户外；本产品 100 分钟只是更易达成的预设（非医学标准）。",
                                        style = MaterialTheme.typography.bodySmall, color = Ink, fontSize = 13.sp, lineHeight = 18.sp
                                    )
                                    Text("两者都是产品预设（非医学标准），只是给昼夜节律和户外时长一个可执行的起点。切换会设为预设，之后可用滑杆覆盖（模式保持，数值为自定义）。100% 只表示到达预设，不等于健康需要量。当前：${state.modeLabel} · ${state.goalMinutes} 分钟", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("每日目标（可自定义覆盖）", style = MaterialTheme.typography.titleMedium, color = Ink, fontSize = 15.sp)
                                        AnimatedContent(targetState = goalDraft.toInt(), label = "goalValue") { Text("$it 分钟", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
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
                                        colors = SliderDefaults.colors(thumbColor = MorningGreen, activeTrackColor = MorningGreen, inactiveTrackColor = Track)
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("达标阈值", style = MaterialTheme.typography.titleMedium, color = Ink, fontSize = 15.sp)
                                        AnimatedContent(targetState = thresholdDraft.toInt(), label = "thrValue") { Text("$it lx", style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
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
                                        colors = SliderDefaults.colors(thumbColor = MorningGreen, activeTrackColor = MorningGreen, inactiveTrackColor = Track)
                                    )
                                    Text("阈值只是给照度划条线做个标记，不改变有效分钟的分档（250 / 1000）。调高更严格，调低更宽松。", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                }
                                SectionLabel("防晒提醒")
                                SunCard("防晒提醒", icon = Icons.Outlined.Umbrella) {
                                    Row(Modifier.fillMaxWidth().heightIn(56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("预报UV防晒提醒", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp)
                                            Text("预报UV偏高时每天最多提醒一次（预报口吻）", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        }
                                        Switch(
                                            checked = state.uvReminderEnabled,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(uvReminderEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MorningGreen, uncheckedThumbColor = Color.White, uncheckedTrackColor = Track)
                                        )
                                    }
                                }
                                SectionLabel("采样策略")
                                SunCard("采样策略", icon = Icons.Outlined.AccessTime) {
                                    Text("采样间隔", style = MaterialTheme.typography.titleSmall, color = Ink)
                                    CompactSegmented(listOf(15 to "15 分", 5 to "5 分", 3 to "3 分"), state.samplingIntervalMinutes) { interval ->
                                        saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(samplingIntervalMinutes = interval, screenOffWakeEnabled = interval != 15 && it.screenOffWakeEnabled) })
                                    }
                                    Text("5 / 3 分钟比 15 分钟更耗电；息屏时传感器可能读不到，省电模式可能推迟。很短的晒太阳可能被 15 分钟采样漏掉。", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                    Row(Modifier.fillMaxWidth().heightIn(56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("息屏时也测一测", style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp)
                                            Text("高频采样时息屏短时读取", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        }
                                        Switch(
                                            checked = state.screenOffWakeEnabled && state.samplingIntervalMinutes != 15,
                                            enabled = state.samplingIntervalMinutes != 15,
                                            onCheckedChange = { enabled -> saveSettingAndPublish(SunlightStore.update(this@MainActivity) { it.copy(screenOffWakeEnabled = enabled) }) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = MorningGreen, uncheckedThumbColor = Color.White, uncheckedTrackColor = Track)
                                        )
                                    }
                                }
                                SectionLabel("高级设置")
                                AdvancedCloudCard()
                                SectionLabel("关于")
                                Surface(shape = RoundedCornerShape(28.dp), color = Color.White, modifier = Modifier.fillMaxWidth().clickable { openAbout() }) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Outlined.Info, contentDescription = null, tint = MorningGreen, modifier = Modifier.size(22.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("关于今日日光", style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                                            Text("版本 · GitHub · 口径说明", style = MaterialTheme.typography.labelSmall, fontSize = 12.sp, color = Muted)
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
                                phoneLuxResult = "手机正在测…"
                                watchSampleResult = "正在叫手表来测…"
                                val local = scope.async {
                                    try { MobileLightSampler.sampleOnce(this@MainActivity) }
                                    catch (_: Exception) { PhoneLightSample(null, sensorAvailable = true, timedOut = true) }
                                }
                                val remote = scope.async { requestWatchSample(this@MainActivity) }
                                scope.launch {
                                    val phone = local.await()
                                    phoneLuxResult = when {
                                        !phone.sensorAvailable -> "这台手机没有光线传感器"
                                        phone.lux == null -> "手机没读到读数"
                                        phone.lux < 250f -> "光线很弱 ${phone.lux.toInt()} lx"
                                        else -> "${phone.lux.toInt()} lx"
                                    }
                                    watchSampleResult = remote.await()
                                    isMeasuring = false
                                }
                            }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = MorningGreen)) { Text(if (isMeasuring) "正在测…" else "立即检测", color = Color.White, fontWeight = FontWeight.Bold) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = SubCard) {
                                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("手表实时", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        Text(watchSampleResult.ifBlank { "还没测" }, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                    }
                                }
                                Surface(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = SubCard) {
                                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("手机对照", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                                        Text(phoneLuxResult.ifBlank { "还没测" }, style = MaterialTheme.typography.titleSmall, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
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
            return "触发手表测光需要 Google 服务，现在用不了，手机读数不受影响"
        }
        val beforeLuxAt = SunlightStore.read(context).luxAt
        return try {
            withTimeout(5_000L) {
                val nodes = Wearable.getNodeClient(context).connectedNodes.awaitCompat()
                if (nodes.isEmpty()) return@withTimeout "手表没连上，手机读数不受影响"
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
                        if (delivered <= 0) return@withTimeout "手表没收到这次请求，手机读数不受影响"
                    }
                    val sample = channel.receive()
                    if (sample.latestLux < 250f) "手表刚测到 ${sample.latestLux.toInt()} lx，光线很弱" else "手表刚测到 ${sample.latestLux.toInt()} lx"
                } finally {
                    context.unregisterReceiver(receiver)
                    channel.close()
                }
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            "手表 5 秒没回音，手机读数不受影响"
        } catch (_: Exception) {
            "手表这边没能测成，看看手表有没有连上"
        }
    }

    private suspend fun requestWatchState(context: android.content.Context): String {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            return "手表同步需要 Google 服务，现在用不了"
        }
        val beforeUpdatedAt = SunlightStore.read(context).updatedAt
        return try {
            withTimeoutOrNull(2_500L) {
                val nodes = Wearable.getNodeClient(context).connectedNodes.awaitCompat()
                if (nodes.isEmpty()) return@withTimeoutOrNull "手表没连上"
                val channel = Channel<SunState>(Channel.CONFLATED)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(c: android.content.Context?, intent: Intent?) {
                        val latest = SunlightStore.read(context)
                        if (latest.updatedAt > beforeUpdatedAt) channel.trySend(latest)
                    }
                }
                val filter = IntentFilter(SunlightStore.ACTION_STATE_UPDATED)
                androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
                try {
                    for (node in nodes) {
                        Wearable.getMessageClient(context)
                            .sendMessage(node.id, "/sunlight/sync_request", byteArrayOf()).awaitCompat()
                    }
                    val pulled = channel.receive()
                    if (pulled.latestLux < 250f) "手表数据拉回来了" else "手表数据拉回来了"
                } finally {
                    context.unregisterReceiver(receiver)
                    channel.close()
                }
            } ?: "已经一样了"
        } catch (_: Exception) {
            "手表那边暂时没回音"
        }
    }

    private fun refreshWeather(onResult: (String) -> Unit = {}) {
        lifecycleScope.launch {
            try {
                val location = WeatherWorker.resolveLocation(this@MainActivity)
                    ?: throw IllegalStateException("现在定位不到，打开定位再试一次")
                WeatherWorker.fetchAndSave(this@MainActivity, location.latitude, location.longitude)
                onResult("天气刷新好了")
            } catch (e: Exception) {
                onResult(e.message ?: "天气没刷成，看看定位和网络")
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
    uvi == null -> UvLevel("预报 UV 还没来，点刷新拉一下", Color(0xFFF0EEE9), Color(0xFF6F655B))
    uvi < 3.0 -> UvLevel("预报UV较低 · 适合户外活动", Color(0xFFE3F2E6), Color(0xFF2E7D4F))
    uvi < 6.0 -> UvLevel("预报UV中等 · 长时间户外建议适当遮阳", Color(0xFFFEF3C7), Color(0xFF92400E))
    uvi < 8.0 -> UvLevel("预报UV偏高 · 出门建议涂防晒、戴帽或墨镜", Color(0xFFFFE3C2), Color(0xFF9A3412))
    else -> UvLevel("预报UV很高 · 出门务必防晒，尽量避开正午暴晒", Color(0xFFFFDADA), Color(0xFF991B1B))
}

@Composable
private fun AboutContent() {
    val version = AppVersionText()
    val uriHandler = LocalUriHandler.current
    var formulaExpanded by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(28.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("今日日光 SunTime", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Ink)
                Text("版本 $version", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 13.sp)
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(GreenTint)
                    .clickable { uriHandler.openUri("https://github.com/liri35172-wabi/sunlight-monitor") }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.WbSunny, contentDescription = null, tint = MorningGreen, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("GitHub 仓库", style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("github.com/liri35172-wabi/sunlight-monitor · 反馈走 Issues", style = MaterialTheme.typography.labelSmall, fontSize = 12.sp, color = Muted)
                }
                Text("›", style = MaterialTheme.typography.titleLarge, color = Muted, fontSize = 20.sp)
            }
            Text("数据来源：Open-Meteo（天气预报与预报 UV）· 光照为手表实测。", style = MaterialTheme.typography.bodySmall, color = Ink, fontSize = 13.sp, lineHeight = 18.sp)
            Text("免责声明：本应用是昼夜节律与户外习惯的估算工具，不是 UV 测量或医学建议，不能替代防晒或医疗判断。", style = MaterialTheme.typography.bodySmall, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SubCard)
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable { formulaExpanded = !formulaExpanded }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("指标公式与口径", style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text(if (formulaExpanded) "收起" else "展开", style = MaterialTheme.typography.labelSmall, color = Muted, fontSize = 12.sp)
                }
                AnimatedVisibility(formulaExpanded, enter = expandEnter(), exit = expandExit()) {
                    FormulaDetails()
                }
            }
        }
    }
}

@Composable
private fun FormulaDetails() {
    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("有效分钟 = 采样按照度分档加权累积：<250 lux 记 0，250–999 lux 记 0.5（未校准占位，待 Galaxy Watch 7 真机标定），≥1000 lux 记全额；单次最多记一个采样间隔（≤900 秒）。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Ink)
        Text("预报 UV（Open-Meteo 逐小时预报插值到现在，每 6 小时自动刷新，手动拉新快照）只做防晒上下文，永不参与累积计算。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Ink)
        Text("维D估算 = 有效日光占比 × 预报 UV 权重（UV<1 取 0.5，<3 取 0.8，<6 取 1.0，<8 取 1.25，≥8 取 1.5，缺失取 1.0），百分比可超过 100 仅供乐趣，进度条视觉封顶 100%。IU 估算 = 600 × 百分比 / 100，只是把 600 这个日参考值套出来的数，不是血检结果。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Ink)
        Text("估算假设：标准肤色、前臂和脸部裸露、无遮挡无玻璃、天气预报准。真实情况受肤色、年龄、衣物、阴凉和云层影响很大，血里多少必须抽血才知道，本功能仅供乐趣参考、非医学建议。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Ink)
        Text("双模式：昼夜节律默认 45 分钟（晨间光照与白天节奏参考）、近视防控默认 100 分钟（户外时间与近视防控方向预设，不只限于儿童），均为产品预设（非医学标准）。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Ink)
        Text("来源：CIE 209（UVI 定义）、Brown et al. 2022、Open-Meteo 文档。", style = MaterialTheme.typography.bodySmall, fontSize = 13.sp, lineHeight = 18.sp, color = Muted)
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
                        color = MorningGreen,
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
