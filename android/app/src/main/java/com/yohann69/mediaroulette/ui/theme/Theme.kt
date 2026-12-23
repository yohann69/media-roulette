package com.yohann69.mediaroulette.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.animateColorScheme
import com.materialkolor.rememberDynamicColorScheme
import com.yohann69.mediaroulette.R

val BrandSeed = Color(0xFF6A4DFF)

/** Roboto Flex: one variable font, from quiet text to wide, heavy game titles. */
private fun flex(weight: Int, width: Float) = Font(
    R.font.roboto_flex, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private val Text = FontFamily(flex(400, 100f), flex(500, 100f), flex(600, 104f), flex(700, 106f))
val Display = FontFamily(flex(700, 118f), flex(900, 132f))

private val GameTypography = Typography().run {
    fun TextStyle.text() = copy(fontFamily = Text)
    fun TextStyle.show(weight: Int = 700) = copy(fontFamily = Display, fontWeight = FontWeight(weight), letterSpacing = (-0.5).sp)
    Typography(
        displayLarge = displayLarge.show(), displayMedium = displayMedium.show(), displaySmall = displaySmall.show(),
        headlineLarge = headlineLarge.show(), headlineMedium = headlineMedium.show(), headlineSmall = headlineSmall.show(),
        titleLarge = titleLarge.text(), titleMedium = titleMedium.text(), titleSmall = titleSmall.text(),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text(), labelMedium = labelMedium.text(), labelSmall = labelSmall.text(),
        displayLargeEmphasized = displayLargeEmphasized.show(900), displayMediumEmphasized = displayMediumEmphasized.show(900),
        displaySmallEmphasized = displaySmallEmphasized.show(900), headlineLargeEmphasized = headlineLargeEmphasized.show(900),
        headlineMediumEmphasized = headlineMediumEmphasized.show(900), headlineSmallEmphasized = headlineSmallEmphasized.show(900),
        titleLargeEmphasized = titleLargeEmphasized.text().copy(fontWeight = FontWeight(700)),
        titleMediumEmphasized = titleMediumEmphasized.text().copy(fontWeight = FontWeight(700)),
        titleSmallEmphasized = titleSmallEmphasized.text().copy(fontWeight = FontWeight(700)),
        bodyLargeEmphasized = bodyLargeEmphasized.text(), bodyMediumEmphasized = bodyMediumEmphasized.text(),
        bodySmallEmphasized = bodySmallEmphasized.text(), labelLargeEmphasized = labelLargeEmphasized.text(),
        labelMediumEmphasized = labelMediumEmphasized.text(), labelSmallEmphasized = labelSmallEmphasized.text(),
    )
}

/** The whole app takes the colour of the game mode being set up or played. */
@Composable
fun GameTheme(seed: Color = BrandSeed, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = rememberDynamicColorScheme(seedColor = seed, isDark = dark, style = PaletteStyle.Vibrant)
    MaterialExpressiveTheme(
        colorScheme = animateColorScheme(scheme.quiet(dark)),
        motionScheme = remember { MotionScheme.expressive() },
        typography = GameTypography,
        content = content,
    )
}

/** Neutral surfaces: only buttons, players and photos bring colour. */
private fun ColorScheme.quiet(dark: Boolean) = if (dark) copy(
    background = Color(0xFF101013), surface = Color(0xFF101013), surfaceContainerLowest = Color(0xFF0B0B0D), surfaceContainerLow = Color(0xFF18181C),
    surfaceContainer = Color(0xFF1D1D21), surfaceContainerHigh = Color(0xFF242429), surfaceContainerHighest = Color(0xFF2C2C32),
    onSurface = Color(0xFFF4F3F7), onBackground = Color(0xFFF4F3F7), onSurfaceVariant = Color(0xFFA9A8B2),
) else copy(
    background = Color(0xFFFDFCFF), surface = Color(0xFFFDFCFF), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F6FA),
    surfaceContainer = Color(0xFFF2F1F6), surfaceContainerHigh = Color(0xFFEDECF2), surfaceContainerHighest = Color(0xFFE6E5EC),
    onSurface = Color(0xFF1A1A1E), onBackground = Color(0xFF1A1A1E), onSurfaceVariant = Color(0xFF63626C),
)
