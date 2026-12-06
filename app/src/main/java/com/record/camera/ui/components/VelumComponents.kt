package com.record.camera.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.record.camera.VelumApplication
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumThemeTokens

/**
 * Returns a haptic trigger strictly gated by [com.record.camera.data.AppSettingsState.hapticsEnabled].
 */
@Composable
fun rememberVelumHaptic(): (HapticFeedbackType) -> Unit {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val appSettings = remember(context) {
        (context.applicationContext as? VelumApplication)?.appSettings
    }
    return remember(haptic, appSettings) {
        { type ->
            if (appSettings?.state?.value?.hapticsEnabled == true) {
                haptic.performHapticFeedback(type)
            }
        }
    }
}

@Composable
fun velumSwitchColors(): SwitchColors {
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

@Composable
fun VelumGlassPill(
    modifier: Modifier = Modifier,
    color: Color = CameraOverlayColors.GlassBg,
    borderColor: Color = CameraOverlayColors.GlassBorder,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(VelumRadius.Pill),
        color = color,
        border = BorderStroke(0.75.dp, borderColor),
        content = content
    )
}

@Composable
fun <T> VelumSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (extra.isDark) colors.background else extra.cardElevated,
        border = BorderStroke(0.5.dp, extra.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bg by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (extra.isDark) colors.surfaceVariant else colors.surface
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(160),
                    label = "segBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) extra.accent else colors.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "segFg"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(bg)
                        .clickable { onSelect(value) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelumConfirmSheet(
    title: String,
    description: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
    isDestructive: Boolean = false,
    checkboxLabel: String? = null,
    checkboxChecked: Boolean = false,
    onCheckboxChange: ((Boolean) -> Unit)? = null,
    isBusy: Boolean = false,
    progressText: String? = null,
    progressFraction: Float? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra
    val accentTint = if (isDestructive) extra.crimson else extra.accent

    ModalBottomSheet(
        onDismissRequest = { if (!isBusy) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = VelumRadius.Sheet, topEnd = VelumRadius.Sheet),
        containerColor = colors.surface,
        contentColor = colors.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (icon != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isDestructive) extra.crimsonSoft else extra.accentSoft,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )

            if (checkboxLabel != null && onCheckboxChange != null && !isBusy) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = extra.cardElevated,
                    border = BorderStroke(0.5.dp, extra.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCheckboxChange(!checkboxChecked) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Checkbox(
                            checked = checkboxChecked,
                            onCheckedChange = onCheckboxChange,
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.primary,
                                checkmarkColor = colors.onPrimary
                            )
                        )
                        Text(
                            text = checkboxLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface
                        )
                    }
                }
            }

            if (isBusy) {
                Spacer(modifier = Modifier.height(18.dp))
                if (progressText != null) {
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelLarge,
                        color = extra.accent
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = accentTint,
                        trackColor = extra.borderSubtle
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = accentTint,
                        trackColor = extra.borderSubtle
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            } else {
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, extra.borderSubtle),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "取消",
                            color = colors.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDestructive) extra.crimson else colors.primary,
                            contentColor = if (isDestructive) Color.White else colors.onPrimary
                        ),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.weight(1.35f)
                    ) {
                        Text(
                            text = confirmLabel,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
