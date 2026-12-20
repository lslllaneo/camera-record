package com.record.camera.ui.camera

import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Timer10
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.record.camera.camera.AudioRecordingState
import com.record.camera.camera.CameraSessionManager
import com.record.camera.camera.CameraSessionState
import com.record.camera.camera.CaptureMode
import com.record.camera.camera.TimerOption
import com.record.camera.data.AudioQualityOption
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaType
import com.record.camera.data.VideoBitrateOption
import com.record.camera.data.VideoQualityOption
import com.record.camera.ui.components.VelumGlassPill
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val BURST_HOLD_THRESHOLD_MS = 260L

@Composable
internal fun CameraTopBar(
    state: CameraSessionState,
    audioState: AudioRecordingState,
    flashAllowed: Boolean,
    videoQuality: VideoQualityOption,
    videoBitrate: VideoBitrateOption,
    audioQuality: AudioQualityOption,
    isBursting: Boolean,
    burstCount: Int,
    showQuickDrawer: Boolean,
    onToggleQuickDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onCycleVideoQuality: () -> Unit,
    onCycleVideoBitrate: () -> Unit,
    onSelectAudioQuality: (AudioQualityOption) -> Unit,
    onToggleGrid: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleFlash: () -> Unit,
    onToggleAutoCapturePause: () -> Unit,
    onStopAutoCapture: () -> Unit,
    onToggleAudioPause: () -> Unit,
    onStopAudio: () -> Unit,
    onJumpToAudioMode: () -> Unit,
    onHaptic: (HapticFeedbackType) -> Unit,
    modifier: Modifier = Modifier
) {
    val isAudioMode = state.captureMode == CaptureMode.AUDIO
    Column(
        modifier = modifier
            .fillMaxWidth()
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
            state.isRecording -> RecordingStatusPill(
                isPaused = state.isPaused,
                durationMs = state.recordingDurationMs
            )

            isAudioMode && audioState.isRecording -> RecordingStatusPill(
                isPaused = audioState.isPaused,
                durationMs = audioState.durationMs,
                activePrefix = "后台录音",
                pausedPrefix = "录音暂停"
            )

            isBursting -> BurstStatusPill(count = burstCount)

            state.isAutoCapturing -> AutoCaptureStatusPill(
                capturedCount = state.autoCapturedCount,
                maxShots = state.autoMaxShots,
                nextShotInSec = state.autoNextShotInSec,
                isPaused = state.isAutoCapturePaused,
                onTogglePause = onToggleAutoCapturePause,
                onStop = onStopAutoCapture
            )

            else -> {
                val hasActiveFlash = !isAudioMode && flashAllowed && (
                    (state.captureMode == CaptureMode.VIDEO && state.torchEnabled) ||
                        (state.captureMode == CaptureMode.PHOTO && state.flashMode != ImageCapture.FLASH_MODE_OFF)
                    )
                val ratioLabel = if (state.aspectRatio == AspectRatio.RATIO_4_3) "4:3" else "16:9"
                val primaryBadgeLabel = when (state.captureMode) {
                    CaptureMode.VIDEO -> {
                        if (videoBitrate == VideoBitrateOption.AUTO) {
                            videoQuality.shortLabel
                        } else {
                            "${videoQuality.shortLabel} · ${videoBitrate.shortLabel}"
                        }
                    }

                    CaptureMode.AUDIO -> "AAC · ${audioQuality.shortLabel}"
                    CaptureMode.PHOTO -> ratioLabel
                }
                val chevronRotation by animateFloatAsState(
                    targetValue = if (showQuickDrawer) 180f else 0f,
                    animationSpec = VelumMotion.snappySpring(),
                    label = "drawerChevron"
                )

                Box(modifier = Modifier.fillMaxWidth()) {
                    VelumGlassPill(
                        borderColor = if (showQuickDrawer) {
                            CameraOverlayColors.Amber.copy(alpha = 0.55f)
                        } else {
                            CameraOverlayColors.GlassBorder
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clickable {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onToggleQuickDrawer()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = primaryBadgeLabel,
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
                            if (!isAudioMode && state.showGrid) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(CameraOverlayColors.Amber.copy(alpha = 0.85f))
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = "展开参数",
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier
                                    .size(18.dp)
                                    .rotate(chevronRotation)
                            )
                        }
                    }

                    TopCircleGlassButton(
                        icon = Icons.Rounded.Settings,
                        contentDescription = "应用设置",
                        onClick = onOpenSettings,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }

                AnimatedVisibility(
                    visible = showQuickDrawer,
                    enter = expandVertically(VelumMotion.snappySpring()) + fadeIn(tween(150)),
                    exit = shrinkVertically(VelumMotion.snappySpring()) + fadeOut(tween(120))
                ) {
                    if (isAudioMode) {
                        QuickAudioQualityPanel(
                            selected = audioQuality,
                            onSelect = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onSelectAudioQuality(it)
                            }
                        )
                    } else {
                        QuickParametersPanel(
                            state = state,
                            ratioLabel = ratioLabel,
                            videoQuality = videoQuality,
                            videoBitrate = videoBitrate,
                            flashAllowed = flashAllowed,
                            hasActiveFlash = hasActiveFlash,
                            onToggleAspectRatio = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onToggleAspectRatio()
                            },
                            onCycleVideoQuality = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onCycleVideoQuality()
                            },
                            onCycleVideoBitrate = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onCycleVideoBitrate()
                            },
                            onToggleGrid = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onToggleGrid()
                            },
                            onCycleTimer = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onCycleTimer()
                            },
                            onCycleFlash = {
                                onHaptic(HapticFeedbackType.TextHandleMove)
                                onCycleFlash()
                            }
                        )
                    }
                }
            }
        }

        // Compact floating banner when audio recording runs concurrently while in Photo/Video/Auto-Capture
        if (audioState.isRecording && !isAudioMode && !isBursting) {
            Spacer(modifier = Modifier.height(8.dp))
            ConcurrentAudioStatusPill(
                durationMs = audioState.durationMs,
                isPaused = audioState.isPaused,
                onJumpToAudio = onJumpToAudioMode,
                onTogglePause = onToggleAudioPause,
                onStop = onStopAudio
            )
        }
    }
}

@Composable
private fun QuickAudioQualityPanel(
    selected: AudioQualityOption,
    onSelect: (AudioQualityOption) -> Unit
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
            AudioQualityOption.entries.forEach { option ->
                QuickControlTile(
                    icon = Icons.Rounded.GraphicEq,
                    label = "${option.label} ${option.shortLabel}",
                    active = selected == option,
                    onClick = { onSelect(option) }
                )
            }
        }
    }
}

@Composable
private fun ConcurrentAudioStatusPill(
    durationMs: Long,
    isPaused: Boolean,
    onJumpToAudio: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    VelumGlassPill(
        color = CameraOverlayColors.GlassBgStrong,
        borderColor = CameraOverlayColors.Crimson.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onJumpToAudio)
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (isPaused) CameraOverlayColors.Amber else CameraOverlayColors.Crimson
                        )
                )
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (isPaused) {
                        "录音暂停 · ${Formatters.formatDuration(durationMs)}"
                    } else {
                        "录音中 · ${Formatters.formatDuration(durationMs)}"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "继续录音" else "暂停录音",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "停止录音",
                    tint = CameraOverlayColors.Crimson,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickParametersPanel(
    state: CameraSessionState,
    ratioLabel: String,
    videoQuality: VideoQualityOption,
    videoBitrate: VideoBitrateOption,
    flashAllowed: Boolean,
    hasActiveFlash: Boolean,
    onToggleAspectRatio: () -> Unit,
    onCycleVideoQuality: () -> Unit,
    onCycleVideoBitrate: () -> Unit,
    onToggleGrid: () -> Unit,
    onCycleTimer: () -> Unit,
    onCycleFlash: () -> Unit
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
            if (state.captureMode == CaptureMode.VIDEO) {
                QuickControlTile(
                    icon = Icons.Rounded.HighQuality,
                    label = videoQuality.shortLabel,
                    active = videoQuality != VideoQualityOption.FHD,
                    onClick = onCycleVideoQuality
                )

                QuickControlTile(
                    icon = Icons.Rounded.Speed,
                    label = if (videoBitrate == VideoBitrateOption.AUTO) "码率自动" else "码率 ${videoBitrate.shortLabel}",
                    active = videoBitrate != VideoBitrateOption.AUTO,
                    onClick = onCycleVideoBitrate
                )
            } else {
                QuickControlTile(
                    icon = Icons.Rounded.AspectRatio,
                    label = ratioLabel,
                    active = state.aspectRatio == AspectRatio.RATIO_16_9,
                    onClick = onToggleAspectRatio
                )
            }

            QuickControlTile(
                icon = if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                label = if (state.showGrid) "网格开" else "网格关",
                active = state.showGrid,
                onClick = onToggleGrid
            )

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
                    onClick = onCycleTimer
                )
            }

            val flashIcon = if (!flashAllowed) {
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
                !flashAllowed -> "已禁用"
                state.captureMode == CaptureMode.VIDEO -> if (state.torchEnabled) "补光开" else "补光关"
                state.flashMode == ImageCapture.FLASH_MODE_ON -> "常开"
                state.flashMode == ImageCapture.FLASH_MODE_AUTO -> "自动"
                else -> "关闭"
            }
            QuickControlTile(
                icon = flashIcon,
                label = flashLabel,
                active = hasActiveFlash,
                dimmed = !flashAllowed,
                onClick = onCycleFlash
            )
        }
    }
}

@Composable
internal fun TopCircleGlassButton(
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
internal fun DeckCircleActionButton(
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
private fun RecordingStatusPill(
    isPaused: Boolean,
    durationMs: Long,
    activePrefix: String = "后台续录",
    pausedPrefix: String = "已暂停"
) {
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
                text = if (isPaused) {
                    "$pausedPrefix ${Formatters.formatDuration(durationMs)}"
                } else {
                    "$activePrefix · ${Formatters.formatDuration(durationMs)}"
                },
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
                text = "连拍 $count / ${CameraSessionManager.MAX_BURST_SHOTS}",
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
internal fun InteractiveZoomBar(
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
internal fun ModeSwitcherPill(
    mode: CaptureMode,
    onModeSelected: (CaptureMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(
            CaptureMode.PHOTO to "照片",
            CaptureMode.VIDEO to "视频",
            CaptureMode.AUDIO to "录音"
        ).forEach { (item, label) ->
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
                    .padding(horizontal = 12.dp, vertical = 6.dp)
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
internal fun ShutterButton(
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
            mode == CaptureMode.VIDEO || mode == CaptureMode.AUDIO -> CameraOverlayColors.Crimson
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

                mode == CaptureMode.AUDIO && !isRecording -> {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "开始录音",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun VaultThumbnailButton(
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
            when {
                latestMedia == null -> {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "打开私有暗房",
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                latestMedia.mediaType == MediaType.AUDIO -> {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "打开私有暗房",
                        tint = CameraOverlayColors.Amber,
                        modifier = Modifier.size(26.dp)
                    )
                }

                else -> {
                    AsyncImage(
                        model = File(latestMedia.filePath),
                        contentDescription = "打开私有暗房",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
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
