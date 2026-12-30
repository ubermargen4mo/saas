package com.hrips.browser

import androidx.compose.foundation.LocalIndication
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Percent of the page visible through the material, not the alpha of the controls.
 * Refraction and dispersion follow Glisse (MIT, Kelvin Zhang): a bezel band along the rim bends the page
 * inward like a thick lens and splits colours a little; the middle stays exact, so text under it is readable.
 */
internal data class GlassStyle(
    val enabled: Boolean = false,
    val transparency: Int = 62,
    val blurDp: Int = 3,
    val shine: Boolean = true,
    val tabsFirst: Boolean = false,
    val keepExpanded: Boolean = false,
    val refraction: Int = 60,
    val dispersion: Int = 40,
    /** Also dialogs, menus, sheets and the tab switcher's pills. Off by default: those stay opaque, without an edge. */
    val panels: Boolean = false,
) {
    val glassPanels get() = enabled && panels
    fun normalized() = copy(
        transparency = transparency.coerceIn(0, MAX_CLEAR),
        blurDp = blurDp.coerceIn(0, MAX_BLUR),
        refraction = refraction.coerceIn(0, 100),
        dispersion = dispersion.coerceIn(0, 100),
    )
    val needsBackdrop get() = enabled && transparency > 0 && (blurDp > 0 || refraction > 0)

    companion object {
        const val MAX_CLEAR = 90
        const val MAX_BLUR = 24
    }
}

/** Read by panelFill/panelEdge/DialogDepth. Snapshot state, so every open panel follows the switch at once. */
internal object PanelGlass {
    var on by mutableStateOf(false)
}

/**
 * The bottom bar follows the page under it. Glass: neutral light glass with dark ink on a light site, dark glass
 * with light ink on a dark one. Opaque capsules take the site's own colour, a step apart from it so they still
 * read as controls. On the start page, error pages and private tabs the browser theme stays.
 *
 * The scheme changes once per site colour. The fade is drawn by the capsules themselves ([rememberBarPalette]),
 * so the bar is not recomposed on every frame of it. [content] keeps one place in the composition: the bar does not
 * lose its state and does not play its entrance again when a colour appears or goes away.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SiteBarTheme(tab: Tab, glass: Boolean, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val site = barSite(tab)
    val scheme = remember(cs, site, glass) { if (site == null) cs else siteBarScheme(cs, site, glass) }
    val ink = if (scheme === cs) LocalContentColor.current else scheme.onSurface
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        // Вложенная тема Material вернула бы круги от касания.
        CompositionLocalProvider(LocalContentColor provides ink, LocalIndication provides remember(ink) { PressHighlight(ink) }, content = content)
    }
}

/** Лист читалки. Те же цвета, что --bg в assets/reader/content.js. [dark] решает только для темы «Как в системе». */
internal fun readerPaper(theme: String, dark: Boolean): Color = when (theme) {
    "light" -> ReaderLight
    "sepia" -> ReaderSepia
    "dark" -> ReaderDark
    else -> if (dark) ReaderDark else ReaderLight
}

/**
 * Цвет страницы у верхнего или нижнего края. Открытая читалка закрывает сайт целиком, поэтому цвет берётся от неё,
 * а цвет сайта ждёт под ней и возвращается сразу после выхода.
 */
internal fun pageColor(tab: Tab, top: Boolean, dark: Boolean): Color? =
    if (tab.readerActive) readerPaper(tab.readerPrefs.theme, dark) else (if (top) null else tab.bottomColor) ?: tab.themeColor

/** While the next site loads the previous colour stays, otherwise the bar would blink with the browser theme. */
@Composable
private fun barSite(tab: Tab, top: Boolean = false): Color? {
    val last = remember(tab.id) { arrayOfNulls<Color>(1) }
    val own = !tab.home && !tab.errorPage && !tab.isPrivate
    val now = if (own) pageColor(tab, top, isAppDark()) else null
    if (now != null || !own || !tab.loading) last[0] = now
    return last[0]
}

/** Is the bar over a page of colour [site] light? The same answer the bar itself gives. */
internal fun siteIsLight(site: Color, glass: Boolean, top: Boolean): Boolean = when {
    glass -> site.luminance() > 0.4f
    top -> site.luminance() > 0.179f
    else -> siteCapsule(site).first.luminance() > 0.179f
}

/** Is the opened search of [tab] light? Null: as the browser theme. For the system bar icons, outside composition. */
internal fun siteSearchLight(tab: Tab, glass: Boolean, top: Boolean, dark: Boolean): Boolean? {
    if (tab.home || tab.errorPage || tab.isPrivate) return null
    val site = pageColor(tab, top, dark) ?: return null
    return siteIsLight(site, glass, top)
}

/**
 * The opened search is light or dark after the address it grows from, not after the browser theme. It is the browser's
 * own light or dark palette, so every colour pair in it is readable. [content] keeps its place (and the typed text)
 * when the site changes colour. Menus and sheets still follow the browser theme.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AddressSearchTheme(tab: Tab, glass: Boolean, top: Boolean, seed: Int, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val appDark = isAppDark()
    val dark = barSite(tab, top)?.let { !siteIsLight(it, glass, top) } ?: appDark
    val ctx = LocalContext.current
    val scheme = remember(cs, ctx, dark, appDark, seed) { if (dark == appDark) cs else appScheme(ctx, dark, seed) }
    val ink = if (scheme === cs) LocalContentColor.current else scheme.onSurface
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        CompositionLocalProvider(
            LocalAppDark provides dark,
            LocalContentColor provides ink,
            LocalIndication provides remember(ink) { PressHighlight(ink) },
            content = content,
        )
    }
}

private val LightInk = Color(0xFFF2F2F5)
private val DarkInk = Color(0xFF16171B)

/** Fill and ink of an opaque capsule on a page of colour [site]. The ink is chosen by contrast with the fill. */
internal fun siteCapsule(site: Color): Pair<Color, Color> {
    val page = site.copy(alpha = 1f)
    val fill = lerp(page, Color.White, if (page.luminance() <= 0.14f) 0.16f else 0.4f)
    // Black and white read equally well at 0.179. Near it the ink goes all the way, elsewhere it stays softer.
    val l = fill.luminance()
    return fill to if (l <= 0.179f) { if (l > 0.12f) Color.White else LightInk } else if (l < 0.3f) Color(0xFF08090B) else DarkInk
}

internal fun siteBarScheme(cs: ColorScheme, site: Color, glass: Boolean): ColorScheme {
    val bg: Color
    val fg: Color
    val capsule: Color
    if (glass) {
        val light = siteIsLight(site, glass = true, top = false)
        if (light == cs.surface.luminance() > 0.18f) return cs
        bg = if (light) Color(0xFFF4F4F7) else Color(0xFF1E1F24)
        fg = if (light) DarkInk else LightInk
        capsule = lerp(bg, fg, 0.12f)
    } else {
        bg = site
        val (fill, ink) = siteCapsule(site)
        capsule = fill
        fg = ink
    }
    return cs.copy(
        surface = bg,
        background = bg,
        onSurface = fg,
        onBackground = fg,
        onSurfaceVariant = fg.copy(alpha = 0.7f),
        surfaceContainerLowest = lerp(bg, fg, 0.02f),
        surfaceContainerLow = lerp(bg, fg, 0.05f),
        surfaceContainer = lerp(bg, fg, 0.08f),
        surfaceContainerHigh = capsule,
        surfaceContainerHighest = lerp(bg, fg, 0.18f),
        primary = fg,
        onPrimary = bg,
        secondaryContainer = lerp(bg, fg, 0.18f),
        outline = fg.copy(alpha = 0.4f),
        outlineVariant = fg.copy(alpha = 0.18f),
    )
}

/**
 * How the shared frost is rendered. A blurred picture has no fine detail, so it is drawn small and stretched back:
 * [scale] of the size, [radius] in those smaller pixels. The radius is reduced by what the resampling itself blurs,
 * so the result matches a full-size blur. A light frost stays at full size, there the loss would be visible.
 */
internal class FrostSpec private constructor(val scale: Float, val radius: Float, val pad: Float) {
    companion object {
        // android.graphics.RenderEffect turns a blur radius into a sigma this way.
        private const val SIGMA = 0.57735f

        fun of(blurPx: Float): FrostSpec? {
            if (blurPx <= 0f) return null
            val sigma = blurPx * SIGMA + 0.5f
            val scale = if (sigma < SOFT_SIGMA) 1f else if (sigma < 20f) 0.5f else 0.25f
            val own = if (scale == 1f) 0f else if (scale == 0.5f) 0.92f else 1.5f
            val small = scale * sqrt(sigma * sigma - own)
            return FrostSpec(scale, (small - 0.5f) / SIGMA, ceil(2f * sigma) + 2f)
        }

        /** From this sigma on neighbouring pixels are alike: half size and three colour samples are enough. */
        const val SOFT_SIGMA = 3f
    }
}

/**
 * The part of the page the capsules look at: their union with room for the blur, inside the page. The sides snap to
 * a grid, so the GPU texture is not reallocated on each frame while the bar changes width. Null: nothing to draw.
 */
internal fun frostBounds(lenses: List<Rect>, page: Rect, pad: Float): Rect? {
    if (lenses.isEmpty() || page.isEmpty) return null
    val grid = 64f
    val left = lenses.minOf { it.left } - pad - page.left
    val right = lenses.maxOf { it.right } + pad - page.left
    val r = Rect(
        maxOf(page.left + floor(left / grid) * grid, page.left),
        maxOf(floor(lenses.minOf { it.top } - pad), page.top),
        minOf(page.left + ceil(right / grid) * grid, page.right),
        minOf(ceil(lenses.maxOf { it.bottom } + pad), page.bottom),
    )
    return if (r.width < 1f || r.height < 1f) null else r
}

/** One capsule: where it is in the root, and whether it is on screen at all. */
internal class LensSlot(val shown: () -> Boolean) {
    var bounds by mutableStateOf(Rect.Zero)
}

/**
 * Only RenderNode display lists. No CPU pixels, polling, animation loop, or second Gecko surface.
 * page -> one small frost for all capsules (skipped without blur) -> one lens per visible capsule.
 */
internal class GlassScene(val page: GraphicsLayer, val frost: GraphicsLayer, val spec: FrostSpec?) {
    var pageBounds by mutableStateOf(Rect.Zero)
    val lenses = mutableStateListOf<LensSlot>()

    /** Tablet start page: the wallpaper lies under the whole window, behind [page]. Null when there is none. */
    var under by mutableStateOf<GraphicsLayer?>(null)
    var underBounds by mutableStateOf(Rect.Zero)

    /** Tablet header: one frost for the whole strip, shared by all its capsules. Empty on a phone. */
    var strip by mutableStateOf(Rect.Zero)

    /** Everything there is to look at through the glass. */
    val source: Rect get() = if (under != null && !underBounds.isEmpty) underBounds else pageBounds

    val frostArea: Rect? by derivedStateOf(structuralEqualityPolicy()) {
        if (spec == null) null
        else {
            // The tablet's find bar hangs below the header strip: its capsules need the frost too.
            val own = lenses.filter { it.shown() && !it.bounds.isEmpty }.map { it.bounds }
            frostBounds(if (strip.isEmpty) own else own + strip, source, spec.pad)
        }
    }

    /** What the frost was last recorded for. Its display list points to the live page, so new page frames need no recording. */
    private var recorded: List<Any?>? = null

    fun DrawScope.recordFrost() {
        val spec = spec ?: return
        val area = frostArea ?: return
        val key = listOf(area, pageBounds, under, underBounds)
        if (recorded == key) return
        frost.renderEffect = BlurEffect(spec.radius, spec.radius, TileMode.Clamp)
        frost.record(size = IntSize(ceil(area.width * spec.scale).toInt(), ceil(area.height * spec.scale).toInt())) {
            scale(spec.scale, pivot = Offset.Zero) {
                drawSources(area.topLeft)
            }
        }
        recorded = key
    }

    val ready get() = !source.isEmpty && (spec == null || frostArea != null)

    private fun DrawScope.drawSources(at: Offset) {
        val u = under
        if (u != null) translate(underBounds.left - at.x, underBounds.top - at.y) { drawLayer(u) }
        if (!pageBounds.isEmpty) translate(pageBounds.left - at.x, pageBounds.top - at.y) { drawLayer(page) }
    }

    /** The page (frosted, when there is blur) placed so that [at] of the root is the origin. */
    fun DrawScope.drawBehindGlass(at: Offset) {
        val area = frostArea
        if (spec == null) drawSources(at)
        else if (area != null) translate(area.left - at.x, area.top - at.y) {
            scale(1f / spec.scale, pivot = Offset.Zero) { drawLayer(frost) }
        }
    }
}

internal class BarGlass(val style: GlassStyle, val scene: GlassScene?) {
    // When hardware acceleration is unavailable use a stronger tint, never a stale image.
    val opacity = if (style.needsBackdrop && scene == null) 0.92f else 1f - style.transparency / 100f
    /** The lens shader runs on Android 13+. Android 12 keeps the frosted strip with a drawn rim. */
    val refracts = scene != null && Build.VERSION.SDK_INT >= 33 && (style.refraction > 0 || style.shine)

    fun border(ink: Color): BorderStroke = when {
        // The shader draws the lit rim itself; a hairline keeps the shape on a plain white or black page.
        refracts -> BorderStroke(0.5.dp, ink.copy(alpha = if (ink.luminance() < 0.18f) 0.07f else 0.12f))
        style.shine -> {
            val light = ink.luminance() < 0.18f
            BorderStroke(
                0.85.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (light) 0.96f else 0.47f),
                        ink.copy(alpha = 0.065f),
                        Color.White.copy(alpha = if (light) 0.73f else 0.29f),
                    ),
                ),
            )
        }
        else -> BorderStroke(0.5.dp, ink.copy(alpha = 0.10f))
    }
}

@Composable
internal fun rememberBarGlass(style: GlassStyle?): BarGlass? {
    if (style?.enabled != true) return null
    val scene = if (style.needsBackdrop && LocalView.current.isHardwareAccelerated) {
        val page = rememberGraphicsLayer()
        val frost = rememberGraphicsLayer()
        val blurPx = with(LocalDensity.current) { style.blurDp.dp.toPx() }
        remember(page, frost, blurPx) { GlassScene(page, frost, FrostSpec.of(blurPx)) }
    } else null
    return remember(style, scene) { BarGlass(style, scene) }
}

/** The source is below the controls and excludes the bar itself (no feedback). */
internal fun Modifier.glassSource(glass: BarGlass?): Modifier {
    val scene = glass?.scene ?: return this
    return onGloballyPositioned { scene.pageBounds = Rect(it.positionInRoot(), it.size.toSize()) }.drawWithContent {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            scene.page.record { this@drawWithContent.drawContent() }
            drawLayer(scene.page)
        } else drawContent()
    }
}

/** Prepares the frost shared by the capsules inside. Draws nothing itself. */
internal fun Modifier.glassStrip(glass: BarGlass?): Modifier {
    val scene = glass?.scene ?: return this
    if (scene.spec == null) return this
    return drawBehind {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) with(scene) { recordFrost() }
    }
}

/**
 * Inside the Surface's rounded clip, but strictly behind progress, touch feedback, text and icons.
 * The glass has a layer of its own: a progress line or a sheen in the capsule does not render the glass again.
 */
@Composable
internal fun GlassPillContent(glass: BarGlass, base: State<Color>, shown: () -> Boolean, content: @Composable () -> Unit) {
    Box(propagateMinConstraints = true) {
        GlassBackdrop(glass, base, shown, Modifier.matchParentSize())
        content()
    }
}

/** On Android 13+ each capsule is its own lens: its slice of the page goes through [GlassLens]. */
@Composable
private fun GlassBackdrop(glass: BarGlass, base: State<Color>, shown: () -> Boolean, modifier: Modifier) {
    val scene = glass.scene
    val showing by rememberUpdatedState(shown)
    val slot = remember(scene) { LensSlot { showing() } }
    if (scene != null) DisposableEffect(scene, slot) {
        scene.lenses.add(slot)
        onDispose { scene.lenses.remove(slot) }
    }
    val lensLayer = if (glass.refracts) rememberGraphicsLayer() else null
    Spacer(
        modifier
            .then(if (scene == null) Modifier else Modifier.onGloballyPositioned { slot.bounds = Rect(it.positionInRoot(), it.size.toSize()) })
            .graphicsLayer()
            .drawWithCache {
                val color = base.value
                val light = color.luminance() > 0.18f
                val tint = lerp(color, if (light) Color.White else Color(0xFF101119), 0.72f)
                // Subtle contrast under the glyph baseline (especially white ink on a bright site).
                val band = if (glass.opacity >= 1f) 0f else if (light) 0.10f else 0.26f
                val lens = if (lensLayer != null && Build.VERSION.SDK_INT >= 33) {
                    GlassLens.effect(size, glass.style, tint.copy(alpha = glass.opacity), band, light, density)
                } else null
                // The lens draws the band and the lit rim in its single pass; these are for when there is no lens.
                val well = if (lens == null && band > 0f) Brush.verticalGradient(
                    0f to tint.copy(alpha = 0f),
                    0.28f to tint.copy(alpha = band),
                    0.72f to tint.copy(alpha = band),
                    1f to tint.copy(alpha = 0f),
                ) else null
                val glow = if (lens == null && glass.style.shine) Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (light) 0.28f else 0.12f),
                    0.38f to Color.White.copy(alpha = 0f),
                    1f to Color.White.copy(alpha = if (light) 0.09f else 0.035f),
                ) else null
                val margin = LENS_MARGIN
                val lensSize = IntSize(ceil(size.width + 2 * margin).toInt(), ceil(size.height + 2 * margin).toInt())
                onDrawBehind {
                    // A capsule folded away by the compact bar: leave its layers out of the frame altogether.
                    if (!slot.shown()) return@onDrawBehind
                    val canDraw = scene != null && scene.ready && !slot.bounds.isEmpty &&
                        drawContext.canvas.nativeCanvas.isHardwareAccelerated
                    val at = slot.bounds.topLeft
                    if (canDraw && lens != null && lensLayer != null) {
                        lensLayer.renderEffect = lens
                        lensLayer.record(size = lensSize) {
                            with(scene) { drawBehindGlass(at - Offset(margin, margin)) }
                        }
                        translate(-margin, -margin) { drawLayer(lensLayer) }
                    } else {
                        if (canDraw) with(scene) { drawBehindGlass(at) }
                        drawRect(tint, alpha = if (scene != null && !canDraw) 0.92f else glass.opacity)
                        if (well != null) drawRect(well)
                        if (glow != null) drawRect(glow)
                    }
                }
            },
    )
}

/** Pixels around a capsule for the smooth edge. The lens only ever looks inward, so it needs no more. */
private const val LENS_MARGIN = 1f

/**
 * A port of Glisse's optic lens fragment shader to AGSL. Within a bezel band about [depth] wide along the
 * rim, each point shows the page from further in by the slope of a quarter-circle profile, R, G and B a
 * little apart; the middle shows it as it is. Then saturation, tint, and a fine rim with a soft glow lit
 * from the upper left and, less, from the lower right, and a soft band of tint behind the text line.
 *
 * Most of a capsule is its middle, where one sample is enough. Over a frosted page the rim takes three samples,
 * each colour from the centre of its share of the spread. Over a sharp page it takes all seven.
 */
@RequiresApi(33)
internal object GlassLens {
    private const val SKSL = """
uniform shader content;
uniform float2 size;
uniform float margin;
uniform float radius;
uniform float depth;
uniform float bend;
uniform float split;
uniform float zoom;
uniform float taps;
uniform float saturation;
uniform float4 tint;
uniform float well;
uniform float3 light;

half4 main(float2 coord) {
  float2 from = coord - float2(margin) - size * 0.5;
  float2 q = abs(from) - size * 0.5 + radius;
  float edge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
  if (edge >= 0.5) return half4(0.0);

  float2 base = size * 0.5 + from / zoom + float2(margin);
  half4 shown;
  half lit = 0.0;
  if (edge < -max(depth, light.z)) {
    shown = content.eval(base);
  } else {
    float2 out_;
    if (q.x > 0.0 && q.y > 0.0) out_ = sign(from) * normalize(q);
    else if (q.x > q.y) out_ = float2(sign(from.x), 0.0);
    else out_ = float2(0.0, sign(from.y));

    float x = clamp(-edge / depth, 0.0, 1.0);
    float pull = bend * (1.0 - sqrt((2.0 - x) * x));
    float2 spread = out_ * (pull * split);
    base -= out_ * pull;
    if (pull * split < 0.2) {
      shown = content.eval(base);
    } else if (taps < 5.0) {
      half4 a = content.eval(base + spread * 0.7778);
      half4 d = content.eval(base);
      half4 g = content.eval(base - spread * 0.7778);
      shown = half4(a.r, d.g, g.b, (a.a + d.a + g.a) / 3.0);
    } else {
      half4 a = content.eval(base + spread);
      half4 b = content.eval(base + spread * 0.6667);
      half4 c = content.eval(base + spread * 0.3333);
      half4 d = content.eval(base);
      half4 e = content.eval(base - spread * 0.3333);
      half4 f = content.eval(base - spread * 0.6667);
      half4 g = content.eval(base - spread);
      shown = half4(
        (a.r + b.r * 0.6667 + c.r * 0.3333) * 0.5,
        (b.g * 0.3333 + c.g * 0.6667 + d.g + e.g * 0.6667 + f.g * 0.3333) / 3.0,
        (e.b * 0.3333 + f.b * 0.6667 + g.b) * 0.5,
        (a.a + b.a + c.a + d.a + e.a + f.a + g.a) / 7.0
      );
    }
    if (light.y > 0.0) {
      half line = half(clamp(1.0 + edge / light.x, 0.0, 1.0));
      half glow = half(clamp(1.0 + edge / light.z, 0.0, 1.0));
      half slope = half((out_.x + out_.y) * 0.7071);
      lit = half(light.y) * (0.3 + 0.7 * max(-slope, 0.6 * slope)) * max(line * line, 0.45 * glow * glow);
    }
  }

  // Colours are premultiplied.
  shown.rgb = min(shown.rgb, half3(shown.a));
  half grey = dot(shown.rgb, half3(0.2126, 0.7152, 0.0722));
  shown.rgb = clamp(mix(half3(grey), shown.rgb, half(saturation)), half3(0.0), half3(shown.a));
  shown = shown * half(1.0 - tint.a) + half4(half3(tint.rgb * tint.a), half(tint.a));
  shown = shown * (1.0 - lit) + half4(lit);
  // A soft band of tint behind the text line.
  float y = (from.y / size.y) + 0.5;
  half band = half(well * clamp(min(y, 1.0 - y) / 0.28, 0.0, 1.0));
  shown = shown * (1.0 - band) + half4(half3(tint.rgb) * band, band);
  return shown * half(clamp(0.5 - edge, 0.0, 1.0));
}
"""

    /**
     * Compiling the SkSL is the expensive part, so it happens once per process. A RenderEffect copies the
     * uniforms it was made with, so one shader serves every capsule and every size: set, wrap, move on.
     * Before this a new RuntimeShader was compiled on every frame of the bar's collapse and colour animations.
     * Main thread only, like all drawing here.
     */
    private var compiled: RuntimeShader? = null
    private var failed = false

    private fun shader(): RuntimeShader? {
        if (failed) return null
        compiled?.let { return it }
        return runCatching { RuntimeShader(SKSL) }
            .onFailure { failed = true; AppLog.w("Glass", "шейдер стекла не собрался", it) }
            .getOrNull()
            .also { compiled = it }
    }

    fun effect(
        size: Size,
        style: GlassStyle,
        tint: Color,
        band: Float,
        lightTheme: Boolean,
        density: Float,
    ): androidx.compose.ui.graphics.RenderEffect? {
        if (size.width < 1f || size.height < 1f) return null
        val short = minOf(size.width, size.height)
        val radius = short / 2f
        val strength = style.refraction / 100f
        // Glisse's demo lens: depth 0.55 of the half side, bend 1.7 × depth, dispersion 1.4, zoom slightly over 1.
        val depth = 0.55f * radius
        val bend = 2.8f * strength * depth
        val zoom = 1f + 0.06f * strength
        val split = 0.2f * 2f * style.dispersion / 100f
        val rim = if (!style.shine) 0f else if (lightTheme) 0.5f else 0.32f
        val soft = FrostSpec.of(style.blurDp * density)?.let { it.scale < 1f } == true
        val shader = shader() ?: return null
        shader.apply {
            setFloatUniform("size", size.width, size.height)
            setFloatUniform("margin", LENS_MARGIN)
            setFloatUniform("radius", radius)
            setFloatUniform("depth", depth)
            setFloatUniform("bend", bend)
            setFloatUniform("split", split)
            setFloatUniform("zoom", zoom)
            setFloatUniform("taps", if (soft) 3f else 7f)
            setFloatUniform("saturation", 1.5f)
            setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
            setFloatUniform("well", band)
            setFloatUniform("light", 1.2f * density, rim, maxOf(1.5f * density, 0.07f * short))
        }
        return runCatching {
            android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }.getOrNull()
    }
}
