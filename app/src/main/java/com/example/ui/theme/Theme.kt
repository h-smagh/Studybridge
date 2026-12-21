package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = InkIndigoDark,
    onPrimary = Color(0xFF0A1D36),
    primaryContainer = InkIndigoContainerDark,
    onPrimaryContainer = OnInkIndigoContainerDark,
    secondary = SageTealDark,
    onSecondary = Color(0xFF072A26),
    secondaryContainer = SageTealContainerDark,
    onSecondaryContainer = OnSageTealContainerDark,
    tertiary = AmberOchreDark,
    onTertiary = Color(0xFF3A1C00),
    tertiaryContainer = AmberOchreContainerDark,
    onTertiaryContainer = OnAmberOchreContainerDark,
    background = SlateCanvasDark,
    onBackground = PaperTextDark,
    surface = SlateCardDark,
    onSurface = PaperTextDark,
    surfaceVariant = SlateSubtleDark,
    onSurfaceVariant = MutedTextDark,
    surfaceContainerLowest = Color(0xFF0D0F12),
    surfaceContainerLow = Color(0xFF171A1F),
    surfaceContainer = SlateCardDark,
    surfaceContainerHigh = SlateSubtleDark,
    surfaceContainerHighest = SlateDividerDark,
    outline = OutlineDark,
    outlineVariant = SlateDividerDark,
    error = ErrorRedDark,
    onError = Color(0xFF410E0B),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFF9DEDC)
)

private val LightColorScheme = lightColorScheme(
    primary = InkIndigoLight,
    onPrimary = Color.White,
    primaryContainer = InkIndigoContainerLight,
    onPrimaryContainer = OnInkIndigoContainerLight,
    secondary = SageTealLight,
    onSecondary = Color.White,
    secondaryContainer = SageTealContainerLight,
    onSecondaryContainer = OnSageTealContainerLight,
    tertiary = AmberOchreLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberOchreContainerLight,
    onTertiaryContainer = OnAmberOchreContainerLight,
    background = PaperCanvasLight,
    onBackground = CharcoalTextLight,
    surface = PaperCardLight,
    onSurface = CharcoalTextLight,
    surfaceVariant = PaperSubtleLight,
    onSurfaceVariant = MutedTextLight,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFDFBF8),
    surfaceContainer = PaperSubtleLight,
    surfaceContainerHigh = Color(0xFFEBE4D8),
    surfaceContainerHighest = PaperDividerLight,
    outline = OutlineLight,
    outlineVariant = PaperDividerLight,
    error = ErrorRedLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF410E0B)
)

val StudyBridgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StudyBridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Keep intentional editorial academic palette consistent across devices
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = StudyBridgeShapes,
        content = content
    )
}
