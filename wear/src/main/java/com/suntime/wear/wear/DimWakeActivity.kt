package com.suntime.wear.wear

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One-shot dim wake for a single sensor retry.
 *
 * Shows a transparent/black screen at 0.01 brightness with setTurnScreenOn so a
 * screen-off sample that timed out can retry with the display on, then finishes
 * immediately (<= ~800ms, hard-capped by the caller's 2s timeout). Never a user
 * UI: no text, no touch handling, excluded from recents.
 */
class DimWakeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        window.attributes?.let { attrs ->
            attrs.screenBrightness = 0.01f
            window.attributes = attrs
        }
        val view = View(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(view)
        // Back press is a silent finish, never a user-facing screen.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }
        })
        view.postDelayed({ finish() }, 800L)
    }

    override fun onDestroy() {
        DimWakeGate.complete()
        super.onDestroy()
    }
}

/** Single-flight gate so concurrent samples never double-wake. */
internal object DimWakeGate {
    private var deferred: CompletableDeferred<Unit>? = null

    @Synchronized
    private fun begin(): CompletableDeferred<Unit> {
        val existing = deferred
        if (existing != null && !existing.isCompleted) return existing
        return CompletableDeferred<Unit>().also { deferred = it }
    }

    @Synchronized
    fun complete() {
        deferred?.takeIf { !it.isCompleted }?.complete(Unit)
        deferred = null
    }

    suspend fun wakeOnce(context: Context): Boolean {
        val app = context.applicationContext
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) return false
        val gate = begin()
        val intent = Intent(app, DimWakeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            app.startActivity(intent)
        } catch (_: Exception) {
            complete()
            return false
        }
        // If the activity never starts (background-launch block / no display),
        // the timeout keeps the retry from hanging; the caller then retries
        // without a wake, which is at worst the old behaviour.
        return withTimeoutOrNull(2_000L) {
            gate.await()
            true
        } ?: run {
            complete()
            true
        }
    }
}
