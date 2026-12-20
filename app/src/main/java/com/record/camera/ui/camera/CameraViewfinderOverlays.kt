package com.record.camera.ui.camera

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.record.camera.camera.CaptureMode
import com.record.camera.ui.components.VelumGlassPill
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Viewfinder touch gesture binder:
 * - Pinch: smooth zoom
 * - Single tap: focus + show inline EV bar (or close quick drawer if open)
 * - Double tap: flip front/back lens
 * - Vertical drag while focus reticle is active: smooth EV compensation
 * - Horizontal swipe (when not dragging EV): switch Photo <-> Video
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun BindViewfinderGestures(
    previewView: PreviewView,
    currentZoom: Float,
    exposureRange: IntRange,
    exposureIndex: Int,
    focusPoint: Offset?,
    captureMode: CaptureMode,
    showQuickDrawer: Boolean,
    canSwipeMode: Boolean,
    onCloseQuickDrawer: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onExposureChange: (Int) -> Unit,
    onAdjustingExposureChange: (Boolean) -> Unit,
    onFocusTap: (Offset) -> Unit,
    onDoubleTapFlip: () -> Unit,
    onSwitchMode: (CaptureMode) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val swipeModeThresholdPx = with(density) { 64.dp.toPx() }
    val evDragPxPerStep = with(density) { 20.dp.toPx() }

    val currentZoomRef by rememberUpdatedState(currentZoom)
    val exposureRangeRef by rememberUpdatedState(exposureRange)
    val exposureIndexRef by rememberUpdatedState(exposureIndex)
    val focusPointRef by rememberUpdatedState(focusPoint)
    val captureModeRef by rememberUpdatedState(captureMode)
    val showQuickDrawerRef by rememberUpdatedState(showQuickDrawer)
    val canSwipeModeRef by rememberUpdatedState(canSwipeMode)
    val onCloseDrawerRef by rememberUpdatedState(onCloseQuickDrawer)
    val onZoomRef by rememberUpdatedState(onZoomChange)
    val onEvRef by rememberUpdatedState(onExposureChange)
    val onAdjustingRef by rememberUpdatedState(onAdjustingExposureChange)
    val onFocusRef by rememberUpdatedState(onFocusTap)
    val onFlipRef by rememberUpdatedState(onDoubleTapFlip)
    val onSwitchModeRef by rememberUpdatedState(onSwitchMode)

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
                    onAdjustingRef(false)
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    onZoomRef(currentZoomRef * detector.scaleFactor)
                    return true
                }
            }
        )

        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (showQuickDrawerRef) {
                        onCloseDrawerRef()
                        return true
                    }
                    onFocusRef(Offset(e.x, e.y))
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    onCloseDrawerRef()
                    onFlipRef()
                    return true
                }
            }
        )

        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)

            if (scaleDetector.isInProgress || event.pointerCount > 1) {
                dragMode = 0
                onAdjustingRef(false)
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
                            onAdjustingRef(true)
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
                            onEvRef(target)
                        }
                    } else if (dragMode == 2 && !modeSwipedInGesture) {
                        if (dx < -swipeModeThresholdPx) {
                            val next = when (captureModeRef) {
                                CaptureMode.PHOTO -> CaptureMode.VIDEO
                                CaptureMode.VIDEO -> CaptureMode.AUDIO
                                CaptureMode.AUDIO -> null
                            }
                            if (next != null) {
                                modeSwipedInGesture = true
                                onSwitchModeRef(next)
                            }
                        } else if (dx > swipeModeThresholdPx) {
                            val prev = when (captureModeRef) {
                                CaptureMode.AUDIO -> CaptureMode.VIDEO
                                CaptureMode.VIDEO -> CaptureMode.PHOTO
                                CaptureMode.PHOTO -> null
                            }
                            if (prev != null) {
                                modeSwipedInGesture = true
                                onSwitchModeRef(prev)
                            }
                        }
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = 0
                    onAdjustingRef(false)
                }
            }
            true
        }

        onDispose {
            previewView.setOnTouchListener(null)
        }
    }
}

@Composable
internal fun FramingAspectMask(
    is4by3: Boolean,
    frameTopPx: Float,
    targetFrameH: Float
) {
    val maskAlpha by animateFloatAsState(
        targetValue = if (is4by3) 0.72f else 0f,
        animationSpec = tween(220),
        label = "aspectMaskAlpha"
    )
    if (maskAlpha <= 0.01f) return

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

@Composable
internal fun RuleOfThirdsGrid(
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
internal fun InlineFocusExposureOverlay(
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

    Box(
        modifier = Modifier
            .offset { IntOffset((clampedX - halfPx).roundToInt(), (clampedY - halfPx).roundToInt()) }
            .size(reticleSize)
            .scale(scaleAnim.value)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 1.6.dp.toPx()
            val c = CameraOverlayColors.Amber
            drawCircle(color = c, style = Stroke(width = stroke))
            val tick = 5.dp.toPx()
            val midX = size.width / 2f
            val midY = size.height / 2f
            drawLine(c, Offset(midX, 0f), Offset(midX, tick), stroke)
            drawLine(c, Offset(midX, size.height - tick), Offset(midX, size.height), stroke)
            drawLine(c, Offset(0f, midY), Offset(tick, midY), stroke)
            drawLine(c, Offset(size.width - tick, midY), Offset(size.width, midY), stroke)
        }
    }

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
internal fun CountdownOverlay(countdownRemaining: Int) {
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
}

@Composable
internal fun CameraPermissionPlaceholder(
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
