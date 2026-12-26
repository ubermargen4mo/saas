@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animate
import android.app.Activity
import android.view.MenuItem
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession
import kotlin.math.roundToInt

class HripsSelectionDelegate(
    activity: Activity,
    private val onSearch: (String) -> Unit,
) : BasicSelectionActionDelegate(activity) {

    override fun getAllActions(): Array<String> {
        val list = super.getAllActions().toMutableList()
        val at = list.indexOf(GeckoSession.SelectionActionDelegate.ACTION_COPY)
        list.add(if (at >= 0) at + 1 else list.size, ACTION_SEARCH)
        return list.toTypedArray()
    }

    override fun isActionAvailable(id: String): Boolean =
        if (id == ACTION_SEARCH) mSelection?.text?.isNotBlank() == true else super.isActionAvailable(id)

    override fun prepareAction(id: String, item: MenuItem) {
        if (id == ACTION_SEARCH) item.title = "Искать" else super.prepareAction(id, item)
    }

    override fun performAction(id: String, item: MenuItem): Boolean {
        if (id != ACTION_SEARCH) return super.performAction(id, item)
        val text = mSelection?.text?.trim().orEmpty()
        clearSelection()
        if (text.isNotEmpty()) onSearch(text)
        return true
    }

    companion object {
        const val ACTION_SEARCH = "org.hrips.browser.SEARCH"
    }
}

@Composable
fun PullIndicator(pull: () -> Float, thresholdPx: Float, refreshing: Boolean, modifier: Modifier = Modifier) {
    // Палец двигает указатель без пересборки: сборка видит только «тянут», «хватит» и «показан».
    val armed by remember(pull, thresholdPx) { derivedStateOf { pull() >= thresholdPx } }
    val pulling by remember(pull) { derivedStateOf { pull() > 0f } }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(armed) {
        if (armed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val alpha = animateFloatAsState(if (pulling || refreshing) 1f else 0f, tween(180), label = "pullAlpha")
    val shown by remember(alpha) { derivedStateOf { alpha.value > 0f } }

    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme
    val size = 44.dp
    val sizePx = with(density) { size.toPx() }
    val maxTravel = with(density) { 96.dp.toPx() }
    val holdY = with(density) { 72.dp.toPx() } - sizePx
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    var y by remember { mutableFloatStateOf(-sizePx) }
    LaunchedEffect(pulling, refreshing, sizePx) {
        if (pulling && !refreshing) {
            snapshotFlow { pull() }.collect { px -> if (px > 0f) y = (px * 0.5f).coerceAtMost(maxTravel) - sizePx }
        } else {
            animate(y, if (refreshing) holdY else -sizePx, 0f, spec) { v, _ -> y = v }
        }
    }
    if (!shown) return
    val progress: () -> Float = { (pull() / thresholdPx).coerceIn(0f, 1f) }

    val tint by animateColorAsState(
        if (armed || refreshing) cs.primary else cs.onSurfaceVariant,
        tween(150),
        label = "pullTint",
    )

    Surface(
        shape = CircleShape,
        color = cs.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier
            .offset { IntOffset(0, y.roundToInt()) }
            .size(size)
            .graphicsLayer {
                val grow = if (refreshing) 1f else 0.6f + 0.4f * progress()
                this.alpha = alpha.value
                scaleX = grow
                scaleY = grow
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (refreshing) {
                LoadingIndicator(Modifier.size(32.dp), color = tint)
            } else {
                LoadingIndicator(progress = progress, modifier = Modifier.size(32.dp), color = tint)
            }
        }
    }
}
