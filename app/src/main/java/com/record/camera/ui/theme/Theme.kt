package com.record.camera.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class VelumExtraColors(
    val accent: Color,
    val accentSoft: Color,
    val emerald: Color,
    val emeraldSoft: Color,
    val crimson: Color,
    val crimsonSoft: Color,
    val cardElevated: Color,
    val borderSubtle: Color,
    val cameraGlassBg: Color,
    val isDark: Boolean
)

val LocalVelumColors = staticCompositionLocalOf { DarkExtraColors }

object VelumThemeTokens {
    val extra: VelumExtraColors
        @Composable get() = LocalVelumColors.current
}

object VelumRadius {
    val Thumb = 10.dp
    val Chip = 12.dp
    val Card = 18.dp
    val Sheet = 28.dp
    val Pill = 999.dp
}

object VelumMotion {
    fun <T> snappySpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    fun <T> bouncySpring(): SpringSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow
    )
}

/**
 * Camera viewfinder & media viewer stay dark and glare-free regardless of theme mode.
 */
object CameraOverlayColors {
    val GlassBg = Color(0x99101015)
    val GlassBgStrong = Color(0xCC121218)
    val GlassBorder = Color(0x29FFFFFF)
    val Amber = Color(0xFFF59E0B)
    val AmberSoft = Color(0x33F59E0B)
    val Crimson = Color(0xFFEF4444)
    val Emerald = Color(0xFF10B981)
    val Obsidian = Color(0xFF09090B)
    val SurfaceElevated = Color(0xFF1C1C22)
}

/**
 * Shared ARGB int colors for Android View surfaces (FloatingCameraService & TileMenuActivity)
 * so every surface in Velum speaks one visual language.
 */
object VelumViewColors {
    const val AMBER = 0xFFF59E0B.toInt()
    const val AMBER_LIGHT = 0xFFD97706.toInt()
    const val CRIMSON = 0xFFEF4444.toInt()
    const val CRIMSON_LIGHT = 0xFFDC2626.toInt()
    const val EMERALD = 0xFF10B981.toInt()
    const val OBSIDIAN = 0xFF09090B.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    // Dark surfaces
    const val DARK_CARD_BG = 0xF5131317.toInt()
    const val DARK_TILE_BG = 0xFF1D1D24.toInt()
    const val DARK_STROKE = 0x24FFFFFF
    const val DARK_TEXT = 0xFFF4F4F6.toInt()
    const val DARK_TEXT_DIM = 0xA6FFFFFF.toInt()
    const val DARK_SCRIM = 0x66000000

    // Light surfaces (for TileMenuActivity when Light theme is active)
    const val LIGHT_CARD_BG = 0xFAFFFFFF.toInt()
    const val LIGHT_TILE_BG = 0xFFF2F2F7.toInt()
    const val LIGHT_STROKE = 0x1F18181B
    const val LIGHT_TEXT = 0xFF18181B.toInt()
    const val LIGHT_TEXT_DIM = 0xFF6B6B76.toInt()
    const val LIGHT_SCRIM = 0x45000000
}

private val VelumDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color(0xFF09090B),
    secondary = Color(0xFFF4F4F6),
    onSecondary = Color(0xFF09090B),
    background = Color(0xFF09090B),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF131317),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF1D1D24),
    onSurfaceVariant = Color(0xFFA1A1AC),
    error = Color(0xFFEF4444),
    onError = Color.White,
    outline = Color(0xFF2B2B35)
)

private val VelumLightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    secondary = Color(0xFF18181B),
    onSecondary = Color.White,
    background = Color(0xFFF6F6F9),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFECECF2),
    onSurfaceVariant = Color(0xFF63636F),
    error = Color(0xFFDC2626),
    onError = Color.White,
    outline = Color(0xFFE0E0E8)
)

private val DarkExtraColors = VelumExtraColors(
    accent = Color(0xFFF59E0B),
    accentSoft = Color(0x2EF59E0B),
    emerald = Color(0xFF10B981),
    emeraldSoft = Color(0x2610B981),
    crimson = Color(0xFFEF4444),
    crimsonSoft = Color(0x26EF4444),
    cardElevated = Color(0xFF1C1C23),
    borderSubtle = Color(0xFF2A2A34),
    cameraGlassBg = CameraOverlayColors.GlassBg,
    isDark = true
)

private val LightExtraColors = VelumExtraColors(
    accent = Color(0xFFD97706),
    accentSoft = Color(0x1FD97706),
    emerald = Color(0xFF059669),
    emeraldSoft = Color(0x1F059669),
    crimson = Color(0xFFDC2626),
    crimsonSoft = Color(0x1FDC2626),
    cardElevated = Color(0xFFF2F2F7),
    borderSubtle = Color(0xFFE2E2EA),
    cameraGlassBg = CameraOverlayColors.GlassBg,
    isDark = false
)

private val VelumShapes = Shapes(
    small = RoundedCornerShape(VelumRadius.Thumb),
    medium = RoundedCornerShape(VelumRadius.Card),
    large = RoundedCornerShape(VelumRadius.Sheet)
)

private val VelumTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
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
            shapes = VelumShapes,
            typography = VelumTypography,
            content = content
        )
    }
}
