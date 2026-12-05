package com.record.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.record.camera.data.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.abs

enum class CaptureMode { PHOTO, VIDEO }
enum class TimerOption(val seconds: Int) { OFF(0), THREE(3), TEN(10) }

data class CameraSessionState(
    // Persisted user settings across backgrounding & screen navigation
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val flashMode: Int = ImageCapture.FLASH_MODE_OFF,
    val torchEnabled: Boolean = false,
    val showGrid: Boolean = true,
    val timerOption: TimerOption = TimerOption.OFF,
    val aspectRatio: Int = AspectRatio.RATIO_4_3,
    val desiredZoomByLens: Map<Int, Float> = emptyMap(),
    val desiredExposureIndex: Int = 0,

    // Live hardware state
    val currentZoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 4f,
    val exposureRange: IntRange = 0..0,

    // Live recording state (survives backgrounding via CameraRecordingService)
    val isRecording: Boolean = false,
    val isStartingRecording: Boolean = false,
    val isPaused: Boolean = false,
    val recordingDurationMs: Long = 0L,

    // Rebind signal when Foreground Service finishes and hands camera back to Activity
    val handbackTrigger: Int = 0,
    val statusMessage: String? = null
) {
    val desiredZoomForCurrentLens: Float
        get() = desiredZoomByLens[lensFacing] ?: 1f
}

class CameraSessionManager(
    private val appContext: Context,
    private val repository: MediaRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val captureExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(CameraSessionState())
    val state: StateFlow<CameraSessionState> = _state.asStateFlow()

    @Volatile
    private var activeCamera: Camera? = null

    @Volatile
    private var activePreview: Preview? = null

    @Volatile
    private var activeImageCapture: ImageCapture? = null

    @Volatile
    private var activeRecording: Recording? = null

    @Volatile
    private var currentSurfaceProvider: Preview.SurfaceProvider? = null

    @Volatile
    private var isBoundToRecordingService: Boolean = false

    fun attachPreviewSurface(provider: Preview.SurfaceProvider) {
        currentSurfaceProvider = provider
        activePreview?.surfaceProvider = provider
    }

    fun detachPreviewSurface(provider: Preview.SurfaceProvider) {
        if (currentSurfaceProvider === provider) {
            currentSurfaceProvider = null
            activePreview?.surfaceProvider = null
        }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun postStatusMessage(message: String) {
        _state.update { it.copy(statusMessage = message) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (_state.value.isRecording || _state.value.isStartingRecording) return
        _state.update {
            it.copy(
                captureMode = mode,
                torchEnabled = if (mode == CaptureMode.PHOTO) false else it.torchEnabled
            )
        }
        if (mode == CaptureMode.PHOTO) {
            applyTorch(false)
        }
    }

    fun toggleLensFacing() {
        if (_state.value.isRecording || _state.value.isStartingRecording) return
        _state.update {
            val nextLens = if (it.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            it.copy(
                lensFacing = nextLens,
                torchEnabled = false,
                desiredExposureIndex = 0
            )
        }
    }

    fun cycleFlashMode() {
        _state.update { current ->
            if (current.captureMode == CaptureMode.VIDEO) {
                val nextTorch = !current.torchEnabled
                applyTorch(nextTorch)
                current.copy(torchEnabled = nextTorch)
            } else {
                val nextFlash = when (current.flashMode) {
                    ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                    ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                    else -> ImageCapture.FLASH_MODE_OFF
                }
                activeImageCapture?.flashMode = nextFlash
                current.copy(flashMode = nextFlash)
            }
        }
    }

    fun cycleTimerOption() {
        _state.update {
            val next = when (it.timerOption) {
                TimerOption.OFF -> TimerOption.THREE
                TimerOption.THREE -> TimerOption.TEN
                TimerOption.TEN -> TimerOption.OFF
            }
            it.copy(timerOption = next)
        }
    }

    fun toggleGrid() {
        _state.update { it.copy(showGrid = !it.showGrid) }
    }

    fun toggleAspectRatio() {
        if (_state.value.isRecording || _state.value.isStartingRecording) return
        _state.update {
            val next = if (it.aspectRatio == AspectRatio.RATIO_4_3) {
                AspectRatio.RATIO_16_9
            } else {
                AspectRatio.RATIO_4_3
            }
            it.copy(aspectRatio = next)
        }
    }

    fun setUserZoomRatio(ratio: Float) {
        val st = _state.value
        val clamped = ratio.coerceIn(st.minZoomRatio, st.maxZoomRatio)
        _state.update {
            it.copy(
                desiredZoomByLens = it.desiredZoomByLens + (it.lensFacing to clamped),
                currentZoomRatio = clamped
            )
        }
        activeCamera?.cameraControl?.setZoomRatio(clamped)
    }

    fun setUserExposureIndex(index: Int) {
        val range = _state.value.exposureRange
        if (range.first >= range.last) return
        val clamped = index.coerceIn(range)
        _state.update { it.copy(desiredExposureIndex = clamped) }
        activeCamera?.cameraControl?.setExposureCompensationIndex(clamped)
    }

    fun triggerFocusAndMetering(point: MeteringPoint) {
        val cam = activeCamera ?: return
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        )
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    /**
     * Re-applies the user's saved zoom ratio, exposure compensation, and torch
     * whenever the Activity resumes or camera HAL reopens.
     */
    fun reapplyHardwareSettings() {
        val cam = activeCamera ?: return
        val st = _state.value
        val zoomState = cam.cameraInfo.zoomState.value
        val minZ = zoomState?.minZoomRatio ?: st.minZoomRatio
        val maxZ = zoomState?.maxZoomRatio ?: st.maxZoomRatio
        val targetZoom = st.desiredZoomForCurrentLens.coerceIn(minZ, maxZ)

        cam.cameraControl.setZoomRatio(targetZoom)

        val expState = cam.cameraInfo.exposureState
        if (expState.isExposureCompensationSupported) {
            val range = expState.exposureCompensationRange
            val targetExp = st.desiredExposureIndex.coerceIn(range.lower, range.upper)
            cam.cameraControl.setExposureCompensationIndex(targetExp)
        }

        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(st.captureMode == CaptureMode.VIDEO && st.torchEnabled)
        }

        activeImageCapture?.flashMode = st.flashMode

        // Re-check briefly after HAL finishes reopening (prevents Qualcomm/HyperOS 1.0x snap-back)
        scope.launch {
            delay(180)
            val currentCam = activeCamera ?: return@launch
            val currentDesired = _state.value.desiredZoomForCurrentLens
            val zs = currentCam.cameraInfo.zoomState.value
            if (zs != null) {
                val clamped = currentDesired.coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                if (abs(zs.zoomRatio - clamped) > 0.05f) {
                    currentCam.cameraControl.setZoomRatio(clamped)
                }
            }
        }
    }

    /**
     * Binds Preview + ImageCapture + VideoCapture to the Activity's lifecycle when NOT recording.
     */
    fun bindForInteractivePreview(lifecycleOwner: LifecycleOwner) {
        if (isBoundToRecordingService || _state.value.isRecording || _state.value.isStartingRecording) {
            // Recording service owns CameraX right now; just make sure preview surface is attached.
            currentSurfaceProvider?.let { activePreview?.surfaceProvider = it }
            return
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        val mainExecutor = ContextCompat.getMainExecutor(appContext)

        cameraProviderFuture.addListener({
            if (isBoundToRecordingService || _state.value.isRecording || _state.value.isStartingRecording) {
                return@addListener
            }
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val st = _state.value
                val selector = CameraSelector.Builder()
                    .requireLensFacing(st.lensFacing)
                    .build()

                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(
                        AspectRatioStrategy(
                            st.aspectRatio,
                            AspectRatioStrategy.FALLBACK_RULE_AUTO
                        )
                    )
                    .build()

                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = currentSurfaceProvider }

                val imgCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(resolutionSelector)
                    .setFlashMode(st.flashMode)
                    .build()

                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.FHD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                        )
                    )
                    .build()
                val vidCapture = VideoCapture.withOutput(recorder)

                cameraProvider.unbindAll()
                val boundCamera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imgCapture,
                    vidCapture
                )

                activeCamera = boundCamera
                activePreview = preview
                activeImageCapture = imgCapture
                observeCameraInfo(boundCamera, lifecycleOwner)
                reapplyHardwareSettings()
            }.onFailure {
                postStatusMessage("相机初始化失败: ${it.localizedMessage ?: "未知错误"}")
            }
        }, mainExecutor)
    }

    fun startBackgroundSafeRecording(hasAudioPermission: Boolean) {
        if (_state.value.isRecording || _state.value.isStartingRecording) return
        _state.update { it.copy(isStartingRecording = true) }

        val intent = Intent(appContext, CameraRecordingService::class.java).apply {
            action = CameraRecordingService.ACTION_START
            putExtra(CameraRecordingService.EXTRA_HAS_AUDIO, hasAudioPermission)
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    @SuppressLint("MissingPermission")
    internal fun bindAndStartRecordingInService(
        serviceLifecycleOwner: LifecycleOwner,
        hasAudioPermission: Boolean,
        onTickNotification: (durationMs: Long, isPaused: Boolean) -> Unit,
        onRecordingFinished: () -> Unit
    ) {
        isBoundToRecordingService = true
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        val mainExecutor = ContextCompat.getMainExecutor(appContext)

        cameraProviderFuture.addListener({
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val st = _state.value
                val selector = CameraSelector.Builder()
                    .requireLensFacing(st.lensFacing)
                    .build()

                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(
                        AspectRatioStrategy(
                            st.aspectRatio,
                            AspectRatioStrategy.FALLBACK_RULE_AUTO
                        )
                    )
                    .build()

                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = currentSurfaceProvider }

                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            Quality.FHD,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                        )
                    )
                    .build()
                val vidCapture = VideoCapture.withOutput(recorder)

                cameraProvider.unbindAll()
                val boundCamera = cameraProvider.bindToLifecycle(
                    serviceLifecycleOwner,
                    selector,
                    preview,
                    vidCapture
                )

                activeCamera = boundCamera
                activePreview = preview
                activeImageCapture = null
                observeCameraInfo(boundCamera, serviceLifecycleOwner)
                reapplyHardwareSettings()

                val targetFile = repository.createVideoFile()
                val outputOptions = FileOutputOptions.Builder(targetFile).build()
                val pendingRecording = vidCapture.output
                    .prepareRecording(appContext, outputOptions)
                    .let { if (hasAudioPermission) it.withAudioEnabled() else it }

                var lastNotifiedSec = -1L

                activeRecording = pendingRecording.start(mainExecutor) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            _state.update {
                                it.copy(
                                    isRecording = true,
                                    isStartingRecording = false,
                                    isPaused = false,
                                    recordingDurationMs = 0L
                                )
                            }
                            onTickNotification(0L, false)
                        }

                        is VideoRecordEvent.Pause -> {
                            _state.update { it.copy(isPaused = true) }
                            onTickNotification(_state.value.recordingDurationMs, true)
                        }

                        is VideoRecordEvent.Resume -> {
                            _state.update { it.copy(isPaused = false) }
                            onTickNotification(_state.value.recordingDurationMs, false)
                        }

                        is VideoRecordEvent.Status -> {
                            val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                            _state.update { it.copy(recordingDurationMs = durationMs) }
                            val sec = durationMs / 1000L
                            if (sec != lastNotifiedSec) {
                                lastNotifiedSec = sec
                                onTickNotification(durationMs, _state.value.isPaused)
                            }
                        }

                        is VideoRecordEvent.Finalize -> {
                            val finalDurationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                            activeRecording = null
                            isBoundToRecordingService = false
                            _state.update {
                                it.copy(
                                    isRecording = false,
                                    isStartingRecording = false,
                                    isPaused = false,
                                    recordingDurationMs = 0L,
                                    handbackTrigger = it.handbackTrigger + 1
                                )
                            }

                            if (!event.hasError()) {
                                scope.launch {
                                    repository.registerCapturedVideo(targetFile, finalDurationMs)
                                    postStatusMessage("视频已存入私有暗房")
                                }
                            } else {
                                targetFile.delete()
                                postStatusMessage("录像保存失败")
                            }
                            onRecordingFinished()
                        }
                    }
                }
            }.onFailure {
                isBoundToRecordingService = false
                activeRecording = null
                _state.update {
                    it.copy(
                        isRecording = false,
                        isStartingRecording = false,
                        isPaused = false,
                        handbackTrigger = it.handbackTrigger + 1
                    )
                }
                postStatusMessage("无法启动录像: ${it.localizedMessage ?: "未知错误"}")
                onRecordingFinished()
            }
        }, mainExecutor)
    }

    fun togglePauseRecording() {
        val rec = activeRecording ?: return
        if (_state.value.isPaused) rec.resume() else rec.pause()
    }

    fun stopRecording() {
        val rec = activeRecording
        if (rec != null) {
            rec.stop()
        } else if (isBoundToRecordingService) {
            isBoundToRecordingService = false
            _state.update {
                it.copy(
                    isRecording = false,
                    isStartingRecording = false,
                    isPaused = false,
                    handbackTrigger = it.handbackTrigger + 1
                )
            }
        }
    }

    fun captureSinglePhoto(onComplete: (Boolean) -> Unit = {}) {
        val capture = activeImageCapture ?: run {
            onComplete(false)
            return
        }
        val targetFile = repository.createPhotoFile()
        val outputOptions = ImageCapture.OutputFileOptions.Builder(targetFile).build()

        capture.takePicture(
            outputOptions,
            captureExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        repository.registerCapturedPhoto(targetFile)
                        onComplete(true)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    targetFile.delete()
                    postStatusMessage("拍照失败: ${exception.localizedMessage ?: "请重试"}")
                    onComplete(false)
                }
            }
        )
    }

    fun setBurstFlashOverride(disableFlash: Boolean) {
        val capture = activeImageCapture ?: return
        capture.flashMode = if (disableFlash) ImageCapture.FLASH_MODE_OFF else _state.value.flashMode
    }

    suspend fun captureBurstFrame(targetFile: File): Boolean {
        val capture = activeImageCapture ?: return false
        return suspendCancellableCoroutine { cont ->
            val outputOptions = ImageCapture.OutputFileOptions.Builder(targetFile).build()
            capture.takePicture(
                outputOptions,
                captureExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        targetFile.delete()
                        if (cont.isActive) cont.resume(false)
                    }
                }
            )
        }
    }

    private fun applyTorch(enabled: Boolean) {
        activeCamera?.let {
            if (it.cameraInfo.hasFlashUnit()) {
                it.cameraControl.enableTorch(enabled)
            }
        }
    }

    private fun observeCameraInfo(boundCamera: Camera, owner: LifecycleOwner) {
        boundCamera.cameraInfo.zoomState.observe(owner) { zoomState ->
            if (zoomState != null) {
                _state.update {
                    it.copy(
                        currentZoomRatio = zoomState.zoomRatio,
                        minZoomRatio = zoomState.minZoomRatio,
                        maxZoomRatio = zoomState.maxZoomRatio
                    )
                }
            }
        }

        val expState = boundCamera.cameraInfo.exposureState
        if (expState.isExposureCompensationSupported) {
            val range = expState.exposureCompensationRange
            _state.update {
                it.copy(
                    exposureRange = range.lower..range.upper,
                    desiredExposureIndex = it.desiredExposureIndex.coerceIn(range.lower, range.upper)
                )
            }
        } else {
            _state.update {
                it.copy(
                    exposureRange = 0..0,
                    desiredExposureIndex = 0
                )
            }
        }
    }
}
