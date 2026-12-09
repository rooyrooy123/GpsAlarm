package com.gpsalarm.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFFB8650A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFCE3C2),
    onPrimaryContainer = Color(0xFF3A2000),
    secondary = Color(0xFF22305A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE2F2),
    onSecondaryContainer = Color(0xFF16203A),
    tertiary = Color(0xFF2F8F6B),
    background = Color(0xFFF2F4F8),
    onBackground = Color(0xFF16203A),
    surface = Color.White,
    onSurface = Color(0xFF16203A),
    surfaceVariant = Color(0xFFE4E8F0),
    onSurfaceVariant = Color(0xFF5A6478),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEBEEF4),
    outline = Color(0xFF8C95A8),
    outlineVariant = Color(0xFFD3D8E2),
    error = Color(0xFFC23B3B),
    errorContainer = Color(0xFFF8DADA),
    onErrorContainer = Color(0xFF4A0C0C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF2A541),
    onPrimary = Color(0xFF2B1700),
    primaryContainer = Color(0xFF5A3606),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFFB9C6EA),
    onSecondary = Color(0xFF16203A),
    secondaryContainer = Color(0xFF2A3758),
    onSecondaryContainer = Color(0xFFDCE2F2),
    tertiary = Color(0xFF6CCBA2),
    background = Color(0xFF0F1628),
    onBackground = Color(0xFFE9EDF6),
    surface = Color(0xFF172036),
    onSurface = Color(0xFFE9EDF6),
    surfaceVariant = Color(0xFF232D47),
    onSurfaceVariant = Color(0xFFA9B2C6),
    surfaceContainer = Color(0xFF172036),
    surfaceContainerLow = Color(0xFF172036),
    surfaceContainerHigh = Color(0xFF1E2842),
    outline = Color(0xFF6B7590),
    outlineVariant = Color(0xFF2E3854),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
)

fun TextStyle.withTabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val base = Typography()
private val AppTypography = base.copy(
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold),
)

object TimeText {
    val huge = TextStyle(fontWeight = FontWeight.Light, fontSize = 88.sp, lineHeight = 96.sp, fontFeatureSettings = "tnum")
    val large = TextStyle(fontWeight = FontWeight.Light, fontSize = 52.sp, lineHeight = 60.sp, fontFeatureSettings = "tnum")
    val card = TextStyle(fontWeight = FontWeight.Light, fontSize = 44.sp, lineHeight = 52.sp, fontFeatureSettings = "tnum")
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
}
