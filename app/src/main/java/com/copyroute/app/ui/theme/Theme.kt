package com.copyroute.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object BuugooColors {
    val Canvas = Color(0xFFFAF9F5)

    // Material Design 3 tonal surface & container hierarchy
    val SurfaceContainerLowest = Color(0xFFFFFFFF)
    val SurfaceContainerLow = Color(0xFFF2F0E8)
    val SurfaceContainer = Color(0xFFEBE8DE)
    val SurfaceContainerHigh = Color(0xFFE3E0D4)
    val SurfaceContainerHighest = Color(0xFFDAD6C8)

    // Material Design 3 brand tonal containers
    val PrimaryContainer = Color(0xFFDBE8D0)
    val OnPrimaryContainer = Color(0xFF1A3012)
    val SecondaryContainer = Color(0xFFE4E9DC)
    val OnSecondaryContainer = Color(0xFF24331D)

    // Hairlines, inverse surfaces, and soft semantic tints
    val OutlineVariant = Color(0x24141413) // rgba(20, 20, 19, .14)
    val HairlineSubtle = Color(0x14141413) // rgba(20, 20, 19, .08)
    val InverseSurface = Color(0xFF292927)
    val InverseOnSurface = Color(0xFFF6F5F0)
    val DangerTintSoft = Color(0x17B53333) // rgba(181, 51, 51, .09)

    // Compatibility aliases mapped to M3 surfaces
    val CanvasSoft = SurfaceContainer
    val Card = SurfaceContainerLow
    val CardStrong = SurfaceContainer
    val Surface = SurfaceContainerLowest

    val Ink = Color(0xFF141413)
    val InkHover = Color(0xFF3D3D3A)
    val TextSecondary = Color(0xFF5E5D59)
    val Muted = Color(0xFF87867F)
    val Tertiary = Color(0xFFA3A199)

    val Divider = HairlineSubtle
    val HairlineStrong = OutlineVariant

    // Olive green is signal-only (active nav, progress bar, focused border, active chip, checked switch)
    val Accent = Color(0xFF5B7A4A)
    val AccentActive = Color(0xFF3F5A31)
    val AccentTint = PrimaryContainer

    val Success = Color(0xFF4A7A4C)
    val SuccessTint = Color(0xFFEEF2E8)
    val Danger = Color(0xFFB53333)
    val DangerTint = Color(0xFFFFF0F0)
    val Warning = Color(0xFFA0701C)
    val WarningTint = Color(0xFFFAF3E6)
    val Info = Color(0xFF5A6F87)

    val Backdrop = Color(0x52141413)
    val HoverWash = Color(0x0F141413)
}

object BuugooType {
    val Eyebrow = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.4.sp,
        color = BuugooColors.Muted
    )

    val TopBarTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.25).sp,
        color = BuugooColors.Ink
    )

    val DisplaySerif = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp,
        color = BuugooColors.Ink
    )

    val SectionSerif = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.35).sp,
        color = BuugooColors.Ink
    )

    val MonoData = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = BuugooColors.Ink
    )

    val MonoMuted = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = BuugooColors.TextSecondary
    )
}

private val CopyRouteLightScheme = lightColorScheme(
    primary = BuugooColors.Ink,
    onPrimary = BuugooColors.Canvas,
    primaryContainer = BuugooColors.PrimaryContainer,
    onPrimaryContainer = BuugooColors.OnPrimaryContainer,
    secondary = BuugooColors.Accent,
    onSecondary = BuugooColors.SurfaceContainerLowest,
    secondaryContainer = BuugooColors.SecondaryContainer,
    onSecondaryContainer = BuugooColors.OnSecondaryContainer,
    tertiary = BuugooColors.Info,
    onTertiary = BuugooColors.SurfaceContainerLowest,
    background = BuugooColors.Canvas,
    onBackground = BuugooColors.Ink,
    surface = BuugooColors.Canvas,
    onSurface = BuugooColors.Ink,
    surfaceVariant = BuugooColors.SurfaceContainer,
    onSurfaceVariant = BuugooColors.TextSecondary,
    outline = BuugooColors.Muted,
    outlineVariant = BuugooColors.OutlineVariant,
    error = BuugooColors.Danger,
    onError = BuugooColors.SurfaceContainerLowest,
    errorContainer = BuugooColors.DangerTint,
    onErrorContainer = BuugooColors.Danger,
    surfaceContainerLowest = BuugooColors.SurfaceContainerLowest,
    surfaceContainerLow = BuugooColors.SurfaceContainerLow,
    surfaceContainer = BuugooColors.SurfaceContainer,
    surfaceContainerHigh = BuugooColors.SurfaceContainerHigh,
    surfaceContainerHighest = BuugooColors.SurfaceContainerHighest,
    inverseSurface = BuugooColors.InverseSurface,
    inverseOnSurface = BuugooColors.InverseOnSurface,
    inversePrimary = BuugooColors.PrimaryContainer
)

private val CopyRouteTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        color = Color.Unspecified
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp,
        color = Color.Unspecified
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = Color.Unspecified
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = Color.Unspecified
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = Color.Unspecified
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = Color.Unspecified
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = Color.Unspecified
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = Color.Unspecified
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        color = Color.Unspecified
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = Color.Unspecified
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = Color.Unspecified
    )
)

@Composable
fun CopyRouteTheme(
    content: @Composable () -> Unit
) {
    // Light-only warm paper editorial theme (no automatic dark mode switch)
    MaterialTheme(
        colorScheme = CopyRouteLightScheme,
        typography = CopyRouteTypography,
        content = content
    )
}
