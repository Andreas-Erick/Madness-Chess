package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode

/** What each level of [GameMode.madness] is called. */
internal fun madnessName(level: Int): String = when (level) {
    1 -> "Strange"
    2 -> "Unhinged"
    3 -> "Raving mad"
    4 -> "Possessed"
    5 -> "Crumbling"
    6 -> "Paradoxical"
    7 -> "Beside yourself"
    8 -> "Nobody home"
    else -> "Forgotten"
}

/** The line under the title. From level 4, the queen isn't alone in there, from level 6 she's out of step with the rest, and at level 7 she has changed sides. At level 8 there never was a queen, and at level 9 nobody remembers one. */
internal fun tagline(level: Int): String = "Time travel, parallel worlds,\nand a queen" + when {
    level < TRACED -> " who's losing it."
    level < ECHOED -> " who isn't herself."
    level < SWAPPED -> " who hasn't arrived yet."
    level < HOLLOW -> " who's on the other side."
    level < BLANK -> " who never was."
    else -> ". What queen?"
}

/** How each letter of MADNESS stands at a level: its width (percent), its lean (degrees) and its drop (hundredths of its size). */
private class Lettering(val widths: IntArray, val lean: IntArray, val drop: IntArray)

private val LETTERING = listOf(
    Lettering(IntArray(7) { 100 }, IntArray(7), IntArray(7)),
    // Nearing a fold in the middle, and opening again.
    Lettering(intArrayOf(140, 110, 80, 60, 80, 110, 140), IntArray(7), IntArray(7)),
    Lettering(intArrayOf(150, 65, 130, 50, 145, 60, 125), intArrayOf(-3, 4, -5, 0, 6, -4, 5), intArrayOf(0, 8, -7, 9, -9, 7, -3)),
    Lettering(intArrayOf(150, 60, 135, 50, 150, 55, 130), intArrayOf(-4, 5, -6, 0, 7, -5, 6), intArrayOf(0, 9, -8, 10, -10, 8, -4)),
    // The last letters have come off, and are on their way down.
    Lettering(intArrayOf(150, 55, 135, 50, 150, 55, 120), intArrayOf(-4, 6, -7, 3, 9, 17, 27), intArrayOf(0, 9, -8, 12, -4, 22, 42)),
    // They're all back up, as if they never fell. Behind them is the title in which they did.
    Lettering(intArrayOf(135, 60, 145, 55, 140, 50, 135), intArrayOf(4, -5, 6, -3, -6, 5, -4), intArrayOf(-3, 7, -8, 10, -7, 8, -2)),
    // Each letter leans away from the next.
    Lettering(intArrayOf(120, 75, 150, 50, 125, 70, 140), intArrayOf(-6, 7, -7, 8, -6, 7, -7), intArrayOf(4, -6, 7, -8, 6, -5, 3)),
    // Drifting apart, with nothing in them.
    Lettering(intArrayOf(110, 90, 125, 70, 120, 85, 110), intArrayOf(-2, 3, -3, 2, 4, -3, 2), intArrayOf(5, -9, 3, -12, 8, -6, 10)),
    // As if nothing had happened.
    Lettering(IntArray(7) { 100 }, IntArray(7), IntArray(7)),
)

/** The level from which somebody else has gone over the title in their own hand. */
private const val TRACED = 4

/** The level at which the title shows as it was a level before, faintly, a step behind itself. */
private const val ECHOED = 6

/** The level at which the title is in the other hand's colour, and it's the scientist who has only gone over it. */
private const val SWAPPED = 7

/** The level at which only the outlines of the title are left, and nobody goes over them. */
private const val HOLLOW = 8

/** The level at which everything before is forgotten. */
private const val BLANK = 9

/** The game's name. MADNESS comes apart as [madness] rises, and is traced over in red, over a CHESS that never changes. */
@Composable
fun GameTitle(madness: Int, modifier: Modifier = Modifier) {
    val letters = LETTERING[(madness - 1).coerceIn(LETTERING.indices)]
    val reduced = LocalReducedMotion.current
    val traced by animateFloatAsState(if (madness in TRACED until HOLLOW) 1f else 0f, if (reduced) snap() else tween(900), label = "traced")
    val echoed by animateFloatAsState(if (madness == ECHOED) 0.24f else 0f, if (reduced) snap() else tween(900), label = "echoed")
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
            Box {
                if (echoed > 0f) {
                    Letters(
                        LETTERING[ECHOED - 2], size, height, Palette.ink,
                        modifier = Modifier.graphicsLayer {
                            alpha = echoed
                            translationX = -height.toPx() * 0.1f
                            translationY = height.toPx() * 0.12f
                        },
                    )
                }
                val line = with(LocalDensity.current) { Stroke((height * 0.024f).toPx()) }
                Letters(letters, size, height, if (madness == SWAPPED) Palette.otherNote else Palette.ink, line.takeIf { madness == HOLLOW })
                if (traced > 0f) {
                    Letters(
                        letters, size, height, if (madness == SWAPPED) Palette.ink else Palette.otherNote, line,
                        Modifier.graphicsLayer {
                            alpha = traced
                            rotationZ = -1.2f
                            translationX = height.toPx() * 0.08f
                            translationY = height.toPx() * 0.07f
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

/** MADNESS, [height] high, filled in or, with an [outline], only traced. */
@Composable
private fun Letters(letters: Lettering, size: TextUnit, height: Dp, colour: Color, outline: Stroke? = null, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    Row(modifier) {
        "MADNESS".forEachIndexed { i, letter ->
            val lean by animateFloatAsState(letters.lean[i].toFloat(), if (reduced) snap() else spring(0.35f, Spring.StiffnessMediumLow), label = "lean")
            val drop by animateFloatAsState(letters.drop[i] / 100f, if (reduced) snap() else spring(0.35f, Spring.StiffnessMediumLow), label = "drop")
            Text(
                letter.toString(),
                style = TextStyle(fontFamily = titleLetter(letters.widths[i]), fontSize = size, lineHeight = size, drawStyle = outline),
                color = colour,
                softWrap = false,
                modifier = Modifier.graphicsLayer {
                    rotationZ = lean
                    translationY = drop * height.toPx()
                },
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

/** The madness of the game being set up, in squares and in words (below them where they don't fit beside), read out by screen readers as it changes. */
@Composable
fun MadnessLine(mode: GameMode, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        MadnessSquares(mode, square = 14.dp)
        Text("Madness ${mode.madness}: ${madnessName(mode.madness)}", style = MaterialTheme.typography.titleSmall.copy(fontFamily = DisplayFamily, fontSize = 14.5.sp))
    }
}
