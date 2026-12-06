package com.record.camera.ui.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer10
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.record.camera.VelumApplication
import com.record.camera.camera.AutoCaptureService
import com.record.camera.camera.CameraSessionManager
import com.record.camera.camera.CaptureMode
import com.record.camera.camera.FloatingCameraService
import com.record.camera.camera.QuickSettingsTiles
import com.record.camera.camera.TimerOption
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.ui.components.VelumGlassPill
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.util.Formatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_BURST_SHOTS = 30
private const val BURST_HOLD_THRESHOLD_MS = 260L

@Composable
fun CameraScreen(
    repository: MediaRepository,
    sessionManager: CameraSessionManager,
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

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasAudioPermission = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(buildRequestedPermissions())
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionPlaceholder(
            onRequestPermission = {
                permissionLauncher.launch(buildRequestedPermissions())
            },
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
        repository = repository,
        sessionManager = sessionManager,
        hasAudioPermission = hasAudioPermission,
        volumeShutterEvents = volumeShutterEvents,
        onRequestAudioAndNotifyPermissions = {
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
                permissionLauncher.launch(extraPerms.toTypedArray())
            }
        },
        latestMedia = latestMedia,
        unexportedCount = unexportedCount,
        onOpenGallery = onOpenGallery
    )
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun CameraCaptureContent(
    repository: MediaRepository,
    sessionManager: CameraSessionManager,
    hasAudioPermission: Boolean,
    volumeShutterEvents: SharedFlow<Unit>,
    onRequestAudioAndNotifyPermissions: () -> Unit,
    latestMedia: MediaItemEntity?,
    unexportedCount: Int,
    onOpenGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { (context.applicationContext as VelumApplication).appSettings }
    val settings by appSettings.state.collectAsStateWithLifecycle()

    val state by sessionManager.state.collectAsStateWithLifecycle()

    fun performHaptic(type: HapticFeedbackType) {
        if (settings.hapticsEnabled) {
            haptic.performHapticFeedback(type)
        }
    }

    var showQuickDrawer by remember { mutableStateOf(false) }
    var showAutoCaptureSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    // Burst & countdown transient states
    var isBursting by remember { mutableStateOf(false) }
    var burstCount by remember { mutableIntStateOf(0) }
    val burstKeepRunning = remember { AtomicBoolean(false) }
    var burstJob by remember { mutableStateOf<Job?>(null) }

    var countdownRemaining by remember { mutableIntStateOf(0) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }

    // Focus & inline EV drag states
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

    // Close quick drawer if capture starts
    LaunchedEffect(state.isRecording, isBursting, state.isAutoCapturing) {
        if (state.isRecording || isBursting || state.isAutoCapturing) {
            showQuickDrawer = false
        }
    }

    // Attach / detach preview surface without ever stopping background recording!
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

    // Bind CameraX to Activity lifecycle when not recording/auto-capturing
    LaunchedEffect(state.lensFacing, state.aspectRatio, state.handbackTrigger) {
        if (!state.isRecording && !state.isStartingRecording && !state.isAutoCapturing) {
            sessionManager.bindForInteractivePreview(lifecycleOwner)
        }
    }

    // Preserve zoom, exposure & preview surface whenever user returns from another app / lockscreen
    DisposableEffect(lifecycleOwner, previewView) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sessionManager.attachPreviewSurface(previewView.surfaceProvider)
                val cur = sessionManager.state.value
                if (!cur.isRecording && !cur.isStartingRecording && !cur.isAutoCapturing) {
                    sessionManager.reapplyHardwareSettings()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage != null) {
            delay(2200)
            sessionManager.clearStatusMessage()
        }
    }

    // Auto-dismiss focus reticle when idle (stays visible while user drags EV)
    LaunchedEffect(focusTriggerId, state.desiredExposureIndex, isAdjustingExposure) {
        if (focusPoint != null && !isAdjustingExposure) {
            delay(2800)
            focusPoint = null
        }
    }

    fun launchFloatingCamera() {
        val activity = context as? Activity
        FloatingCameraService.start(context)
        activity?.moveTaskToBack(true)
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
        sessionManager.setBurstFlashOverride(disableFlash = true)

        val burstGroupId = "BURST_${System.currentTimeMillis()}"

        burstJob = scope.launch {
            var captured = 0
            try {
                while (isActive && burstKeepRunning.get() && captured < MAX_BURST_SHOTS) {
                    val indexStr = String.format(Locale.US, "%02d", captured + 1)
                    val targetFile = repository.createPhotoFile(burstSuffix = indexStr)
                    val ok = sessionManager.captureBurstFrame(targetFile)
                    if (ok) {
                        captured++
                        burstCount = captured
                        performHaptic(HapticFeedbackType.TextHandleMove)
                        repository.registerCapturedPhoto(
                            file = targetFile,
                            burstGroupId = burstGroupId
                        )
                    } else {
                        break
                    }
                }
            } finally {
                sessionManager.setBurstFlashOverride(disableFlash = false)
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

    fun onShutterSingleTap() {
        if (countdownRemaining > 0) {
            cancelCountdown()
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
            } else {
                onRequestAudioAndNotifyPermissions()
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
    val currentFlipLens by rememberUpdatedState(::triggerFlipLens)
    val currentSwitchMode by rememberUpdatedState(::switchCaptureMode)

    // Hardware volume button shutter support
    LaunchedEffect(volumeShutterEvents) {
        volumeShutterEvents.collect {
            currentOnSingleTap()
        }
    }

    val currentZoomRef by rememberUpdatedState(state.currentZoomRatio)
    val exposureRangeRef by rememberUpdatedState(state.exposureRange)
    val exposureIndexRef by rememberUpdatedState(state.desiredExposureIndex)
    val focusPointRef by rememberUpdatedState(focusPoint)
    val captureModeRef by rememberUpdatedState(state.captureMode)
    val canSwipeModeRef by rememberUpdatedState(
        !state.isRecording && !state.isStartingRecording && !isBursting && countdownRemaining == 0
    )

    val density = LocalDensity.current
    val swipeModeThresholdPx = with(density) { 64.dp.toPx() }
    val evDragPxPerStep = with(density) { 20.dp.toPx() }

    // Viewfinder gesture engine:
    // - Pinch: smooth zoom
    // - Single tap: focus + show inline EV bar (or close quick drawer if open)
    // - Double tap: flip front/back lens
    // - Vertical drag while focus reticle is active: smooth EV compensation
    // - Horizontal swipe (when not dragging EV): switch Photo <-> Video
    DisposableEffect(previewView) {
        var downX = 0f
        var downY = 0f
        var dragMode = 0 // 0=none, 1=ev, 2=modeSwipe
        var evStartIndex = 0
        var evLastApplied = 0
        var modeSwipedInGesture = false

        val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    dragMode = 0
                    isAdjustingExposure = false
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val newZoom = currentZoomRef * detector.scaleFactor
                    sessionManager.setUserZoomRatio(newZoom)
                    return true
                }
            }
        )

        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (showQuickDrawer) {
                        showQuickDrawer = false
                        return true
                    }
                    val point = previewView.meteringPointFactory.createPoint(e.x, e.y)
                    sessionManager.triggerFocusAndMetering(point)
                    focusPoint = Offset(e.x, e.y)
                    focusTriggerId++
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    showQuickDrawer = false
                    currentFlipLens()
                    return true
                }
            }
        )

        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)

            if (scaleDetector.isInProgress || event.pointerCount > 1) {
                dragMode = 0
                isAdjustingExposure = false
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    dragMode = 0
                    modeSwipedInGesture = false
                    evStartIndex = exposureIndexRef
                    evLastApplied = evStartIndex
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dragMode == 0) {
                        val range = exposureRangeRef
                        val hasEv = focusPointRef != null && range.first < range.last
                        if (hasEv && abs(dy) > 22f && abs(dy) > abs(dx) * 1.4f) {
                            dragMode = 1
                            isAdjustingExposure = true
                        } else if (canSwipeModeRef && abs(dx) > swipeModeThresholdPx && abs(dx) > abs(dy) * 1.6f) {
                            dragMode = 2
                        }
                    }

                    if (dragMode == 1) {
                        val range = exposureRangeRef
                        val deltaSteps = (-dy / evDragPxPerStep).roundToInt()
                        val target = (evStartIndex + deltaSteps).coerceIn(range.first, range.last)
                        if (target != evLastApplied) {
                            evLastApplied = target
                            sessionManager.setUserExposureIndex(target)
                        }
                    } else if (dragMode == 2 && !modeSwipedInGesture) {
                        if (dx < -swipeModeThresholdPx && captureModeRef == CaptureMode.PHOTO) {
                            modeSwipedInGesture = true
                            currentSwitchMode(CaptureMode.VIDEO)
                        } else if (dx > swipeModeThresholdPx && captureModeRef == CaptureMode.VIDEO) {
                            modeSwipedInGesture = true
                            currentSwitchMode(CaptureMode.PHOTO)
                        }
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = 0
                    isAdjustingExposure = false
                }
            }
            true
        }

        onDispose {
            previewView.setOnTouchListener(null)
        }
    }

    val is4by3 = state.aspectRatio == AspectRatio.RATIO_4_3
    val maskAlpha by animateFloatAsState(
        targetValue = if (is4by3) 0.72f else 0f,
        animationSpec = tween(220),
        label = "aspectMaskAlpha"
    )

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

        // 1. Live CameraX Viewfinder
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. True 4:3 Framing Mask + Crisp Hairline Border (makes 4:3 vs 16:9 WYSIWYG)
        if (maskAlpha > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maskColor = Color.Black.copy(alpha = maskAlpha)
                val bottomTop = (frameTopPx + targetFrameH).coerceAtMost(size.height)
                if (frameTopPx > 0f) {
                    drawRect(color = maskColor, topLeft = Offset.Zero, size = Size(size.width, frameTopPx))
                }
                if (bottomTop < size.height) {
                    drawRect(
                        color = maskColor,
                        topLeft = Offset(0f, bottomTop),
                        size = Size(size.width, size.height - bottomTop)
                    )
                }
                val hairline = Color.White.copy(alpha = 0.14f * (maskAlpha / 0.72f))
                drawLine(hairline, Offset(0f, frameTopPx), Offset(size.width, frameTopPx), 1.dp.toPx())
                drawLine(hairline, Offset(0f, bottomTop), Offset(size.width, bottomTop), 1.dp.toPx())
            }
        }

        // 3. Rule-of-thirds Grid Overlay scoped neatly inside active composition frame
        if (state.showGrid) {
            RuleOfThirdsGrid(
                topPx = frameTopPx,
                heightPx = frameHeightPx,
                modifier = Modifier.fillMaxSize()
            )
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

        // 6. Countdown Overlay (with hint that shutter cancels)
        AnimatedVisibility(
            visible = countdownRemaining > 0,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = countdownRemaining.toString(),
                        color = Color.White,
                        fontSize = 88.sp,
                        fontWeight = FontWeight.ExtraLight
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    VelumGlassPill {
                        Text(
                            text = "轻按快门可取消",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // 7. Top Bar + Expandable Quick Parameter Drawer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when {
                state.isRecording -> {
                    RecordingStatusPill(
                        isPaused = state.isPaused,
                        durationMs = state.recordingDurationMs
                    )
                }

                isBursting -> {
                    BurstStatusPill(count = burstCount)
                }

                state.isAutoCapturing -> {
                    AutoCaptureStatusPill(
                        capturedCount = state.autoCapturedCount,
                        maxShots = state.autoMaxShots,
                        nextShotInSec = state.autoNextShotInSec,
                        isPaused = state.isAutoCapturePaused,
                        onTogglePause = { AutoCaptureService.togglePause(context) },
                        onStop = { AutoCaptureService.requestStop(context) }
                    )
                }

                else -> {
                    val hasActiveFlash = settings.flashAllowed && (
                        (state.captureMode == CaptureMode.VIDEO && state.torchEnabled) ||
                            (state.captureMode == CaptureMode.PHOTO && state.flashMode != ImageCapture.FLASH_MODE_OFF)
                        )
                    val ratioLabel = if (state.aspectRatio == AspectRatio.RATIO_4_3) "4:3" else "16:9"
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (showQuickDrawer) 180f else 0f,
                        animationSpec = VelumMotion.snappySpring(),
                        label = "drawerChevron"
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Center: Compact status + expandable quick-settings pill
                        VelumGlassPill(
                            borderColor = if (showQuickDrawer) {
                                CameraOverlayColors.Amber.copy(alpha = 0.55f)
                            } else {
                                CameraOverlayColors.GlassBorder
                            },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clickable {
                                    performHaptic(HapticFeedbackType.TextHandleMove)
                                    showQuickDrawer = !showQuickDrawer
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = ratioLabel,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (hasActiveFlash) {
                                    Icon(
                                        imageVector = Icons.Rounded.FlashOn,
                                        contentDescription = null,
                                        tint = CameraOverlayColors.Amber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                if (state.captureMode == CaptureMode.PHOTO && state.timerOption != TimerOption.OFF) {
                                    Text(
                                        text = "${state.timerOption.seconds}s",
                                        color = CameraOverlayColors.Amber,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (state.showGrid) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(CameraOverlayColors.Amber.copy(alpha = 0.85f))
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = "展开拍摄参数",
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .rotate(chevronRotation)
                                )
                            }
                        }

                        // Right: Settings button (clean minimalist top bar)
                        TopCircleGlassButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "相机设置",
                            onClick = {
                                showQuickDrawer = false
                                showSettingsSheet = true
                            },
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }

                    // Expandable Quick Parameters Panel
                    AnimatedVisibility(
                        visible = showQuickDrawer,
                        enter = expandVertically(VelumMotion.snappySpring()) + fadeIn(tween(150)),
                        exit = shrinkVertically(VelumMotion.snappySpring()) + fadeOut(tween(120))
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            shape = RoundedCornerShape(20.dp),
                            color = CameraOverlayColors.GlassBgStrong,
                            border = BorderStroke(0.75.dp, CameraOverlayColors.GlassBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Aspect Ratio
                                QuickControlTile(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = ratioLabel,
                                    active = state.aspectRatio == AspectRatio.RATIO_16_9,
                                    onClick = {
                                        performHaptic(HapticFeedbackType.TextHandleMove)
                                        sessionManager.toggleAspectRatio()
                                    }
                                )

                                // Grid
                                QuickControlTile(
                                    icon = if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                    label = if (state.showGrid) "网格开" else "网格关",
                                    active = state.showGrid,
                                    onClick = {
                                        performHaptic(HapticFeedbackType.TextHandleMove)
                                        sessionManager.toggleGrid()
                                    }
                                )

                                // Timer (Photo mode)
                                if (state.captureMode == CaptureMode.PHOTO) {
                                    val timerIcon = when (state.timerOption) {
                                        TimerOption.OFF -> Icons.Rounded.Timer
                                        TimerOption.THREE -> Icons.Rounded.Timer3
                                        TimerOption.TEN -> Icons.Rounded.Timer10
                                    }
                                    val timerLabel = when (state.timerOption) {
                                        TimerOption.OFF -> "倒计时"
                                        TimerOption.THREE -> "3 秒"
                                        TimerOption.TEN -> "10 秒"
                                    }
                                    QuickControlTile(
                                        icon = timerIcon,
                                        label = timerLabel,
                                        active = state.timerOption != TimerOption.OFF,
                                        onClick = {
                                            performHaptic(HapticFeedbackType.TextHandleMove)
                                            sessionManager.cycleTimerOption()
                                        }
                                    )
                                }

                                // Flash / Torch
                                val flashIcon = if (!settings.flashAllowed) {
                                    Icons.Rounded.FlashOff
                                } else if (state.captureMode == CaptureMode.VIDEO) {
                                    if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff
                                } else {
                                    when (state.flashMode) {
                                        ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn
                                        ImageCapture.FLASH_MODE_AUTO -> Icons.Rounded.FlashAuto
                                        else -> Icons.Rounded.FlashOff
                                    }
                                }
                                val flashLabel = when {
                                    !settings.flashAllowed -> "已禁用"
                                    state.captureMode == CaptureMode.VIDEO -> if (state.torchEnabled) "补光开" else "补光关"
                                    state.flashMode == ImageCapture.FLASH_MODE_ON -> "常开"
                                    state.flashMode == ImageCapture.FLASH_MODE_AUTO -> "自动"
                                    else -> "关闭"
                                }
                                QuickControlTile(
                                    icon = flashIcon,
                                    label = flashLabel,
                                    active = hasActiveFlash,
                                    dimmed = !settings.flashAllowed,
                                    onClick = {
                                        performHaptic(HapticFeedbackType.TextHandleMove)
                                        sessionManager.cycleFlashMode()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 8. Transient Status Pill Toast
        AnimatedVisibility(
            visible = state.statusMessage != null && !isBursting && !showQuickDrawer,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 66.dp)
        ) {
            VelumGlassPill(color = CameraOverlayColors.GlassBgStrong) {
                Text(
                    text = state.statusMessage.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        // 9. Modern Streamlined Bottom Controls Deck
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
            // Interactive Zoom Bar: Tap preset OR drag horizontally for smooth continuous zoom
            InteractiveZoomBar(
                currentZoom = state.currentZoomRatio,
                minZoom = state.minZoomRatio,
                maxZoom = state.maxZoomRatio,
                onSelectZoom = { target ->
                    performHaptic(HapticFeedbackType.TextHandleMove)
                    sessionManager.setUserZoomRatio(target)
                },
                onScrubZoom = { target ->
                    sessionManager.setUserZoomRatio(target)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Mode Row: Auto-Capture (left thumb) | Photo / Video (center) | Floating Camera (right thumb!)
            if (!state.isRecording && !state.isStartingRecording && !isBursting && countdownRemaining == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp)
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
                        onModeSelected = { newMode -> switchCaptureMode(newMode) },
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

            // Main Action Row: Vault Thumbnail | Shutter | Flip Camera (or Pause / Torch while recording)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (!state.isRecording) {
                    VaultThumbnailButton(
                        latestMedia = latestMedia,
                        unexportedCount = unexportedCount,
                        onClick = { if (!isBursting && !state.isStartingRecording) onOpenGallery() }
                    )
                } else {
                    DeckCircleActionButton(
                        icon = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (state.isPaused) "继续录制" else "暂停录制",
                        tint = Color.White,
                        onClick = { sessionManager.togglePauseRecording() }
                    )
                }

                // Center: Shutter Button with Long-Press Burst & Countdown Cancel
                ShutterButton(
                    mode = state.captureMode,
                    isRecording = state.isRecording,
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

                // Right: Flip Camera (or Torch toggle during recording)
                if (state.isRecording) {
                    DeckCircleActionButton(
                        icon = if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "补光灯",
                        tint = if (state.torchEnabled) CameraOverlayColors.Amber else Color.White,
                        onClick = { sessionManager.cycleFlashMode() }
                    )
                } else {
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
                onThemeModeChange = { mode -> appSettings.setThemeMode(mode) },
                onFlashAllowedChange = { allowed ->
                    appSettings.setFlashAllowed(allowed)
                    if (!allowed) sessionManager.forceDisableFlash()
                },
                onHapticsEnabledChange = { enabled ->
                    appSettings.setHapticsEnabled(enabled)
                },
                onVolumeKeyShutterChange = { enabled ->
                    appSettings.setVolumeKeyShutter(enabled)
                },
                onOpenAutoCaptureConfig = {
                    showAutoCaptureSheet = true
                },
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

@Composable
private fun TopCircleGlassButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(40.dp),
        shape = CircleShape,
        color = CameraOverlayColors.GlassBg,
        border = BorderStroke(0.75.dp, CameraOverlayColors.GlassBorder)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QuickControlTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    dimmed: Boolean = false,
    onClick: () -> Unit
) {
    val tint = when {
        active -> CameraOverlayColors.Amber
        dimmed -> Color.White.copy(alpha = 0.38f)
        else -> Color.White.copy(alpha = 0.9f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) CameraOverlayColors.AmberSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun DeckCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconRotation: Float = 0f,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = CameraOverlayColors.GlassBg,
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
        modifier = Modifier.size(54.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .size(24.dp)
                    .rotate(iconRotation)
            )
        }
    }
}

@Composable
private fun RecordingStatusPill(isPaused: Boolean, durationMs: Long) {
    Surface(
        shape = RoundedCornerShape(VelumRadius.Pill),
        color = CameraOverlayColors.Crimson.copy(alpha = 0.92f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isPaused) Color.White.copy(alpha = 0.45f) else Color.White)
            )
            Text(
                text = if (isPaused) "已暂停 ${Formatters.formatDuration(durationMs)}"
                else "后台续录 · ${Formatters.formatDuration(durationMs)}",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun BurstStatusPill(count: Int) {
    Surface(
        shape = RoundedCornerShape(VelumRadius.Pill),
        color = CameraOverlayColors.Amber
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BurstMode,
                contentDescription = null,
                tint = CameraOverlayColors.Obsidian,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "连拍 $count / $MAX_BURST_SHOTS",
                color = CameraOverlayColors.Obsidian,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun AutoCaptureStatusPill(
    capturedCount: Int,
    maxShots: Int,
    nextShotInSec: Int,
    isPaused: Boolean,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    VelumGlassPill(
        color = CameraOverlayColors.GlassBgStrong,
        borderColor = CameraOverlayColors.Amber.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Timelapse,
                contentDescription = null,
                tint = CameraOverlayColors.Amber,
                modifier = Modifier.size(16.dp)
            )
            val countPart = if (maxShots > 0) "$capturedCount/$maxShots" else "${capturedCount}张"
            val nextPart = when {
                isPaused -> "已暂停"
                nextShotInSec > 0 -> "${nextShotInSec}s"
                else -> "拍摄中"
            }
            Text(
                text = "自动盲拍 $countPart · $nextPart",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge
            )
            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "继续" else "暂停",
                    tint = CameraOverlayColors.Amber,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "停止自动盲拍",
                    tint = CameraOverlayColors.Crimson,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun InlineFocusExposureOverlay(
    point: Offset,
    triggerId: Long,
    exposureIndex: Int,
    exposureRange: IntRange,
    isAdjustingExposure: Boolean,
    screenWidthPx: Float,
    screenHeightPx: Float
) {
    val scaleAnim = remember(triggerId) { Animatable(1.32f) }
    LaunchedEffect(triggerId) {
        scaleAnim.animateTo(1f, VelumMotion.bouncySpring())
    }

    val density = LocalDensity.current
    val reticleSize = 66.dp
    val reticlePx = with(density) { reticleSize.toPx() }
    val halfPx = reticlePx / 2f
    val hasEv = exposureRange.first < exposureRange.last
    val evBarWidthPx = with(density) { 26.dp.toPx() }
    val evOnLeft = point.x + halfPx + evBarWidthPx + 18f > screenWidthPx

    val clampedX = point.x.coerceIn(halfPx + 8f, (screenWidthPx - halfPx - 8f).coerceAtLeast(halfPx))
    val clampedY = point.y.coerceIn(halfPx + 8f, (screenHeightPx - halfPx - 8f).coerceAtLeast(halfPx))

    // Focus reticle
    Box(
        modifier = Modifier
            .offset { IntOffset((clampedX - halfPx).roundToInt(), (clampedY - halfPx).roundToInt()) }
            .size(reticleSize)
            .scale(scaleAnim.value)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 1.6.dp.toPx()
            val c = CameraOverlayColors.Amber
            drawCircle(color = c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
            // 4 crisp viewfinder tick marks
            val tick = 5.dp.toPx()
            val midX = size.width / 2f
            val midY = size.height / 2f
            drawLine(c, Offset(midX, 0f), Offset(midX, tick), stroke)
            drawLine(c, Offset(midX, size.height - tick), Offset(midX, size.height), stroke)
            drawLine(c, Offset(0f, midY), Offset(tick, midY), stroke)
            drawLine(c, Offset(size.width - tick, midY), Offset(size.width, midY), stroke)
        }
    }

    // Inline vertical EV sun indicator beside the reticle (drag vertically anywhere to adjust)
    if (hasEv) {
        val span = (exposureRange.last - exposureRange.first).coerceAtLeast(1)
        val fraction = ((exposureIndex - exposureRange.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        val barHeight = 96.dp
        val barHeightPx = with(density) { barHeight.toPx() }
        val barX = if (evOnLeft) clampedX - halfPx - evBarWidthPx - 6f else clampedX + halfPx + 6f
        val barY = (clampedY - barHeightPx / 2f).coerceIn(16f, (screenHeightPx - barHeightPx - 16f).coerceAtLeast(16f))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .offset { IntOffset(barX.roundToInt(), barY.roundToInt()) }
                .width(26.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(barHeight),
                contentAlignment = Alignment.TopCenter
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val topPad = 10.dp.toPx()
                    val bottomPad = size.height - 10.dp.toPx()
                    val trackLen = (bottomPad - topPad).coerceAtLeast(1f)
                    val thumbY = bottomPad - trackLen * fraction

                    drawLine(
                        color = Color.White.copy(alpha = if (isAdjustingExposure) 0.45f else 0.25f),
                        start = Offset(cx, topPad),
                        end = Offset(cx, bottomPad),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = CameraOverlayColors.Amber,
                        start = Offset(cx, size.height / 2f),
                        end = Offset(cx, thumbY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                val sunOffsetDp = (1f - fraction) * (96f - 20f)
                Icon(
                    imageVector = Icons.Rounded.WbSunny,
                    contentDescription = "曝光",
                    tint = CameraOverlayColors.Amber,
                    modifier = Modifier
                        .offset(y = sunOffsetDp.dp)
                        .size(16.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                        .padding(1.dp)
                )
            }
        }
    }
}

@Composable
private fun RuleOfThirdsGrid(
    topPx: Float,
    heightPx: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 0.9.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.20f)
        val w = size.width
        val top = topPx.coerceIn(0f, size.height)
        val bottom = (top + heightPx).coerceIn(top, size.height)
        val h = bottom - top
        drawLine(lineColor, Offset(w / 3f, top), Offset(w / 3f, bottom), stroke)
        drawLine(lineColor, Offset(w * 2f / 3f, top), Offset(w * 2f / 3f, bottom), stroke)
        drawLine(lineColor, Offset(0f, top + h / 3f), Offset(w, top + h / 3f), stroke)
        drawLine(lineColor, Offset(0f, top + h * 2f / 3f), Offset(w, top + h * 2f / 3f), stroke)
    }
}

@Composable
private fun InteractiveZoomBar(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onSelectZoom: (Float) -> Unit,
    onScrubZoom: (Float) -> Unit
) {
    val presets = buildList {
        if (minZoom <= 0.75f) add(minZoom)
        add(1f)
        if (maxZoom >= 2f) add(2f)
        if (maxZoom >= 5f) add(5f)
    }

    var isScrubbing by remember { mutableStateOf(false) }
    val currentZoomState by rememberUpdatedState(currentZoom)
    val minZoomState by rememberUpdatedState(minZoom)
    val maxZoomState by rememberUpdatedState(maxZoom)
    val closestPreset = presets.minByOrNull { abs(it - currentZoom) } ?: 1f

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Live continuous zoom ruler pill when horizontally scrubbing
        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(150))
        ) {
            VelumGlassPill(
                color = CameraOverlayColors.GlassBgStrong,
                borderColor = CameraOverlayColors.Amber.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx", currentZoom),
                    color = CameraOverlayColors.Amber,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                )
            }
        }

        VelumGlassPill(
            borderColor = if (isScrubbing) CameraOverlayColors.Amber.copy(alpha = 0.6f) else CameraOverlayColors.GlassBorder,
            modifier = Modifier.pointerInput(Unit) {
                var zoomOnDragStart = 1f
                var accumulatedDx = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        isScrubbing = true
                        zoomOnDragStart = currentZoomState
                        accumulatedDx = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumulatedDx += dragAmount
                        val factor = Math.pow(2.0, (accumulatedDx / 240f).toDouble()).toFloat()
                        val next = (zoomOnDragStart * factor).coerceIn(minZoomState, maxZoomState)
                        onScrubZoom(next)
                    },
                    onDragEnd = { isScrubbing = false },
                    onDragCancel = { isScrubbing = false }
                )
            }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                presets.forEach { preset ->
                    val isSelected = preset == closestPreset
                    val pillBg by animateColorAsState(
                        targetValue = if (isSelected) CameraOverlayColors.Amber else Color.Transparent,
                        animationSpec = tween(150),
                        label = "zoomPillBg"
                    )
                    val label = when {
                        isSelected -> String.format(Locale.US, "%.1fx", currentZoom)
                        preset < 0.95f -> String.format(Locale.US, "%.1fx", preset)
                        else -> "${preset.roundToInt()}x"
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .clickable { onSelectZoom(preset) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) CameraOverlayColors.Obsidian else Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSwitcherPill(
    mode: CaptureMode,
    onModeSelected: (CaptureMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(CaptureMode.PHOTO to "照片", CaptureMode.VIDEO to "视频").forEach { (item, label) ->
            val selected = mode == item
            val textColor by animateColorAsState(
                targetValue = if (selected) CameraOverlayColors.Amber else Color.White.copy(alpha = 0.62f),
                animationSpec = tween(160),
                label = "modeText"
            )
            val indicatorWidth by animateDpAsState(
                targetValue = if (selected) 18.dp else 0.dp,
                animationSpec = VelumMotion.snappySpring(),
                label = "modeBar"
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onModeSelected(item) }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = label,
                    color = textColor,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(indicatorWidth)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(CameraOverlayColors.Amber)
                )
            }
        }
    }
}

@Composable
private fun ShutterButton(
    mode: CaptureMode,
    isRecording: Boolean,
    isBursting: Boolean,
    isCountingDown: Boolean,
    burstCount: Int,
    canBurst: Boolean,
    onSingleTap: () -> Unit,
    onBurstStart: () -> Unit,
    onBurstStop: () -> Unit
) {
    var isPressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val currentCanBurst by rememberUpdatedState(canBurst)
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnBurstStart by rememberUpdatedState(onBurstStart)
    val currentOnBurstStop by rememberUpdatedState(onBurstStop)

    val outerScale by animateFloatAsState(
        targetValue = when {
            isBursting -> 1.10f
            isPressed -> 0.93f
            else -> 1f
        },
        animationSpec = VelumMotion.snappySpring(),
        label = "shutterScale"
    )
    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording -> 28.dp
            isCountingDown -> 54.dp
            isBursting -> 58.dp
            else -> 62.dp
        },
        animationSpec = VelumMotion.snappySpring(),
        label = "shutterSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 31.dp,
        animationSpec = VelumMotion.snappySpring(),
        label = "shutterCorner"
    )
    val innerColor by animateColorAsState(
        targetValue = when {
            isCountingDown -> Color.White.copy(alpha = 0.22f)
            mode == CaptureMode.VIDEO -> CameraOverlayColors.Crimson
            isBursting -> CameraOverlayColors.Amber
            else -> Color.White
        },
        animationSpec = tween(160),
        label = "shutterInnerColor"
    )
    val ringColor = if (isBursting) CameraOverlayColors.Amber else Color.White

    Box(
        modifier = Modifier
            .size(78.dp)
            .scale(outerScale)
            .clip(CircleShape)
            .border(3.5.dp, ringColor, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    var burstTriggered = false
                    val holdJob = if (currentCanBurst) {
                        scope.launch {
                            delay(BURST_HOLD_THRESHOLD_MS)
                            burstTriggered = true
                            currentOnBurstStart()
                        }
                    } else {
                        null
                    }

                    waitForUpOrCancellation()
                    holdJob?.cancel()
                    isPressed = false

                    if (burstTriggered) {
                        currentOnBurstStop()
                    } else {
                        currentOnSingleTap()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor),
            contentAlignment = Alignment.Center
        ) {
            when {
                isCountingDown -> {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "取消倒计时",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                isBursting && burstCount > 0 -> {
                    Text(
                        text = burstCount.toString(),
                        color = CameraOverlayColors.Obsidian,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultThumbnailButton(
    latestMedia: MediaItemEntity?,
    unexportedCount: Int,
    onClick: () -> Unit
) {
    val thumbPop = remember { Animatable(1f) }
    LaunchedEffect(latestMedia?.id) {
        if (latestMedia != null) {
            thumbPop.snapTo(0.86f)
            thumbPop.animateTo(1f, VelumMotion.bouncySpring())
        }
    }

    Box(
        modifier = Modifier
            .size(56.dp)
            .scale(thumbPop.value)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(CameraOverlayColors.SurfaceElevated)
                .border(1.5.dp, Color.White.copy(alpha = 0.32f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (latestMedia != null) {
                AsyncImage(
                    model = File(latestMedia.filePath),
                    contentDescription = "打开私有暗房",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "打开私有暗房",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        if (unexportedCount > 0) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp),
                shape = CircleShape,
                color = CameraOverlayColors.Amber
            ) {
                Text(
                    text = if (unexportedCount > 99) "99+" else unexportedCount.toString(),
                    color = CameraOverlayColors.Obsidian,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun CameraPermissionPlaceholder(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Text(
                text = "欢迎使用 Velum",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "拍摄的照片与视频默认保存在应用私有暗房中，不会被系统相册扫描。挑选出满意的作品后，可一键导出至系统相册。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("授予相机与麦克风权限", fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = onOpenSettings) {
                Text("前往系统设置", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
