package com.record.camera.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class VelumExtraColors(
    val accent: Color,
    val accentSoft: Color,
    val emerald: Color,
    val crimson: Color,
    val borderSubtle: Color,
    val cameraGlassBg: Color,
    val isDark: Boolean
)

val LocalVelumColors = staticCompositionLocalOf {
    VelumExtraColors(
        accent = Color(0xFFF59E0B),
        accentSoft = Color(0x33F59E0B),
        emerald = Color(0xFF10B981),
        crimson = Color(0xFFEF4444),
        borderSubtle = Color(0xFF2B2B34),
        cameraGlassBg = Color(0x88101014),
        isDark = true
    )
}

object VelumThemeTokens {
    val extra: VelumExtraColors
        @Composable get() = LocalVelumColors.current
}

// Camera viewfinder stays dark & immersive regardless of system light/dark mode
object CameraOverlayColors {
    val GlassBg = Color(0x88101014)
    val Amber = Color(0xFFF59E0B)
    val Crimson = Color(0xFFEF4444)
    val Obsidian = Color(0xFF09090B)
    val SurfaceElevated = Color(0xFF1E1E24)
}

private val VelumDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color(0xFF09090B),
    secondary = Color(0xFFF4F4F5),
    onSecondary = Color(0xFF09090B),
    background = Color(0xFF09090B),
    onBackground = Color(0xFFF4F4F5),
    surface = Color(0xFF141418),
    onSurface = Color(0xFFF4F4F5),
    surfaceVariant = Color(0xFF1E1E24),
    onSurfaceVariant = Color(0xFFA1A1AA),
    error = Color(0xFFEF4444),
    onError = Color.White,
    outline = Color(0xFF2B2B34)
)

private val VelumLightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    secondary = Color(0xFF18181B),
    onSecondary = Color.White,
    background = Color(0xFFF8F8FA),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFEEEEF2),
    onSurfaceVariant = Color(0xFF646470),
    error = Color(0xFFDC2626),
    onError = Color.White,
    outline = Color(0xFFE2E2E8)
)

private val DarkExtraColors = VelumExtraColors(
    accent = Color(0xFFF59E0B),
    accentSoft = Color(0x33F59E0B),
    emerald = Color(0xFF10B981),
    crimson = Color(0xFFEF4444),
    borderSubtle = Color(0xFF2B2B34),
    cameraGlassBg = Color(0x88101014),
    isDark = true
)

private val LightExtraColors = VelumExtraColors(
    accent = Color(0xFFD97706),
    accentSoft = Color(0x22D97706),
    emerald = Color(0xFF059669),
    crimson = Color(0xFFDC2626),
    borderSubtle = Color(0xFFE2E2E8),
    cameraGlassBg = Color(0x88101014),
    isDark = false
)

private val VelumTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp
    )
)

@Composable
fun VelumTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) VelumDarkColorScheme else VelumLightColorScheme
    val extraColors = if (darkTheme) DarkExtraColors else LightExtraColors

    CompositionLocalProvider(LocalVelumColors provides extraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VelumTypography,
            content = content
        )
    }
}
