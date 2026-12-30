@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.hrips.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class MenuItem(
    val icon: ImageVector,
    val label: String,
    val on: Boolean = false,
    val enabled: Boolean = true,
    val leading: (@Composable () -> Unit)? = null,
    val onClick: () -> Unit,
)

private val TEXT_SCALE_STEPS = intArrayOf(50, 75, 85, 100, 115, 125, 150, 175, 200)

@Composable
internal fun PageOptionsMenu(
    onDismiss: () -> Unit,
    browser: Browser,
    tab: Tab,
    onFind: () -> Unit,
    onScreenshot: () -> Unit,
    onQr: () -> Unit,
    onSecurity: () -> Unit,
    extNav: ExtNavigation,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    val store = browser.store
    val hasSite = tab.siteHost() != null
    val pageUrl = tab.url

    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    var extra by remember(tab.id) { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val close: (() -> Unit) -> Unit = { after ->
        if (!closing) {
            closing = true
            scope.launch {
                try {
                    sheet.hide()
                    // A new tab or a navigation can arrive while the sheet is sliding down.
                    if (browser.current === tab && tab.url == pageUrl) after()
                } finally {
                    onDismiss()
                }
            }
        }
    }

    val detectedApp by produceState<PageActions.AppTarget?>(null, pageUrl, hasSite) {
        value = if (hasSite) withContext(Dispatchers.Default) { PageActions.appFor(context, pageUrl) } else null
    }
    val app = detectedApp?.takeIf { it.url == pageUrl }
    val appIcon: ImageBitmap? = remember(app) { app?.icon?.toIconBitmap(96) }

    val saved = store.isBookmarked(tab.url)

    fun tick(on: Boolean) =
        haptic.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    fun item(
        icon: ImageVector,
        label: String,
        on: Boolean = false,
        enabled: Boolean = true,
        leading: (@Composable () -> Unit)? = null,
        action: () -> Unit,
    ) = MenuItem(icon, label, on, enabled, leading) { close(action) }

    val pageGroup = buildList {
        add(item(
            if (saved) HripsIcons.StarFilled else HripsIcons.Star,
            if (saved) "Убрать из закладок" else "Добавить в закладки",
        ) { toggleBookmarkWithNotice(store, pageUrl, tab.title) })
        if (hasSite && !PageActions.isTranslated(tab)) {
            val back = tab.translated || tab.translating
            add(item(
                HripsIcons.Translate, if (back) "Показать оригинал" else "Перевести страницу", on = back,
            ) { PageActions.translate(tab, browser) })
        }
        if (hasSite) {
            add(item(HripsIcons.Reader, if (tab.readerActive) "Выйти из режима чтения" else "Режим чтения") { tab.toggleReader() })
        }
    }
    val soundGroup = if (!tab.soundShown) emptyList() else listOf(
        item(if (tab.muted) HripsIcons.Volume else HripsIcons.VolumeOff, soundLabel(tab)) { tab.toggleMuted() },
    )
    val appLeading: (@Composable () -> Unit)? = if (appIcon != null) ({ AppIcon(appIcon) }) else null
    val toolsGroup = buildList {
        add(item(HripsIcons.Qr, "QR-код страницы") { onQr() })
        add(item(HripsIcons.FilePdf, "Сохранить как PDF") { PageActions.savePdf(tab, browser.downloads) })
        add(item(HripsIcons.Print, "Распечатать страницу") { PagePrint.print(context, tab) })
        add(item(HripsIcons.Capture, "Снимок страницы") { onScreenshot() })
        add(item(HripsIcons.Home, "На стартовую страницу") { PageActions.addToStartPage(store, tab) })
        if (hasSite && ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            add(item(HripsIcons.AddToHome, "Ярлык на главный экран") { PageActions.addToHomeScreen(context, tab) })
        }
    }

    // A real edge-attached sheet. It replaces the phone bar, not a popup above its left end.
    // Horizontal dragging in the type control is independent of the sheet's vertical nested scroll.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        sheetMaxWidth = 540.dp,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        containerColor = panelFill(cs),
        contentColor = cs.onSurface,
        scrimColor = cs.scrim.copy(alpha = 0.14f),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = {
            Box(Modifier.padding(vertical = 11.dp).size(36.dp, 5.dp).background(cs.onSurface.copy(alpha = 0.22f), CircleShape))
        },
    ) {
        DialogDepth()
        val scroll = rememberScrollState()
        // Expanding on a short screen should reveal the new rows, not leave them below the fold.
        LaunchedEffect(extra, scroll.maxValue) {
            if (extra && scroll.maxValue in 1 until Int.MAX_VALUE) scroll.scrollTo(scroll.maxValue)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            val pinFooter = maxHeight >= 310.dp
            val footer: @Composable () -> Unit = {
                FindAndTextSizeRow(browser, tab, onFind = { close(onFind) }) { round ->
                    if (hasSite) {
                        val warn = !tab.loading && tab.trust == Trust.WARNING
                        RoundButton(
                            if (tab.trust == Trust.SECURE) HripsIcons.ShieldCheck else HripsIcons.Info,
                            "Безопасность соединения", round,
                            tint = if (warn) cs.error else cs.onSurface,
                        ) { close(onSecurity) }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                    MenuIsland { MenuGroup(pageGroup + soundGroup) }
                    Spacer(Modifier.height(12.dp))
                    // На планшете для этого есть пазл на панели.
                    if (!isWideWindow()) {
                        ExtensionsIsland(browser.extensions, tab, close, extNav)
                        Spacer(Modifier.height(12.dp))
                    }
                    MenuIsland {
                        if (hasSite) {
                            SiteSwitch(HripsIcons.Desktop, "ПК-версия", tab.desktopMode) { next ->
                                tick(next)
                                tab.setDesktop(next)
                            }
                        }
                        SiteSwitch(HripsIcons.Block, "Без рекламы", browser.adBlock.enabled, browser.adBlock.extension != null) { next ->
                            tick(next)
                            browser.adBlock.setBlocking(next) { tab.reload() }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    MenuIsland {
                        if (hasSite) {
                            val name = app?.label
                            ActionLine(HripsIcons.Open, if (name != null) "Открыть в $name" else "Открыть в приложении", leading = appLeading) {
                                close { PageActions.openInApp(context, pageUrl, app) }
                            }
                        }
                        ActionLine(if (extra) HripsIcons.ChevronDown else HripsIcons.More, if (extra) "Свернуть" else "Ещё действия") {
                            extra = !extra
                        }
                        AnimatedVisibility(visible = extra, enter = expandVertically(expandFrom = Alignment.Top), exit = shrinkVertically(shrinkTowards = Alignment.Top)) {
                            Column { MenuGroup(toolsGroup) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (!pinFooter) footer()
                }
                if (pinFooter) footer()
            }
        }
    }
}

/** Full-width switches keep both the Russian label and a 48 dp target even at 320 dp. */
@Composable
private fun SiteSwitch(icon: ImageVector, label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.54f)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = ink)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink)
        HripsSwitch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun FindAndTextSizeRow(
    browser: Browser,
    tab: Tab,
    onFind: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable (round: Dp) -> Unit = {},
) {
    val round = 48.dp
    Row(
        Modifier.fillMaxWidth().then(modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(HripsIcons.FindPage, "Найти на странице", round, onClick = onFind)
        TextSizeBar(
            percent = tab.textScale,
            onChange = { browser.updateTextScale(tab, it) },
            modifier = Modifier.weight(1f).height(round),
        )
        trailing(round)
    }
}

@Composable
internal fun RoundButton(
    icon: ImageVector,
    description: String,
    size: Dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    PressSurface(
        onClick = onClick,
        corners = Corners.all(size / 2),
        color = menuTint(cs),
        contentColor = tint,
        modifier = Modifier.size(size),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun AppIcon(bmp: ImageBitmap) {
    Image(bmp, null, Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)))
}

internal fun Drawable.toIconBitmap(px: Int): ImageBitmap {
    val bmp = createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, px, px)
    draw(canvas)
    return bmp.asImageBitmap()
}

@Composable
private fun MenuGroup(items: List<MenuItem>) {
    items.forEach { item ->
        ActionLine(item.icon, item.label, checked = item.on, enabled = item.enabled, leading = item.leading, onClick = item.onClick)
    }
}

@Composable
internal fun TextSizeBar(percent: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val steps = TEXT_SCALE_STEPS
    val index = remember(percent) { steps.indices.minByOrNull { abs(steps[it] - percent) } ?: 0 }
    val set by rememberUpdatedState<(Int) -> Unit> { i ->
        val v = i.coerceIn(0, steps.lastIndex)
        if (v != index) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            onChange(steps[v])
        }
    }
    var widthPx by remember { mutableIntStateOf(1) }
    val current by rememberUpdatedState(index)
    fun stepAt(x: Float) = ((x / widthPx).coerceIn(0f, 1f) * steps.lastIndex).roundToInt()
    val label = "${steps[index]}%"
    val fill = cs.primary.copy(alpha = 0.32f)
    val level = animateFloatAsState(index.toFloat() / steps.lastIndex, MaterialTheme.motionScheme.fastEffectsSpec<Float>(), label = "textSizeFill")
    val labelStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val content: @Composable () -> Unit = {
        val color = cs.onSurface
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("A", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = color)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(label, maxLines = 1, style = labelStyle, color = color)
            }
            Text("A", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 21.sp, fontWeight = FontWeight.Medium), color = color)
        }
    }
    Box(
        modifier
            .clip(CircleShape)
            .background(menuTint(cs))
            .drawBehind {
                // Самый мелкий размер это кружок под левой «A», самый крупный вся полоска.
                val w = size.height + (size.width - size.height) * level.value
                drawRoundRect(fill, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2))
            }
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                val edge = 40.dp.toPx()
                detectTapGestures { o ->
                    when {
                        o.x < edge -> set(current - 1)
                        o.x > widthPx - edge -> set(current + 1)
                        else -> set(stepAt(o.x))
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { set(stepAt(it.x)) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        set(stepAt(change.position.x))
                    },
                    onDragEnd = {},
                )
            }
            .semantics {
                contentDescription = "Размер текста"
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..steps.lastIndex.toFloat(), steps.size - 2)
                setProgress { step -> set(step.roundToInt()); true }
            },
    ) { content() }
}
