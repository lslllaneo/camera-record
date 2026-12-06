package com.record.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.Log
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
import com.record.camera.data.AppSettings
import com.record.camera.data.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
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

    // Live auto-capture state (survives backgrounding via AutoCaptureService)
    val isAutoCapturing: Boolean = false,
    val isAutoCapturePaused: Boolean = false,
    val autoCapturedCount: Int = 0,
    val autoMaxShots: Int = 0,
    val autoNextShotInSec: Int = 0,
    val autoIntervalSec: Int = 5,
    val autoShotsPerRound: Int = 2,

    // Rebind signal when Foreground Service finishes and hands camera back to Activity
    val handbackTrigger: Int = 0,
    val statusMessage: String? = null
) {
    val desiredZoomForCurrentLens: Float
        get() = desiredZoomByLens[lensFacing] ?: 1f
}

class CameraSessionManager(
    private val appContext: Context,
    private val repository: MediaRepository,
    private val appSettings: AppSettings
) {
    private val TAG = "VelumCamera"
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
    private var activeVideoCapture: VideoCapture<Recorder>? = null

    @Volatile
    private var activeRecording: Recording? = null

    @Volatile
    private var currentSurfaceProvider: Preview.SurfaceProvider? = null

    @Volatile
    internal var isBoundToRecordingService: Boolean = false
        private set

    /**
     * True while the floating overlay window owns CameraX. The Activity must not
     * rebind while this is set, otherwise it would steal the camera from the overlay.
     */
    @Volatile
    var isBoundToOverlay: Boolean = false
        private set

    @Volatile
    internal var isBoundToAutoCaptureService: Boolean = false
        private set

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
        if (!appSettings.state.value.flashAllowed) {
            forceDisableFlash()
            postStatusMessage("闪光灯默认关闭，可在设置中开启")
            return
        }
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

    fun forceDisableFlash() {
        applyTorch(false)
        activeImageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
        _state.update {
            it.copy(
                flashMode = ImageCapture.FLASH_MODE_OFF,
                torchEnabled = false
            )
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

    fun cycleQuickZoom(): Float {
        val st = _state.value
        val stops = buildList {
            if (st.minZoomRatio <= 0.75f) add(st.minZoomRatio)
            add(1f.coerceIn(st.minZoomRatio, st.maxZoomRatio))
            if (st.maxZoomRatio >= 1.9f) add(2f.coerceAtMost(st.maxZoomRatio))
            if (st.maxZoomRatio >= 2.9f) add(3f.coerceAtMost(st.maxZoomRatio))
        }.distinctBy { (it * 10f).toInt() }

        if (stops.size <= 1) return st.currentZoomRatio
        val current = st.currentZoomRatio
        val next = stops.firstOrNull { it > current + 0.15f } ?: stops.first()
        setUserZoomRatio(next)
        return next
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

        val allowFlash = appSettings.state.value.flashAllowed && !isBoundToAutoCaptureService
        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(allowFlash && st.captureMode == CaptureMode.VIDEO && st.torchEnabled)
        }

        activeImageCapture?.flashMode = if (allowFlash) st.flashMode else ImageCapture.FLASH_MODE_OFF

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
        if (isBoundToOverlay) return
        if (isBoundToAutoCaptureService || _state.value.isAutoCapturing) {
            currentSurfaceProvider?.let { activePreview?.surfaceProvider = it }
            return
        }
        if (isBoundToRecordingService || _state.value.isRecording || _state.value.isStartingRecording) {
            // Recording service owns CameraX right now; just make sure preview surface is attached.
            currentSurfaceProvider?.let { activePreview?.surfaceProvider = it }
            return
        }

        bindCamera(
            owner = lifecycleOwner,
            includeImageCapture = true,
            guard = {
                !isBoundToOverlay && !isBoundToRecordingService && !isBoundToAutoCaptureService &&
                    !_state.value.isRecording && !_state.value.isStartingRecording && !_state.value.isAutoCapturing
            },
            onFailure = {
                postStatusMessage("相机初始化失败: ${it.localizedMessage ?: "未知错误"}")
            }
        )
    }

    /**
     * Binds Preview + ImageCapture (no VideoCapture encoder overhead, flash strictly OFF)
     * to [AutoCaptureService] for silent background interval shooting.
     */
    internal fun bindForAutoCapture(
        serviceLifecycleOwner: LifecycleOwner,
        onReady: (Boolean) -> Unit = {}
    ) {
        if (isBoundToRecordingService || isBoundToOverlay || _state.value.isRecording || _state.value.isStartingRecording) {
            onReady(false)
            return
        }

        currentSurfaceProvider = null
        isBoundToAutoCaptureService = true
        bindCamera(
            owner = serviceLifecycleOwner,
            includeImageCapture = true,
            includeVideoCapture = false,
            attachPreview = false,
            forceFlashOff = true,
            guard = { isBoundToAutoCaptureService && !isBoundToRecordingService && !isBoundToOverlay },
            onReady = { ready ->
                if (!ready) isBoundToAutoCaptureService = false
                onReady(ready)
            },
            onFailure = {
                isBoundToAutoCaptureService = false
                onReady(false)
            }
        )
    }

    internal fun updateAutoCaptureState(
        isCapturing: Boolean,
        isPaused: Boolean,
        capturedCount: Int,
        maxShots: Int,
        nextShotInSec: Int,
        intervalSec: Int,
        shotsPerRound: Int
    ) {
        _state.update {
            it.copy(
                isAutoCapturing = isCapturing,
                isAutoCapturePaused = isPaused,
                autoCapturedCount = capturedCount,
                autoMaxShots = maxShots,
                autoNextShotInSec = nextShotInSec,
                autoIntervalSec = intervalSec,
                autoShotsPerRound = shotsPerRound
            )
        }
    }

    internal fun unbindAutoCapture(triggerHandback: Boolean = true) {
        val wasBound = isBoundToAutoCaptureService
        isBoundToAutoCaptureService = false
        _state.update {
            it.copy(
                isAutoCapturing = false,
                isAutoCapturePaused = false,
                autoNextShotInSec = 0
            )
        }
        if (!wasBound && (isBoundToOverlay || isBoundToRecordingService)) {
            return
        }
        if (!wasBound && activeCamera == null) {
            if (triggerHandback) {
                _state.update { it.copy(handbackTrigger = it.handbackTrigger + 1) }
            }
            return
        }
        activePreview?.surfaceProvider = null
        activeCamera = null
        activePreview = null
        activeImageCapture = null
        activeVideoCapture = null
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        cameraProviderFuture.addListener(
            {
                if (activeCamera == null && !isBoundToOverlay && !isBoundToRecordingService && !isBoundToAutoCaptureService) {
                    runCatching { cameraProviderFuture.get().unbindAll() }
                }
                if (triggerHandback) {
                    _state.update { it.copy(handbackTrigger = it.handbackTrigger + 1) }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    /**
     * Binds Preview + ImageCapture + VideoCapture to the floating overlay service.
     * The overlay becomes the sole camera host until [unbindOverlay] is called.
     *
     * When [hasVisiblePreview] is false (docked stealth mode), Preview's surfaceProvider
     * is intentionally left null so CameraX opens CaptureSession immediately for
     * ImageCapture/VideoCapture instead of stalling on a GONE PreviewView's SurfaceTexture.
     */
    fun bindForOverlay(
        lifecycleOwner: LifecycleOwner,
        hasVisiblePreview: Boolean = true,
        onReady: (Boolean) -> Unit = {}
    ) {
        if (isBoundToRecordingService || isBoundToAutoCaptureService ||
            (_state.value.isRecording && !isBoundToOverlay)
        ) {
            onReady(false)
            return
        }

        if (!hasVisiblePreview) {
            currentSurfaceProvider = null
        }

        isBoundToOverlay = true
        bindCamera(
            owner = lifecycleOwner,
            includeImageCapture = true,
            attachPreview = hasVisiblePreview,
            guard = { isBoundToOverlay && !isBoundToRecordingService && !isBoundToAutoCaptureService },
            onReady = { ready ->
                if (!ready && !_state.value.isRecording && !_state.value.isStartingRecording) {
                    isBoundToOverlay = false
                }
                onReady(ready)
            },
            onFailure = {
                if (!_state.value.isRecording && !_state.value.isStartingRecording) {
                    isBoundToOverlay = false
                }
                onReady(false)
            }
        )
    }

    fun unbindOverlay(triggerHandback: Boolean = true) {
        val wasBound = isBoundToOverlay
        isBoundToOverlay = false
        if (!wasBound && (isBoundToAutoCaptureService || isBoundToRecordingService)) {
            return
        }
        if (!wasBound && activeCamera == null) {
            if (triggerHandback) {
                _state.update { it.copy(handbackTrigger = it.handbackTrigger + 1) }
            }
            return
        }
        activePreview?.surfaceProvider = null
        activeCamera = null
        activePreview = null
        activeImageCapture = null
        activeVideoCapture = null
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        cameraProviderFuture.addListener(
            {
                if (activeCamera == null && !isBoundToOverlay && !isBoundToRecordingService && !isBoundToAutoCaptureService) {
                    runCatching { cameraProviderFuture.get().unbindAll() }
                }
                if (triggerHandback) {
                    _state.update { it.copy(handbackTrigger = it.handbackTrigger + 1) }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    /**
     * Stops overlay recording (if any) first, then releases CameraX so the Activity
     * can take the camera back.
     */
    fun unbindOverlayGracefully() {
        val st = _state.value
        if (isBoundToOverlay && (st.isRecording || st.isStartingRecording)) {
            stopRecording()
            scope.launch {
                withTimeoutOrNull(2500L) {
                    state.first { !it.isRecording && !it.isStartingRecording }
                }
                unbindOverlay(triggerHandback = true)
            }
        } else {
            unbindOverlay(triggerHandback = true)
        }
    }

    /**
     * Shared CameraX binding used by the Activity, the recording service and the overlay.
     */
    private fun bindCamera(
        owner: LifecycleOwner,
        includeImageCapture: Boolean,
        includeVideoCapture: Boolean = true,
        attachPreview: Boolean = true,
        forceFlashOff: Boolean = false,
        guard: () -> Boolean = { true },
        onReady: (Boolean) -> Unit = {},
        onFailure: (Throwable) -> Unit = {}
    ) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        val mainExecutor = ContextCompat.getMainExecutor(appContext)

        cameraProviderFuture.addListener({
            if (!guard()) {
                onReady(false)
                return@addListener
            }
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                val st = _state.value
                val allowFlash = !forceFlashOff && appSettings.state.value.flashAllowed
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
                    .also { it.surfaceProvider = if (attachPreview) currentSurfaceProvider else null }

                val imgCapture = if (includeImageCapture) {
                    ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setResolutionSelector(resolutionSelector)
                        .setFlashMode(if (allowFlash) st.flashMode else ImageCapture.FLASH_MODE_OFF)
                        .build()
                } else {
                    null
                }

                val vidCapture = if (includeVideoCapture) {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.fromOrderedList(
                                listOf(Quality.FHD, Quality.HD, Quality.SD),
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                            )
                        )
                        .build()
                    VideoCapture.withOutput(recorder)
                } else {
                    null
                }

                val useCases = mutableListOf<androidx.camera.core.UseCase>(preview)
                vidCapture?.let { useCases.add(it) }
                imgCapture?.let { useCases.add(it) }

                cameraProvider.unbindAll()
                val boundCamera = cameraProvider.bindToLifecycle(
                    owner,
                    selector,
                    *useCases.toTypedArray()
                )

                activeCamera = boundCamera
                activePreview = preview
                activeImageCapture = imgCapture
                activeVideoCapture = vidCapture
                observeCameraInfo(boundCamera, owner)
                reapplyHardwareSettings()
                onReady(true)
            }.onFailure {
                Log.w(TAG, "CameraX binding failed", it)
                onFailure(it)
            }
        }, mainExecutor)
    }

    fun startBackgroundSafeRecording(hasAudioPermission: Boolean) {
        if (isBoundToOverlay) {
            postStatusMessage("请先关闭悬浮窗相机")
            return
        }
        if (isBoundToAutoCaptureService || _state.value.isAutoCapturing) {
            postStatusMessage("请先停止自动盲拍")
            return
        }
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

        bindCamera(
            owner = serviceLifecycleOwner,
            includeImageCapture = false,
            attachPreview = currentSurfaceProvider != null,
            guard = { isBoundToRecordingService && !isBoundToOverlay && !isBoundToAutoCaptureService },
            onReady = {
                val vidCapture = activeVideoCapture
                if (vidCapture == null) {
                    failRecordingStart(null, onRecordingFinished)
                } else {
                    beginRecording(
                        vidCapture = vidCapture,
                        hasAudioPermission = hasAudioPermission,
                        onTickNotification = onTickNotification,
                        onRecordingFinished = onRecordingFinished
                    )
                }
            },
            onFailure = { failRecordingStart(it, onRecordingFinished) }
        )
    }

    /**
     * Starts recording directly on the overlay-owned VideoCapture, without a
     * separate foreground service, so the floating window can record.
     */
    @SuppressLint("MissingPermission")
    fun startOverlayRecording(
        hasAudioPermission: Boolean,
        onTickNotification: (durationMs: Long, isPaused: Boolean) -> Unit,
        onRecordingFinished: () -> Unit
    ) {
        val st = _state.value
        if (!isBoundToOverlay || st.isRecording || st.isStartingRecording) {
            onRecordingFinished()
            return
        }
        val vidCapture = activeVideoCapture
        if (vidCapture == null) {
            postStatusMessage("相机尚未就绪")
            onRecordingFinished()
            return
        }
        _state.update { it.copy(isStartingRecording = true) }
        beginRecording(
            vidCapture = vidCapture,
            hasAudioPermission = hasAudioPermission,
            onTickNotification = onTickNotification,
            onRecordingFinished = onRecordingFinished
        )
    }

    @SuppressLint("MissingPermission")
    private fun beginRecording(
        vidCapture: VideoCapture<Recorder>,
        hasAudioPermission: Boolean,
        onTickNotification: (durationMs: Long, isPaused: Boolean) -> Unit,
        onRecordingFinished: () -> Unit
    ) {
        val mainExecutor = ContextCompat.getMainExecutor(appContext)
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
                    val shouldHandback = !isBoundToOverlay
                    _state.update {
                        it.copy(
                            isRecording = false,
                            isStartingRecording = false,
                            isPaused = false,
                            recordingDurationMs = 0L,
                            handbackTrigger = if (shouldHandback) it.handbackTrigger + 1 else it.handbackTrigger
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
    }

    private fun failRecordingStart(
        error: Throwable?,
        onRecordingFinished: () -> Unit
    ) {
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
        if (error != null) {
            postStatusMessage("无法启动录像: ${error.localizedMessage ?: "未知错误"}")
        } else {
            postStatusMessage("无法启动录像: 相机未就绪")
        }
        onRecordingFinished()
    }

    fun togglePauseRecording() {
        val rec = activeRecording ?: return
        if (_state.value.isPaused) rec.resume() else rec.pause()
    }

    fun stopRecording(): Boolean {
        val rec = activeRecording
        if (rec != null) {
            rec.stop()
            return true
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
        return false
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
                    scope.launch {
                        postStatusMessage("拍照失败: ${exception.localizedMessage ?: "请重试"}")
                        onComplete(false)
                    }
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
