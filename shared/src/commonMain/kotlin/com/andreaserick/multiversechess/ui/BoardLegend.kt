package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * "Reading the boards" in How to play: what the frames, cards, rings and square colours around the
 * boards mean, each beside a small drawing of it in the game's colours.
 */
@Composable
fun BoardLegend() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Along each timeline, boards take turns: one where White moves, then one where Black " +
                "moves. A board's frame shows whose it is, and your pieces can only land on boards " +
                "with your own frame colour.",
            style = MaterialTheme.typography.bodyMedium,
        )
        LegendRow("Your turn, must play", "Raised, with a violet chequered ring: move here before you can submit.") {
            MiniBoard(Palette.whiteBoardFrame, ring = Palette.must, ringWidth = 4f, checks = Palette.mustCheck)
        }
        LegendRow("Your turn, may play", "Raised with a thin ring: you can move here this turn, but don't have to.") {
            MiniBoard(Palette.whiteBoardFrame, ring = Palette.presentEdge, ringWidth = 1.5f)
        }
        LegendRow("White's board", "Pale frame: White moves on it. Flat boards are the past, or wait for the other player.") {
            MiniBoard(Palette.whiteBoardFrame)
        }
        LegendRow("Black's board", "Dark frame: Black moves on it.") {
            MiniBoard(Palette.blackBoardFrame)
        }
        LegendRow(
            "Faded board",
            "While a piece is selected, a board it can't land on: one of your opponent's. Otherwise, a " +
                "board on an inactive timeline, which doesn't hold back the present.",
        ) {
            MiniBoard(Palette.whiteBoardFrame, faded = true)
        }
        LegendRow(
            "Where you can move",
            "Blue: the selected piece, and the squares it can go to, with a dot (or a ring for a " +
                "capture). They can be on other boards too, in the past or on other timelines.",
        ) {
            Squares {
                square(0, Palette.lightSquare, Palette.selection)
                square(1, Palette.darkSquare, Palette.target)
                drawCircle(Palette.targetDot, size.width * 0.07f, center(1))
            }
        }
        LegendRow("Last moves", "Green: where the last turn's moves started and ended on a board.") {
            Squares {
                square(0, Palette.lightSquare, Palette.lastMove)
                square(1, Palette.darkSquare, Palette.lastMove)
            }
        }
        LegendRow("Moves between boards", "Violet squares and arrow: a move through time or across timelines.") {
            Squares {
                square(0, Palette.lightSquare, Palette.travel)
                square(1, Palette.darkSquare, Palette.travel)
                arrow(Palette.travelArrow)
            }
        }
        LegendRow(
            "King in danger",
            "Red: a king that could be captured, and the attacker's arrow. A red ! marks the timeline " +
                "the attack comes from. You can't submit a turn that leaves one.",
        ) {
            Squares {
                square(0, Palette.darkSquare, null)
                square(1, Palette.lightSquare, Palette.threat.copy(alpha = 0.45f))
                arrow(Palette.threat)
            }
        }
        LegendRow("Half a piece", "With Quantum: faint, with a violet ½. One of a pair, only one of which is really there.") {
            Box(
                Modifier.background(Palette.travelArrow, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("½", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Palette.onTravelArrow)
            }
        }
        LegendRow("Cracked and missing squares", "With The Crumbling: a cracked square goes within two turns, and what stands on it falls. Where one is missing, the floor shows through.") {
            Squares {
                square(0, Palette.lightSquare, null)
                drawCrack(Offset.Zero, turn = 0, colour = Palette.crack, size = size.width / 2)
                square(1, Palette.floor, null)
                drawRect(Palette.presentEdge, Offset(size.width / 2, 0f), Size(size.width / 2, size.height), style = Stroke(size.width * 0.015f))
            }
        }
        LegendRow("About to turn", "With Treachery: a broken magenta ring around a piece that's attacked and undefended on its board. It goes over to the other side if its player leaves it so.") {
            Squares {
                square(0, Palette.lightSquare, null)
                drawWavering(center(0), size.width / 2)
                square(1, Palette.darkSquare, null)
                drawWavering(center(1), size.width / 2)
            }
        }
        LegendRow("Fading", "With Paradox: a piece in bands was taken in the past. It vanishes when its player next plays this board, unless it's the piece that moves.") {
            Squares {
                square(0, Palette.lightSquare, null)
                drawFading(center(0), size.width / 2) { alpha -> drawCircle(Palette.pieceDark.copy(alpha = alpha), size.width * 0.16f, center(0)) }
                square(1, Palette.darkSquare, null)
                drawFading(center(1), size.width / 2) { alpha -> drawCircle(Color.White.copy(alpha = alpha), size.width * 0.16f, center(1)) }
            }
        }
        LegendRow("Grey squares", "With Amnesia: squares your pieces can't reach. Whatever stands there isn't shown.") {
            Squares {
                square(0, Palette.lightSquare, null)
                square(1, Palette.forgotten, null)
            }
        }
        LegendRow("Timeline labels", "On the left edge: a violet outline where you still have to move, a red one where a king is in danger.") {
            Box(
                Modifier
                    .background(Palette.card, RoundedCornerShape(4.dp))
                    .border(2.dp, Palette.must, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("L+1", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LegendRow(name: String, text: String, sample: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(64.dp), contentAlignment = Alignment.Center) { sample() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.labelLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
        }
    }
}

/** A tiny 4×4 board in [frame], raised on a card with a [ring] (and [checks] in it) if it has one, or [faded]. */
@Composable
private fun MiniBoard(frame: Color, ring: Color? = null, ringWidth: Float = 0f, checks: Color? = null, faded: Boolean = false) {
    Canvas(Modifier.size(52.dp)) {
        val unit = size.width / 52f
        var boardInset = 10f * unit
        if (ring != null) {
            val radius = CornerRadius(2f * unit)
            drawRoundRect(Palette.slab, Offset(3f * unit, 4f * unit), Size(size.width - 4f * unit, size.height - 4f * unit), radius)
            drawRoundRect(Palette.card, Offset.Zero, Size(size.width - 4f * unit, size.height - 4f * unit), radius)
            val ringAt = Offset(2.5f * unit, 2.5f * unit)
            val ringSize = Size(size.width - 9f * unit, size.height - 9f * unit)
            drawRect(ring, ringAt, ringSize, style = Stroke(ringWidth * unit))
            if (checks != null) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(4f * unit, 4f * unit))
                drawRect(checks, ringAt, ringSize, style = Stroke(ringWidth / 2 * unit, pathEffect = dash))
            }
            boardInset = 9f * unit
        }
        val side = size.width - 4f * unit - 2 * boardInset
        val topLeft = Offset(boardInset, boardInset)
        if (ring == null) drawRect(Palette.slab, topLeft + Offset(2f * unit, 3f * unit), Size(side, side))
        drawRect(frame, topLeft, Size(side, side))
        val inner = side - 6f * unit
        val square = inner / 4
        for (x in 0 until 4) for (y in 0 until 4) {
            drawRect(
                if ((x + y) % 2 == 0) Palette.lightSquare else Palette.darkSquare,
                topLeft + Offset(3f * unit + x * square, 3f * unit + y * square),
                Size(square, square),
            )
        }
        if (faded) drawRect(Palette.floor.copy(alpha = 0.6f), topLeft, Size(side, side))
    }
}

/** Two squares side by side, for square highlights. */
private class SquaresScope(private val scope: DrawScope) : DrawScope by scope {
    private val square get() = size.width / 2

    fun center(index: Int) = Offset(square * (index + 0.5f), square / 2)

    /** Square [index] in its board [colour], with a [highlight] over it. */
    fun square(index: Int, colour: Color, highlight: Color?) {
        drawRect(colour, Offset(square * index, 0f), Size(square, square))
        highlight?.let { drawRect(it, Offset(square * index, 0f), Size(square, square)) }
    }

    /** An arrow from the first square to the second, with a light outline as on the boards. */
    fun arrow(colour: Color) {
        val head = center(1) + Offset(square * 0.12f, 0f)
        val strokes = listOf(
            center(0) to head,
            head to head - Offset(square * 0.28f, square * 0.22f),
            head to head - Offset(square * 0.28f, -square * 0.22f),
        )
        for ((width, paint) in listOf(square * 0.26f to Color.White.copy(alpha = 0.9f), square * 0.13f to colour)) {
            for ((from, to) in strokes) drawLine(paint, from, to, strokeWidth = width, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun Squares(draw: SquaresScope.() -> Unit) {
    Canvas(Modifier.size(width = 56.dp, height = 28.dp)) { SquaresScope(this).draw() }
}
