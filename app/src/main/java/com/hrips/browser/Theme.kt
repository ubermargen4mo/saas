package com.hrips.browser

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import org.mozilla.geckoview.GeckoRuntimeSettings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.platform.LocalContext

private val PrivateSeed = Color(0xFF8B6CF0)

private fun darkSchemeFrom(seed: Color): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val hue = hsl[0]
    fun tone(h: Float, s: Float, t: Int): Color =
        Color(ColorUtils.HSLToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), t / 100f)))
    val pS = 0.88f
    val sS = 0.22f
    val tS = 0.5f
    val nS = 0.08f
    val nvS = 0.1f
    val th = hue + 60f
    fun p(t: Int) = tone(hue, pS, t)
    fun s(t: Int) = tone(hue, sS, t)
    fun t(t: Int) = tone(th, tS, t)
    fun n(t: Int) = tone(hue, nS, t)
    fun nv(t: Int) = tone(hue, nvS, t)
    return darkColorScheme(
        primary = p(80), onPrimary = p(20), primaryContainer = p(30), onPrimaryContainer = p(90),
        inversePrimary = p(40),
        secondary = s(80), onSecondary = s(20), secondaryContainer = s(30), onSecondaryContainer = s(90),
        tertiary = t(80), onTertiary = t(20), tertiaryContainer = t(30), onTertiaryContainer = t(90),
        background = n(6), onBackground = n(90),
        surface = n(6), onSurface = n(90), surfaceVariant = nv(30), onSurfaceVariant = nv(80),
        surfaceTint = p(80),
        inverseSurface = n(90), inverseOnSurface = n(20),
        surfaceBright = n(24), surfaceDim = n(6),
        surfaceContainerLowest = n(4), surfaceContainerLow = n(10), surfaceContainer = n(12),
        surfaceContainerHigh = n(17), surfaceContainerHighest = n(22),
        outline = nv(60), outlineVariant = nv(30),
        primaryFixed = p(90), primaryFixedDim = p(80), onPrimaryFixed = p(10), onPrimaryFixedVariant = p(30),
        secondaryFixed = s(90), secondaryFixedDim = s(80), onSecondaryFixed = s(10), onSecondaryFixedVariant = s(30),
        tertiaryFixed = t(90), tertiaryFixedDim = t(80), onTertiaryFixed = t(10), onTertiaryFixedVariant = t(30),
    )
}

private val PrivateScheme = darkSchemeFrom(PrivateSeed)

internal fun defaultScheme(ctx: android.content.Context, dark: Boolean): ColorScheme =
    if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)

internal fun appScheme(ctx: android.content.Context, dark: Boolean, seed: Int): ColorScheme =
    if (seed != THEME_AUTO) seedScheme(Color(seed), dark) else defaultScheme(ctx, dark)

internal val LocalAppDark = androidx.compose.runtime.compositionLocalOf<Boolean?> { null }

@Composable
internal fun isAppDark(): Boolean = LocalAppDark.current ?: isSystemInDarkTheme()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HripsTheme(incognito: Boolean = false, seed: Int = THEME_AUTO, mode: Int = THEME_MODE_SYSTEM, content: @Composable () -> Unit) {
    val systemDark = when (mode) {
        THEME_MODE_LIGHT -> false
        THEME_MODE_DARK -> true
        else -> isSystemInDarkTheme()
    }
    val ctx = LocalContext.current
    val scheme = remember(ctx, systemDark, incognito, seed) {
        if (incognito) PrivateScheme else appScheme(ctx, systemDark, seed)
    }
    LaunchedEffect(ctx, systemDark) {
        (ctx.applicationContext as? HripsApp)?.let { app ->
            val wanted = if (systemDark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            runCatching {
                val settings = app.runtime.settings
                if (settings.preferredColorScheme != wanted) settings.setPreferredColorScheme(wanted)
            }
        }
    }
    LaunchedEffect(scheme) {
        ErrorPages.updatePalette(scheme)
        GeckoColors.update(scheme)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalAppDark provides systemDark) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = PandaMotion,
            typography = HripsTypography,
        ) {
            // Подсветка нажатия для всех строк и плиток, где раньше расходился круг.
            val press = remember(scheme.onSurface) { PressHighlight(scheme.onSurface) }
            androidx.compose.runtime.CompositionLocalProvider(LocalIndication provides press, LocalOverscrollFactory provides BounceFactory, content = content)
        }
    }
}
