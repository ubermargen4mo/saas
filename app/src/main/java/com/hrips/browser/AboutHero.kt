package com.hrips.browser

import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.wrapContentHeight
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp

/**
 * Корпус рисуется кодом: чёткий в любом размере, рамка ровная со всех сторон, экран точно вписан в неё.
 * Все доли считаются от короткой стороны корпуса. [screenW] x [screenH]: окно браузера в dp, которое показано на экране.
 */
internal class DeviceSpec(val aspect: Float, val rim: Float, val bezel: Float, val corner: Float, val screenW: Float, val tablet: Boolean)

internal val PhoneSpec = DeviceSpec(aspect = 0.482f, rim = 0.022f, bezel = 0.030f, corner = 0.190f, screenW = 392f, tablet = false)
internal val TabletSpec = DeviceSpec(aspect = 1.43f, rim = 0.009f, bezel = 0.034f, corner = 0.070f, screenW = 1200f, tablet = true)

/** Размеры сцены: планшет сзади, телефон спереди справа, на четверть своей ширины за краем планшета. */
internal class HeroSizes(val tabletW: Float, val tabletH: Float, val phoneW: Float, val phoneH: Float, val phoneX: Float, val width: Float, val height: Float)

internal fun heroSizes(available: Float): HeroSizes {
    val width = available.coerceAtMost(520f)
    // Телефон 0.76 высоты планшета: примерно как настоящие 11 дюймов рядом с 6.3.
    val k = 0.76f / TabletSpec.aspect * PhoneSpec.aspect
    val tabletW = width / (1f + k * 0.25f)
    val tabletH = tabletW / TabletSpec.aspect
    val phoneH = tabletH * 0.76f
    val phoneW = phoneH * PhoneSpec.aspect
    return HeroSizes(tabletW, tabletH, phoneW, phoneH, tabletW - phoneW * 0.75f, tabletW + phoneW * 0.25f, tabletH + phoneH * 0.10f)
}

@Composable
internal fun AboutHero(app: HripsApp, version: String, gecko: String) {
    val cs = MaterialTheme.colorScheme
    val engine = if (gecko.isBlank()) "GeckoView" else "GeckoView $gecko"
    val adBlock = if (app.adBlock.extension == null) "uBlock Origin не загружена" else "uBlock Origin"

    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(HripsShapes.L).background(cs.surfaceContainerLow).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val h = remember(maxWidth) { heroSizes(maxWidth.value) }
            Box(Modifier.size(h.width.dp, h.height.dp).clearAndSetSemantics {}) {
                Device(app, TabletSpec, h.tabletW.dp, h.tabletH.dp)
                Device(app, PhoneSpec, h.phoneW.dp, h.phoneH.dp, Modifier.offset(h.phoneX.dp, (h.height - h.phoneH).dp))
            }
        }
        Text("Panda", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMedium, color = cs.onSurface, maxLines = 1)
        if (version.isNotBlank()) Text("Версия $version", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, maxLines = 1)
    }
    Spacer(Modifier.height(12.dp))
    Group(
        { s -> PanelItem("Движок", shape = s, subtitle = engine, icon = HripsIcons.Layers) },
        { s -> PanelItem("Блокировка рекламы", shape = s, subtitle = adBlock, icon = HripsIcons.Block) },
        { s -> PanelItem("Android", shape = s, subtitle = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", icon = HripsIcons.Android) },
    )
}

@Composable
private fun Device(app: HripsApp, spec: DeviceSpec, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val dark = isAppDark()
    val short = minOf(width, height)
    val edge = short * (spec.rim + spec.bezel)
    Box(modifier.size(width, height).drawBehind { drawBody(spec, dark) }) {
        Box(Modifier.fillMaxSize().padding(edge).clip(RoundedCornerShape(short * spec.corner - edge))) {
            MiniStart(app, spec, width - edge * 2, height - edge * 2)
        }
        Box(Modifier.matchParentSize().drawBehind { drawCamera(spec) })
    }
}

/** Кнопки, металлическая рамка со светом сверху и чёрное стекло вокруг экрана. */
private fun DrawScope.drawBody(spec: DeviceSpec, dark: Boolean) {
    val u = size.minDimension
    val rim = u * spec.rim
    val r = u * spec.corner
    val metal = if (dark) listOf(Color(0xFFB9BCC4), Color(0xFF6C6F78), Color(0xFF8D9099)) else listOf(Color(0xFFDADCE2), Color(0xFF8E919A), Color(0xFFAFB2BA))
    val side = metal[1]
    val out = rim * 0.7f
    if (spec.tablet) {
        drawRoundRect(side, Offset(size.width * 0.075f, -out), Size(size.width * 0.075f, out * 3f), CornerRadius(out))
        drawRoundRect(side, Offset(size.width * 0.90f, -out), Size(size.width * 0.045f, out * 3f), CornerRadius(out))
    } else {
        drawRoundRect(side, Offset(size.width - out * 2f, size.height * 0.215f), Size(out * 3f, size.height * 0.115f), CornerRadius(out))
        drawRoundRect(side, Offset(size.width - out * 2f, size.height * 0.365f), Size(out * 3f, size.height * 0.070f), CornerRadius(out))
    }
    drawRoundRect(Brush.linearGradient(metal, Offset.Zero, Offset(size.width, size.height)), cornerRadius = CornerRadius(r))
    drawRoundRect(Color(0xFF07080A), Offset(rim, rim), Size(size.width - rim * 2f, size.height - rim * 2f), CornerRadius(r - rim))
}

/** Отверстие камеры: у телефона в экране, у планшета в рамке длинной стороны. */
private fun DrawScope.drawCamera(spec: DeviceSpec) {
    val u = size.minDimension
    val c = if (spec.tablet) Offset(size.width / 2f, u * (spec.rim + spec.bezel / 2f)) else Offset(size.width / 2f, u * 0.115f)
    val r = u * if (spec.tablet) 0.0065f else 0.030f
    drawCircle(Color(0xFF07080A), r, c)
    drawCircle(Color(0xFF1C2634), r * 0.55f, c)
}

/**
 * Снимок главной. Рисуется в размер окна своего устройства и уменьшается слоем. Здесь только картинки и текст:
 * нет кнопок, списков, прокрутки и окон, поэтому нажать, добавить или сдвинуть в нём нечего.
 */
@Composable
private fun MiniStart(app: HripsApp, spec: DeviceSpec, sw: Dp, sh: Dp) {
    val vw = spec.screenW.dp
    val vh = vw * (sh / sw)
    val scale = sw.value / vw.value
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(vw.roundToPx(), vh.roundToPx()))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        val wallpaper = app.wallpaper.current()
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            if (wallpaper != null) WallpaperBackdrop(wallpaper)
            if (spec.tablet) MiniTabletScreen(app, wallpaper, vw, vh) else MiniPhoneScreen(app, wallpaper, vw)
        }
    }
}

/** Логотип и ярлыки главной с теми же размерами, что в [StartPage]. */
@Composable
private fun MiniHome(store: Store, wallpaper: WallpaperArt?, width: Dp, wide: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val ink = wallpaperInk(wallpaper, cs.onSurface)
    val inner = width.coerceAtMost(880.dp) - HripsSpace.L * 2
    val grid = dialGrid(
        innerDp = inner.value,
        wide = wide,
        cols = if (wide) store.dialTabletCols else store.dialPhoneCols,
        size = if (wide) store.dialTabletSize else store.dialPhoneSize,
    )
    val gap = HripsSpace.S
    val cell = (inner - gap * (grid.cols - 1)) / grid.cols
    val tile = grid.tileDp.dp
    val label = if (grid.compact) MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp) else MaterialTheme.typography.bodySmall
    // null в конце: плитка «Добавить».
    val rows = (dialItems(store.speedDial.toList(), store.dialFolders).take(grid.cols * 6 - 1) + null).chunked(grid.cols)
    Column(
        modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).padding(top = HripsSpace.XL),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(R.drawable.logo_panda),
            null,
            Modifier.padding(top = 32.dp, bottom = 24.dp).height(if (wide) 104.dp else 88.dp),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(ink),
        )
        rows.forEach { row ->
            Row(Modifier.padding(top = grid.rowGapDp.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { item ->
                    Column(Modifier.width(cell).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (item == null) {
                            ShapeBadge(
                                HripsIcons.Add, tile, badge = Badge.COOKIE9,
                                container = when {
                                    wallpaper == null -> cs.surfaceContainerHighest
                                    wallpaper.bright -> Color.White.copy(alpha = 0.55f)
                                    else -> Color.White.copy(alpha = 0.14f)
                                },
                                content = if (wallpaper == null) cs.onSurfaceVariant else ink,
                            )
                        } else if (item is DialItem.Folder) {
                            FolderIcon(item.entries, tile, folderFill(wallpaper), network = false)
                        } else {
                            val e = item.entries.first()
                            val shape = RoundedCornerShape(tile * 0.38f)
                            Box(Modifier.size(tile).clip(shape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Favicon(e.url, tile, fill = true, network = false) {
                                    SiteTile(e.url, e.title.ifBlank { siteKey(e.url) ?: e.url }, tile, shape = shape)
                                }
                            }
                        }
                        Spacer(Modifier.height(if (grid.compact) 6.dp else HripsSpace.S))
                        Text(
                            item?.title ?: "Добавить",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = label,
                            color = ink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPhoneScreen(app: HripsApp, wallpaper: WallpaperArt?, width: Dp) {
    val cs = MaterialTheme.colorScheme
    val button = HripsLayout.phoneBarButton(width.value.toInt())
    Box(Modifier.fillMaxSize()) {
        MiniHome(app.store, wallpaper, width, wide = false)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = HripsLayout.BarSideMargin, end = HripsLayout.BarSideMargin, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(HripsLayout.PhoneBarGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).height(button).clip(CircleShape).background(cs.surfaceContainerHigh).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniEngineChip()
                Text(
                    "Поиск",
                    Modifier.weight(1f).padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
                Icon(HripsIcons.ImageSearch, null, Modifier.size(40.dp).padding(8.dp), tint = cs.onSurfaceVariant)
                Icon(HripsIcons.QrScan, null, Modifier.size(40.dp).padding(8.dp), tint = cs.onSurfaceVariant)
            }
            Box(Modifier.size(button).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(HripsIcons.More, null, tint = cs.onSurface)
            }
        }
    }
}

@Composable
private fun MiniTabletScreen(app: HripsApp, wallpaper: WallpaperArt?, width: Dp, height: Dp) {
    val cs = MaterialTheme.colorScheme
    val status = 24.dp
    val header = status + 56.dp
    val fill = if (wallpaper == null) cs.onSurface.copy(alpha = 0.08f) else cs.surfaceContainerHigh.copy(alpha = 0.86f)
    Box(Modifier.fillMaxSize()) {
        MiniHome(app.store, wallpaper, width, wide = true, modifier = Modifier.padding(top = header))
        Row(
            Modifier.fillMaxWidth().padding(top = status).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiniGroup(fill) {
                MiniIcon(HripsIcons.Sidebar)
            }
            MiniGroup(fill) {
                MiniIcon(HripsIcons.ChevronBack, 0.38f)
                MiniIcon(HripsIcons.ChevronForward, 0.38f)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val barWidth = 640.dp
                Row(
                    Modifier.width(barWidth).height(HeaderBar).clip(CircleShape).background(fill).padding(start = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniEngineChip()
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(HripsIcons.Search, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Искать или задать вопрос",
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(HripsIcons.ImageSearch, null, Modifier.size(40.dp).padding(9.dp), tint = cs.onSurfaceVariant)
                    Icon(HripsIcons.QrScan, null, Modifier.size(40.dp).padding(9.dp), tint = cs.onSurfaceVariant)
                }
            }
            MiniGroup(fill) {
                MiniIcon(HripsIcons.Add)
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { TabsIcon(1, null, size = 22.dp, tint = MaterialTheme.colorScheme.onSurface) }
            }
            MiniGroup(fill) {
                MiniIcon(HripsIcons.Puzzle)
                MiniIcon(HripsIcons.More)
            }
        }
    }
}

@Composable
private fun MiniGroup(fill: Color, content: @Composable () -> Unit) {
    Row(
        Modifier.height(HeaderBar).clip(CircleShape).background(fill).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun MiniIcon(icon: ImageVector, alpha: Float = 1f) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
    }
}

@Composable
private fun MiniEngineChip() {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.height(32.dp).clip(CircleShape).background(cs.onSurface.copy(alpha = 0.08f)).padding(start = 3.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EngineLogo(SearchEngines.current, 26.dp)
        Icon(HripsIcons.ChevronDown, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
    }
}
