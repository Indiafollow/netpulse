package com.netpulse.scanner.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.netpulse.scanner.data.AccentPalette
import com.netpulse.scanner.data.ThemeMode

@Immutable
data class NetPulseColors(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val surfaceSubtle: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentInk: Color,
    val positive: Color,
    val positiveSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color
)

private val LightPalette = NetPulseColors(
    isDark = false,
    canvas = Color(0xFFF5F6F8),
    card = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFEEF1F5),
    border = Color(0xFFE2E6ED),
    borderStrong = Color(0xFFCBD2DC),
    textPrimary = Color(0xFF101828),
    textSecondary = Color(0xFF475467),
    textMuted = Color(0xFF6B778C),
    accent = Color(0xFF165DFC),
    accentSoft = Color(0xFFEBF2FF),
    accentInk = Color(0xFFFFFFFF),
    positive = Color(0xFF0E7A55),
    positiveSoft = Color(0xFFE6F5EF),
    warning = Color(0xFFB45309),
    warningSoft = Color(0xFFFEF3C7),
    danger = Color(0xFFC81E1E),
    dangerSoft = Color(0xFFFEE4E2)
)

private val DarkPalette = NetPulseColors(
    isDark = true,
    canvas = Color(0xFF0D1117),
    card = Color(0xFF161B22),
    surfaceSubtle = Color(0xFF1E252E),
    border = Color(0xFF28303B),
    borderStrong = Color(0xFF394454),
    textPrimary = Color(0xFFF0F3F6),
    textSecondary = Color(0xFFA7B3C2),
    textMuted = Color(0xFF7B8797),
    accent = Color(0xFF4E8FFF),
    accentSoft = Color(0xFF172742),
    accentInk = Color(0xFF08101E),
    positive = Color(0xFF34D399),
    positiveSoft = Color(0xFF0F2921),
    warning = Color(0xFFFBBF24),
    warningSoft = Color(0xFF2C220F),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF321619)
)

private fun applyAccent(base: NetPulseColors, accent: AccentPalette): NetPulseColors {
    return if (base.isDark) {
        when (accent) {
            AccentPalette.BLUE -> base
            AccentPalette.EMERALD -> base.copy(
                accent = Color(0xFF2DD49F),
                accentSoft = Color(0xFF0E2C24),
                accentInk = Color(0xFF062018)
            )
            AccentPalette.AMBER -> base.copy(
                accent = Color(0xFFF5A623),
                accentSoft = Color(0xFF2E220D),
                accentInk = Color(0xFF201604)
            )
            AccentPalette.GRAPHITE -> base.copy(
                accent = Color(0xFFD0D7E2),
                accentSoft = Color(0xFF232A35),
                accentInk = Color(0xFF0D1117)
            )
        }
    } else {
        when (accent) {
            AccentPalette.BLUE -> base
            AccentPalette.EMERALD -> base.copy(
                accent = Color(0xFF057A55),
                accentSoft = Color(0xFFE6F6F0),
                accentInk = Color(0xFFFFFFFF)
            )
            AccentPalette.AMBER -> base.copy(
                accent = Color(0xFFB45309),
                accentSoft = Color(0xFFFEF3C7),
                accentInk = Color(0xFFFFFFFF)
            )
            AccentPalette.GRAPHITE -> base.copy(
                accent = Color(0xFF1F2937),
                accentSoft = Color(0xFFEAECEF),
                accentInk = Color(0xFFFFFFFF)
            )
        }
    }
}

val LocalNetPulseColors = staticCompositionLocalOf { LightPalette }

object NetPulseThemeTokens {
    val colors: NetPulseColors
        @Composable get() = LocalNetPulseColors.current
}

private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun NetPulseTheme(
    themeMode: ThemeMode,
    accentPalette: AccentPalette = AccentPalette.BLUE,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = applyAccent(if (isDark) DarkPalette else LightPalette, accentPalette)

    val m3Scheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentInk,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.accentInk,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(LocalNetPulseColors provides palette) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = AppTypography,
            content = content
        )
    }
}
