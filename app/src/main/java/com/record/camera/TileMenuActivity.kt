package com.record.camera

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.record.camera.camera.AudioRecordingService
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.CameraServiceCoordinator
import com.record.camera.camera.QuickSettingsTiles
import com.record.camera.camera.ServiceToggleResult
import com.record.camera.ui.theme.VelumTheme
import com.record.camera.ui.tile.TileControlSheet
import com.record.camera.util.FgsHandshakeFinisher
import com.record.camera.util.disableOpenTransition
import com.record.camera.util.openMainApp
import com.record.camera.util.openOverlayPermissionSettings
import com.record.camera.util.showShortToast

/**
 * Floating Control Center bottom sheet launched by [com.record.camera.camera.VelumControlTileService].
 *
 * Uses Jetpack Compose + Material 3 + Android 12+ system backdrop blur while keeping
 * reliable Android 14/15 foreground-service & lockscreen execution guarantees.
 */
class TileMenuActivity : ComponentActivity() {

    private lateinit var finisher: FgsHandshakeFinisher
    private var actionTaken = false
    private val sheetVisibleState = mutableStateOf(false)
    private val scrimHiddenState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finisher = FgsHandshakeFinisher(this)
        setShowWhenLocked(true)
        disableOpenTransition()

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply {
                blurBehindRadius = 32
            }
        }

        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager
        val audioManager = app.audioRecordingManager

        setContent {
            val appSettingsState by app.appSettings.state.collectAsStateWithLifecycle()
            val sessionState by sessionManager.state.collectAsStateWithLifecycle()
            val audioState by audioManager.state.collectAsStateWithLifecycle()
            val isDark = appSettingsState.themeMode.isDarkTheme(isSystemInDarkTheme())

            LaunchedEffect(Unit) {
                sheetVisibleState.value = true
            }

            VelumTheme(darkTheme = isDark) {
                val visible by sheetVisibleState
                val hidden by scrimHiddenState

                if (!hidden) {
                    val status = CameraServiceCoordinator.queryStatus(sessionManager, audioManager)

                    TileControlSheet(
                        visible = visible,
                        autoRunning = status.autoCapturing,
                        autoPaused = sessionState.isAutoCapturePaused,
                        autoCount = sessionState.autoCapturedCount,
                        autoIntervalSec = appSettingsState.autoIntervalSec,
                        autoShotsPerRound = appSettingsState.autoShotsPerRound,
                        recRunning = status.recording,
                        recPaused = sessionState.isPaused,
                        recDurationMs = sessionState.recordingDurationMs,
                        audioRunning = status.audioRecording,
                        audioPaused = audioState.isPaused,
                        audioDurationMs = audioState.durationMs,
                        audioQualityShortLabel = appSettingsState.audioQuality.shortLabel,
                        floatRunning = status.floating,
                        onDismiss = { dismissAnimated() },
                        onAutoCaptureClick = { runActionOnce { handleAutoCaptureClick() } },
                        onBackgroundRecordingClick = { runActionOnce { handleBackgroundRecordingClick() } },
                        onBackgroundAudioClick = { runActionOnce { handleBackgroundAudioClick() } },
                        onFloatingCameraClick = { runActionOnce { handleFloatingCameraClick() } },
                        onOpenMainAppClick = { runActionOnce { openMainAppWithUnlockIfNeeded() } },
                        onTogglePauseCameraTask = {
                            when {
                                status.recording -> sessionManager.togglePauseRecording()
                                status.autoCapturing -> AutoCaptureService.togglePause(this@TileMenuActivity)
                            }
                        },
                        onTogglePauseAudio = {
                            if (status.audioRecording) {
                                AudioRecordingService.togglePause(this@TileMenuActivity)
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!actionTaken) {
            scrimHiddenState.value = false
            sheetVisibleState.value = true
        }
    }

    override fun onDestroy() {
        finisher.clear()
        super.onDestroy()
    }

    private fun runActionOnce(block: () -> Unit) {
        if (!actionTaken) {
            actionTaken = true
            block()
        }
    }

    private fun dismissAnimated() {
        if (actionTaken) return
        actionTaken = true
        sheetVisibleState.value = false
        finisher.postDelayed(170L) { finisher.finishNow() }
    }

    private fun handleAutoCaptureClick() {
        val sessionManager = (application as VelumApplication).cameraSessionManager
        val result = CameraServiceCoordinator.toggleAutoCapture(
            context = this,
            sessionManager = sessionManager,
            recordingBlockedMessage = "录像进行中，请先停止录像",
            onBeforeStart = { hideCardImmediately() }
        )
        handleToggleResult(result, unlockBeforeMainApp = true)
    }

    private fun handleBackgroundRecordingClick() {
        val app = application as VelumApplication
        val result = CameraServiceCoordinator.toggleBackgroundRecording(
            context = this,
            sessionManager = app.cameraSessionManager,
            audioManager = app.audioRecordingManager,
            audioBlockedMessage = "录音进行中，请先停止录音",
            onBeforeStart = { hideCardImmediately() }
        )
        handleToggleResult(result, unlockBeforeMainApp = true)
    }

    private fun handleBackgroundAudioClick() {
        val app = application as VelumApplication
        val result = CameraServiceCoordinator.toggleBackgroundAudioRecording(
            context = this,
            sessionManager = app.cameraSessionManager,
            audioManager = app.audioRecordingManager,
            recordingBlockedMessage = "录像进行中，请先停止录像",
            onBeforeStart = { hideCardImmediately() }
        )
        handleToggleResult(result, unlockBeforeMainApp = true)
    }

    private fun handleFloatingCameraClick() {
        val sessionManager = (application as VelumApplication).cameraSessionManager
        if (CameraServiceCoordinator.queryStatus(sessionManager).floating) {
            val result = CameraServiceCoordinator.toggleFloatingCamera(this, sessionManager)
            handleToggleResult(result, unlockBeforeMainApp = false)
            return
        }
        runAfterUnlockIfLocked {
            val result = CameraServiceCoordinator.toggleFloatingCamera(
                context = this,
                sessionManager = sessionManager,
                recordingBlockedMessage = "录像进行中",
                onBeforeStart = { hideCardImmediately() }
            )
            handleToggleResult(result, unlockBeforeMainApp = false)
        }
    }

    private fun handleToggleResult(
        result: ServiceToggleResult,
        unlockBeforeMainApp: Boolean
    ) {
        when (result) {
            ServiceToggleResult.Stopped -> finisher.finishNow()
            is ServiceToggleResult.Started -> finisher.finishOnceForegrounded(
                isStarted = result.isForegrounded,
                onBeforeFinish = { QuickSettingsTiles.requestSync(this) }
            )

            ServiceToggleResult.NeedCameraPermission -> {
                showShortToast("需相机权限")
                if (unlockBeforeMainApp) {
                    openMainAppWithUnlockIfNeeded()
                } else {
                    openMainApp()
                    finisher.finishNow()
                }
            }

            ServiceToggleResult.NeedAudioPermission -> {
                showShortToast("需麦克风权限")
                if (unlockBeforeMainApp) {
                    openMainAppWithUnlockIfNeeded()
                } else {
                    openMainApp()
                    finisher.finishNow()
                }
            }

            ServiceToggleResult.NeedOverlayPermission -> {
                showShortToast("需悬浮窗权限")
                openOverlayPermissionSettings()
                finisher.finishNow()
            }

            is ServiceToggleResult.Blocked -> {
                showShortToast(result.message)
                finisher.finishNow()
            }
        }
    }

    private fun openMainAppWithUnlockIfNeeded() {
        runAfterUnlockIfLocked {
            openMainApp()
            finisher.finishNow()
        }
    }

    private fun runAfterUnlockIfLocked(block: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            hideCardImmediately()
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = block()
                    override fun onDismissCancelled() = finisher.finishNow()
                    override fun onDismissError() = finisher.finishNow()
                }
            )
        } else {
            block()
        }
    }

    private fun hideCardImmediately() {
        scrimHiddenState.value = true
    }
}
