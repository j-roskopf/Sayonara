package com.sayonara.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sayonara.app.domain.ThemePreference

private val LightColors = lightColorScheme(
    primary = Color(0xFF8B3DFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE0FF),
    onPrimaryContainer = Color(0xFF2B0B58),
    secondary = Color(0xFF7C2CF2),
    tertiary = Color(0xFF277A65),
    background = Color(0xFFF3F4F7),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF7F8FA),
    onBackground = Color(0xFF181B22),
    onSurface = Color(0xFF181B22),
    onSurfaceVariant = Color(0xFF4D5563),
    outline = Color(0x29181B22),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9B4DFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1A6B),
    onPrimaryContainer = Color(0xFFEDE0FF),
    secondary = Color(0xFFA855F7),
    tertiary = Color(0xFF6D7EDB),
    background = Color(0xFF080B12),
    surface = Color(0xFF10151F),
    surfaceVariant = Color(0xFF121722),
    onBackground = Color(0xFFF4F5F7),
    onSurface = Color(0xFFF4F5F7),
    onSurfaceVariant = Color(0xFFB6BCC8),
    outline = Color(0x33F4F5F7),
    error = Color(0xFFFFB4AB),
)

private val SayonaraTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 54.sp, lineHeight = 56.sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 42.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 36.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 30.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

private val SayonaraShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun SayonaraTheme(
    preference: ThemePreference = ThemePreference.System,
    content: @Composable () -> Unit,
) {
    val dark = when (preference) {
        ThemePreference.Dark -> true
        ThemePreference.Light -> false
        ThemePreference.System -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = SayonaraTypography,
        shapes = SayonaraShapes,
    ) {
        // MaterialTheme does not paint a background or provide LocalContentColor. Without this,
        // the Connect screen inherits the OS window colour while text fields use the dark scheme.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            content()
        }
    }
}
