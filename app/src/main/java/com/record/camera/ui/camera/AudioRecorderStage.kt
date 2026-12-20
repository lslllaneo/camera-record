package com.record.camera.ui.camera

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.record.camera.camera.AudioRecordingState
import com.record.camera.data.AudioQualityOption
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.util.Formatters

@Composable
internal fun AudioRecorderStage(
    audioState: AudioRecordingState,
    audioQuality: AudioQualityOption,
    canSwipeToVideo: Boolean,
    onSwipeToVideo: () -> Unit,
    onTapBackground: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 64.dp.toPx() }
    val canSwipeRef by rememberUpdatedState(canSwipeToVideo)
    val onSwipeRef by rememberUpdatedState(onSwipeToVideo)

    val glowColor by animateColorAsState(
        targetValue = when {
            audioState.isRecording && !audioState.isPaused -> CameraOverlayColors.Crimson.copy(alpha = 0.22f)
            audioState.isRecording && audioState.isPaused -> CameraOverlayColors.Amber.copy(alpha = 0.16f)
            else -> CameraOverlayColors.Amber.copy(alpha = 0.08f)
        },
        animationSpec = tween(320),
        label = "audioGlow"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "audioPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "audioDotPulse"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                var accumDx = 0f
                var swiped = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        accumDx = 0f
                        swiped = false
                        onTapBackground()
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        accumDx += dragAmount
                        if (!swiped && canSwipeRef && accumDx > swipeThresholdPx) {
                            swiped = true
                            onSwipeRef()
                        }
                    }
                )
            }
    ) {
        // Subtle ambient darkroom radial glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        radius = 780f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp)
                .padding(bottom = 176.dp, top = 84.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Subtle mic emblem
            Surface(
                shape = CircleShape,
                color = if (audioState.isRecording) {
                    CameraOverlayColors.Crimson.copy(alpha = 0.14f)
                } else {
                    Color.White.copy(alpha = 0.06f)
                },
                border = BorderStroke(
                    1.dp,
                    if (audioState.isRecording) {
                        CameraOverlayColors.Crimson.copy(alpha = 0.42f)
                    } else {
                        Color.White.copy(alpha = 0.12f)
                    }
                ),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (audioState.isRecording) CameraOverlayColors.Crimson else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Primary tabular-nums duration display
            Text(
                text = Formatters.formatDuration(audioState.durationMs),
                style = TextStyle(
                    fontSize = 56.sp,
                    lineHeight = 62.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1).sp,
                    fontFeatureSettings = "tnum"
                ),
                color = Color.White
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Status subtitle pill
            Surface(
                shape = RoundedCornerShape(VelumRadius.Pill),
                color = Color.White.copy(alpha = 0.07f),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (audioState.isRecording) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(if (audioState.isPaused) 0.45f else pulseAlpha)
                                .clip(CircleShape)
                                .background(
                                    if (audioState.isPaused) CameraOverlayColors.Amber else CameraOverlayColors.Crimson
                                )
                        )
                    }
                    Text(
                        text = when {
                            audioState.isRecording && audioState.isPaused -> "已暂停 · 后台保持待命"
                            audioState.isRecording -> "AAC ${audioQuality.shortLabel} · 锁屏或拍照均可继续"
                            else -> "AAC ${audioQuality.shortLabel} · 轻按开始后台录音"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(34.dp))

            // Real-time audio waveform visualizer
            AudioWaveformBars(
                samples = audioState.waveformSamples,
                isRecording = audioState.isRecording,
                isPaused = audioState.isPaused,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            )
        }
    }
}

@Composable
private fun AudioWaveformBars(
    samples: List<Float>,
    isRecording: Boolean,
    isPaused: Boolean,
    modifier: Modifier = Modifier
) {
    val barCount = 44
    Canvas(modifier = modifier) {
        val totalWidth = size.width
        val totalHeight = size.height
        val centerY = totalHeight / 2f
        val gap = 3.dp.toPx()
        val barWidth = ((totalWidth - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        val padded = if (samples.size >= barCount) {
            samples.takeLast(barCount)
        } else {
            List(barCount - samples.size) { 0f } + samples
        }

        for (i in 0 until barCount) {
            val raw = padded[i]
            val fraction = when {
                !isRecording -> 0.06f
                isPaused -> (raw * 0.55f).coerceAtLeast(0.06f)
                else -> raw.coerceIn(0.06f, 1f)
            }
            val barHeight = (totalHeight * fraction).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + gap)
            val top = centerY - barHeight / 2f

            val color = when {
                !isRecording -> Color.White.copy(alpha = 0.16f)
                isPaused -> CameraOverlayColors.Amber.copy(alpha = if (raw > 0.05f) 0.55f else 0.18f)
                raw > 0.05f -> {
                    val intensity = (0.48f + raw * 0.52f).coerceIn(0.48f, 1f)
                    CameraOverlayColors.Crimson.copy(alpha = intensity)
                }
                else -> Color.White.copy(alpha = 0.18f)
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(x, top),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }
    }
}
