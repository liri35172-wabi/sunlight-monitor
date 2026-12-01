package org.wabi.sunlight.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.google.android.gms.location.LocationServices
import org.wabi.sunlight.shared.*
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) refreshWeather() }
    private val noticePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) noticePermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { var state by remember { mutableStateOf(SunlightStore.read(this)) }; var range by remember { mutableIntStateOf(7) }
            var lastSyncAt by remember { mutableStateOf(CloudSyncClient.lastSuccessfulSyncAt(this)) }
            var syncMessage by remember { mutableStateOf("") }
            var cloudUrl by remember { mutableStateOf(CloudSyncClient.configuredBaseUrl(this) ?: "") }
            var cloudToken by remember { mutableStateOf("") }
            var cloudMessage by remember { mutableStateOf(if (CloudSyncClient.isConfigured(this)) "此手机已保存云同步配置" else "尚未配置云同步") }
            MaterialTheme { Surface(Modifier.fillMaxSize()) { Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("今日户外日照", style = MaterialTheme.typography.headlineMedium)
                Text("${state.sunlightSeconds / 60} / ${state.goalMinutes} 分钟", style = MaterialTheme.typography.headlineLarge)
                LinearProgressIndicator(progress = { (state.sunlightSeconds / 60f / state.goalMinutes).coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth())
                Text("手表最近光照：${state.latestLux.toInt()} lx · 阈值 ${state.thresholdLux} lx")
                Text("本机上次成功同步：${lastSyncAt?.let { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it)) } ?: "暂无"}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Button(enabled = CloudSyncClient.isConfigured(this@MainActivity), onClick = {
                        syncMessage = "正在同步…"
                        CloudSyncClient.sync(this@MainActivity, state) { ok ->
                            lastSyncAt = CloudSyncClient.lastSuccessfulSyncAt(this@MainActivity)
                            state = SunlightStore.read(this@MainActivity)
                            syncMessage = if (ok) "本机云同步成功" else "同步失败；检查 HTTPS 服务、地址、token 和网络"
                        }
                    }) { Text("立即同步") }
                    Text(syncMessage.ifBlank { if (CloudSyncClient.isConfigured(this@MainActivity)) "" else "请先在下方保存云配置" }, style = MaterialTheme.typography.bodySmall)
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
                    Button(onClick = { state = SunlightStore.read(this@MainActivity); if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) refreshWeather() else locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text("更新天气") }
                }
                Text("日照分钟为稀疏腕部光照采样的估算值，不等于 UV 剂量或医学建议。", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("无 GMS 云同步", style = MaterialTheme.typography.titleMedium)
                Text("填已部署服务的 HTTPS 根地址（不要加 /v1/sunlight/state）和服务器 Bearer token。配置仅加密保存在本手机；手表需在手表 App 内单独设置同一组值，不会读取手机存储。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = cloudUrl, onValueChange = { cloudUrl = it }, label = { Text("HTTPS 服务根地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cloudToken, onValueChange = { cloudToken = it }, label = { Text("Bearer token（至少 32 字符）") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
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
    private fun refreshWeather() {
        val location = WeatherWorker.lastKnownLocation(this)
        if (location != null) WeatherWorker.fetchAndSave(this, location.latitude, location.longitude)
    }
}

class WeatherWorker(c: android.content.Context, p: WorkerParameters) : CoroutineWorker(c,p) {
    override suspend fun doWork(): Result {
        return try {
            if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return Result.success()
            val loc = lastKnownLocation(applicationContext) ?: return Result.retry()
            fetchAndSave(applicationContext, loc.latitude, loc.longitude)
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
        fun fetchAndSave(context: android.content.Context, lat: Double, lon: Double) {
            Thread {
                try {
                    val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=uv_index&daily=sunrise,sunset&timezone=auto&forecast_days=1"
                    val json = JSONObject(URL(url).readText())
                    val s = SunlightStore.update(context) { it.copy(uvi = json.getJSONObject("current").optDouble("uv_index"), sunrise = json.getJSONObject("daily").getJSONArray("sunrise").getString(0).takeLast(5), sunset = json.getJSONObject("daily").getJSONArray("sunset").getString(0).takeLast(5), updatedAt = System.currentTimeMillis()) }
                    SunlightSyncRouter.publish(context, s)
                } catch (_: Exception) { }
            }.start()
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
