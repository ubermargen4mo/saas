package com.hrips.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Замена значка как у SF Symbols: старый уменьшается и тает, новый вырастает на его месте.
 * Нужна там, где кнопка переключает состояние. В покое это обычный [Icon].
 */
@Composable
internal fun SymbolSwap(
    icon: ImageVector,
    description: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = icon to description,
        transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec<Float>()) + scaleIn(motion.fastSpatialSpec<Float>(), initialScale = 0.5f)) togetherWith
                (fadeOut(motion.fastEffectsSpec<Float>()) + scaleOut(motion.fastEffectsSpec<Float>(), targetScale = 0.5f)) using
                NoSizeAnimation
        },
        contentAlignment = Alignment.Center,
        contentKey = { it.first },
        label = "symbol",
    ) { (image, text) -> Icon(image, text, modifier, tint = tint) }
}
