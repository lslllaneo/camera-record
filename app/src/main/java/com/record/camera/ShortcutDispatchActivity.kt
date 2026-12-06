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
import com.record.camera.camera.CameraRecordingService
import com.record.camera.camera.FloatingCameraService

/**
 * Invisible, zero-animation trampoline activity invoked by launcher App Shortcuts and the
 * Quick Settings Tile.
 *
 * Keeps the user on the current screen (including the lock screen via [setShowWhenLocked])
 * without surfacing [MainActivity] or leaving a Recents entry, while satisfying Android 14/15's
 * foreground user-interaction requirement for starting camera/microphone foreground services.
 */
class ShortcutDispatchActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var pendingFinishRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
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
            ACTION_TOGGLE_BACKGROUND_RECORDING -> handleToggleBackgroundRecording()
            ACTION_TOGGLE_FLOATING_CAMERA -> handleToggleFloatingCamera()
            ACTION_COLLAPSE_ONLY -> finishSilently()
            else -> finishSilently()
        }
    }

    private fun handleToggleAutoCapture() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        // Toggle off silently if already running.
        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            AutoCaptureService.requestStop(this)
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("需相机权限")
            openMainApp()
            finishSilently()
            return
        }

        val state = sessionManager.state.value
        if (CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording
        ) {
            showToast("录像中")
            finishSilently()
            return
        }

        // Hand over camera cleanly from idling floating window if open.
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(this)
        }

        AutoCaptureService.start(this)
        finishOnceServiceForegrounded { AutoCaptureService.isRunning }
    }

    private fun handleToggleBackgroundRecording() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager
        val state = sessionManager.state.value

        // Stop active background recording silently.
        if (CameraRecordingService.isRunning || sessionManager.isBoundToRecordingService) {
            CameraRecordingService.requestStop(this)
            finishSilently()
            return
        }

        // Stop active floating-window recording if one is in progress.
        if (sessionManager.isBoundToOverlay && (state.isRecording || state.isStartingRecording)) {
            sessionManager.stopRecording()
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("需相机权限")
            openMainApp()
            finishSilently()
            return
        }

        // Hand over camera cleanly from auto-capture or idling floating window.
        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(this)
        }
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(this)
        }

        sessionManager.startBackgroundSafeRecording(hasAudioPermission = hasAudioPermission())
        finishOnceServiceForegrounded { CameraRecordingService.isRunning }
    }

    private fun handleToggleFloatingCamera() {
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager

        // Toggle off silently if already running.
        if (FloatingCameraService.isRunning || sessionManager.isBoundToOverlay) {
            FloatingCameraService.requestStop(this)
            finishSilently()
            return
        }

        if (!hasCameraPermission()) {
            showToast("需相机权限")
            openMainApp()
            finishSilently()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            showToast("需悬浮窗权限")
            openOverlayPermissionSettings()
            finishSilently()
            return
        }

        val state = sessionManager.state.value
        if (CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording
        ) {
            showToast("录像中")
            finishSilently()
            return
        }

        // Hand over camera cleanly from auto-capture if running.
        if (AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(this)
        }

        FloatingCameraService.start(this)
        finishOnceServiceForegrounded { FloatingCameraService.isRunning }
    }

    /**
     * Keeps this invisible Activity in TOP state just long enough (~15–50ms) for the target
     * service's [android.app.Service.onStartCommand] to enter [android.app.Service.startForeground]
     * with camera/microphone types under Android 14/15 while-in-use FGS rules.
     */
    private fun finishOnceServiceForegrounded(isStarted: () -> Boolean) {
        val deadlineMs = SystemClock.elapsedRealtime() + FGS_HANDSHAKE_TIMEOUT_MS
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (isStarted() || SystemClock.elapsedRealtime() >= deadlineMs) {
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

    private fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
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
        const val ACTION_TOGGLE_BACKGROUND_RECORDING = "com.record.camera.action.TOGGLE_BACKGROUND_RECORDING"
        const val ACTION_TOGGLE_FLOATING_CAMERA = "com.record.camera.action.TOGGLE_FLOATING_CAMERA"
        const val ACTION_COLLAPSE_ONLY = "com.record.camera.action.COLLAPSE_ONLY"

        private const val FGS_POLL_INTERVAL_MS = 25L
        private const val FGS_HANDSHAKE_TIMEOUT_MS = 600L
    }
}
