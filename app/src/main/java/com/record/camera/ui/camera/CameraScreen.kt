package com.record.camera.ui.camera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.record.camera.VelumApplication
import com.record.camera.camera.AudioRecordingManager
import com.record.camera.camera.AudioRecordingService
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.CameraSessionManager
import com.record.camera.camera.CaptureMode
import com.record.camera.camera.FloatingCameraService
import com.record.camera.camera.QuickSettingsTiles
import com.record.camera.camera.TimerOption
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.ui.components.VelumGlassPill
import com.record.camera.ui.components.rememberVelumHaptic
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.util.hasAudioPermission
import com.record.camera.util.hasCameraPermission
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun CameraScreen(
    repository: MediaRepository,
    sessionManager: CameraSessionManager,
    audioManager: AudioRecordingManager,
    volumeShutterEvents: SharedFlow<Unit> = remember { MutableSharedFlow() },
    onOpenGallery: () -> Unit
) {
    val context = LocalContext.current

    fun buildRequestedPermissions(): Array<String> = buildList {
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    var hasCameraPermission by remember { mutableStateOf(context.hasCameraPermission()) }
    var hasAudioPermission by remember { mutableStateOf(context.hasAudioPermission()) }
    var pendingAudioStartAfterGrant by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true || context.hasCameraPermission()
        val audioGranted = result[Manifest.permission.RECORD_AUDIO] == true || context.hasAudioPermission()
        hasAudioPermission = audioGranted
        if (pendingAudioStartAfterGrant) {
            pendingAudioStartAfterGrant = false
            if (audioGranted) {
                audioManager.startBackgroundRecording()
            } else {
                audioManager.postStatusMessage("需要麦克风权限才能录音")
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(buildRequestedPermissions())
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionPlaceholder(
            onRequestPermission = { permissionLauncher.launch(buildRequestedPermissions()) },
            onOpenSettings = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            }
        )
        return
    }

    val latestMedia by repository.observeLatest().collectAsStateWithLifecycle(initialValue = null)
    val unexportedCount by repository.observeUnexportedCount().collectAsStateWithLifecycle(initialValue = 0)

    CameraCaptureContent(
        sessionManager = sessionManager,
        audioManager = audioManager,
        hasAudioPermission = hasAudioPermission,
        volumeShutterEvents = volumeShutterEvents,
        onRequestAudioAndNotifyPermissions = { autoStartAudio ->
            val extraPerms = buildList {
                if (!hasAudioPermission) add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (extraPerms.isNotEmpty()) {
                if (autoStartAudio && !hasAudioPermission) {
                    pendingAudioStartAfterGrant = true
                }
                permissionLauncher.launch(extraPerms.toTypedArray())
            }
        },
        latestMedia = latestMedia,
        unexportedCount = unexportedCount,
        onOpenGallery = onOpenGallery
    )
}

@Composable
private fun CameraCaptureContent(
    sessionManager: CameraSessionManager,
    audioManager: AudioRecordingManager,
    hasAudioPermission: Boolean,
    volumeShutterEvents: SharedFlow<Unit>,
    onRequestAudioAndNotifyPermissions: (autoStartAudio: Boolean) -> Unit,
    latestMedia: MediaItemEntity?,
    unexportedCount: Int,
    onOpenGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val performHaptic = rememberVelumHaptic()
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { (context.applicationContext as VelumApplication).appSettings }
    val settings by appSettings.state.collectAsStateWithLifecycle()
    val state by sessionManager.state.collectAsStateWithLifecycle()
    val audioState by audioManager.state.collectAsStateWithLifecycle()
    val isAudioMode = state.captureMode == CaptureMode.AUDIO

    var showQuickDrawer by remember { mutableStateOf(false) }
    var showAutoCaptureSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    var isBursting by remember { mutableStateOf(false) }
    var burstCount by remember { mutableIntStateOf(0) }
    val burstKeepRunning = remember { AtomicBoolean(false) }
    var burstJob by remember { mutableStateOf<Job?>(null) }

    var countdownRemaining by remember { mutableIntStateOf(0) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTriggerId by remember { mutableLongStateOf(0L) }
    var isAdjustingExposure by remember { mutableStateOf(false) }

    var showShutterFlash by remember { mutableStateOf(false) }
    var flipRotation by remember { mutableFloatStateOf(0f) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(state.isRecording, audioState.isRecording, isBursting, state.isAutoCapturing, isAudioMode) {
        if (state.isRecording || (isAudioMode && audioState.isRecording) || isBursting || state.isAutoCapturing) {
            showQuickDrawer = false
        }
    }

    DisposableEffect(previewView) {
        val provider = previewView.surfaceProvider
        sessionManager.attachPreviewSurface(provider)
        onDispose {
            burstKeepRunning.set(false)
            burstJob?.cancel()
            countdownJob?.cancel()
            sessionManager.detachPreviewSurface(provider)
        }
    }

    LaunchedEffect(
        isAudioMode,
        state.lensFacing,
        state.aspectRatio,
        state.handbackTrigger,
        settings.photoQuality,
        settings.videoQuality,
        settings.videoBitrate
    ) {
        if (isAudioMode) {
            if (!state.isRecording && !state.isStartingRecording && !state.isAutoCapturing) {
                sessionManager.unbindInteractivePreview()
            }
        } else {
            sessionManager.attachPreviewSurface(previewView.surfaceProvider)
            if (!state.isRecording && !state.isStartingRecording && !state.isAutoCapturing) {
                sessionManager.bindForInteractivePreview(lifecycleOwner)
            }
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sessionManager.attachPreviewSurface(previewView.surfaceProvider)
                val cur = sessionManager.state.value
                if (cur.captureMode != CaptureMode.AUDIO &&
                    !cur.isRecording && !cur.isStartingRecording && !cur.isAutoCapturing
                ) {
                    sessionManager.reapplyHardwareSettings()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage != null) {
            delay(2200)
            sessionManager.clearStatusMessage()
        }
    }

    LaunchedEffect(audioState.statusMessage) {
        if (audioState.statusMessage != null) {
            delay(2200)
            audioManager.clearStatusMessage()
        }
    }

    LaunchedEffect(focusTriggerId, state.desiredExposureIndex, isAdjustingExposure) {
        if (focusPoint != null && !isAdjustingExposure) {
            delay(2800)
            focusPoint = null
        }
    }

    fun launchFloatingCamera() {
        FloatingCameraService.start(context)
        (context as? Activity)?.moveTaskToBack(true)
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            launchFloatingCamera()
        } else {
            sessionManager.postStatusMessage("未授予悬浮窗权限")
        }
    }

    fun openFloatingCamera() {
        if (state.isRecording || state.isStartingRecording || isBursting || state.isAutoCapturing) {
            sessionManager.postStatusMessage("请先结束当前拍摄")
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            runCatching { overlayPermissionLauncher.launch(settingsIntent) }
                .onFailure { sessionManager.postStatusMessage("当前设备不支持悬浮窗") }
            return
        }
        launchFloatingCamera()
    }

    fun triggerFlipLens() {
        if (isBursting || state.isRecording || state.isStartingRecording || state.isAutoCapturing) return
        performHaptic(HapticFeedbackType.TextHandleMove)
        flipRotation += 180f
        sessionManager.toggleLensFacing()
    }

    fun switchCaptureMode(newMode: CaptureMode) {
        if (state.captureMode == newMode) return
        if (state.isRecording || state.isStartingRecording || isBursting || countdownRemaining > 0) return
        performHaptic(HapticFeedbackType.TextHandleMove)
        sessionManager.setCaptureMode(newMode)
    }

    fun capturePhotoNow() {
        performHaptic(HapticFeedbackType.LongPress)
        showShutterFlash = true
        scope.launch {
            delay(100)
            showShutterFlash = false
        }
        sessionManager.captureSinglePhoto()
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        countdownRemaining = 0
        sessionManager.postStatusMessage("已取消倒计时")
    }

    fun startBurstCapture() {
        if (isBursting || state.isRecording || state.isStartingRecording || state.isAutoCapturing || countdownRemaining > 0) return
        showQuickDrawer = false
        isBursting = true
        burstCount = 0
        burstKeepRunning.set(true)

        burstJob = scope.launch {
            var captured = 0
            try {
                captured = sessionManager.captureBurstSequence(
                    shouldContinue = { isActive && burstKeepRunning.get() },
                    onFrameCaptured = { count ->
                        burstCount = count
                        performHaptic(HapticFeedbackType.TextHandleMove)
                    }
                )
            } finally {
                isBursting = false
                if (captured > 1) {
                    sessionManager.postStatusMessage("连拍完成 · 共 $captured 张存入暗房")
                }
                burstCount = 0
            }
        }
    }

    fun stopBurstCapture() {
        burstKeepRunning.set(false)
    }

    fun stopAudioRecordingNow() {
        AudioRecordingService.requestStop(context)
        if (!AudioRecordingService.isRunning) {
            audioManager.stopRecording()
        }
    }

    fun onShutterSingleTap() {
        if (countdownRemaining > 0) {
            cancelCountdown()
            return
        }
        if (state.captureMode == CaptureMode.AUDIO) {
            if (audioState.isStarting) return
            showQuickDrawer = false
            performHaptic(HapticFeedbackType.LongPress)
            if (audioState.isRecording) {
                stopAudioRecordingNow()
            } else if (state.isRecording || state.isStartingRecording) {
                audioManager.postStatusMessage("录像进行中，请先停止录像")
            } else if (!hasAudioPermission) {
                onRequestAudioAndNotifyPermissions(true)
            } else {
                onRequestAudioAndNotifyPermissions(false)
                audioManager.startBackgroundRecording()
            }
            return
        }
        if (state.isAutoCapturing) {
            sessionManager.postStatusMessage("请先停止自动盲拍")
            return
        }
        if (isBursting || state.isStartingRecording) return
        showQuickDrawer = false
        if (state.captureMode == CaptureMode.VIDEO) {
            performHaptic(HapticFeedbackType.LongPress)
            if (state.isRecording) {
                sessionManager.stopRecording()
            } else if (audioState.isRecording || audioState.isStarting || AudioRecordingService.isRunning) {
                sessionManager.postStatusMessage("录音进行中，请先停止录音")
            } else {
                onRequestAudioAndNotifyPermissions(false)
                sessionManager.startBackgroundSafeRecording(hasAudioPermission)
            }
            return
        }
        if (state.timerOption == TimerOption.OFF) {
            capturePhotoNow()
        } else {
            countdownJob?.cancel()
            countdownJob = scope.launch {
                for (sec in state.timerOption.seconds downTo 1) {
                    countdownRemaining = sec
                    performHaptic(HapticFeedbackType.TextHandleMove)
                    delay(1000)
                }
                countdownRemaining = 0
                countdownJob = null
                capturePhotoNow()
            }
        }
    }

    val currentOnSingleTap by rememberUpdatedState(::onShutterSingleTap)
    val currentOnBurstStart by rememberUpdatedState(::startBurstCapture)
    val currentOnBurstStop by rememberUpdatedState(::stopBurstCapture)

    LaunchedEffect(volumeShutterEvents) {
        volumeShutterEvents.collect { currentOnSingleTap() }
    }

    BindViewfinderGestures(
        previewView = previewView,
        currentZoom = state.currentZoomRatio,
        exposureRange = state.exposureRange,
        exposureIndex = state.desiredExposureIndex,
        focusPoint = focusPoint,
        captureMode = state.captureMode,
        showQuickDrawer = showQuickDrawer,
        canSwipeMode = !state.isRecording && !state.isStartingRecording && !isBursting && countdownRemaining == 0,
        onCloseQuickDrawer = { showQuickDrawer = false },
        onZoomChange = { sessionManager.setUserZoomRatio(it) },
        onExposureChange = { sessionManager.setUserExposureIndex(it) },
        onAdjustingExposureChange = { isAdjustingExposure = it },
        onFocusTap = { offset ->
            val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
            sessionManager.triggerFocusAndMetering(point)
            focusPoint = offset
            focusTriggerId++
        },
        onDoubleTapFlip = { triggerFlipLens() },
        onSwitchMode = { switchCaptureMode(it) }
    )

    val is4by3 = state.aspectRatio == AspectRatio.RATIO_4_3

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val screenW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val screenH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val targetFrameH = (screenW * 4f / 3f).coerceAtMost(screenH)
        val frameTopPx = if (is4by3) ((screenH - targetFrameH) * 0.36f).coerceAtLeast(0f) else 0f
        val frameHeightPx = if (is4by3) targetFrameH else screenH

        // 1. Live CameraX Viewfinder (or Obsidian Audio Stage in AUDIO mode)
        if (!isAudioMode) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            // 2. True 4:3 Framing Mask + Hairline Border
            FramingAspectMask(is4by3 = is4by3, frameTopPx = frameTopPx, targetFrameH = targetFrameH)

            // 3. Rule-of-thirds Grid Overlay
            if (state.showGrid) {
                RuleOfThirdsGrid(topPx = frameTopPx, heightPx = frameHeightPx, modifier = Modifier.fillMaxSize())
            }

            // 4. Shutter Flash Feedback
            AnimatedVisibility(
                visible = showShutterFlash,
                enter = fadeIn(tween(35)),
                exit = fadeOut(tween(130))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.62f))
                )
            }

            // 5. Animated Tap-to-Focus Reticle + Inline Vertical EV Bar
            focusPoint?.let { pt ->
                InlineFocusExposureOverlay(
                    point = pt,
                    triggerId = focusTriggerId,
                    exposureIndex = state.desiredExposureIndex,
                    exposureRange = state.exposureRange,
                    isAdjustingExposure = isAdjustingExposure,
                    screenWidthPx = screenW,
                    screenHeightPx = screenH
                )
            }

            // 6. Countdown Overlay
            CountdownOverlay(countdownRemaining = countdownRemaining)
        } else {
            AudioRecorderStage(
                audioState = audioState,
                audioQuality = settings.audioQuality,
                canSwipeToVideo = !state.isRecording && !state.isStartingRecording && !isBursting && countdownRemaining == 0,
                onSwipeToVideo = { switchCaptureMode(CaptureMode.VIDEO) },
                onTapBackground = { showQuickDrawer = false }
            )
        }

        // 7. Top Bar + Expandable Quick Parameter Drawer
        CameraTopBar(
            state = state,
            audioState = audioState,
            flashAllowed = settings.flashAllowed,
            videoQuality = settings.videoQuality,
            videoBitrate = settings.videoBitrate,
            audioQuality = settings.audioQuality,
            isBursting = isBursting,
            burstCount = burstCount,
            showQuickDrawer = showQuickDrawer,
            onToggleQuickDrawer = { showQuickDrawer = !showQuickDrawer },
            onOpenSettings = {
                showQuickDrawer = false
                showSettingsSheet = true
            },
            onToggleAspectRatio = { sessionManager.toggleAspectRatio() },
            onCycleVideoQuality = { appSettings.setVideoQuality(settings.videoQuality.next()) },
            onCycleVideoBitrate = { appSettings.setVideoBitrate(settings.videoBitrate.next()) },
            onSelectAudioQuality = { option ->
                appSettings.setAudioQuality(option)
                showQuickDrawer = false
            },
            onToggleGrid = { sessionManager.toggleGrid() },
            onCycleTimer = { sessionManager.cycleTimerOption() },
            onCycleFlash = { sessionManager.cycleFlashMode() },
            onToggleAutoCapturePause = { AutoCaptureService.togglePause(context) },
            onStopAutoCapture = { AutoCaptureService.requestStop(context) },
            onToggleAudioPause = { AudioRecordingService.togglePause(context) },
            onStopAudio = { stopAudioRecordingNow() },
            onJumpToAudioMode = { switchCaptureMode(CaptureMode.AUDIO) },
            onHaptic = performHaptic,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // 8. Transient Status Pill Toast
        val activeStatusToast = audioState.statusMessage ?: state.statusMessage
        val toastTopPadding = if (audioState.isRecording && !isAudioMode) 114.dp else 66.dp
        AnimatedVisibility(
            visible = activeStatusToast != null && !isBursting && !showQuickDrawer,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = toastTopPadding)
        ) {
            VelumGlassPill(color = CameraOverlayColors.GlassBgStrong) {
                Text(
                    text = activeStatusToast.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        // 9. Bottom Controls Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 18.dp, top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!isAudioMode) {
                InteractiveZoomBar(
                    currentZoom = state.currentZoomRatio,
                    minZoom = state.minZoomRatio,
                    maxZoom = state.maxZoomRatio,
                    onSelectZoom = { target ->
                        performHaptic(HapticFeedbackType.TextHandleMove)
                        sessionManager.setUserZoomRatio(target)
                    },
                    onScrubZoom = { sessionManager.setUserZoomRatio(it) }
                )
            } else {
                Spacer(modifier = Modifier.height(34.dp))
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!state.isRecording && !state.isStartingRecording && !isBursting && countdownRemaining == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                ) {
                    TopCircleGlassButton(
                        icon = Icons.Rounded.Timelapse,
                        contentDescription = "自动盲拍",
                        onClick = {
                            showQuickDrawer = false
                            showAutoCaptureSheet = true
                        },
                        modifier = Modifier.align(Alignment.CenterStart)
                    )

                    ModeSwitcherPill(
                        mode = state.captureMode,
                        onModeSelected = { switchCaptureMode(it) },
                        modifier = Modifier.align(Alignment.Center)
                    )

                    TopCircleGlassButton(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        contentDescription = "悬浮窗相机",
                        onClick = {
                            showQuickDrawer = false
                            openFloatingCamera()
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(40.dp))
            }

            Spacer(modifier = Modifier.height(14.dp))

            val isActiveShutterRecording = if (isAudioMode) audioState.isRecording else state.isRecording

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                when {
                    state.isRecording -> {
                        DeckCircleActionButton(
                            icon = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (state.isPaused) "继续录制" else "暂停录制",
                            tint = Color.White,
                            onClick = { sessionManager.togglePauseRecording() }
                        )
                    }

                    isAudioMode && audioState.isRecording -> {
                        DeckCircleActionButton(
                            icon = if (audioState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (audioState.isPaused) "继续录音" else "暂停录音",
                            tint = Color.White,
                            onClick = { AudioRecordingService.togglePause(context) }
                        )
                    }

                    else -> {
                        VaultThumbnailButton(
                            latestMedia = latestMedia,
                            unexportedCount = unexportedCount,
                            onClick = { if (!isBursting && !state.isStartingRecording) onOpenGallery() }
                        )
                    }
                }

                ShutterButton(
                    mode = state.captureMode,
                    isRecording = isActiveShutterRecording,
                    isBursting = isBursting,
                    isCountingDown = countdownRemaining > 0,
                    burstCount = burstCount,
                    canBurst = state.captureMode == CaptureMode.PHOTO &&
                        !state.isRecording &&
                        !state.isStartingRecording &&
                        !state.isAutoCapturing &&
                        countdownRemaining == 0,
                    onSingleTap = { currentOnSingleTap() },
                    onBurstStart = { currentOnBurstStart() },
                    onBurstStop = { currentOnBurstStop() }
                )

                when {
                    state.isRecording -> {
                        DeckCircleActionButton(
                            icon = if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "补光灯",
                            tint = if (state.torchEnabled) CameraOverlayColors.Amber else Color.White,
                            onClick = { sessionManager.cycleFlashMode() }
                        )
                    }

                    isAudioMode && audioState.isRecording -> {
                        DeckCircleActionButton(
                            icon = Icons.Rounded.PhotoCamera,
                            contentDescription = "边录边拍",
                            tint = Color.White,
                            onClick = { switchCaptureMode(CaptureMode.PHOTO) }
                        )
                    }

                    isAudioMode -> {
                        DeckCircleActionButton(
                            icon = Icons.Rounded.GraphicEq,
                            contentDescription = "切换录音音质",
                            tint = if (settings.audioQuality != com.record.camera.data.AudioQualityOption.HIGH) {
                                CameraOverlayColors.Amber
                            } else {
                                Color.White
                            },
                            onClick = {
                                performHaptic(HapticFeedbackType.TextHandleMove)
                                val next = settings.audioQuality.next()
                                appSettings.setAudioQuality(next)
                                audioManager.postStatusMessage("录音音质：${next.label} (${next.shortLabel})")
                            }
                        )
                    }

                    else -> {
                        val animatedRotation by animateFloatAsState(
                            targetValue = flipRotation,
                            animationSpec = VelumMotion.snappySpring(),
                            label = "flipRotation"
                        )
                        DeckCircleActionButton(
                            icon = Icons.Rounded.Cameraswitch,
                            contentDescription = "切换镜头",
                            tint = if (isBursting) Color.White.copy(alpha = 0.35f) else Color.White,
                            iconRotation = animatedRotation,
                            onClick = { triggerFlipLens() }
                        )
                    }
                }
            }
        }

        if (showAutoCaptureSheet) {
            AutoCaptureConfigSheet(
                settings = settings,
                onDismiss = { showAutoCaptureSheet = false },
                onStartAndBackground = { intervalSec, shotsPerRound, maxShots, stopOnResume ->
                    showAutoCaptureSheet = false
                    appSettings.updateAutoCaptureConfig(
                        intervalSec = intervalSec,
                        shotsPerRound = shotsPerRound,
                        maxShots = maxShots,
                        stopOnAppResume = stopOnResume
                    )
                    if (state.isRecording || state.isStartingRecording || isBursting) {
                        sessionManager.postStatusMessage("请先结束当前拍摄")
                        return@AutoCaptureConfigSheet
                    }
                    AutoCaptureService.start(context)
                    (context as? Activity)?.moveTaskToBack(true)
                }
            )
        }

        if (showSettingsSheet) {
            CameraSettingsSheet(
                settings = settings,
                onDismiss = { showSettingsSheet = false },
                onThemeModeChange = { appSettings.setThemeMode(it) },
                onPhotoQualityChange = { appSettings.setPhotoQuality(it) },
                onVideoQualityChange = { appSettings.setVideoQuality(it) },
                onVideoBitrateChange = { appSettings.setVideoBitrate(it) },
                onAudioQualityChange = { appSettings.setAudioQuality(it) },
                onFlashAllowedChange = { allowed ->
                    appSettings.setFlashAllowed(allowed)
                    if (!allowed) sessionManager.forceDisableFlash()
                },
                onHapticsEnabledChange = { appSettings.setHapticsEnabled(it) },
                onVolumeKeyShutterChange = { appSettings.setVolumeKeyShutter(it) },
                onFloatingVolumeKeyShortcutChange = { appSettings.setFloatingVolumeKeyShortcut(it) },
                onOpenAutoCaptureConfig = { showAutoCaptureSheet = true },
                onRequestAddQuickTile = {
                    val prompted = QuickSettingsTiles.requestAddTile(context) { msg ->
                        sessionManager.postStatusMessage(msg)
                    }
                    if (!prompted) {
                        sessionManager.postStatusMessage("请下拉状态栏编辑添加 Velum 磁贴")
                    }
                }
            )
        }
    }
}
