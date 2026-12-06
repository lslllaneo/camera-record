package com.record.camera.ui.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

/**
 * Smooth zoomable photo page:
 * - Animated double-tap zoom (1x <-> 2.5x) centered towards tapped position
 * - Two-finger pinch zoom & bounded pan
 * - Single-tap toggles immersive chrome
 * - Swipe down when unzoomed -> returns to vault grid with spring bounce-back
 * - Swipe up when unzoomed -> quick discard with Undo snackbar
 */
@Composable
internal fun ZoomablePhotoPage(
    filePath: String,
    onSingleTap: () -> Unit,
    onSwipeDownDismiss: () -> Unit,
    onSwipeUpDiscard: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { 110.dp.toPx() }
    val discardThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scaleAnim = remember(filePath) { Animatable(1f) }
    val offsetXAnim = remember(filePath) { Animatable(0f) }
    val offsetYAnim = remember(filePath) { Animatable(0f) }
    val verticalDragY = remember(filePath) { Animatable(0f) }

    fun clampOffset(x: Float, y: Float, scale: Float): Offset {
        if (scale <= 1.02f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (scale - 1f)) / 2f
        val maxY = (containerSize.height * (scale - 1f)) / 2f
        return Offset(
            x = x.coerceIn(-maxX, maxX),
            y = y.coerceIn(-maxY, maxY)
        )
    }

    val dragVal = verticalDragY.value
    val dismissProgress = (dragVal / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
    val discardProgress = (-dragVal / discardThresholdPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - dismissProgress * 0.55f).coerceIn(0.35f, 1f)))
            .onSizeChanged { containerSize = it }
            .pointerInput(filePath) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        scope.launch {
                            val animSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
                            if (scaleAnim.value > 1.05f) {
                                launch { scaleAnim.animateTo(1f, animSpec) }
                                launch { offsetXAnim.animateTo(0f, animSpec) }
                                launch { offsetYAnim.animateTo(0f, animSpec) }
                            } else {
                                val targetScale = 2.5f
                                val cx = containerSize.width / 2f
                                val cy = containerSize.height / 2f
                                val rawX = (cx - tapOffset.x) * (targetScale - 1f)
                                val rawY = (cy - tapOffset.y) * (targetScale - 1f)
                                val clamped = clampOffset(rawX, rawY, targetScale)
                                launch { scaleAnim.animateTo(targetScale, animSpec) }
                                launch { offsetXAnim.animateTo(clamped.x, animSpec) }
                                launch { offsetYAnim.animateTo(clamped.y, animSpec) }
                            }
                        }
                    }
                )
            }
            .pointerInput(filePath) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalDragMode = 0 // 0=none, 1=downDismiss, -1=upDiscard
                    var totalDx = 0f
                    var totalDy = 0f

                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2) {
                            verticalDragMode = 0
                            scope.launch { verticalDragY.snapTo(0f) }
                            val newScale = (scaleAnim.value * zoomChange).coerceIn(1f, 5f)
                            val clamped = clampOffset(
                                offsetXAnim.value + panChange.x,
                                offsetYAnim.value + panChange.y,
                                newScale
                            )
                            scope.launch {
                                scaleAnim.snapTo(newScale)
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (scaleAnim.value > 1.05f && panChange != Offset.Zero) {
                            val clamped = clampOffset(
                                offsetXAnim.value + panChange.x,
                                offsetYAnim.value + panChange.y,
                                scaleAnim.value
                            )
                            scope.launch {
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (panChange != Offset.Zero) {
                            totalDx += panChange.x
                            totalDy += panChange.y
                            if (verticalDragMode == 0 && abs(totalDy) > 24f && abs(totalDy) > abs(totalDx) * 1.6f) {
                                verticalDragMode = if (totalDy > 0f) 1 else -1
                            }
                            if (verticalDragMode != 0) {
                                val nextY = if (verticalDragMode == 1) {
                                    (verticalDragY.value + panChange.y).coerceAtLeast(0f)
                                } else {
                                    (verticalDragY.value + panChange.y).coerceAtMost(0f)
                                }
                                scope.launch { verticalDragY.snapTo(nextY) }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    when (verticalDragMode) {
                        1 -> {
                            if (verticalDragY.value >= dismissThresholdPx) {
                                onSwipeDownDismiss()
                            } else {
                                scope.launch { verticalDragY.animateTo(0f, VelumMotion.bouncySpring()) }
                            }
                        }

                        -1 -> {
                            if (-verticalDragY.value >= discardThresholdPx) {
                                scope.launch { verticalDragY.snapTo(0f) }
                                onSwipeUpDiscard()
                            } else {
                                scope.launch { verticalDragY.animateTo(0f, VelumMotion.bouncySpring()) }
                            }
                        }

                        else -> {
                            if (scaleAnim.value <= 1.05f) {
                                scope.launch {
                                    scaleAnim.animateTo(1f, VelumMotion.snappySpring())
                                    offsetXAnim.animateTo(0f, VelumMotion.snappySpring())
                                    offsetYAnim.animateTo(0f, VelumMotion.snappySpring())
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val visualScale = (1f - dismissProgress * 0.14f - discardProgress * 0.12f).coerceIn(0.84f, 1f)
        AsyncImage(
            model = File(filePath),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scaleAnim.value * visualScale,
                    scaleY = scaleAnim.value * visualScale,
                    translationX = offsetXAnim.value,
                    translationY = offsetYAnim.value + dragVal,
                    alpha = (1f - discardProgress * 0.45f).coerceIn(0.45f, 1f)
                )
        )

        if (discardProgress > 0.15f) {
            val readyToDiscard = discardProgress >= 0.95f
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 180.dp),
                shape = RoundedCornerShape(VelumRadius.Pill),
                color = if (readyToDiscard) CameraOverlayColors.Crimson else CameraOverlayColors.GlassBgStrong,
                border = BorderStroke(1.dp, CameraOverlayColors.Crimson.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (readyToDiscard) "松手丢弃" else "上滑快速丢弃",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
