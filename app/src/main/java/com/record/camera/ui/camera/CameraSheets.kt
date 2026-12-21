package com.record.camera.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.record.camera.camera.FloatingKeyAccessibilityService
import com.record.camera.data.AppSettingsState
import com.record.camera.data.AudioQualityOption
import com.record.camera.data.PhotoQualityOption
import com.record.camera.data.ThemeMode
import com.record.camera.data.VideoBitrateOption
import com.record.camera.data.VideoQualityOption
import com.record.camera.ui.components.VelumSegmentedControl
import com.record.camera.ui.components.velumSwitchColors
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumThemeTokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AutoCaptureConfigSheet(
    settings: AppSettingsState,
    onDismiss: () -> Unit,
    onStartAndBackground: (intervalSec: Int, shotsPerRound: Int, maxShots: Int, stopOnAppResume: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    var intervalSec by remember { mutableIntStateOf(settings.autoIntervalSec) }
    var shotsPerRound by remember { mutableIntStateOf(settings.autoShotsPerRound) }
    var maxShots by remember { mutableIntStateOf(settings.autoMaxShots) }
    var stopOnAppResume by remember { mutableStateOf(settings.autoStopOnAppResume) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = VelumRadius.Sheet, topEnd = VelumRadius.Sheet),
        containerColor = colors.surface,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extra.accentSoft,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Timelapse,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "自动盲拍",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface
                    )
                    Text(
                        text = "完全静音无震动 · 强制关闪光灯 · 退后台与锁屏可运行",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Grouped parameter card
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    // 1. Interval seconds
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "拍摄间隔",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { intervalSec = (intervalSec - 1).coerceAtLeast(2) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Remove,
                                    contentDescription = "减少秒数",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "${intervalSec}s",
                                color = extra.accent,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            IconButton(
                                onClick = { intervalSec = (intervalSec + 1).coerceAtMost(300) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "增加秒数",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(3, 5, 10, 15, 30, 60).forEach { sec ->
                            OptionChip(
                                label = "${sec}秒",
                                selected = intervalSec == sec,
                                onClick = { intervalSec = sec }
                            )
                        }
                    }

                    HorizontalDivider(
                        color = extra.borderSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // 2. Shots per round
                    Text(
                        text = "每轮连拍张数",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(1, 2, 3, 5).forEach { count ->
                            OptionChip(
                                label = "${count}张",
                                selected = shotsPerRound == count,
                                onClick = { shotsPerRound = count }
                            )
                        }
                    }

                    HorizontalDivider(
                        color = extra.borderSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // 3. Max shots safeguard
                    Text(
                        text = "自动停止上限（防忘关发烫）",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(30 to "30张", 60 to "60张", 100 to "100张", 200 to "200张", 0 to "不限(30分)")
                            .forEach { (cap, label) ->
                                OptionChip(
                                    label = label,
                                    selected = maxShots == cap,
                                    onClick = { maxShots = cap }
                                )
                            }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 4. Auto stop on returning to app
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { stopOnAppResume = !stopOnAppResume }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "切回 App 自动停止",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "关闭时，切回主界面可继续拍并随时进暗房看片",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = stopOnAppResume,
                        onCheckedChange = { stopOnAppResume = it },
                        colors = velumSwitchColors()
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = {
                    onStartAndBackground(intervalSec, shotsPerRound, maxShots, stopOnAppResume)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "开始并退后台（每 ${intervalSec}s 拍 ${shotsPerRound} 张）",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CameraSettingsSheet(
    settings: AppSettingsState,
    onDismiss: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onPhotoQualityChange: (PhotoQualityOption) -> Unit,
    onVideoQualityChange: (VideoQualityOption) -> Unit,
    onVideoBitrateChange: (VideoBitrateOption) -> Unit,
    onAudioQualityChange: (AudioQualityOption) -> Unit,
    onFlashAllowedChange: (Boolean) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onVolumeKeyShutterChange: (Boolean) -> Unit,
    onFloatingVolumeKeyShortcutChange: (Boolean) -> Unit,
    onOpenAutoCaptureConfig: () -> Unit,
    onRequestAddQuickTile: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = VelumRadius.Sheet, topEnd = VelumRadius.Sheet),
        containerColor = colors.surface,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp)
        ) {
            Text(
                text = "相机设置",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "默认全程关闭闪光灯与震动，保证静默隐私拍摄",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Section 1: Appearance
            SettingsSectionLabel(text = "外观主题")
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Brightness6,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "界面配色模式",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "应用于私有暗房、设置与快捷磁贴（取景页保持沉浸深色）",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    VelumSegmentedControl(
                        options = ThemeMode.entries.map { it to it.label },
                        selected = settings.themeMode,
                        onSelect = onThemeModeChange
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Section 2: Capture Quality, Bitrate & Audio Quality
            SettingsSectionLabel(text = "画质与音质")
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    // Photo Quality
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "照片画质",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = settings.photoQuality.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    VelumSegmentedControl(
                        options = PhotoQualityOption.entries.map { it to it.label },
                        selected = settings.photoQuality,
                        onSelect = onPhotoQualityChange
                    )

                    HorizontalDivider(
                        color = extra.borderSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // Video Resolution
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "视频分辨率",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "MP4 封装 · 不支持 4K 的镜头将自动回退至 1080p",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    VelumSegmentedControl(
                        options = VideoQualityOption.entries.map { it to it.label },
                        selected = settings.videoQuality,
                        onSelect = onVideoQualityChange
                    )

                    HorizontalDivider(
                        color = extra.borderSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // Video Bitrate
                    val bitrateHint = settings.videoBitrate.approxMbPerMin?.let { mb ->
                        "目标码率 ${settings.videoBitrate.label}bps · 约 $mb MB/分钟"
                    } ?: "跟随设备默认码率（1080p 通常约 20 Mbps / 150 MB/分钟）"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "视频码率",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = bitrateHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VideoBitrateOption.entries.forEach { option ->
                            OptionChip(
                                label = option.label,
                                selected = settings.videoBitrate == option,
                                onClick = { onVideoBitrateChange(option) }
                            )
                        }
                    }

                    HorizontalDivider(
                        color = extra.borderSubtle,
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )

                    // Audio Quality
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "录音音质",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = settings.audioQuality.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    VelumSegmentedControl(
                        options = AudioQualityOption.entries.map { it to "${it.label} ${it.shortLabel}" },
                        selected = settings.audioQuality,
                        onSelect = onAudioQualityChange
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Section 3: Capture & Privacy
            SettingsSectionLabel(text = "拍摄与隐私")
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsSwitchRow(
                        icon = if (settings.flashAllowed) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        title = "允许开启闪光灯",
                        subtitle = "关闭时锁定禁用闪光灯与补光灯，防止误闪",
                        checked = settings.flashAllowed,
                        onCheckedChange = onFlashAllowedChange
                    )

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    SettingsSwitchRow(
                        icon = Icons.Rounded.Vibration,
                        title = "触觉震动反馈",
                        subtitle = "关闭时拍照、悬浮窗与选片均完全无震动",
                        checked = settings.hapticsEnabled,
                        onCheckedChange = onHapticsEnabledChange
                    )

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    SettingsSwitchRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        title = "音量键快门",
                        subtitle = "在取景页按音量加/减键可快速拍照或启停录像",
                        checked = settings.volumeKeyShutter,
                        onCheckedChange = onVolumeKeyShutterChange
                    )

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    SettingsSwitchRow(
                        icon = Icons.Rounded.PhotoCamera,
                        title = "悬浮窗音量键快捷操作",
                        subtitle = "悬浮窗运行时：双击音量下键盲拍/启停录像，同时按音量+/-退出应用（需在无障碍中启用 Velum）",
                        checked = settings.floatingVolumeKeyShortcut,
                        onCheckedChange = { enabled ->
                            onFloatingVolumeKeyShortcutChange(enabled)
                            if (enabled && !FloatingKeyAccessibilityService.isEnabled(context)) {
                                FloatingKeyAccessibilityService.openSettings(context)
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Section 3: Shortcuts
            SettingsSectionLabel(text = "快捷拍摄")
            Surface(
                shape = RoundedCornerShape(VelumRadius.Card),
                color = extra.cardElevated,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    val capLabel = if (settings.autoMaxShots > 0) "上限 ${settings.autoMaxShots} 张" else "不限(30分)"
                    SettingsLinkRow(
                        icon = Icons.Rounded.Timelapse,
                        title = "自动盲拍参数",
                        subtitle = "每 ${settings.autoIntervalSec} 秒拍 ${settings.autoShotsPerRound} 张 · $capLabel",
                        onClick = {
                            onDismiss()
                            onOpenAutoCaptureConfig()
                        }
                    )

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    SettingsLinkRow(
                        icon = Icons.Rounded.DashboardCustomize,
                        title = "下拉快捷磁贴",
                        subtitle = "添加 Velum 磁贴到控制中心，支持锁屏快捷操作",
                        onClick = {
                            onDismiss()
                            onRequestAddQuickTile()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) extra.accent else colors.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = velumSwitchColors()
        )
    }
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = extra.accent,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(VelumRadius.Chip),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surface,
            labelColor = colors.onSurfaceVariant,
            selectedContainerColor = extra.accentSoft,
            selectedLabelColor = extra.accent
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = extra.borderSubtle,
            selectedBorderColor = extra.accent
        )
    )
}
