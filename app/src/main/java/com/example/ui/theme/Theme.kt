package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class LumaExtendedColors(
    val isDark: Boolean,
    val canvasBackground: Color,
    val glassSurface: Color,
    val glassStrong: Color,
    val glassBorderTop: Color,
    val glassBorderSubtle: Color,
    val hairline: Color,
    val subtleFill: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val incomeGreen: Color,
    val expenseCoral: Color,
    val warningAmber: Color,
    val aiViolet: Color,
    val sapphire: Color,
    val indigo: Color,
    val cyan: Color,
    val ambientShadow: Color,
    val champagne: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val fabContainer: Color,
    val fabContent: Color
)

private val LightExtended = LumaExtendedColors(
    isDark = false,
    canvasBackground = LumaLightBackground,
    glassSurface = LumaLightGlassCard,
    glassStrong = LumaLightGlassStrong,
    glassBorderTop = Color(0xFFE8E4DC),
    glassBorderSubtle = Color(0x1C171512),
    hairline = LumaLightHairline,
    subtleFill = Color(0x0D171512),
    textPrimary = LumaLightTextPrimary,
    textSecondary = LumaLightTextSecondary,
    textTertiary = LumaLightTextTertiary,
    incomeGreen = LumaHeritageSage,
    expenseCoral = LumaTerracotta,
    warningAmber = LumaWarmOchre,
    aiViolet = LumaChampagneGold,
    sapphire = LumaObsidianInk,
    indigo = LumaSlate,
    cyan = LumaMineralTeal,
    ambientShadow = Color(0x12141413),
    champagne = LumaChampagneGold,
    heroStart = Color(0xFF191A1E),
    heroEnd = Color(0xFF282A30),
    fabContainer = Color(0xFF161618),
    fabContent = Color(0xFFFAF9F6)
)

private val DarkExtended = LumaExtendedColors(
    isDark = true,
    canvasBackground = LumaDarkBackground,
    glassSurface = LumaDarkGlassCard,
    glassStrong = LumaDarkGlassStrong,
    glassBorderTop = Color(0x24FFFFFF),
    glassBorderSubtle = Color(0x16FFFFFF),
    hairline = LumaDarkHairline,
    subtleFill = Color(0x18FFFFFF),
    textPrimary = LumaDarkTextPrimary,
    textSecondary = LumaDarkTextSecondary,
    textTertiary = LumaDarkTextTertiary,
    incomeGreen = LumaHeritageSageBright,
    expenseCoral = LumaTerracottaBright,
    warningAmber = LumaWarmOchreBright,
    aiViolet = LumaChampagneBright,
    sapphire = LumaSteelAccent,
    indigo = Color(0xFF7B8CA0),
    cyan = Color(0xFF6EA1A4),
    ambientShadow = Color(0x55000000),
    champagne = LumaChampagneBright,
    heroStart = Color(0xFF1E1F24),
    heroEnd = Color(0xFF121316),
    fabContainer = Color(0xFFF4F2EC),
    fabContent = Color(0xFF141413)
)

val LocalLumaColors = staticCompositionLocalOf { LightExtended }

private val LumaLightScheme = lightColorScheme(
    primary = LumaObsidianInk,
    onPrimary = Color(0xFFFAF9F6),
    primaryContainer = Color(0xFFE7E4DC),
    onPrimaryContainer = LumaLightTextPrimary,
    secondary = LumaChampagneGold,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3ECE1),
    onSecondaryContainer = Color(0xFF4B3920),
    tertiary = LumaMineralTeal,
    onTertiary = Color.White,
    background = LumaLightBackground,
    onBackground = LumaLightTextPrimary,
    surface = Color.White,
    onSurface = LumaLightTextPrimary,
    surfaceVariant = LumaLightSurface,
    onSurfaceVariant = LumaLightTextSecondary,
    outline = LumaLightHairline,
    error = LumaTerracotta,
    onError = Color.White
)

private val LumaDarkScheme = darkColorScheme(
    primary = LumaSteelAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF232C38),
    onPrimaryContainer = Color(0xFFE2E8F0),
    secondary = LumaChampagneBright,
    onSecondary = Color(0xFF18140E),
    secondaryContainer = Color(0xFF2D261C),
    onSecondaryContainer = Color(0xFFF0DFC2),
    tertiary = Color(0xFF6EA1A4),
    onTertiary = Color(0xFF0E1B1C),
    background = LumaDarkBackground,
    onBackground = LumaDarkTextPrimary,
    surface = LumaDarkSurface,
    onSurface = LumaDarkTextPrimary,
    surfaceVariant = Color(0xFF202025),
    onSurfaceVariant = LumaDarkTextSecondary,
    outline = LumaDarkHairline,
    error = LumaTerracottaBright,
    onError = Color.White
)

private val LumaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LumaLedgerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val extended = if (darkTheme) DarkExtended else LightExtended
    val colorScheme = if (darkTheme) LumaDarkScheme else LumaLightScheme
    CompositionLocalProvider(LocalLumaColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LumaShapes,
            content = content
        )
    }
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    LumaLedgerTheme(darkTheme = darkTheme, content = content)
}
