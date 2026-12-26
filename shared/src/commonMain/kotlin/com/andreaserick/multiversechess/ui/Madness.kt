package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode

/** What each level of [GameMode.madness] is called. */
internal fun madnessName(level: Int): String = when (level) {
    1 -> "Strange"
    2 -> "Unhinged"
    3 -> "Raving mad"
    else -> "Possessed"
}

/** How each letter of MADNESS stands at a level: its width (percent), its lean (degrees) and its drop (hundredths of its size). */
private class Lettering(val widths: IntArray, val lean: IntArray, val drop: IntArray)

private val LETTERING = listOf(
    Lettering(IntArray(7) { 100 }, IntArray(7), IntArray(7)),
    // Nearing a fold in the middle, and opening again.
    Lettering(intArrayOf(140, 110, 80, 60, 80, 110, 140), IntArray(7), IntArray(7)),
    Lettering(intArrayOf(150, 65, 130, 50, 145, 60, 125), intArrayOf(-3, 4, -5, 0, 6, -4, 5), intArrayOf(0, 8, -7, 9, -9, 7, -3)),
)

/** The game's name. MADNESS comes apart as [madness] rises, over a CHESS that never does. */
@Composable
fun GameTitle(madness: Int, modifier: Modifier = Modifier) {
    val letters = LETTERING[(madness - 1).coerceIn(LETTERING.indices)]
    val reduced = LocalReducedMotion.current
    BoxWithConstraints(
        modifier.widthIn(max = 460.dp).clearAndSetSemantics {
            contentDescription = "Madness Chess"
            heading()
        },
        contentAlignment = Alignment.Center,
    ) {
        // Drawn like a logo: as wide as there's room for, whatever the system's text size.
        val height = maxWidth * 0.155f
        val size = with(LocalDensity.current) { height.toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                "MADNESS".forEachIndexed { i, letter ->
                    val lean by animateFloatAsState(letters.lean[i].toFloat(), if (reduced) snap() else spring(0.35f, Spring.StiffnessMediumLow), label = "lean")
                    val drop by animateFloatAsState(letters.drop[i] / 100f, if (reduced) snap() else spring(0.35f, Spring.StiffnessMediumLow), label = "drop")
                    Text(
                        letter.toString(),
                        style = TextStyle(fontFamily = titleLetter(letters.widths[i]), fontSize = size, lineHeight = size),
                        color = Palette.ink,
                        softWrap = false,
                        modifier = Modifier.graphicsLayer {
                            rotationZ = lean
                            translationY = drop * height.toPx()
                        },
                    )
                }
            }
            val small = size * 0.42f
            Text(
                "CHESS",
                style = TextStyle(fontFamily = titleLetter(150), fontSize = small, lineHeight = small, letterSpacing = small * 0.45f),
                color = Palette.ink,
                softWrap = false,
                // The spacing after the last letter would push the word off centre.
                modifier = Modifier.padding(start = height * 0.19f, top = 4.dp),
            )
        }
    }
}

/** The madness as squares: one for the game itself, and one more in its own colour for each mode. */
@Composable
fun MadnessSquares(mode: GameMode, square: Dp, modifier: Modifier = Modifier) {
    val colours = listOf(Palette.ink) + Mode.entries.filter { it in mode.modes }.map { it.colour }
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(square / 5)) {
        for (i in 0 until GameMode.MAX_MADNESS) {
            Box(Modifier.size(square).background(colours.getOrElse(i) { Palette.ink.copy(alpha = 0.12f) }, RoundedCornerShape(1.dp)))
        }
    }
}

/** The madness of the game being set up, in squares and in words, read out by screen readers as it changes. */
@Composable
fun MadnessLine(mode: GameMode, modifier: Modifier = Modifier) {
    Row(modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MadnessSquares(mode, square = 18.dp)
        Text("Madness ${mode.madness}: ${madnessName(mode.madness)}", style = MaterialTheme.typography.titleMedium.copy(fontFamily = DisplayFamily))
    }
}
