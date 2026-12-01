package org.wabi.sunlight.shared

import android.content.Context
import android.util.Log
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.ConnectionResult
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Optional self-hosted HTTPS relay. It is disabled unless an endpoint is explicitly configured. */
object CloudSyncClient {
    private const val TAG = "SunlightCloudSync"
    private const val PREFS = "sunlight_state"
    private val executor = Executors.newSingleThreadExecutor()

    fun configure(context: Context, baseUrl: String, bearerToken: String) {
        val normalized = baseUrl.trim().trimEnd('/')
        val uri = java.net.URI(normalized)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "请输入有效的 HTTPS 服务根地址"
        }
        require(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
            "服务地址不能包含账号、查询参数或片段"
        }
        require(bearerToken.length >= 32 && bearerToken.none { it.isWhitespace() }) {
            "Bearer token 至少 32 个字符且不能包含空白"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("cloud_base_url", normalized)
            .putString("cloud_token_cipher", encryptToken(bearerToken))
            .remove("cloud_bearer_token")
            .remove("cloud_last_success_at").apply()
    }

    fun lastSuccessfulSyncAt(context: Context): Long? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getLong("cloud_last_success_at", 0L).takeIf { it > 0L }

    fun configuredBaseUrl(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString("cloud_base_url", null)?.takeIf { it.startsWith("https://") }

    fun isConfigured(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.getString("cloud_base_url", null).isNullOrBlank() &&
            !prefs.getString("cloud_token_cipher", null).isNullOrBlank()
    }

    /** PUT local state, then GET the latest server state; the newest update timestamp wins. */
    fun sync(context: Context, local: SunState = SunlightStore.read(context), onComplete: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        executor.execute {
            var succeeded = false
            try {
                val base = configuredBaseUrl(app) ?: return@execute
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val token = prefs.getString("cloud_token_cipher", null)?.let(::decryptToken)
                    ?: return@execute
                request(base + "/v1/sunlight/state", "PUT", token, encode(local))
                val remoteBody = request(base + "/v1/sunlight/state", "GET", token, null)
                val remote = decode(JSONObject(remoteBody))
                if (remote.day == local.day && remote.updatedAt > local.updatedAt) SunlightStore.update(app) { remote }
                prefs.edit().putLong("cloud_last_success_at", System.currentTimeMillis()).apply()
                succeeded = true
            } catch (e: Exception) {
                Log.w(TAG, "Optional cloud sync did not complete", e)
            } finally {
                onComplete?.let { callback -> android.os.Handler(app.mainLooper).post { callback(succeeded) } }
            }
        }
    }


    private fun androidKey(): SecretKey {
        val alias = "sunlight_cloud_bearer_v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun encryptToken(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, androidKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decryptToken(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        require(bytes.size > 12) { "Invalid encrypted cloud token" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, androidKey(), javax.crypto.spec.GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }

    private fun request(url: String, method: String, token: String?, body: String?): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            token?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Relay HTTP $status")
            return response
        } finally { connection.disconnect() }
    }

    private fun encode(s: SunState) = JSONObject().apply {
        put("day", s.day); put("sunlightSeconds", s.sunlightSeconds); put("goalMinutes", s.goalMinutes)
        put("thresholdLux", s.thresholdLux); put("latestLux", s.latestLux.toDouble()); put("uvi", s.uvi)
        put("sunrise", s.sunrise); put("sunset", s.sunset); put("updatedAt", s.updatedAt)
    }.toString()

    private fun decode(o: JSONObject) = SunState(
        day = o.optString("day"), sunlightSeconds = o.optLong("sunlightSeconds"),
        goalMinutes = o.optInt("goalMinutes", 30), thresholdLux = o.optInt("thresholdLux", 1800),
        latestLux = o.optDouble("latestLux", 0.0).toFloat(),
        uvi = if (o.isNull("uvi")) null else o.optDouble("uvi"),
        sunrise = o.optString("sunrise").takeUnless { it == "null" || it.isBlank() },
        sunset = o.optString("sunset").takeUnless { it == "null" || it.isBlank() },
        updatedAt = o.optLong("updatedAt")
    )
}

/** Uses the Wear Data Layer when available; otherwise tries the explicitly configured relay. */
object SunlightSyncRouter {
    fun publish(context: Context, state: SunState) {
        val gmsAvailable = try {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        } catch (_: Exception) { false }
        if (gmsAvailable) {
            try { SunlightSync.publish(context, state); return } catch (e: Exception) { Log.w("SunlightSync", "Data Layer unavailable", e) }
        }
        CloudSyncClient.sync(context, state)
    }
}
