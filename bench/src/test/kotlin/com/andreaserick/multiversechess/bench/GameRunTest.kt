package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.PuzzleSetup
import com.andreaserick.multiversechess.engine.Puzzles
import com.andreaserick.multiversechess.engine.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class GameRunTest {
    /** Plays the first legal turn found, reading the position from the game's own record; fails at question [dropAt]. */
    private class Walker(var record: GameRecord, private val dropAt: Int = -1) : Model {
        var asked = 0
        override fun ask(system: String, messages: List<Message>): Reply {
            if (++asked == dropAt) throw ModelUnavailable("dropped")
            return reply(anyTurn(GameRun.replay(record)))
        }

        fun play(turns: Int = 4): GameRecord = GameRun.play(this, record, maxTurns = turns) { record = it }
    }

    private fun new(side: Side, seed: Long = 3) = GameRecord(side, seed, emptyList(), emptyList(), null)

    @Test
    fun `the same seed and answers give the same game`() {
        for (side in Side.entries) {
            val first = Walker(new(side)).play()
            assertEquals(first.turns, Walker(new(side)).play().turns)
            assertEquals(GameResult.UNFINISHED, first.result)
            assertEquals(4, first.exchanges.size)
        }
    }

    @Test
    fun `a dropped connection leaves a game that goes on as if nothing happened`() {
        val whole = Walker(new(Side.WHITE)).play()
        val dropped = Walker(new(Side.WHITE), dropAt = 3)
        assertFailsWith<ModelUnavailable> { dropped.play() }
        assertNull(dropped.record.result)
        assertEquals(whole.turns.take(4), dropped.record.turns)
        val resumed = Walker(dropped.record).play()
        assertEquals(whole.turns, resumed.turns)
        assertEquals(whole.exchanges.size, resumed.exchanges.size)
        assertEquals(whole.result, resumed.result)
    }

    @Test
    fun `a finished game isn't played again`() {
        val done = Walker(new(Side.WHITE)).play(1)
        val again = Walker(done)
        assertEquals(done.turns, again.play(1).turns)
        assertEquals(0, again.asked)
    }

    @Test
    fun `two turns that can't be played lose the game, and so do cut off and refused answers`() {
        assertEquals(GameResult.LOSS_ILLEGAL, GameRun.play(Scripted("TURN: e2e5", "hm"), new(Side.WHITE)) {}.result)
        assertEquals(GameResult.LOSS_CUT_OFF, GameRun.play(Scripted(reply("", Stop.CUT_OFF)), new(Side.WHITE)) {}.result)
        assertEquals(GameResult.LOSS_REFUSED, GameRun.play(Scripted(reply("", Stop.REFUSED)), new(Side.WHITE)) {}.result)
    }

    @Test
    fun `checkmate decides the game for either side`() {
        val mated = Puzzles.all.first().solved().submit()
        assertEquals(GameResult.WIN, GameRun.ending(mated, Side.WHITE))
        assertEquals(GameResult.LOSS, GameRun.ending(mated, Side.BLACK))
        assertNull(GameRun.ending(Puzzles.all.first().start(), Side.WHITE))
    }

    @Test
    fun `a stalemate is a draw`() {
        // Black's king has nowhere to go and isn't attacked, and it has no past to flee to.
        val state = PuzzleSetup().apply {
            board("k.......", "........", ".K......", "........", "........", "........", "........", "..Q.....")
            turns("c1c7")
        }.state
        assertEquals(GameResult.DRAW, GameRun.ending(state, Side.WHITE))
    }

    @Test
    fun `turns are written so that they can be read again`() {
        val turn = played(twoTimelines(), "L+1 a7a6")
        assertEquals("L+1 a7a6", TurnText.write(turn.turnMoves))
        val travel = PuzzleSetup().apply {
            position(GameState.initial())
            turns("g1f3", "g8f6")
        }.state.let { played(it, "L0 T2 f3 > L0 T1 f5") }
        assertEquals("L0 T2 f3 > L0 T1 f5", TurnText.write(travel.turnMoves))
    }
}
