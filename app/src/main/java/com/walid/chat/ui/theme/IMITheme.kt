package com.walid.chat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.walid.chat.R

val CairoFontFamily = FontFamily(
    Font(R.font.cairo, FontWeight.Normal),
    Font(R.font.cairo, FontWeight.Medium),
    Font(R.font.cairo, FontWeight.SemiBold),
    Font(R.font.cairo, FontWeight.Bold)
)

data class ImiPalette(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val dividerColor: Color,
    val isDark: Boolean
)

private val LightImiPalette = ImiPalette(
    background = Color(0xFFF7F5FC),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF0ECF9),
    textPrimary = Color(0xFF121226),
    textMuted = Color(0xFF5D5F78),
    dividerColor = Color(0xFFE6E1F2),
    isDark = false
)

private val DarkImiPalette = ImiPalette(
    background = Color(0xFF07090F),
    surface = Color(0xFF111626),
    surfaceRaised = Color(0xFF18213A),
    textPrimary = Color(0xFFF5F7FF),
    textMuted = Color(0xFF9AA5BD),
    dividerColor = Color(0xFF252E45),
    isDark = true
)

private val LocalImiPalette = staticCompositionLocalOf { LightImiPalette }

val Blue = Color(0xFF3D6BFF)
val Purple = Color(0xFF6C3DFF)
val Teal = Color(0xFF14B8A6)
val ErrorColor = Color(0xFFEF4444)
val SuccessColor = Color(0xFF10B981)

val Background: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.background

val Surface: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.surface

val SurfaceRaised: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.surfaceRaised

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.textPrimary

val TextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.textMuted

val DividerColor: Color
    @Composable @ReadOnlyComposable get() = LocalImiPalette.current.dividerColor

private val LightColors = lightColorScheme(
    primary = Blue,
    secondary = Purple,
    tertiary = Teal,
    background = Color(0xFFF7F5FC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF0ECF9),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF121226),
    onSurface = Color(0xFF121226),
    onSurfaceVariant = Color(0xFF5D5F78),
    outline = Color(0xFF7B7A94),
    outlineVariant = Color(0xFFE6E1F2),
    error = ErrorColor
)

private val DarkColors = darkColorScheme(
    primary = Blue,
    secondary = Purple,
    tertiary = Teal,
    background = Color(0xFF07090F),
    surface = Color(0xFF111626),
    surfaceVariant = Color(0xFF18213A),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFFF5F7FF),
    onSurface = Color(0xFFF5F7FF),
    onSurfaceVariant = Color(0xFF9AA5BD),
    outline = Color(0xFF6B7794),
    outlineVariant = Color(0xFF252E45),
    error = Color(0xFFFF6B6B)
)

private val ImiTypography = Typography(
    displayLarge = TextStyle(fontFamily = CairoFontFamily, fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = CairoFontFamily, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = CairoFontFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = CairoFontFamily, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = CairoFontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = CairoFontFamily, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = CairoFontFamily, fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = CairoFontFamily, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = CairoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = CairoFontFamily, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = CairoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = CairoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
)

private val ImiShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun IMITheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkImiPalette else LightImiPalette
    val colors = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(LocalImiPalette provides palette) {
        MaterialTheme(
            colorScheme = colors,
            typography = ImiTypography,
            shapes = ImiShapes,
            content = content
        )
    }
}
