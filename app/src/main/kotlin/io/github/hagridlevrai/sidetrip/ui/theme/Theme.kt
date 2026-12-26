package io.github.hagridlevrai.sidetrip.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.Accent
import io.github.hagridlevrai.sidetrip.data.ThemeMode

val hasWallpaperColors: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun SidetripTheme(mode: ThemeMode, accent: Accent, content: @Composable () -> Unit) {
    val dark = mode.isDark()
    val context = LocalContext.current
    val colors = when {
        accent is Accent.Wallpaper && hasWallpaperColors ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> remember(accent, dark) { schemeFor(accent as? Accent.Fixed ?: Accent.Default, dark) }
    }
    MaterialExpressiveTheme(colorScheme = colors, typography = SidetripTypography, content = content)
}

/** The whole palette is computed from one colour, the way Android does it with a wallpaper. */
fun schemeFor(accent: Accent.Fixed, dark: Boolean): ColorScheme {
    val seed = Color(accent.argb)
    // A grey has no hue to build a vivid palette from.
    val grey = maxOf(seed.red, seed.green, seed.blue) - minOf(seed.red, seed.green, seed.blue) < 0.08f
    return dynamicColorScheme(
        seedColor = seed,
        isDark = dark,
        // Vivid palettes push the main colour to its limit, which turns a green neon at night:
        // it keeps the intensity of the colour that was picked instead.
        primary = seed,
        style = if (grey) PaletteStyle.Neutral else PaletteStyle.Vibrant,
        specVersion = ColorSpec.SpecVersion.SPEC_2021,
    )
}

private fun flex(opticalSize: Float) = FontFamily(
    listOf(400, 500, 600, 700).map { weight ->
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(
                FontVariation.weight(weight),
                FontVariation.Setting("opsz", opticalSize),
            ),
        )
    },
)

private val TextFamily = flex(16f)
private val DisplayFamily = flex(28f)

private fun TextStyle.text(weight: FontWeight? = null) =
    copy(fontFamily = TextFamily, fontWeight = weight ?: fontWeight, letterSpacing = 0.sp)

private fun TextStyle.display() =
    copy(fontFamily = DisplayFamily, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)

private val SidetripTypography = Typography().run {
    copy(
        displayLarge = displayLarge.display(),
        displayMedium = displayMedium.display(),
        displaySmall = displaySmall.display(),
        headlineLarge = headlineLarge.display(),
        headlineMedium = headlineMedium.display(),
        headlineSmall = headlineSmall.display(),
        titleLarge = titleLarge.display(),
        titleMedium = titleMedium.text(),
        titleSmall = titleSmall.text(),
        bodyLarge = bodyLarge.text(),
        bodyMedium = bodyMedium.text(),
        bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text(),
        labelMedium = labelMedium.text(),
        labelSmall = labelSmall.text(),
        titleLargeEmphasized = titleLargeEmphasized.display(),
        titleMediumEmphasized = titleMediumEmphasized.text(),
        titleSmallEmphasized = titleSmallEmphasized.text(),
        bodyLargeEmphasized = bodyLargeEmphasized.text(),
        bodyMediumEmphasized = bodyMediumEmphasized.text(),
        bodySmallEmphasized = bodySmallEmphasized.text(),
        labelLargeEmphasized = labelLargeEmphasized.text(),
        labelMediumEmphasized = labelMediumEmphasized.text(),
        labelSmallEmphasized = labelSmallEmphasized.text(),
    )
}
