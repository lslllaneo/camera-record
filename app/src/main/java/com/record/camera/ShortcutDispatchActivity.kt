package com.record.camera

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.record.camera.camera.CameraServiceCoordinator
import com.record.camera.camera.ServiceToggleResult
import com.record.camera.util.FgsHandshakeFinisher
import com.record.camera.util.disableOpenTransition
import com.record.camera.util.openMainApp
import com.record.camera.util.openOverlayPermissionSettings
import com.record.camera.util.showShortToast

/**
 * Invisible, zero-animation trampoline activity invoked by launcher App Shortcuts.
 *
 * Keeps the user on the current screen (including the lock screen via [setShowWhenLocked])
 * without surfacing [MainActivity] or leaving a Recents entry, while satisfying Android 14/15's
 * foreground user-interaction requirement for starting camera/microphone foreground services.
 */
class ShortcutDispatchActivity : Activity() {

    private lateinit var finisher: FgsHandshakeFinisher

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finisher = FgsHandshakeFinisher(this)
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
            finisher.finishNow()
        }
    }

    override fun onDestroy() {
        finisher.clear()
        super.onDestroy()
    }

    private fun dispatch(intent: Intent?) {
        finisher.clear()
        val app = application as VelumApplication
        val sessionManager = app.cameraSessionManager
        val audioManager = app.audioRecordingManager
        val result = when (intent?.action) {
            ACTION_TOGGLE_AUTO_CAPTURE -> CameraServiceCoordinator.toggleAutoCapture(this, sessionManager)
            ACTION_TOGGLE_BACKGROUND_RECORDING -> CameraServiceCoordinator.toggleBackgroundRecording(
                this,
                sessionManager,
                audioManager
            )
            ACTION_TOGGLE_AUDIO_RECORDING -> CameraServiceCoordinator.toggleBackgroundAudioRecording(
                this,
                sessionManager,
                audioManager
            )
            ACTION_TOGGLE_FLOATING_CAMERA -> CameraServiceCoordinator.toggleFloatingCamera(this, sessionManager)
            else -> {
                finisher.finishNow()
                return
            }
        }
        handleToggleResult(result)
    }

    private fun handleToggleResult(result: ServiceToggleResult) {
        when (result) {
            ServiceToggleResult.Stopped -> finisher.finishNow()
            is ServiceToggleResult.Started -> finisher.finishOnceForegrounded(result.isForegrounded)
            ServiceToggleResult.NeedCameraPermission -> {
                showShortToast("需相机权限")
                openMainApp()
                finisher.finishNow()
            }

            ServiceToggleResult.NeedAudioPermission -> {
                showShortToast("需麦克风权限")
                openMainApp()
                finisher.finishNow()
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

    companion object {
        const val ACTION_TOGGLE_AUTO_CAPTURE = "com.record.camera.action.TOGGLE_AUTO_CAPTURE"
        const val ACTION_TOGGLE_BACKGROUND_RECORDING = "com.record.camera.action.TOGGLE_BACKGROUND_RECORDING"
        const val ACTION_TOGGLE_AUDIO_RECORDING = "com.record.camera.action.TOGGLE_AUDIO_RECORDING"
        const val ACTION_TOGGLE_FLOATING_CAMERA = "com.record.camera.action.TOGGLE_FLOATING_CAMERA"
    }
}
