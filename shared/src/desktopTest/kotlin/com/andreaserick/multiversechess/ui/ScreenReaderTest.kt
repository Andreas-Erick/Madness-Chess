package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.andreaserick.multiversechess.engine.Board
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Timeline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

/** What a screen reader can do on the board. On Windows only, like the other tests that draw. */
@EnabledOnOs(OS.WINDOWS)
class ScreenReaderTest {
    private var session by mutableStateOf(rooks(1))
    private val taps = mutableListOf<Pos>()

    /** White has a king and [count] rooks that can all move, on two boards; Black has a king on each. */
    private fun rooks(count: Int): GameSession {
        // Every other square, so each rook has one beside it to go to.
        val free = (0 until 64).filter { (it / 8 + it % 8) % 2 == 1 && it / 8 in 1..6 }
        fun board(rooks: Int) = Board.parse(
            *List(8) { row ->
                String(CharArray(8) { column ->
                    when {
                        row == 0 && column == 0 -> 'k'
                        row == 7 && column == 7 -> 'K'
                        row * 8 + column in free.take(rooks) -> 'R'
                        else -> '.'
                    }
                })
            }.toTypedArray(),
        )
        val first = count.coerceAtMost(free.size)
        val timelines = listOf(first, count - first).mapIndexed { l, rooks -> l to Timeline(l, 0, listOf(board(rooks))) }.toMap()
        return GameSession(GameMode(), GameState(timelines, Side.WHITE))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun ImageComposeScene.actions(): List<CustomAccessibilityAction> {
        fun below(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::below)
        render()
        return semanticsOwners.flatMap { below(it.rootSemanticsNode) }.firstNotNullOf { it.config.getOrNull(SemanticsActions.CustomActions) }
    }

    private fun read(look: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(400, 400, Density(1f)) {
            MultiverseView(session, CameraState(), onTap = { taps += it }, modifier = Modifier.fillMaxSize())
        }
        try {
            scene.look()
        } finally {
            scene.close()
        }
    }

    private fun List<CustomAccessibilityAction>.more() = singleOrNull { it.label.startsWith("More actions") }

    /** Every action on the board, going on with "More actions" until the first ones are back. */
    private fun ImageComposeScene.everyAction(): List<CustomAccessibilityAction> {
        val first = actions()
        val all = mutableListOf<CustomAccessibilityAction>()
        var now = first
        do {
            assertTrue(now.size <= 31, "${now.size} actions at once, and Android takes 31")
            val more = now.more()
            all += now.filter { it != more }
            more?.action?.invoke()
            now = actions()
        } while (now.map { it.label } != first.map { it.label })
        return all
    }

    /** Android's app stops when a view has 32 or more, though the error says more than 32. */
    @Test
    fun `every piece can be picked, with no more than 31 actions at once`() {
        session = rooks(40)
        val pieces = session.state.timelines.values.flatMap { timeline ->
            timeline.last.pieces().map { (square, _) -> Pos(timeline.index, 0, square.x, square.y) }
        }.filter { session.state.pieceAt(it)!!.side == Side.WHITE }
        assertEquals(42, pieces.size)
        read {
            everyAction().forEach { it.action() }
            assertEquals(pieces.toSet(), taps.toSet())
            assertEquals(pieces.size, taps.size)
        }
    }

    @Test
    fun `every square can be moved to, with no more than 31 actions at once`() {
        val board = Board.parse("k.......", "........", "........", "...Q....", "........", "........", "........", ".......K")
        val timelines = (0..4).associateWith { Timeline(it, 0, List(5) { board }) }
        val queen = Pos.of(2, 4, "d5")
        session = GameSession(GameMode(), GameState(timelines, Side.WHITE)).tap(queen)
        val squares = session.targets.map { it.to } + queen
        assertTrue(squares.size > 62, "$squares")
        read {
            everyAction().forEach { it.action() }
            assertEquals(squares.toSet(), taps.toSet())
            assertEquals(squares.size, taps.size)
        }
    }

    @Test
    fun `31 actions need no more, and 32 do`() {
        // The two kings can move as well.
        session = rooks(29)
        read {
            assertEquals(31, actions().size)
            assertEquals(null, actions().more())
            session = rooks(30)
            assertEquals(31, actions().size)
            assertEquals("More actions, 2 of 2", actions().more()?.label)
        }
    }

    @Test
    fun `a new position starts with its first actions`() {
        session = rooks(39)
        var first = emptyList<String>()
        read { first = actions().map { it.label } }
        session = rooks(40)
        read {
            actions().more()!!.action()
            assertEquals("More actions, 1 of 2", actions().more()?.label)
            session = rooks(39)
            assertEquals(first, actions().map { it.label })
        }
    }
}
