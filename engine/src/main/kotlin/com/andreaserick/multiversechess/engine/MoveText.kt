package com.andreaserick.multiversechess.engine

/** What reading a written move gave. */
sealed interface ReadMove {
    /** The [move], and the [state] after it. */
    class Ok(val state: GameState, val move: Move) : ReadMove

    /** Why it can't be played. [problem] names no legal move; [detail] is the fuller message, which may. */
    class Wrong(val problem: String, val detail: String = problem) : ReadMove
}

/** Reads the moves that language models and puzzle designers write. */
object MoveText {
    // Moves as people write them, with or without the piece's letter, "x" for a capture, and check
    // or promotion marks: "e2e4", "Ra3-a8", "L+1 Nb1xc3+", "L0 T3 Nc3 > L0 T2 xc3". After "=" can
    // come any piece a capture can make with Possession, as in "Qd1xd7=P", or a crossing with Looking
    // Glass, as in "L0 T2 Na1 > L0 T1 a3=U"; without them, only Q, R, B or N.
    private const val LETTER = "[KQRBNPSUDWYC]?"
    private const val MARKS = """(?:=[QRBNPSUDWC]|[QRBN])?[+#!?]*"""
    /** A mark that only a game with Possession has a use for, and one that a game with Looking Glass has too. */
    private val POSSESSION_MARK = Regex("=[PSWC]")
    private val REFLECTION_MARK = Regex("=[UD]")
    private val SPATIAL = Regex("""^(?:L\s*([+-]?\d+)\s+)?(?:T\s*\d+\s+)?$LETTER([a-h][1-8])\s*[-x]?\s*$LETTER([a-h][1-8])$MARKS$""")
    /** Short notation, naming only where the piece goes: "e4", "Qxd5", "L+1 Nc3". */
    private val SHORT = Regex("""^(?:L\s*([+-]?\d+)\s+)?(?:T\s*\d+\s+)?([KQRBNPSUDWYC])?x?([a-h][1-8])$MARKS$""")
    private val BETWEEN = Regex(
        """^\(?L\s*([+-]?\d+)\s*,?\s*T\s*(\d+)\)?\s*$LETTER([a-h][1-8])\s*(?:>|->|→)\s*\(?L\s*([+-]?\d+)\s*,?\s*T\s*(\d+)\)?\s*x?$LETTER([a-h][1-8])$MARKS$""",
    )

    /**
     * A move in short notation: the one move, on a board the side to move can play, of a piece of
     * that kind (a pawn without a letter) to that square on its own board.
     */
    private fun short(state: GameState, text: String, match: MatchResult): ReadMove {
        val timelineText = match.groupValues[1]
        val timeline = if (timelineText.isEmpty()) null else timelineText.toIntOrNull()?.takeIf { it in -99..99 }
            ?: return ReadMove.Wrong("'$text': timeline L$timelineText is out of range.")
        val type = match.groupValues[2].ifEmpty { "P" }[0]
        val square = match.groupValues[3]
        val moves = state.timelines.values
            .filter { (timeline == null || it.index == timeline) && state.isPlayable(it.index, it.end) }
            .flatMap { line ->
                val target = Pos.of(line.index, line.end, square)
                buildList {
                    line.last.forEachPiece { x, y, piece ->
                        if (piece.side == state.sideToMove && piece.type.letter == type) {
                            addAll(state.legalMovesFrom(Pos(line.index, line.end, x, y)).filter { it.to == target })
                        }
                    }
                }
            }
        return when (moves.size) {
            1 -> ReadMove.Ok(state.apply(moves[0]), moves[0])
            0 -> ReadMove.Wrong("'$text': no ${state.sideToMove.displayName} piece of that kind can move to $square on a board it can play. Write the move from square to square, like \"e2e4\".")
            else -> ReadMove.Wrong(
                problem = "'$text' could be several moves; write it from square to square, like \"e2e4\".",
                detail = "'$text' could be several moves (${moves.joinToString { Notation.describe(state, it) }}); write it from square to square, like \"e2e4\".",
            )
        }
    }

    private fun notAMove(text: String) =
        ReadMove.Wrong("'$text' isn't a move in the expected format (\"e2e4\", \"L+1 e2e4\" or \"L0 T3 c3 > L0 T2 c3\").")

    /** Plays one move written as [text] in [state], or says what's wrong with it. */
    fun read(state: GameState, text: String): ReadMove {
        if (Mode.POSSESSION !in state.modes) {
            if (POSSESSION_MARK.containsMatchIn(text)) return notAMove(text)
            if (Mode.LOOKING_GLASS !in state.modes && REFLECTION_MARK.containsMatchIn(text)) return notAMove(text)
        }
        val mover = state.sideToMove
        val (from, to) = SPATIAL.find(text)?.let { m ->
            val l = m.groupValues[1].ifEmpty { "0" }.toIntOrNull()?.takeIf { it in -99..99 }
                ?: return ReadMove.Wrong("'$text': timeline L${m.groupValues[1]} is out of range.")
            val timeline = state.timelines[l] ?: return ReadMove.Wrong("'$text': there's no timeline L${Notation.timelineLabel(l)}.")
            Pos.of(l, timeline.end, m.groupValues[2].lowercase()) to Pos.of(l, timeline.end, m.groupValues[3].lowercase())
        } ?: BETWEEN.find(text)?.let { m ->
            fun board(lText: String, turnText: String): Pair<Int, Int>? {
                val l = lText.toIntOrNull()?.takeIf { it in -99..99 } ?: return null
                val turn = turnText.toIntOrNull()?.takeIf { it in 1..999 } ?: return null
                return l to (turn - 1) * 2 + if (mover == Side.BLACK) 1 else 0
            }
            val (fl, ft) = board(m.groupValues[1], m.groupValues[2])
                ?: return ReadMove.Wrong("'$text': board L${m.groupValues[1]} T${m.groupValues[2]} is out of range.")
            val (tl, tt) = board(m.groupValues[4], m.groupValues[5])
                ?: return ReadMove.Wrong("'$text': board L${m.groupValues[4]} T${m.groupValues[5]} is out of range.")
            Pos.of(fl, ft, m.groupValues[3].lowercase()) to Pos.of(tl, tt, m.groupValues[6].lowercase())
        } ?: return SHORT.find(text)?.let { short(state, text, it) }
            ?: notAMove(text)

        val where = "${Notation.boardLabel(from.l, from.t)} ${from.square}"
        val piece = state.pieceAt(from) ?: return ReadMove.Wrong("'$text': there's no piece on $where.")
        if (piece.side != mover) return ReadMove.Wrong("'$text': the piece on $where is ${piece.side.displayName}'s, but it's ${mover.displayName}'s turn.")
        if (!state.isPlayable(from.l, from.t)) return ReadMove.Wrong("'$text': ${mover.displayName} can't move on ${Notation.boardLabel(from.l, from.t)} now; only on the latest boards of timelines.")
        val legal = state.legalMovesFrom(from)
        val move = legal.firstOrNull { it.to == to }
            ?: return ReadMove.Wrong(
                problem = "'$text' isn't legal.",
                detail = "'$text' isn't legal. The ${piece.type.displayName.lowercase()} on $where can go to: " +
                    legal.take(12).joinToString { Notation.describe(state, it).substringAfter(") ") }.ifEmpty { "nowhere" } + ".",
            )
        return ReadMove.Ok(state.apply(move), move)
    }
}
