package com.record.camera.ui.tile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.record.camera.R
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters

@Composable
internal fun TileControlSheet(
    visible: Boolean,
    autoRunning: Boolean,
    autoPaused: Boolean,
    autoCount: Int,
    autoIntervalSec: Int,
    autoShotsPerRound: Int,
    recRunning: Boolean,
    recPaused: Boolean,
    recDurationMs: Long,
    audioRunning: Boolean,
    audioPaused: Boolean,
    audioDurationMs: Long,
    audioQualityShortLabel: String,
    floatRunning: Boolean,
    onDismiss: () -> Unit,
    onAutoCaptureClick: () -> Unit,
    onBackgroundRecordingClick: () -> Unit,
    onBackgroundAudioClick: () -> Unit,
    onFloatingCameraClick: () -> Unit,
    onOpenMainAppClick: () -> Unit,
    onTogglePauseCameraTask: () -> Unit,
    onTogglePauseAudio: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    val anyActive = recRunning || audioRunning || autoRunning || floatRunning
    val statusAccent = when {
        recRunning || audioRunning -> extra.crimson
        autoRunning || floatRunning -> extra.accent
        else -> colors.onSurfaceVariant
    }
    val statusText = when {
        recRunning -> {
            val t = Formatters.formatDuration(recDurationMs)
            if (recPaused) "录像暂停 $t" else "后台录像 $t"
        }

        audioRunning && autoRunning -> {
            val t = Formatters.formatDuration(audioDurationMs)
            "录音 $t · 盲拍中"
        }

        audioRunning && floatRunning -> {
            val t = Formatters.formatDuration(audioDurationMs)
            "录音 $t · 悬浮窗"
        }

        audioRunning -> {
            val t = Formatters.formatDuration(audioDurationMs)
            if (audioPaused) "录音暂停 $t" else "后台录音 $t"
        }

        autoRunning -> {
            val countPart = if (autoCount > 0) "已拍 ${autoCount} 张" else "盲拍中"
            if (autoPaused) "盲拍暂停 · $countPart" else countPart
        }

        floatRunning -> "悬浮窗运行中"
        else -> "静默待命"
    }
    val isStatusPaused = when {
        recRunning -> recPaused
        audioRunning && !autoRunning && !floatRunning -> audioPaused
        autoRunning && !audioRunning -> autoPaused
        else -> false
    }

    val infiniteTransition = rememberInfiniteTransition(label = "statusPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (extra.isDark) 0.46f else 0.32f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(VelumMotion.snappySpring()) { it / 3 } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(150)) { it / 3 } + fadeOut(tween(130))
        ) {
            Surface(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 96.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                shape = RoundedCornerShape(VelumRadius.Sheet),
                color = colors.surface.copy(alpha = if (extra.isDark) 0.96f else 0.98f),
                shadowElevation = 20.dp,
                border = BorderStroke(0.75.dp, extra.borderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    // Header: Brand + Live Status Pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = extra.accentSoft,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_tile_velum),
                                        contentDescription = null,
                                        tint = extra.accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Velum",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "快捷拍摄与录音控制",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(VelumRadius.Pill),
                            color = when {
                                recRunning || audioRunning -> extra.crimsonSoft
                                autoRunning || floatRunning -> extra.accentSoft
                                else -> extra.cardElevated
                            },
                            border = BorderStroke(
                                0.75.dp,
                                if (anyActive) statusAccent.copy(alpha = 0.45f) else extra.borderSubtle
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (anyActive) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .alpha(if (isStatusPaused) 0.5f else pulseAlpha)
                                            .clip(CircleShape)
                                            .background(statusAccent)
                                    )
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = statusAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Contextual Live Control Banner for Video Recording or Auto-Capture
                    if (recRunning || autoRunning) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LiveTaskControlBanner(
                            title = if (recRunning) "后台录像控制" else "自动盲拍控制",
                            isPaused = if (recRunning) recPaused else autoPaused,
                            accent = if (recRunning) extra.crimson else extra.accent,
                            softBg = if (recRunning) extra.crimsonSoft else extra.accentSoft,
                            onAccentContent = if (recRunning) Color.White else colors.onPrimary,
                            onTogglePause = onTogglePauseCameraTask,
                            onStop = {
                                if (recRunning) onBackgroundRecordingClick() else onAutoCaptureClick()
                            }
                        )
                    }

                    // Contextual Live Control Banner for Audio Recording (can co-exist with Auto-Capture)
                    if (audioRunning) {
                        Spacer(modifier = Modifier.height(if (recRunning || autoRunning) 8.dp else 12.dp))
                        LiveTaskControlBanner(
                            title = "后台录音 · ${Formatters.formatDuration(audioDurationMs)}",
                            isPaused = audioPaused,
                            accent = extra.crimson,
                            softBg = extra.crimsonSoft,
                            onAccentContent = Color.White,
                            onTogglePause = onTogglePauseAudio,
                            onStop = onBackgroundAudioClick
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Row 1: 自动盲拍 | 后台录像
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoActionTile(
                            icon = Icons.Rounded.Timelapse,
                            title = "自动盲拍",
                            subtitle = if (autoRunning) "运行中 · 点击停止" else "每 ${autoIntervalSec}s · ${autoShotsPerRound}张/轮",
                            active = autoRunning,
                            activeAccent = extra.accent,
                            activeSoftBg = extra.accentSoft,
                            onClick = onAutoCaptureClick,
                            modifier = Modifier.weight(1f)
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.Videocam,
                            title = "后台录像",
                            subtitle = if (recRunning) "录制中 · 点击停止" else "锁屏与后台续录",
                            active = recRunning,
                            activeAccent = extra.crimson,
                            activeSoftBg = extra.crimsonSoft,
                            onClick = onBackgroundRecordingClick,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Row 2: 后台录音 | 悬浮窗
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoActionTile(
                            icon = Icons.Rounded.Mic,
                            title = "后台录音",
                            subtitle = if (audioRunning) "录音中 · 点击停止" else "AAC $audioQualityShortLabel · 可并行拍照",
                            active = audioRunning,
                            activeAccent = extra.crimson,
                            activeSoftBg = extra.crimsonSoft,
                            onClick = onBackgroundAudioClick,
                            modifier = Modifier.weight(1f)
                        )
                        BentoActionTile(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            title = "悬浮窗",
                            subtitle = if (floatRunning) "运行中 · 点击关闭" else "右侧贴边隐蔽小窗",
                            active = floatRunning,
                            activeAccent = extra.accent,
                            activeSoftBg = extra.accentSoft,
                            onClick = onFloatingCameraClick,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Row 3: Full-width Open Main App bar
                    Surface(
                        onClick = onOpenMainAppClick,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = extra.cardElevated,
                        border = BorderStroke(0.75.dp, extra.borderSubtle)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surface,
                                    border = BorderStroke(0.5.dp, extra.borderSubtle),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.CameraAlt,
                                            contentDescription = null,
                                            tint = colors.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "打开主界面",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "完整相机、录音与私有暗房",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun LiveTaskControlBanner(
    title: String,
    isPaused: Boolean,
    accent: Color,
    softBg: Color,
    onAccentContent: Color,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = softBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(VelumRadius.Pill),
                    color = colors.surface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            tint = colors.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isPaused) "继续" else "暂停",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Surface(
                    onClick = onStop,
                    shape = RoundedCornerShape(VelumRadius.Pill),
                    color = accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            tint = onAccentContent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "结束",
                            style = MaterialTheme.typography.labelMedium,
                            color = onAccentContent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    activeAccent: Color,
    activeSoftBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    val containerBg by animateColorAsState(
        targetValue = if (active) activeSoftBg else extra.cardElevated,
        animationSpec = tween(180),
        label = "bentoBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) activeAccent.copy(alpha = 0.65f) else extra.borderSubtle,
        animationSpec = tween(180),
        label = "bentoBorder"
    )

    Surface(
        onClick = onClick,
        modifier = modifier.height(94.dp),
        shape = RoundedCornerShape(20.dp),
        color = containerBg,
        border = BorderStroke(if (active) 1.25.dp else 0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = CircleShape,
                color = if (active) activeAccent else colors.surface,
                border = if (active) null else BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = if (active) {
                            if (activeAccent == extra.crimson) Color.White else colors.onPrimary
                        } else {
                            colors.onSurface
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (active) activeAccent else colors.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) activeAccent.copy(alpha = 0.85f) else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
