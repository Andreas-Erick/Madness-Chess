package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One turn of the spiral. */
private const val TURN_MILLIS = 1600

/**
 * Waiting: the mad queen's eye from the app's icon, turning. Used wherever the game waits on a
 * thought (the computer's, an AI's, a friend's), instead of the stock spinner.
 *
 * Drawn entirely in the draw phase, so it never recomposes; with animations off it stands still.
 */
@Composable
fun Spiral(modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = Palette.accent) {
    val turn: State<Float> = if (LocalReducedMotion.current) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "spiral").animateFloat(
            initialValue = 0f,
            targetValue = -360f,
            animationSpec = infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing)),
            label = "turn",
        )
    }
    Canvas(
        modifier
            .size(size)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
    ) {
        // Half circles, each a step wider than the last, as in the icon.
        val step = this.size.minDimension / 4.8f
        val stroke = Stroke(step * 0.5f, cap = StrokeCap.Round)
        rotate(turn.value) {
            var x = center.x
            for (i in 1..4) {
                val radius = step * i / 2
                val right = i % 2 == 1
                val middle = if (right) x + radius else x - radius
                drawArc(color, if (right) 180f else 0f, 180f, false, Offset(middle - radius, center.y - radius), Size(radius * 2, radius * 2), style = stroke)
                x = if (right) x + 2 * radius else x - 2 * radius
            }
        }
    }
}
