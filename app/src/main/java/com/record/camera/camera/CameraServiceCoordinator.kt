package com.record.camera.camera

import android.content.Context
import android.provider.Settings
import com.record.camera.util.hasAudioPermission
import com.record.camera.util.hasCameraPermission

data class LiveServiceStatus(
    val recording: Boolean,
    val audioRecording: Boolean,
    val autoCapturing: Boolean,
    val floating: Boolean
) {
    val anyActive: Boolean get() = recording || audioRecording || autoCapturing || floating
}

sealed interface ServiceToggleResult {
    data object Stopped : ServiceToggleResult
    data class Started(val isForegrounded: () -> Boolean) : ServiceToggleResult
    data object NeedCameraPermission : ServiceToggleResult
    data object NeedAudioPermission : ServiceToggleResult
    data object NeedOverlayPermission : ServiceToggleResult
    data class Blocked(val message: String) : ServiceToggleResult
}

/**
 * Single source of truth for querying background camera/audio services and safely toggling
 * Auto-Capture, Background Video Recording, Background Audio Recording, and Floating Camera
 * across Quick Settings Tile, Control Center Sheet, and Launcher App Shortcuts.
 *
 * Audio recording is allowed to run concurrently with Auto-Capture and Floating Camera (photo),
 * and is only mutually exclusive with video recording (microphone contention).
 */
object CameraServiceCoordinator {

    fun queryStatus(
        sessionManager: CameraSessionManager,
        audioManager: AudioRecordingManager? = null
    ): LiveServiceStatus {
        val state = sessionManager.state.value
        val audioState = audioManager?.state?.value
        val recording = CameraRecordingService.isRunning ||
            sessionManager.isBoundToRecordingService ||
            state.isRecording ||
            state.isStartingRecording
        val audioRecording = AudioRecordingService.isRunning ||
            audioState?.isRecording == true ||
            audioState?.isStarting == true
        val autoCapturing = AutoCaptureService.isRunning || sessionManager.isBoundToAutoCaptureService
        val floating = FloatingCameraService.isRunning || sessionManager.isBoundToOverlay
        return LiveServiceStatus(
            recording = recording,
            audioRecording = audioRecording,
            autoCapturing = autoCapturing,
            floating = floating
        )
    }

    fun toggleAutoCapture(
        context: Context,
        sessionManager: CameraSessionManager,
        recordingBlockedMessage: String = "录像中",
        onBeforeStart: () -> Unit = {}
    ): ServiceToggleResult {
        val status = queryStatus(sessionManager)
        if (status.autoCapturing) {
            AutoCaptureService.requestStop(context)
            QuickSettingsTiles.requestSync(context)
            return ServiceToggleResult.Stopped
        }
        if (!context.hasCameraPermission()) {
            return ServiceToggleResult.NeedCameraPermission
        }
        if (status.recording) {
            return ServiceToggleResult.Blocked(recordingBlockedMessage)
        }
        if (status.floating) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(context)
        }
        onBeforeStart()
        AutoCaptureService.start(context)
        return ServiceToggleResult.Started { AutoCaptureService.isRunning }
    }

    fun toggleBackgroundRecording(
        context: Context,
        sessionManager: CameraSessionManager,
        audioManager: AudioRecordingManager? = null,
        audioBlockedMessage: String = "录音中",
        onBeforeStart: () -> Unit = {}
    ): ServiceToggleResult {
        val state = sessionManager.state.value
        if (CameraRecordingService.isRunning || sessionManager.isBoundToRecordingService) {
            CameraRecordingService.requestStop(context)
            QuickSettingsTiles.requestSync(context)
            return ServiceToggleResult.Stopped
        }
        if (sessionManager.isBoundToOverlay && (state.isRecording || state.isStartingRecording)) {
            sessionManager.stopRecording()
            QuickSettingsTiles.requestSync(context)
            return ServiceToggleResult.Stopped
        }
        if (!context.hasCameraPermission()) {
            return ServiceToggleResult.NeedCameraPermission
        }
        val status = queryStatus(sessionManager, audioManager)
        if (status.audioRecording) {
            return ServiceToggleResult.Blocked(audioBlockedMessage)
        }
        if (status.autoCapturing) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(context)
        }
        if (status.floating) {
            sessionManager.unbindOverlay(triggerHandback = false)
            FloatingCameraService.requestStop(context)
        }
        onBeforeStart()
        sessionManager.startBackgroundSafeRecording(hasAudioPermission = context.hasAudioPermission())
        return ServiceToggleResult.Started { CameraRecordingService.isRunning }
    }

    fun toggleBackgroundAudioRecording(
        context: Context,
        sessionManager: CameraSessionManager,
        audioManager: AudioRecordingManager,
        recordingBlockedMessage: String = "录像中",
        onBeforeStart: () -> Unit = {}
    ): ServiceToggleResult {
        val status = queryStatus(sessionManager, audioManager)
        if (status.audioRecording) {
            AudioRecordingService.requestStop(context)
            if (!AudioRecordingService.isRunning) {
                audioManager.stopRecording()
            }
            QuickSettingsTiles.requestSync(context)
            return ServiceToggleResult.Stopped
        }
        if (!context.hasAudioPermission()) {
            return ServiceToggleResult.NeedAudioPermission
        }
        if (status.recording) {
            return ServiceToggleResult.Blocked(recordingBlockedMessage)
        }
        onBeforeStart()
        audioManager.startBackgroundRecording()
        return ServiceToggleResult.Started { AudioRecordingService.isRunning }
    }

    fun toggleFloatingCamera(
        context: Context,
        sessionManager: CameraSessionManager,
        recordingBlockedMessage: String = "录像中",
        onBeforeStart: () -> Unit = {}
    ): ServiceToggleResult {
        val status = queryStatus(sessionManager)
        if (status.floating) {
            FloatingCameraService.requestStop(context)
            QuickSettingsTiles.requestSync(context)
            return ServiceToggleResult.Stopped
        }
        if (!context.hasCameraPermission()) {
            return ServiceToggleResult.NeedCameraPermission
        }
        if (!Settings.canDrawOverlays(context)) {
            return ServiceToggleResult.NeedOverlayPermission
        }
        if (status.recording) {
            return ServiceToggleResult.Blocked(recordingBlockedMessage)
        }
        if (status.autoCapturing) {
            sessionManager.unbindAutoCapture(triggerHandback = false)
            AutoCaptureService.requestStop(context)
        }
        onBeforeStart()
        FloatingCameraService.start(context)
        return ServiceToggleResult.Started { FloatingCameraService.isRunning }
    }
}
