package com.hrips.browser

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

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
 * read as controls. [site] is null on the start page and error pages: the browser theme stays.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SiteBarTheme(site: Color?, glass: Boolean, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val themeLight = cs.surface.luminance() > 0.18f
    val siteLight = site?.let { it.luminance() > 0.4f } ?: themeLight
    if (site == null || glass && siteLight == themeLight) {
        content()
        return
    }
    val target = when {
        glass -> if (siteLight) Color(0xFFF4F4F7) else Color(0xFF1E1F24)
        else -> site
    }
    val bg by animateColorAsState(target, tween(250), label = "siteBarBg")
    val dark = bg.luminance() <= 0.4f
    val fg by animateColorAsState(if (dark) Color(0xFFF2F2F5) else Color(0xFF16171B), tween(250), label = "siteBarInk")
    // Opaque capsules sit on a page of exactly this colour: lift them a little more than the glass ones.
    val step = if (glass) 0.12f else if (dark) 0.16f else 0.07f
    val scheme = cs.copy(
        surface = bg,
        background = bg,
        onSurface = fg,
        onBackground = fg,
        onSurfaceVariant = fg.copy(alpha = 0.7f),
        surfaceContainerLowest = lerp(bg, fg, 0.02f),
        surfaceContainerLow = lerp(bg, fg, 0.05f),
        surfaceContainer = lerp(bg, fg, 0.08f),
        surfaceContainerHigh = if (glass || dark) lerp(bg, fg, step) else lerp(bg, Color.White, 0.6f),
        surfaceContainerHighest = lerp(bg, fg, 0.18f),
        primary = fg,
        onPrimary = bg,
        secondaryContainer = lerp(bg, fg, 0.18f),
        outline = fg.copy(alpha = 0.4f),
        outlineVariant = fg.copy(alpha = 0.18f),
    )
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        CompositionLocalProvider(LocalContentColor provides fg, content = content)
    }
}

/** Only RenderNode display lists. No CPU pixels, polling, animation loop, or second Gecko surface. */
internal class GlassScene(val page: GraphicsLayer, val strip: GraphicsLayer) {
    var pageOrigin by mutableStateOf(Offset.Unspecified)
    var barOrigin by mutableStateOf(Offset.Unspecified)
}

internal class BarGlass(val style: GlassStyle, val scene: GlassScene?) {
    // Frost is light now, so the page is kept sharp enough to be bent. Downsample only a heavy frost.
    val scale = if (style.blurDp >= 10) 0.5f else 1f
    val padding = (2 * style.blurDp + 4).dp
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
        val strip = rememberGraphicsLayer()
        remember(page, strip) { GlassScene(page, strip) }
    } else null
    return remember(style, scene) { BarGlass(style, scene) }
}

/** The source is below the controls and excludes the bar itself (no feedback). */
internal fun Modifier.glassSource(glass: BarGlass?): Modifier {
    val scene = glass?.scene ?: return this
    return onGloballyPositioned { scene.pageOrigin = it.positionInRoot() }.drawWithContent {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            scene.page.record { this@drawWithContent.drawContent() }
            drawLayer(scene.page)
        } else drawContent()
    }
}

/** One padded, bounded frost shared by all capsules. The TextureView child remains live in the GPU tree. */
internal fun Modifier.glassStrip(glass: BarGlass?): Modifier {
    val scene = glass?.scene ?: return this
    return onGloballyPositioned { scene.barOrigin = it.positionInRoot() }.drawWithCache {
        val factor = glass.scale
        val pad = glass.padding.toPx()
        val radius = glass.style.blurDp.dp.toPx() * factor
        val target = IntSize(ceil(size.width * factor).toInt(), ceil((size.height + 2 * pad) * factor).toInt())
        val effect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Clamp) else null
        onDrawWithContent {
            if (target.width > 0 && target.height > 0 && scene.pageOrigin.isSpecified && scene.barOrigin.isSpecified &&
                drawContext.canvas.nativeCanvas.isHardwareAccelerated
            ) {
                val delta = scene.pageOrigin - scene.barOrigin
                scene.strip.renderEffect = effect
                scene.strip.record(size = target) {
                    scale(factor, pivot = Offset.Zero) {
                        translate(delta.x, delta.y + pad) { drawLayer(scene.page) }
                    }
                }
            }
            drawContent()
        }
    }
}

/**
 * Inside the Surface's rounded clip, but strictly behind progress, touch feedback, text and icons.
 * On Android 13+ each capsule is its own lens: its slice of the frosted strip goes through [GlassLens].
 */
@Composable
internal fun GlassPillContent(glass: BarGlass, base: Color, content: @Composable () -> Unit) {
    val scene = glass.scene
    var position by remember { mutableStateOf(Offset.Unspecified) }
    val modifier = if (scene == null) Modifier else Modifier.onGloballyPositioned { position = it.positionInRoot() }
    val lensLayer = if (glass.refracts) rememberGraphicsLayer() else null
    Box(
        modifier.drawWithCache {
            val light = base.luminance() > 0.18f
            val tint = lerp(base, if (light) Color.White else Color(0xFF101119), 0.72f)
            val lens = if (lensLayer != null && Build.VERSION.SDK_INT >= 33) {
                GlassLens.effect(size, glass.style, tint.copy(alpha = glass.opacity), light, density, LENS_MARGIN.dp.toPx())
            } else null
            // Subtle contrast under the glyph baseline (especially white ink on a bright site).
            val well = if (glass.opacity < 1f) Brush.verticalGradient(
                0f to tint.copy(alpha = 0f),
                0.28f to tint.copy(alpha = if (light) 0.10f else 0.26f),
                0.72f to tint.copy(alpha = if (light) 0.10f else 0.26f),
                1f to tint.copy(alpha = 0f),
            ) else null
            val glow = if (glass.style.shine && lens == null) Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (light) 0.28f else 0.12f),
                0.38f to Color.White.copy(alpha = 0f),
                1f to Color.White.copy(alpha = if (light) 0.09f else 0.035f),
            ) else null
            val pad = glass.padding.toPx()
            val margin = LENS_MARGIN.dp.toPx()
            val lensSize = IntSize(ceil(size.width + 2 * margin).toInt(), ceil(size.height + 2 * margin).toInt())
            onDrawBehind {
                val canDraw = scene != null && position.isSpecified && scene.barOrigin.isSpecified &&
                    scene.pageOrigin.isSpecified && drawContext.canvas.nativeCanvas.isHardwareAccelerated
                if (canDraw && lens != null && lensLayer != null) {
                    // Tint, saturation and the lit rim are part of the lens, as in Glisse's finish pass.
                    val offset = scene.barOrigin - position
                    lensLayer.renderEffect = lens
                    lensLayer.record(size = lensSize) {
                        translate(offset.x + margin, offset.y - pad + margin) {
                            scale(1f / glass.scale, pivot = Offset.Zero) { drawLayer(scene.strip) }
                        }
                    }
                    translate(-margin, -margin) { drawLayer(lensLayer) }
                } else {
                    if (canDraw) {
                        val offset = scene.barOrigin - position
                        translate(offset.x, offset.y - pad) {
                            scale(1f / glass.scale, pivot = Offset.Zero) { drawLayer(scene.strip) }
                        }
                    }
                    drawRect(tint, alpha = if (scene != null && !canDraw) 0.92f else glass.opacity)
                }
                if (well != null) drawRect(well)
                if (glow != null) drawRect(glow)
            }
        },
        propagateMinConstraints = true,
    ) { content() }
}

/** Room around a capsule for the colours the dispersion pulls from just past its rim. */
private const val LENS_MARGIN = 6

/**
 * A port of Glisse's optic lens fragment shader to AGSL. Within a bezel band about [depth] wide along the
 * rim, each point shows the page from further in by the slope of a quarter-circle profile, R, G and B a
 * little apart; the middle shows it as it is. Then saturation, tint, and a fine rim with a soft glow lit
 * from the upper left and, less, from the lower right.
 */
@RequiresApi(33)
internal object GlassLens {
    private const val SKSL = """
uniform shader content;
uniform float2 size;
uniform float margin;
uniform float radius;
uniform float turn;
uniform float depth;
uniform float bend;
uniform float split;
uniform float zoom;
uniform float saturation;
uniform float4 tint;
uniform float3 light;

float outside(float2 corner, float r) {
  return length(max(corner, 0.0)) + min(max(corner.x, corner.y), 0.0) - r;
}

float4 seen(float2 p) {
  return float4(content.eval(p + float2(margin)));
}

half4 main(float2 coord) {
  float2 from = coord - float2(margin) - size * 0.5;
  float edge = outside(abs(from) - size * 0.5 + radius, radius);
  if (edge > 1.0) return half4(0.0);

  float2 r = abs(from) - size * 0.5 + turn;
  float2 out_;
  if (r.x > 0.0 && r.y > 0.0) out_ = sign(from) * normalize(r);
  else if (r.x > r.y) out_ = float2(sign(from.x), 0.0);
  else out_ = float2(0.0, sign(from.y));

  float x = clamp(-edge / max(depth, 0.001), 0.0, 1.0);
  float pull = bend * (1.0 - sqrt((2.0 - x) * x));
  float2 base = size * 0.5 + from / zoom - out_ * pull;
  float2 spread = out_ * pull * split;

  float4 shown;
  if (dot(spread, spread) < 0.04) {
    shown = seen(base);
  } else {
    float4 a = seen(base + spread);
    float4 b = seen(base + spread * 0.6667);
    float4 c = seen(base + spread * 0.3333);
    float4 d = seen(base);
    float4 e = seen(base - spread * 0.3333);
    float4 f = seen(base - spread * 0.6667);
    float4 g = seen(base - spread);
    shown = float4(
      (a.r + b.r * 0.6667 + c.r * 0.3333) * 0.5,
      (b.g * 0.3333 + c.g * 0.6667 + d.g + e.g * 0.6667 + f.g * 0.3333) / 3.0,
      (e.b * 0.3333 + f.b * 0.6667 + g.b) * 0.5,
      (a.a + b.a + c.a + d.a + e.a + f.a + g.a) / 7.0
    );
  }

  // Colours are premultiplied.
  shown.rgb = min(shown.rgb, float3(shown.a));
  float grey = dot(shown.rgb, float3(0.2126, 0.7152, 0.0722));
  shown.rgb = clamp(mix(float3(grey), shown.rgb, saturation), 0.0, shown.a);
  shown = shown * (1.0 - tint.a) + float4(tint.rgb * tint.a, tint.a);

  if (light.y > 0.0) {
    float line = clamp(1.0 + edge / light.x, 0.0, 1.0);
    float glow = clamp(1.0 + edge / light.z, 0.0, 1.0);
    float key = clamp(dot(out_, float2(-0.7071, -0.7071)), 0.0, 1.0);
    float fill = clamp(dot(out_, float2(0.7071, 0.7071)), 0.0, 1.0);
    float lit = light.y * (0.3 + 0.7 * max(key, 0.6 * fill)) * max(line * line, 0.45 * glow * glow);
    shown = shown * (1.0 - lit) + float4(lit);
  }
  return half4(shown * clamp(0.5 - edge, 0.0, 1.0));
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
        lightTheme: Boolean,
        density: Float,
        margin: Float,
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
        val shader = shader() ?: return null
        shader.apply {
            setFloatUniform("size", size.width, size.height)
            setFloatUniform("margin", margin)
            setFloatUniform("radius", radius)
            setFloatUniform("turn", radius)
            setFloatUniform("depth", depth)
            setFloatUniform("bend", bend)
            setFloatUniform("split", split)
            setFloatUniform("zoom", zoom)
            setFloatUniform("saturation", 1.5f)
            setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
            setFloatUniform("light", 1.2f * density, rim, maxOf(1.5f * density, 0.07f * short))
        }
        return runCatching {
            android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }.getOrNull()
    }
}
