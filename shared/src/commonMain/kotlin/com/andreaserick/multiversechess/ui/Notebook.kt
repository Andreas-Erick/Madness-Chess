package com.andreaserick.multiversechess.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What a knight does in four dimensions, and it's true: two squares along one of them and one along another. */
private const val KNIGHT = "knight:  Δx² + Δy² + Δt² + Δl² = 5"

/** One step or none, back or ahead, along each of four dimensions, less standing still. */
private const val KING = "king:  3⁴ − 1 = 80 ways to step"

/** What a knight does again, the answer before the question. */
private const val ANSWER = "5.  But what was  Δx² + Δy² + Δt² + Δl² ?"

/** The same formulas for the whirlpool, which they run into without an end. */
private const val ENDLESS = "$KNIGHT    king:  3⁴ − 1 = 80    queen:  the same 80, for ever    and ever    and ever    and ever    and ever    and ever"

/**
 * The scientist's notes on the wallpaper, one page for each level of madness. The handwriting stays
 * careful; it's what it says that stops making sense, and from level 4 somebody else writes too.
 *
 * They're drawn under the title, whose middle is at [middle], in units of [unit], and only where
 * there's [room]: a note that doesn't fit is left out, so none is cut off or runs under the card.
 */
internal fun DrawScope.notes(level: Int, room: Rect, middle: Float, eye: Offset, unit: Float, measurer: TextMeasurer, alpha: Float) {
    if (alpha <= 0f || room.isEmpty) return
    val pen = Pen(this, room, unit, measurer, alpha)
    val top = room.top
    // The page is as wide as a phone, however wide the screen.
    val left = maxOf(room.left, middle - 206 * unit) + 16 * unit
    val right = minOf(room.right, middle + 206 * unit) - 16 * unit
    when (level) {
        1 -> pen.write(KNIGHT, middle, top + 62 * unit, 19f, Align.MIDDLE)
        2 -> {
            pen.write(KNIGHT, middle, top + 22 * unit, 18f, Align.MIDDLE)
            pen.write(KING, left, top + 54 * unit, 16f, Align.LEFT, lean = -2f)
            pen.write("queen:  the same 80, for ever", right, top + 82 * unit, 16f, Align.RIGHT, lean = 1.5f)
            pen.write("yesterday is two boards to the left", left, top + 116 * unit, 16f, Align.LEFT, lean = 2f)
            pen.write("I have checked this", right, top + 150 * unit, 19f, Align.RIGHT, lean = -3f, underlines = 2)
            pen.write("and I checked it yesterday", left, top + 188 * unit, 16f, Align.LEFT, lean = -2f)
            pen.write("before I wrote it", right, top + 216 * unit, 16f, Align.RIGHT, lean = 1f)
        }
        3 -> pen.wind(ENDLESS, eye, radius = 138 * unit, from = -PI.toFloat() * 0.92f, inwards = 11.5f * unit, size = 17f)
        4 -> if (room.height < 155 * unit) {
            // On a small phone there's no room for the whirlpool, only for the first word against him.
            pen.write(KNIGHT, middle, top + 20 * unit, 17f, Align.MIDDLE, strike = "= 5")
            pen.write("not any more", right, top + 52 * unit, 25f, Align.RIGHT, Hand.OTHER, lean = -3f)
        } else {
            pen.arch(KNIGHT, eye, radius = 118 * unit, size = 16f)
            pen.write("not any more", right, top + 138 * unit, 25f, Align.RIGHT, Hand.OTHER, lean = 8f)
            // A line and its answer: both or neither.
            if (room.height >= 236 * unit) {
                val line = top + 194 * unit
                pen.write("I work alone.", left, line, 17f, Align.LEFT, strike = "alone")
                pen.write("with me", left + 56 * unit, line + 28 * unit, 27f, Align.LEFT, Hand.OTHER, lean = -4f)
                pen.write("Who wrote that?", right, line, 17f, Align.RIGHT)
                pen.write("you did", right - 12 * unit, line + 28 * unit, 27f, Align.RIGHT, Hand.OTHER)
            }
        }
        5 -> {
            pen.breakOff(KNIGHT, left, top + 24 * unit, 18f, falls = "+ Δl² = 5")
            // Again lines and their answers. He doesn't finish his own any more.
            if (room.height >= 160 * unit) {
                pen.write("Suppose the ground holds. Then", left, top + 104 * unit, 17f, Align.LEFT, lean = 1f)
                pen.write("it doesn't", right - 8 * unit, top + 136 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -4f)
            }
            if (room.height >= 236 * unit) {
                pen.write("Below the last rank there is", left, top + 184 * unit, 17f, Align.LEFT, lean = 2.5f)
                pen.write("room for you", right - 8 * unit, top + 217 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -3f)
            }
        }
        6 -> {
            // He has the answers, and nobody has asked yet.
            pen.write("Tomorrow", right, top + 26 * unit, 16f, Align.RIGHT, underlines = 1)
            pen.write(ANSWER, left, top + 58 * unit, 16f, Align.LEFT, lean = -1f)
            if (room.height >= 160 * unit) {
                pen.write("Answer: yes, twice. Please stop asking.", left, top + 104 * unit, 16f, Align.LEFT, lean = 1f)
                pen.write("I haven't asked yet", right - 8 * unit, top + 136 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -4f)
            }
            if (room.height >= 236 * unit) {
                pen.write("I will remember writing this", left, top + 184 * unit, 17f, Align.LEFT, lean = 2f)
                pen.write("you didn't", right - 8 * unit, top + 217 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -3f)
            }
        }
        7 -> {
            // They have changed places: the other one keeps the notes, and he writes between the lines.
            pen.write(KNIGHT, middle, top + 24 * unit, 25f, Align.MIDDLE, Hand.OTHER)
            if (room.height >= 160 * unit) {
                pen.write("I work alone.", left, top + 100 * unit, 26f, Align.LEFT, Hand.OTHER, lean = 1f)
                pen.write("then who am I", right - 8 * unit, top + 134 * unit, 18f, Align.RIGHT, lean = -4f)
            }
            if (room.height >= 236 * unit) {
                pen.write("Who wrote that?", left, top + 180 * unit, 26f, Align.LEFT, Hand.OTHER, lean = 2f)
                pen.write("I did, before you", right - 8 * unit, top + 215 * unit, 18f, Align.RIGHT, lean = -3f)
            }
        }
        8 -> {
            // Somebody has been rubbed out, and what they wrote is going with them.
            pen.write(KNIGHT, middle, top + 22 * unit, 17f, Align.MIDDLE, erased = KNIGHT.removeSuffix("= 5"))
            if (room.height >= 160 * unit) {
                pen.write("He was never here", left, top + 100 * unit, 18f, Align.LEFT, lean = 1f, erased = "He")
                pen.write("who wasn't", right - 8 * unit, top + 134 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -4f)
            }
            if (room.height >= 236 * unit) {
                pen.write("Then whose notes are these?", left, top + 182 * unit, 17f, Align.LEFT, lean = 1f, erased = "whose notes")
                pen.write("nobody's", right - 8 * unit, top + 215 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -3f)
            }
        }
        else -> {
            // A new page. He writes as he did on the first, and doesn't know that there was one.
            pen.write("Page 1", left, top + 22 * unit, 17f, Align.LEFT, underlines = 1)
            if (room.height >= 160 * unit) pen.write("What was I working on?", left, top + 100 * unit, 18f, Align.LEFT)
            if (room.height >= 236 * unit) pen.write("it will come back", right - 8 * unit, top + 215 * unit, 27f, Align.RIGHT, Hand.OTHER, lean = -3f)
        }
    }
}

/** Whose writing it is: the scientist's, or that of whoever has been at the notes since. */
private enum class Hand(val family: FontFamily, val colour: () -> Color) {
    SCIENTIST(ScientistFamily, { Palette.note }),
    OTHER(OtherFamily, { Palette.otherNote }),
}

private enum class Align { LEFT, MIDDLE, RIGHT }

/** Writes in [room] only, with sizes in [unit]s: the notes belong to the picture, so they don't follow the system's text size. */
private class Pen(private val scope: DrawScope, private val room: Rect, private val unit: Float, private val measurer: TextMeasurer, private val alpha: Float) {
    private fun measure(text: String, size: Float, hand: Hand): TextLayoutResult = with(scope) {
        measurer.measure(text, TextStyle(fontFamily = hand.family, fontSize = size.toSp()), softWrap = false, maxLines = 1)
    }

    /** [text] with its middle at the height [y], and its left end, middle or right end at [x]. Of [erased] there's only a trace left. */
    fun write(text: String, x: Float, y: Float, size: Float, align: Align, hand: Hand = Hand.SCIENTIST, lean: Float = 0f, underlines: Int = 0, strike: String? = null, erased: String? = null) {
        val layout = measure(text, size * unit, hand)
        val width = layout.size.width
        val height = layout.size.height
        val start = when (align) {
            Align.LEFT -> x
            Align.MIDDLE -> x - width / 2f
            Align.RIGHT -> x - width
        }
        val pivot = Offset(start + width / 2f, y)
        // As far as its leaning ends and its underlines go.
        val rise = height / 2f + width / 2f * sin(abs(lean) * PI.toFloat() / 180) + underlines * 3 * unit
        if (!room.holds(Rect(start, y - rise, start + width, y + rise))) return
        val colour = hand.colour()
        with(scope) {
            rotate(lean, pivot) {
                val at = Offset(start, y - height / 2f)
                if (erased == null) {
                    drawText(layout, colour, at, alpha)
                } else {
                    val first = text.indexOf(erased)
                    val from = start + layout.getHorizontalPosition(first, usePrimaryDirection = true)
                    val to = start + layout.getHorizontalPosition(first + erased.length, usePrimaryDirection = true)
                    clipRect(from, at.y - height, to, at.y + 2 * height, ClipOp.Difference) { drawText(layout, colour, at, alpha) }
                    clipRect(from, at.y - height, to, at.y + 2 * height) { drawText(layout, colour, at, alpha * 0.28f) }
                }
                for (i in 0 until underlines) {
                    val under = y - height / 2f + layout.firstBaseline + (5 + 4 * i) * unit
                    drawLine(colour, Offset(start + 2 * i * unit, under), Offset(start + width - 3 * i * unit, under - unit), 1.4f * unit, StrokeCap.Round, alpha = alpha)
                }
                if (strike != null) {
                    val at = text.indexOf(strike)
                    val from = start + layout.getHorizontalPosition(at, usePrimaryDirection = true)
                    val to = start + layout.getHorizontalPosition(at + strike.length, usePrimaryDirection = true)
                    drawLine(Hand.OTHER.colour(), Offset(from, y + 2 * unit), Offset(to + 3 * unit, y - unit), 1.8f * unit, StrokeCap.Round, alpha = alpha)
                }
            }
        }
    }

    /** [text] from [x] on, as far as what [falls] off its end: that's on its way down, each letter further than the one before. */
    fun breakOff(text: String, x: Float, y: Float, size: Float, falls: String) {
        class Letter(val layout: TextLayoutResult, val at: Offset, val turn: Float)
        val stays = measure(text.removeSuffix(falls), size * unit, Hand.SCIENTIST)
        var along = x + stays.size.width
        val letters = falls.mapIndexed { i, character ->
            val layout = measure(character.toString(), size * unit, Hand.SCIENTIST)
            // Further apart as they turn, so they stay readable.
            along += layout.size.width + 2.5f * unit
            Letter(layout, Offset(along - layout.size.width / 2f, y + (2 + 0.62f * i * i) * unit), turn = i * (if (i % 3 == 1) -7f else 9f))
        }
        val whole = Rect(x, y - stays.size.height / 2f, x + stays.size.width, y + stays.size.height / 2f)
        if (!room.holds(whole) || letters.any { !room.holds(Rect(it.at, maxOf(it.layout.size.width, it.layout.size.height) / 2f)) }) return
        with(scope) {
            drawText(stays, Hand.SCIENTIST.colour(), whole.topLeft, alpha)
            for (letter in letters) rotate(letter.turn, letter.at) {
                drawText(letter.layout, Hand.SCIENTIST.colour(), letter.at - Offset(letter.layout.size.width / 2f, letter.layout.size.height / 2f), alpha)
            }
        }
    }

    /** [text] over the top of a circle. */
    fun arch(text: String, eye: Offset, radius: Float, size: Float) {
        val length = text.sumOf { measure(it.toString(), size * unit, Hand.SCIENTIST).size.width }
        wind(text, eye, radius, from = -(PI.toFloat() + length / radius) / 2, inwards = 0f, size)
    }

    /**
     * [text] round the whirlpool's [eye], clockwise [from] an angle at a [radius] that gets shorter
     * by [inwards] with each radian, and the letters smaller with it. Only whole words are written.
     */
    fun wind(text: String, eye: Offset, radius: Float, from: Float, inwards: Float, size: Float) {
        class Letter(val layout: TextLayoutResult, val at: Offset, val turn: Float)
        val word = mutableListOf<Letter>()
        fun finish() {
            val fits = word.all { room.holds(Rect(it.at, maxOf(it.layout.size.width, it.layout.size.height) / 2f)) }
            if (fits) for (letter in word) with(scope) {
                val half = Offset(letter.layout.size.width / 2f, letter.layout.size.height / 2f)
                rotate(letter.turn, letter.at) { drawText(letter.layout, Hand.SCIENTIST.colour(), letter.at - half, alpha) }
            }
            word.clear()
        }
        var angle = from
        for (character in text) {
            val r = radius - inwards * (angle - from)
            // In steps, so letters measured for one frame serve the next.
            val scaled = (size * unit * r / radius * 4).roundToInt() / 4f
            if (r < 0.2f * radius || scaled < 4f) break
            val layout = measure(character.toString(), scaled, Hand.SCIENTIST)
            val half = layout.size.width / 2f / r
            angle += half
            if (character == ' ') finish() else word += Letter(layout, eye + Offset(cos(angle), sin(angle)) * r, angle * 180 / PI.toFloat() + 90)
            angle += half
        }
        finish()
    }

    private fun Rect.holds(other: Rect) = other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom
}
