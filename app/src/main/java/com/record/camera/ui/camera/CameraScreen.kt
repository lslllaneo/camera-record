package com.record.camera.ui.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.util.Formatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    var showAutoCaptureSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    // Local transient UI states (not needed across navigation)
    var isBursting by remember { mutableStateOf(false) }
    var burstCount by remember { mutableIntStateOf(0) }
    val burstKeepRunning = remember { AtomicBoolean(false) }
    var burstJob by remember { mutableStateOf<Job?>(null) }

    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var showExposureControls by remember { mutableStateOf(false) }
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var flipRotation by remember { mutableFloatStateOf(0f) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // Attach / detach preview surface without ever stopping background recording!
    DisposableEffect(previewView) {
        val provider = previewView.surfaceProvider
        sessionManager.attachPreviewSurface(provider)
        onDispose {
            burstKeepRunning.set(false)
            burstJob?.cancel()
            sessionManager.detachPreviewSurface(provider)
        }
    }

    // Bind CameraX to Activity lifecycle when not recording/auto-capturing (re-runs on lens/aspect/handback changes)
    LaunchedEffect(state.lensFacing, state.aspectRatio, state.handbackTrigger) {
        if (!state.isRecording && !state.isStartingRecording && !state.isAutoCapturing) {
            sessionManager.bindForInteractivePreview(lifecycleOwner)
        }
    }

    // Preserve zoom, exposure & preview surface whenever user returns from another app / lockscreen!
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

    LaunchedEffect(focusPoint, state.desiredExposureIndex) {
        if (focusPoint != null || showExposureControls) {
            delay(3200)
            focusPoint = null
            showExposureControls = false
        }
    }

    val currentZoomRef by rememberUpdatedState(state.currentZoomRatio)
    val exposureRangeRef by rememberUpdatedState(state.exposureRange)

    DisposableEffect(previewView) {
        val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val newZoom = currentZoomRef * detector.scaleFactor
                    sessionManager.setUserZoomRatio(newZoom)
                    return true
                }
            }
        )

        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && !scaleDetector.isInProgress) {
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                sessionManager.triggerFocusAndMetering(point)
                focusPoint = Offset(event.x, event.y)
                showExposureControls = exposureRangeRef.first < exposureRangeRef.last
            }
            true
        }

        onDispose {
            previewView.setOnTouchListener(null)
        }
    }

    fun capturePhotoNow() {
        performHaptic(HapticFeedbackType.LongPress)
        showShutterFlash = true
        scope.launch {
            delay(110)
            showShutterFlash = false
        }
        sessionManager.captureSinglePhoto()
    }

    fun startBurstCapture() {
        if (isBursting || state.isRecording || state.isStartingRecording || state.isAutoCapturing || countdownRemaining > 0) return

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
                    sessionManager.postStatusMessage("连拍完成，共 $captured 张已存入私有暗房")
                }
                burstCount = 0
            }
        }
    }

    fun stopBurstCapture() {
        burstKeepRunning.set(false)
    }

    fun onShutterSingleTap() {
        if (state.isAutoCapturing) {
            sessionManager.postStatusMessage("请先停止自动盲拍")
            return
        }
        if (countdownRemaining > 0 || isBursting || state.isStartingRecording) return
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
            scope.launch {
                for (sec in state.timerOption.seconds downTo 1) {
                    countdownRemaining = sec
                    delay(1000)
                }
                countdownRemaining = 0
                capturePhotoNow()
            }
        }
    }

    val currentOnSingleTap by rememberUpdatedState(::onShutterSingleTap)
    val currentOnBurstStart by rememberUpdatedState(::startBurstCapture)
    val currentOnBurstStop by rememberUpdatedState(::stopBurstCapture)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live CameraX Viewfinder
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Rule-of-thirds Grid Overlay
        if (state.showGrid) {
            RuleOfThirdsGrid(modifier = Modifier.fillMaxSize())
        }

        // 3. Shutter Flash Feedback
        AnimatedVisibility(
            visible = showShutterFlash,
            enter = fadeIn(tween(40)),
            exit = fadeOut(tween(140))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
            )
        }

        // 4. Tap-to-Focus Reticle
        focusPoint?.let { pt ->
            val reticleSize = 68.dp
            val halfPx = with(LocalDensity.current) { (reticleSize / 2).toPx() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset((pt.x - halfPx).roundToInt(), (pt.y - halfPx).roundToInt())
                    }
                    .size(reticleSize)
                    .border(1.5.dp, CameraOverlayColors.Amber, CircleShape)
            )
        }

        // 5. Countdown Overlay
        if (countdownRemaining > 0) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = countdownRemaining.toString(),
                    color = Color.White,
                    fontSize = 84.sp,
                    fontWeight = FontWeight.Light
                )
            }
        }

        // 6. Top Gradient + Floating Toolbar / Recording Pill / Burst Pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            when {
                state.isRecording -> {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(24.dp),
                        color = CameraOverlayColors.Crimson.copy(alpha = 0.92f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (state.isPaused) Color.White.copy(alpha = 0.45f) else Color.White)
                            )
                            Text(
                                text = if (state.isPaused) "已暂停 ${Formatters.formatDuration(state.recordingDurationMs)}"
                                else "后台续录中 · ${Formatters.formatDuration(state.recordingDurationMs)}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                isBursting -> {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(24.dp),
                        color = CameraOverlayColors.Amber
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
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
                                text = "连拍中 · $burstCount / $MAX_BURST_SHOTS",
                                color = CameraOverlayColors.Obsidian,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                state.isAutoCapturing -> {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(24.dp),
                        color = CameraOverlayColors.GlassBg,
                        border = androidx.compose.foundation.BorderStroke(1.dp, CameraOverlayColors.Amber.copy(alpha = 0.65f))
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
                            val countPart = if (state.autoMaxShots > 0) {
                                "${state.autoCapturedCount}/${state.autoMaxShots}"
                            } else {
                                "${state.autoCapturedCount}张"
                            }
                            val nextPart = when {
                                state.isAutoCapturePaused -> "已暂停"
                                state.autoNextShotInSec > 0 -> "${state.autoNextShotInSec}s"
                                else -> "拍摄中"
                            }
                            Text(
                                text = "自动盲拍 $countPart · $nextPart",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge
                            )
                            IconButton(
                                onClick = { AutoCaptureService.togglePause(context) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.isAutoCapturePaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (state.isAutoCapturePaused) "继续" else "暂停",
                                    tint = CameraOverlayColors.Amber,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { AutoCaptureService.requestStop(context) },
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

                else -> {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(28.dp),
                        color = CameraOverlayColors.GlassBg,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            // Flash / Torch (locked off by default unless enabled in Settings)
                            IconButton(
                                onClick = { sessionManager.cycleFlashMode() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                val icon = if (!settings.flashAllowed) {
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
                                val active = settings.flashAllowed && (
                                    (state.captureMode == CaptureMode.VIDEO && state.torchEnabled) ||
                                        (state.captureMode == CaptureMode.PHOTO && state.flashMode != ImageCapture.FLASH_MODE_OFF)
                                    )
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "闪光灯",
                                    tint = when {
                                        active -> CameraOverlayColors.Amber
                                        !settings.flashAllowed -> Color.White.copy(alpha = 0.4f)
                                        else -> Color.White
                                    }
                                )
                            }

                            // Timer (Photo mode)
                            if (state.captureMode == CaptureMode.PHOTO) {
                                IconButton(
                                    onClick = { sessionManager.cycleTimerOption() },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    val icon = when (state.timerOption) {
                                        TimerOption.OFF -> Icons.Rounded.Timer
                                        TimerOption.THREE -> Icons.Rounded.Timer3
                                        TimerOption.TEN -> Icons.Rounded.Timer10
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = "倒计时",
                                        tint = if (state.timerOption != TimerOption.OFF) CameraOverlayColors.Amber else Color.White
                                    )
                                }
                            }

                            // Background interval auto-capture
                            IconButton(
                                onClick = { showAutoCaptureSheet = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timelapse,
                                    contentDescription = "自动盲拍",
                                    tint = Color.White
                                )
                            }

                            // Grid Toggle
                            IconButton(
                                onClick = { sessionManager.toggleGrid() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                    contentDescription = "网格线",
                                    tint = if (state.showGrid) CameraOverlayColors.Amber else Color.White
                                )
                            }

                            // Aspect Ratio Toggle
                            TextButton(
                                onClick = { sessionManager.toggleAspectRatio() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = if (state.aspectRatio == AspectRatio.RATIO_4_3) "4:3" else "16:9",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }

                            // Floating window camera
                            IconButton(
                                onClick = { openFloatingCamera() },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureInPictureAlt,
                                    contentDescription = "悬浮窗相机",
                                    tint = Color.White
                                )
                            }

                            // Camera Settings (Flash & Haptics toggles)
                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "相机设置",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7. Status pill toast
        AnimatedVisibility(
            visible = state.statusMessage != null && !isBursting,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 74.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CameraOverlayColors.GlassBg
            ) {
                Text(
                    text = state.statusMessage.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // 8. Bottom Controls Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 16.dp, top = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Exposure Slider
            AnimatedVisibility(
                visible = showExposureControls && state.exposureRange.first < state.exposureRange.last && !isBursting,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbSunny,
                        contentDescription = "曝光",
                        tint = CameraOverlayColors.Amber,
                        modifier = Modifier.size(18.dp)
                    )
                    Slider(
                        value = state.desiredExposureIndex.toFloat(),
                        onValueChange = { value ->
                            sessionManager.setUserExposureIndex(value.roundToInt())
                        },
                        valueRange = state.exposureRange.first.toFloat()..state.exposureRange.last.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = CameraOverlayColors.Amber,
                            activeTrackColor = CameraOverlayColors.Amber,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Zoom Preset Pills (also live during recording!)
            ZoomSelectorBar(
                currentZoom = state.currentZoomRatio,
                minZoom = state.minZoomRatio,
                maxZoom = state.maxZoomRatio,
                onSelectZoom = { target ->
                    sessionManager.setUserZoomRatio(target)
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Mode Switcher (Photo / Video)
            if (!state.isRecording && !state.isStartingRecording && !isBursting) {
                ModeSwitcherPill(
                    mode = state.captureMode,
                    onModeSelected = { newMode ->
                        sessionManager.setCaptureMode(newMode)
                    }
                )
            } else {
                Spacer(modifier = Modifier.height(32.dp))
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Main Action Row: Vault Thumbnail | Shutter | Flip Camera (or Pause during recording)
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
                    Surface(
                        onClick = { sessionManager.togglePauseRecording() },
                        shape = CircleShape,
                        color = CameraOverlayColors.GlassBg,
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (state.isPaused) "继续录制" else "暂停录制",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                // Center: Shutter Button with Long-Press Burst Support
                ShutterButton(
                    mode = state.captureMode,
                    isRecording = state.isRecording,
                    isBursting = isBursting,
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

                // Right: Flip Camera (or Torch toggle during recording!)
                if (state.isRecording) {
                    Surface(
                        onClick = { sessionManager.cycleFlashMode() },
                        shape = CircleShape,
                        color = CameraOverlayColors.GlassBg,
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = "补光灯",
                                tint = if (state.torchEnabled) CameraOverlayColors.Amber else Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                } else {
                    val animatedRotation by animateFloatAsState(
                        targetValue = flipRotation,
                        animationSpec = tween(320),
                        label = "flipRotation"
                    )
                    Surface(
                        onClick = {
                            if (!isBursting && !state.isStartingRecording && !state.isAutoCapturing) {
                                flipRotation += 180f
                                sessionManager.toggleLensFacing()
                            }
                        },
                        shape = CircleShape,
                        color = CameraOverlayColors.GlassBg,
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = "切换镜头",
                                tint = if (isBursting) Color.White.copy(alpha = 0.35f) else Color.White,
                                modifier = Modifier
                                    .size(24.dp)
                                    .rotate(animatedRotation)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = when {
                    state.isAutoCapturing -> "自动盲拍运行中 · 切出应用或锁屏均可继续"
                    isBursting -> "松手停止连拍"
                    state.isRecording -> "切出应用或锁屏也可继续录制"
                    state.captureMode == CaptureMode.PHOTO -> "轻按拍照 · 长按连拍"
                    else -> "支持后台持续录制"
                },
                color = if (isBursting || state.isAutoCapturing) CameraOverlayColors.Amber else Color.White.copy(alpha = 0.55f),
                style = MaterialTheme.typography.labelSmall
            )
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
                onFlashAllowedChange = { allowed ->
                    appSettings.setFlashAllowed(allowed)
                    if (!allowed) sessionManager.forceDisableFlash()
                },
                onHapticsEnabledChange = { enabled ->
                    appSettings.setHapticsEnabled(enabled)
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
private fun RuleOfThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.22f)
        val w = size.width
        val h = size.height
        drawLine(lineColor, Offset(w / 3f, 0f), Offset(w / 3f, h), stroke)
        drawLine(lineColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), stroke)
        drawLine(lineColor, Offset(0f, h / 3f), Offset(w, h / 3f), stroke)
        drawLine(lineColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), stroke)
    }
}

@Composable
private fun ZoomSelectorBar(
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onSelectZoom: (Float) -> Unit
) {
    val presets = buildList {
        if (minZoom <= 0.75f) add(minZoom)
        add(1f)
        if (maxZoom >= 2f) add(2f)
        if (maxZoom >= 5f) add(5f)
    }

    // Highlight closest preset, or show exact zoom readout if between presets
    val closestPreset = presets.minByOrNull { abs(it - currentZoom) } ?: 1f

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = CameraOverlayColors.GlassBg,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { preset ->
                val isSelected = preset == closestPreset
                val label = when {
                    isSelected -> String.format(Locale.US, "%.1fx", currentZoom)
                    preset < 0.95f -> String.format(Locale.US, "%.1fx", preset)
                    else -> "${preset.roundToInt()}x"
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSelected) CameraOverlayColors.Amber else Color.Transparent)
                        .clickable { onSelectZoom(preset) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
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

@Composable
private fun ModeSwitcherPill(
    mode: CaptureMode,
    onModeSelected: (CaptureMode) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(CaptureMode.PHOTO to "照片", CaptureMode.VIDEO to "视频").forEach { (item, label) ->
            val selected = mode == item
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onModeSelected(item) }
            ) {
                Text(
                    text = label,
                    color = if (selected) CameraOverlayColors.Amber else Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(if (selected) 5.dp else 0.dp)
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
            isBursting -> 1.12f
            isPressed -> 0.94f
            else -> 1f
        },
        animationSpec = tween(140),
        label = "shutterScale"
    )
    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording -> 30.dp
            isBursting -> 58.dp
            else -> 62.dp
        },
        animationSpec = tween(180),
        label = "shutterSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 31.dp,
        animationSpec = tween(180),
        label = "shutterCorner"
    )
    val innerColor = when {
        mode == CaptureMode.VIDEO -> CameraOverlayColors.Crimson
        isBursting -> CameraOverlayColors.Amber
        else -> Color.White
    }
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
            if (isBursting && burstCount > 0) {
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

@Composable
private fun VaultThumbnailButton(
    latestMedia: MediaItemEntity?,
    unexportedCount: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(CameraOverlayColors.SurfaceElevated)
                .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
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
                shape = RoundedCornerShape(14.dp),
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
