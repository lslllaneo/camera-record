package com.record.camera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.FloatingCameraService

/**
 * Invisible, zero-animation trampoline activity invoked by launcher App Shortcuts.
 *
 * Keeps the user on the home screen (never surfaces [MainActivity] or leaves a Recents entry)
 * while satisfying Android 14/15's foreground user-interaction requirement for starting
 * camera/microphone foreground services.
 */
class ShortcutDispatchActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingFinishRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableOpenTransition()
        dispatch(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            dispatch(intent)
        } else {
            finishSilently()
        }
    }

    override fun onDestroy() {
        clearPendingFinish()
        super.onDestroy()
    }

    private fun dispatch(intent: Intent?) {
        clearPendingFinish()
        when (intent?.action) {
            ACTION_TOGGLE_AUTO_CAPTURE -> handleToggleAutoCapture()
            ACTION_TOGGLE_FLOATING_CAMERA -> handleToggleFloatingCamera()
            else -> finishSilently()
        }
    }

    private fun handleToggleAutoCapture() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        // Toggle off if already running.
        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            AutoCaptureService.requestStop(this)
            showToast("已停止自动盲拍")
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("请先授予相机权限")
            openMainApp()
            finishSilently()
            return
        }

        val state = sessionManager.state.value
        if (sessionManager.isBoundToRecordingService || state.isRecording || state.isStartingRecording) {
            showToast("当前正在录像，无法开启自动盲拍")
            finishSilently()
            return
        }

        // If floating camera is idling, release its camera cleanly and hand over to auto-capture.
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(this)
        }

        AutoCaptureService.start(this)
        finishOnceServiceForegrounded(
            isStarted = { AutoCaptureService.isRunning },
            onStarted = { showToast("已开启自动盲拍") }
        )
    }

    private fun handleToggleFloatingCamera() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        // Toggle off if already running.
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            FloatingCameraService.requestStop(this)
            showToast("已关闭悬浮窗")
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("请先授予相机权限")
            openMainApp()
            finishSilently()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            showToast("请先授予悬浮窗权限")
            openOverlayPermissionSettings()
            finishSilently()
            return
        }

        val state = sessionManager.state.value
        if (sessionManager.isBoundToRecordingService || state.isRecording || state.isStartingRecording) {
            showToast("后台录像进行中，无法开启悬浮窗")
            finishSilently()
            return
        }

        // If auto-capture is running, release its camera cleanly and hand over to floating window.
        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(this)
        }

        FloatingCameraService.start(this)
        finishOnceServiceForegrounded(
            isStarted = { FloatingCameraService.isRunning }
        )
    }

    /**
     * Keeps this invisible Activity in TOP state just long enough (~15–50ms) for the target
     * service's [android.app.Service.onStartCommand] to enter [android.app.Service.startForeground]
     * with camera/microphone types under Android 14/15 while-in-use FGS rules.
     */
    private fun finishOnceServiceForegrounded(
        isStarted: () -> Boolean,
        onStarted: (() -> Unit)? = null
    ) {
        val deadlineMs = SystemClock.elapsedRealtime() + FGS_HANDSHAKE_TIMEOUT_MS
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (isStarted()) {
                    onStarted?.invoke()
                    finishSilently()
                } else if (SystemClock.elapsedRealtime() >= deadlineMs) {
                    finishSilently()
                } else {
                    handler.postDelayed(this, FGS_POLL_INTERVAL_MS)
                }
            }
        }
        pendingFinishRunnable = poll
        handler.postDelayed(poll, FGS_POLL_INTERVAL_MS)
    }

    private fun clearPendingFinish() {
        pendingFinishRunnable?.let { handler.removeCallbacks(it) }
        pendingFinishRunnable = null
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun openMainApp() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { startActivity(launchIntent) }
    }

    private fun openOverlayPermissionSettings() {
        val settingsIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.fromParts("package", packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(settingsIntent) }
            .onFailure { openMainApp() }
    }

    private fun showToast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    private fun finishSilently() {
        clearPendingFinish()
        if (!isFinishing) {
            finish()
        }
        disableCloseTransition()
    }

    @Suppress("DEPRECATION")
    private fun disableOpenTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun disableCloseTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val ACTION_TOGGLE_AUTO_CAPTURE = "com.record.camera.action.TOGGLE_AUTO_CAPTURE"
        const val ACTION_TOGGLE_FLOATING_CAMERA = "com.record.camera.action.TOGGLE_FLOATING_CAMERA"

        private const val FGS_POLL_INTERVAL_MS = 25L
        private const val FGS_HANDSHAKE_TIMEOUT_MS = 600L
    }
}
