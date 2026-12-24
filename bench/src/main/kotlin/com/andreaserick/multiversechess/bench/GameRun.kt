package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.ComputerPlayer
import com.andreaserick.multiversechess.engine.GameState
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.TurnSearchResult
import kotlin.random.Random

enum class GameResult { WIN, LOSS, DRAW, UNFINISHED, LOSS_ILLEGAL, LOSS_CUT_OFF, LOSS_REFUSED }

/**
 * A game as far as it has been played: the model's [side], the [seed] of the computer's choices, every
 * turn so far as [TurnText] writes them, and the [result] once it's over. The last [open] exchanges are
 * about a turn the model hasn't played yet.
 */
class GameRecord(
    val side: Side,
    val seed: Long,
    val turns: List<String>,
    val exchanges: List<Exchange>,
    val result: GameResult?,
    val open: Int = 0,
)

/** Plays a model against the computer. */
object GameRun {
    const val TIMELINE_LIMIT = 2
    const val MAX_TURNS = 40

    /** So long that only the positions looked at limit the computer, which then plays the same on any PC. */
    private const val NO_TIME_LIMIT_MILLIS = 86_400_000L

    /**
     * Plays [record] to its end, or until the model has played [maxTurns] turns, calling [save] after
     * every turn. A game that was interrupted goes on exactly as it would have.
     */
    fun play(model: Model, record: GameRecord, maxTurns: Int = MAX_TURNS, save: (GameRecord) -> Unit): GameRecord {
        var game = record
        var state = replay(record)
        fun update(next: GameRecord) {
            game = next
            save(next)
        }
        while (game.result == null) {
            val ending = ending(state, game.side)
            if (ending != null) {
                update(game.with(result = ending))
            } else if (state.sideToMove == game.side) {
                val played = game.turns.indices.count { sideAt(it) == game.side }
                if (played >= maxTurns) {
                    update(game.with(result = GameResult.UNFINISHED))
                    continue
                }
                val before = game.exchanges.dropLast(game.open)
                val (answer, exchanges) = Asking.turn(model, Rules.gameTask(game.side), state, game.exchanges.takeLast(game.open)) {
                    update(game.with(exchanges = before + it, open = it.size))
                }
                val asked = game.with(exchanges = before + exchanges, open = 0)
                when (answer) {
                    is Answer.Turn -> {
                        state = answer.state.submit()
                        update(asked.with(turns = game.turns + TurnText.write(answer.state.turnMoves)))
                    }
                    Answer.Illegal -> update(asked.with(result = GameResult.LOSS_ILLEGAL))
                    Answer.CutOff -> update(asked.with(result = GameResult.LOSS_CUT_OFF))
                    Answer.Refused -> update(asked.with(result = GameResult.LOSS_REFUSED))
                }
            } else {
                // A seed of its own for each turn, so a game can be picked up anywhere.
                val computer = ComputerPlayer(Random(game.seed * 1_000 + game.turns.size), thinkMillis = NO_TIME_LIMIT_MILLIS, threads = 1)
                val moves = computer.chooseTurn(state)
                if (moves == null) {
                    update(game.with(result = GameResult.UNFINISHED))
                } else {
                    state = moves.fold(state) { s, move -> s.apply(move) }.submit()
                    update(game.with(turns = game.turns + TurnText.write(moves)))
                }
            }
        }
        return game
    }

    /** The position [record]'s turns lead to. */
    fun replay(record: GameRecord): GameState =
        record.turns.fold(GameState.initial(timelineLimit = TIMELINE_LIMIT)) { state, turn ->
            when (val read = TurnReader.read(state, "TURN: $turn")) {
                is ReadTurn.Legal -> read.state.submit()
                is ReadTurn.Wrong -> throw IllegalArgumentException("The saved game can't be replayed: ${read.problem}")
            }
        }

    /** How [state] ends the game for [side], or null if the side to move can play on. */
    internal fun ending(state: GameState, side: Side): GameResult? = when (Judge.legalTurn(state)) {
        is TurnSearchResult.Found -> null
        // Nobody should lose a game over a position the engine can't work out.
        TurnSearchResult.Inconclusive -> GameResult.UNFINISHED
        TurnSearchResult.NoLegalTurn -> when {
            state.threats().isEmpty() -> GameResult.DRAW
            state.sideToMove == side -> GameResult.LOSS
            else -> GameResult.WIN
        }
    }

    private fun sideAt(ply: Int) = if (ply % 2 == 0) Side.WHITE else Side.BLACK

    private fun GameRecord.with(
        turns: List<String> = this.turns,
        exchanges: List<Exchange> = this.exchanges,
        result: GameResult? = this.result,
        open: Int = this.open,
    ) = GameRecord(side, seed, turns, exchanges, result, open)
}
