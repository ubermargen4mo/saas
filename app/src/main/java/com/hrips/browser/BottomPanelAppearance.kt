package com.hrips.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun BottomPanelAppearance(store: Store) {
    var dark by rememberSaveable { mutableStateOf(false) }
    val paper = if (dark) Color(0xFF18191D) else Color(0xFFFAFAFC)
    val ink = if (dark) Color(0xFFDFDFE7) else Color(0xFF252635)
    val palette = if (store.capsuleFollowsSite) panelPaletteForSite(paper) else rememberBarPalette()
    val opacity = if (store.glassCapsule) store.capsuleOpacity / 100f else 1f
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(HripsShapes.XL).background(paper)) {
            Canvas(Modifier.fillMaxSize()) { previewLines(ink, 0f, size.height, 0f) }
            Text("Предпросмотр", Modifier.padding(16.dp), color = ink, style = MaterialTheme.typography.titleMedium)
            val panel = Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().height(46.dp).clip(CircleShape)
            Box(panel.border(0.5.dp, palette.edge, CircleShape)) {
                if (opacity < 1f) {
                    Canvas(
                        Modifier.fillMaxSize().blur(store.capsuleBlur.dp).background(paper),
                    ) { previewLines(ink, 12.dp.toPx(), 150.dp.toPx(), 92.dp.toPx()) }
                }
                Row(
                    Modifier.fillMaxSize().background(palette.container.copy(alpha = opacity)).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(HripsIcons.ChevronBack, null, Modifier.size(20.dp), tint = palette.content)
                    Text("example.org", Modifier.weight(1f), color = palette.content, style = MaterialTheme.typography.labelLarge)
                    Icon(HripsIcons.MoreVert, null, Modifier.size(20.dp), tint = palette.content)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !dark, onClick = { dark = false }, label = { Text("Светлая страница") })
            FilterChip(selected = dark, onClick = { dark = true }, label = { Text("Тёмная страница") })
        }
        PanelSwitch("Матовое стекло", "Плавное возвращение размытия после прокрутки", store.glassCapsule, store::updateGlassCapsule)
        PanelSwitch("По сайту", "Светлая или тёмная панель по фону страницы", store.capsuleFollowsSite, store::updateCapsuleFollowsSite)
        if (store.glassCapsule) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                PanelSlider("Размытие", "${(store.capsuleBlur * 100f / 24f).roundToInt()}%", store.capsuleBlur, 0..24,
                    store::previewCapsuleBlur, store::saveCapsuleBlur)
                PanelSlider("Непрозрачность", "${store.capsuleOpacity}%", store.capsuleOpacity, 70..100,
                    store::previewCapsuleOpacity, store::saveCapsuleOpacity)
            }
        }
    }
}

@Composable
@Suppress("DEPRECATION")
private fun PanelSlider(title: String, label: String, value: Int, range: IntRange, change: (Int) -> Unit, save: () -> Unit) {
    Text("$title: $label", style = MaterialTheme.typography.bodyMedium)
    Slider(
        value = value.toFloat(),
        onValueChange = { change(it.roundToInt()) },
        onValueChangeFinished = save,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.semantics { contentDescription = title },
    )
}

private fun DrawScope.previewLines(ink: Color, left: Float, pageHeight: Float, top: Float) {
    val width = size.width + 2 * left
    repeat(6) { line ->
        drawRoundRect(ink.copy(alpha = 0.20f), topLeft = Offset(width * .06f - left, pageHeight * (.34f + line * .095f) - top),
            size = Size(width * (if (line % 3 == 2) .55f else .83f), 4.dp.toPx()),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
    drawCircle(Color(0xFF7F89F9), pageHeight * .18f, Offset(width * .75f - left, pageHeight * .76f - top))
    drawCircle(Color(0xFF58BFA9), pageHeight * .11f, Offset(width * .84f - left, pageHeight * .88f - top))
}
