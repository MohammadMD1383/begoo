package app.begoo.ui

import android.content.Context
import android.content.res.Configuration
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.begoo.R
import app.begoo.data.ThemeMode
import java.util.Locale

/** Colours beyond Material's roles. */
@Immutable
data class Accents(
    val hero: Brush,
    val onHero: Color,
    val onHeroMuted: Color,
    val saffron: Color,
    val saffronContainer: Color,
    val onSaffronContainer: Color,
    val coral: Color,
)

private val LightAccents = Accents(
    hero = Brush.linearGradient(listOf(Color(0xFF14ADA5), Color(0xFF0A7078))),
    onHero = Color.White,
    onHeroMuted = Color(0xD9FFFFFF),
    saffron = Color(0xFFB26A00),
    saffronContainer = Color(0xFFFFE9C7),
    onSaffronContainer = Color(0xFF3F2700),
    coral = Color(0xFFE2503A),
)
private val DarkAccents = LightAccents.copy(
    hero = Brush.linearGradient(listOf(Color(0xFF0F8F8A), Color(0xFF09555D))),
    saffron = Color(0xFFFFC266),
    saffronContainer = Color(0xFF3B2A0E),
    onSaffronContainer = Color(0xFFFFE1B0),
    coral = Color(0xFFFF7A64),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF087F80),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFEB),
    onPrimaryContainer = Color(0xFF00302F),
    secondary = Color(0xFF45625F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDEBE8),
    onSecondaryContainer = Color(0xFF12302D),
    background = Color(0xFFF7F6F2),
    onBackground = Color(0xFF142021),
    surface = Color(0xFFF7F6F2),
    onSurface = Color(0xFF142021),
    onSurfaceVariant = Color(0xFF566466),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEFEEE8),
    surfaceContainerHighest = Color(0xFFE7E6DF),
    surfaceVariant = Color(0xFFEAEAE3),
    outline = Color(0xFF8A9798),
    outlineVariant = Color(0xFFE2E2DA),
    error = Color(0xFFC23B27),
    inverseSurface = Color(0xFF142021),
    inverseOnSurface = Color(0xFFF1F4F3),
    inversePrimary = Color(0xFF5FE0D3),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF58D5CA),
    onPrimary = Color(0xFF003735),
    primaryContainer = Color(0xFF0F4745),
    onPrimaryContainer = Color(0xFFC4F3EE),
    secondary = Color(0xFFA9C9C5),
    onSecondary = Color(0xFF123330),
    secondaryContainer = Color(0xFF213B39),
    onSecondaryContainer = Color(0xFFD3E9E6),
    background = Color(0xFF0C1415),
    onBackground = Color(0xFFE6ECEB),
    surface = Color(0xFF0C1415),
    onSurface = Color(0xFFE6ECEB),
    onSurfaceVariant = Color(0xFF9FAEAF),
    surfaceContainerLowest = Color(0xFF080F10),
    surfaceContainerLow = Color(0xFF141F20),
    surfaceContainer = Color(0xFF162223),
    surfaceContainerHigh = Color(0xFF1D2B2C),
    surfaceContainerHighest = Color(0xFF263637),
    surfaceVariant = Color(0xFF233233),
    outline = Color(0xFF708081),
    outlineVariant = Color(0xFF243334),
    error = Color(0xFFFF8A75),
    inverseSurface = Color(0xFFE6ECEB),
    inverseOnSurface = Color(0xFF142021),
    inversePrimary = Color(0xFF087F80),
)

@OptIn(ExperimentalTextApi::class)
private fun face(weight: Int) = Font(
    R.font.vazirmatn, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private val Vazirmatn = FontFamily(face(400), face(500), face(600), face(700), face(800))

private fun style(size: Int, line: Int, weight: Int) =
    TextStyle(fontFamily = Vazirmatn, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))

private val BegooTypography = Typography(
    displaySmall = style(38, 52, 800),
    headlineMedium = style(28, 40, 800),
    headlineSmall = style(24, 36, 700),
    titleLarge = style(20, 31, 700),
    titleMedium = style(16, 26, 600),
    titleSmall = style(14, 23, 600),
    // What people write follows its own language, not the app's.
    bodyLarge = style(16, 28, 400).copy(textDirection = TextDirection.Content),
    bodyMedium = style(14, 24, 400),
    bodySmall = style(12, 20, 400),
    labelLarge = style(15, 24, 600),
    labelMedium = style(12, 20, 600),
    labelSmall = style(11, 18, 600),
)

private val BegooShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

val LocalAccents = staticCompositionLocalOf { LightAccents }

@Composable
fun BegooTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    CompositionLocalProvider(LocalAccents provides if (dark) DarkAccents else LightAccents) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = BegooTypography,
            shapes = BegooShapes,
            content = content,
        )
    }
}

/** This context in the language chosen for the app ("" for the phone's own). */
fun Context.localized(language: String): Context {
    if (language.isEmpty()) return this
    val configuration = Configuration(resources.configuration)
    val locale = Locale.forLanguageTag(language)
    configuration.setLocale(locale)
    configuration.setLayoutDirection(locale)
    return createConfigurationContext(configuration)
}
