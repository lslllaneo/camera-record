package com.record.camera.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.record.camera.MainActivity

fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

fun Context.hasAudioPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

fun Context.openMainApp() {
    val launchIntent = Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    runCatching { startActivity(launchIntent) }
}

fun Context.openOverlayPermissionSettings() {
    val settingsIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
        data = Uri.fromParts("package", packageName, null)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    runCatching { startActivity(settingsIntent) }
        .onFailure { openMainApp() }
}

fun Context.showShortToast(message: String) {
    runCatching { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
}

@Suppress("DEPRECATION")
fun Activity.disableOpenTransition() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
    } else {
        overridePendingTransition(0, 0)
    }
}

@Suppress("DEPRECATION")
fun Activity.disableCloseTransition() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
    } else {
        overridePendingTransition(0, 0)
    }
}

fun Activity.finishSilently() {
    if (!isFinishing) {
        finish()
    }
    disableCloseTransition()
}

/**
 * Keeps a transparent/trampoline Activity in TOP state just long enough (~15–50ms) for a newly
 * started foreground service to enter `startForeground(...)` under Android 14/15 while-in-use FGS
 * rules, then finishes without animation.
 */
class FgsHandshakeFinisher(private val activity: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingRunnable: Runnable? = null

    fun finishOnceForegrounded(
        isStarted: () -> Boolean,
        onBeforeFinish: () -> Unit = {}
    ) {
        clear()
        val deadlineMs = SystemClock.elapsedRealtime() + HANDSHAKE_TIMEOUT_MS
        val poll = object : Runnable {
            override fun run() {
                if (activity.isFinishing || activity.isDestroyed) return
                if (isStarted() || SystemClock.elapsedRealtime() >= deadlineMs) {
                    onBeforeFinish()
                    finishNow()
                } else {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }
        }
        pendingRunnable = poll
        handler.postDelayed(poll, POLL_INTERVAL_MS)
    }

    fun postDelayed(delayMs: Long, action: () -> Unit) {
        clear()
        val runnable = Runnable { action() }
        pendingRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    fun finishNow() {
        clear()
        activity.finishSilently()
    }

    fun clear() {
        pendingRunnable?.let { handler.removeCallbacks(it) }
        pendingRunnable = null
    }

    companion object {
        private const val POLL_INTERVAL_MS = 25L
        private const val HANDSHAKE_TIMEOUT_MS = 600L
    }
}
