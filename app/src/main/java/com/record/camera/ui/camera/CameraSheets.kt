package com.record.camera.ui.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Remove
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
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.record.camera.data.AppSettingsState
import com.record.camera.ui.theme.VelumThemeTokens

@Composable
private fun velumSwitchColors(): SwitchColors {
    val colors = MaterialTheme.colorScheme
    val isDark = VelumThemeTokens.extra.isDark
    return SwitchDefaults.colors(
        checkedThumbColor = if (isDark) colors.onPrimary else Color.White,
        checkedTrackColor = colors.primary,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = if (isDark) Color(0xFFB4B4BE) else Color.White,
        uncheckedTrackColor = if (isDark) Color(0xFF32323D) else Color(0xFFD6D6DF),
        uncheckedBorderColor = Color.Transparent
    )
}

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
    val cardColor = if (extra.isDark) colors.surfaceVariant else colors.background

    var intervalSec by remember { mutableIntStateOf(settings.autoIntervalSec) }
    var shotsPerRound by remember { mutableIntStateOf(settings.autoShotsPerRound) }
    var maxShots by remember { mutableIntStateOf(settings.autoMaxShots) }
    var stopOnAppResume by remember { mutableStateOf(settings.autoStopOnAppResume) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timelapse,
                    contentDescription = null,
                    tint = extra.accent,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "自动盲拍",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "完全静音无震动 · 强制关闭闪光灯 · 退后台与锁屏继续运行",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            // 1. Interval seconds
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "拍摄间隔（每 ${intervalSec} 秒一轮）",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { intervalSec = (intervalSec - 1).coerceAtLeast(2) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "减少秒数", tint = colors.onSurface)
                    }
                    Text(
                        text = "${intervalSec}s",
                        color = extra.accent,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    IconButton(
                        onClick = { intervalSec = (intervalSec + 1).coerceAtMost(300) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "增加秒数", tint = colors.onSurface)
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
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

            Spacer(modifier = Modifier.height(14.dp))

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

            Spacer(modifier = Modifier.height(14.dp))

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
                listOf(30 to "30张", 60 to "60张", 100 to "100张", 200 to "200张", 0 to "不限(30分)").forEach { (cap, label) ->
                    OptionChip(
                        label = label,
                        selected = maxShots == cap,
                        onClick = { maxShots = cap }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 4. Auto stop on returning to app
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cardColor,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { stopOnAppResume = !stopOnAppResume }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "开始并退后台（每 ${intervalSec}s 拍 ${shotsPerRound} 张）",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CameraSettingsSheet(
    settings: AppSettingsState,
    onDismiss: () -> Unit,
    onFlashAllowedChange: (Boolean) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenAutoCaptureConfig: () -> Unit,
    onRequestAddQuickTile: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra
    val cardColor = if (extra.isDark) colors.surfaceVariant else colors.background

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Text(
                text = "相机设置",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "默认全程关闭闪光灯与震动，保证静默隐私拍摄",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardColor,
                border = BorderStroke(0.5.dp, extra.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    // Flash allowed switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onFlashAllowedChange(!settings.flashAllowed) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (settings.flashAllowed) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = null,
                            tint = if (settings.flashAllowed) extra.accent else colors.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "允许开启闪光灯",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "关闭时锁定禁用闪光灯与补光灯，防止误闪",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = settings.flashAllowed,
                            onCheckedChange = onFlashAllowedChange,
                            colors = velumSwitchColors()
                        )
                    }

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    // Haptics switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onHapticsEnabledChange(!settings.hapticsEnabled) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = null,
                            tint = if (settings.hapticsEnabled) extra.accent else colors.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "触觉震动反馈",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "关闭时拍照、悬浮窗与选片均完全无震动",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = settings.hapticsEnabled,
                            onCheckedChange = onHapticsEnabledChange,
                            colors = velumSwitchColors()
                        )
                    }

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    // Auto capture preset shortcut
                    val capLabel = if (settings.autoMaxShots > 0) "上限 ${settings.autoMaxShots} 张" else "不限(30分)"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                onOpenAutoCaptureConfig()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timelapse,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "自动盲拍参数",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "每 ${settings.autoIntervalSec} 秒拍 ${settings.autoShotsPerRound} 张 · $capLabel",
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

                    HorizontalDivider(color = extra.borderSubtle, thickness = 0.5.dp)

                    // Quick Settings Tile setup
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                onRequestAddQuickTile()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DashboardCustomize,
                            contentDescription = null,
                            tint = extra.accent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "下拉快捷磁贴",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "添加 Velum 磁贴到控制中心，支持锁屏快捷操作",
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
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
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
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = if (extra.isDark) colors.surfaceVariant else colors.background,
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
