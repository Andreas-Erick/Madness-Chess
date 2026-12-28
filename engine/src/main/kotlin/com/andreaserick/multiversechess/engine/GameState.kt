package com.andreaserick.multiversechess.engine

/**
 * One timeline: a run of consecutive boards starting at half-move [start].
 * [parent] is the timeline it branched from (null for the original timeline).
 */
class Timeline(val index: Int, val start: Int, val boards: List<Board>, val parent: Int? = null) {
    init {
        require(boards.isNotEmpty())
    }

    val end: Int get() = start + boards.size - 1
    val last: Board get() = boards.last()

    fun boardAt(t: Int): Board? = if (t in start..end) boards[t - start] else null

    fun appended(board: Board): Timeline = Timeline(index, start, boards + board, parent)
}

/**
 * The whole multiverse plus whose turn it is and the moves already made this turn.
 *
 * Rules implemented (see README for the full write-up):
 * - A move lands on any existing board where the mover is to move. Landing on the last board of
 *   another timeline advances that timeline; landing on an earlier board creates a new timeline.
 * - White's new timelines get indices +1, +2, ... and Black's -1, -2, ...
 * - A timeline is active if its creator has made at most one more timeline than the opponent.
 * - The present is the earliest end among active timelines. On their turn a player must move on
 *   every board at the present, may move on other boards they can play, and may submit once the
 *   present has passed to the opponent and none of their kings can be captured.
 * - With a [timelineLimit], each player may create at most that many timelines; once a player has,
 *   their moves that would branch a new one are not allowed (and so don't threaten anything).
 */
class GameState(
    val timelines: Map<Int, Timeline>,
    val sideToMove: Side,
    val turnMoves: List<Move> = emptyList(),
    val timelineLimit: Int? = null,
    /** The optional rules the game is played with. */
    val modes: Set<Mode> = emptySet(),
    /** What this turn's moves measure, still open until it's submitted; the boards here show the halves as they were. */
    internal val measurements: List<Measurement> = emptyList(),
) {
    /** Whether pieces can split in two (the Quantum rule, see [settle]). */
    val quantum: Boolean get() = Mode.QUANTUM in modes

    /** Whether boards lose squares as turns go by (see [Crumbling]). Kept, as every step of every move asks. */
    internal val crumbling: Boolean = Mode.CRUMBLING in modes

    /** Whether pieces left hanging change sides (see [waverers]). */
    internal val treachery: Boolean = Mode.TREACHERY in modes

    val timelineIndices: List<Int> by lazy { timelines.keys.sorted() }

    /** Number of timelines White has created (they are numbered 1..n). */
    val whiteTimelines: Int by lazy { timelines.keys.count { it > 0 } }

    /** Number of timelines Black has created (they are numbered -1..-n). */
    val blackTimelines: Int by lazy { timelines.keys.count { it < 0 } }

    fun isActive(l: Int): Boolean = when {
        l == 0 -> true
        l > 0 -> l <= blackTimelines + 1
        else -> -l <= whiteTimelines + 1
    }

    /** Half-move index of the present. */
    val present: Int by lazy { timelines.values.filter { isActive(it.index) }.minOf { it.end } }

    /** Timelines whose present board the side to move still has to play. */
    val mandatoryTimelines: List<Int> by lazy {
        if (Side.toMoveAt(present) != sideToMove) {
            emptyList()
        } else {
            timelineIndices.filter { isActive(it) && timelines.getValue(it).end == present }
        }
    }

    val canSubmit: Boolean get() = turnMoves.isNotEmpty() && Side.toMoveAt(present) != sideToMove

    fun boardAt(l: Int, t: Int): Board? = timelines[l]?.boardAt(t)

    fun pieceAt(pos: Pos): Piece? = boardAt(pos.l, pos.t)?.get(pos.x, pos.y)

    /** Whether [side] may move on board ([l], [t]): it must be the last board of its timeline. */
    fun isPlayable(l: Int, t: Int, side: Side = sideToMove): Boolean {
        val timeline = timelines[l] ?: return false
        return timeline.end == t && Side.toMoveAt(t) == side
    }

    fun playableTimelines(side: Side = sideToMove): List<Timeline> =
        timelineIndices.map { timelines.getValue(it) }.filter { Side.toMoveAt(it.end) == side }

    /** Legal moves for the piece at [from], or empty if it can't move this turn. */
    fun legalMovesFrom(from: Pos): List<Move> {
        val piece = pieceAt(from) ?: return emptyList()
        if (piece.side != sideToMove || !isPlayable(from.l, from.t)) return emptyList()
        return generateMoves(from, capturesOnly = false)
    }

    /**
     * With the Quantum rule, the empty squares of its own board the piece at [from] can split
     * onto, any two of them ([splitMove]); empty if it can't split.
     */
    fun splitsFrom(from: Pos): List<Square> {
        if (!quantum) return emptyList()
        val piece = pieceAt(from) ?: return emptyList()
        if (piece.isHalf || !piece.type.canSplit) return emptyList()
        return legalMovesFrom(from).filter { it.isSpatial && pieceAt(it.to) == null }.map { it.to.square }.takeIf { it.size >= 2 }.orEmpty()
    }

    /** The move that splits the piece at [from] onto [a] and [b], the same whichever comes first, or null if it can't. */
    fun splitMove(from: Pos, a: Square, b: Square): Move? {
        val squares = splitsFrom(from)
        if (a == b || a !in squares || b !in squares) return null
        val (first, second) = if (Quantum.isFirst(a, b)) a to b else b to a
        return Move(from, from.copy(x = first.x, y = first.y), split = second)
    }

    /** The legal move from [from] to [to], splitting onto [split] too if that's given; null if there's none. */
    fun moveTo(from: Pos, to: Pos, split: Square? = null): Move? = when {
        split == null -> legalMovesFrom(from).firstOrNull { it.to == to }
        to.boardId != from.boardId -> null
        else -> splitMove(from, to.square, split)
    }

    /** Every move the side to move can make right now, except splitting a piece ([splitsFrom]). */
    fun allMoves(): List<Move> = buildList {
        for (timeline in playableTimelines()) {
            timeline.last.forEachPiece { x, y, piece ->
                if (piece.side == sideToMove) {
                    addAll(generateMoves(Pos(timeline.index, timeline.end, x, y), capturesOnly = false))
                }
            }
        }
    }

    fun apply(move: Move): GameState {
        val source = timelines.getValue(move.from.l)
        require(source.end == move.from.t && Side.toMoveAt(move.from.t) == sideToMove) { "Board is not playable: $move" }
        val board = source.last
        val piece = requireNotNull(board[move.from.square]) { "No piece at ${move.from}" }
        // The mover as it lands with nothing taken, and if its capture happens.
        val arrived = piece.copy(
            type = typeAfter(piece, taken = null, move.promotion, crosses = !move.isSpatial),
            moved = true,
            fading = false,
            pair = if (move.split != null) Quantum.freePair(board) else piece.pair,
        )
        val changed = arrived.copy(
            type = typeAfter(piece, capturedBy(move), move.promotion, crosses = !move.isSpatial, onLastRank = landsOnLastRank(move)),
        )
        val updated = timelines.toMutableMap()
        val left = BoardId(move.from.l, move.from.t + 1)
        // The board the move lands on.
        val landed = if (move.isSpatial) board else timelines.getValue(move.to.l).boardAt(move.to.t)!!
        val measured: Measurement?

        if (move.isSpatial) {
            measured = if (quantum) Quantum.measure(move, board, board, left, left, arrived, changed) else null
            val landing = if (measured == null) changed else arrived
            val changes = mutableListOf<Pair<Square, Piece?>>(move.from.square to null, move.to.square to landing)
            move.enPassantCapture?.let { changes += it to null }
            move.split?.let { changes += it to landing }
            move.castleRook?.let { (rookFrom, rookTo) ->
                changes += rookFrom to null
                changes += rookTo to board[rookFrom]!!.copy(moved = true, fading = false)
            }
            val enPassant = if (move.doubleStep) Square(move.from.x, (move.from.y + move.to.y) / 2) else null
            updated[source.index] = source.appended(finished(board, board.with(changes, enPassant), left.t))
        } else {
            val destination = timelines.getValue(move.to.l)
            val continues = move.to.l != move.from.l && destination.end == move.to.t
            val index = if (continues) destination.index else newTimelineIndex(piece.side)
            measured = if (quantum) Quantum.measure(move, board, landed, left, BoardId(index, move.to.t + 1), arrived, changed) else null
            val made = finished(landed, landed.with(listOf(move.to.square to if (measured == null) changed else arrived)), move.to.t + 1)
            updated[source.index] = source.appended(finished(board, board.with(listOf(move.from.square to null)), left.t))
            updated[index] = if (continues) destination.appended(made) else Timeline(index, move.to.t + 1, listOf(made), parent = destination.index)
        }
        return copy(timelines = updated, turnMoves = turnMoves + move, measurements = if (measured == null) measurements else measurements + measured.finished(this) { id -> if (id == left) board else landed })
    }

    /** Passes the turn. One that measures something needs [settle] instead, to say how that falls. */
    fun submit(): GameState {
        check(canSubmit) { "Turn is not complete" }
        check(measurements.isEmpty()) { "The turn has open measurements" }
        return passTurn(missed = emptySet())
    }

    /** The turn over, whose moves [missed] took nothing after all. */
    internal fun passTurn(missed: Set<Move>): GameState = withParadoxes(missed).copy(sideToMove = sideToMove.opponent, turnMoves = emptyList())

    /** Whether [side] has created as many timelines as the [timelineLimit] allows. */
    fun atTimelineLimit(side: Side): Boolean =
        timelineLimit != null && (if (side == Side.WHITE) whiteTimelines else blackTimelines) >= timelineLimit

    private fun newTimelineIndex(side: Side): Int =
        if (side == Side.WHITE) whiteTimelines + 1 else -(blackTimelines + 1)

    /** Moves by [attacker] (from boards [attacker] could play) that would capture a royal piece. */
    fun kingCaptures(attacker: Side, firstOnly: Boolean = false): List<Move> =
        if (measurements.isEmpty()) captures(attacker, firstOnly) { it.type.isRoyal } else kingCapturesWhateverFalls(attacker, firstOnly)

    /** Moves by [attacker] (from boards [attacker] could play) that would capture a piece matching [target]. */
    internal fun captures(attacker: Side, firstOnly: Boolean = false, target: (Piece) -> Boolean = { true }): List<Move> {
        val found = ArrayList<Move>()
        for (timeline in playableTimelines(attacker)) {
            var done = false
            timeline.last.forEachPiece { x, y, piece ->
                if (done || piece.side != attacker) return@forEachPiece
                for (move in generateMoves(Pos(timeline.index, timeline.end, x, y), capturesOnly = true)) {
                    val taken = pieceAt(move.to)
                    if (taken != null && taken.side != attacker && target(taken)) {
                        found += move
                        if (firstOnly) {
                            done = true
                            return@forEachPiece
                        }
                    }
                }
            }
            if (done) return found
        }
        return found
    }

    /** The piece [move] would take, if any. */
    fun capturedBy(move: Move): Piece? =
        pieceAt(move.to) ?: move.enPassantCapture?.let { boardAt(move.from.l, move.from.t)?.get(it) }

    /**
     * A copy with [piece] put on [pos], which must be on the latest board of its timeline: how a
     * piece freed from the [Inferno] returns.
     */
    fun withPiece(pos: Pos, piece: Piece): GameState {
        val timeline = timelines.getValue(pos.l)
        require(timeline.end == pos.t) { "Not a latest board: $pos" }
        val board = timeline.last.with(listOf(pos.square to piece), timeline.last.enPassant)
        val updated = Timeline(timeline.index, timeline.start, timeline.boards.dropLast(1) + board, timeline.parent)
        return copy(timelines = timelines + (pos.l to updated))
    }

    /** True if, were [side] to submit now, the opponent could capture one of [side]'s kings. */
    fun isInCheck(side: Side): Boolean = kingCaptures(side.opponent, firstOnly = true).isNotEmpty()

    /**
     * [isInCheck] for the side to move, for a position reached from [parent] by that side's moves,
     * where [parentInCheck] is the parent's: much quicker, as only the new boards need looking at.
     *
     * Moves never change a board, they only add boards, and only boards with the opponent to move
     * (a moved piece arrives on the next half-move). So a capture the parent didn't allow must
     * start on a new board, or travel through or onto one: a line of attack used to stop where a
     * board didn't exist. Pieces on new boards are looked at in full; elsewhere, only the
     * directions whose line crosses a new board.
     */
    internal fun isInCheckAfter(parent: GameState, parentInCheck: Boolean): Boolean {
        if (parentInCheck) return true
        val side = sideToMove
        if (measurements.isNotEmpty()) return isInCheck(side)
        val attacker = side.opponent
        val added = ArrayList<BoardId>()
        for ((l, timeline) in timelines) {
            val before = parent.timelines[l]
            if (before === timeline) continue
            val first = if (before == null) timeline.start else before.end + 1
            for (t in first..timeline.end) added += BoardId(l, t)
        }
        if (added.isEmpty()) return false
        for (timeline in playableTimelines(attacker)) {
            val here = BoardId(timeline.index, timeline.end)
            val lines = if (here in added) null else Lines.between(here, added)
            // Nothing on a board with no line to a new board can make a new capture, and a pawn
            // only captures a board or two away.
            if (lines != null && lines.isEmpty) continue
            var found = false
            timeline.last.forEachPiece { x, y, piece ->
                if (found || piece.side != attacker) return@forEachPiece
                if (lines != null && piece.type.isPawnLike && !lines.nearby) return@forEachPiece
                for (move in generateMoves(Pos(timeline.index, timeline.end, x, y), capturesOnly = true, through = lines)) {
                    val taken = pieceAt(move.to)
                    if (taken != null && taken.side == side && taken.type.isRoyal) {
                        found = true
                        return@forEachPiece
                    }
                }
            }
            if (found) return true
        }
        return false
    }

    /**
     * King captures the opponent threatens if the side to move left its remaining present boards
     * unplayed. This is what "check" means in this game, and what the UI shows in red.
     */
    fun threats(): List<Move> {
        if (mandatoryTimelines.isEmpty()) return kingCaptures(sideToMove.opponent)
        val passed = timelines.toMutableMap()
        for (l in mandatoryTimelines) {
            passed[l] = passed(timelines.getValue(l))
        }
        return copy(timelines = passed).kingCaptures(sideToMove.opponent)
    }

    /**
     * [threats] as they're shown on the boards there are. A threat is found as if the side to move
     * passed the boards it still has to play, so either end can be on one of those passed boards,
     * one half-move past its timeline's end, which doesn't exist. It would be a copy of the
     * timeline's latest board, so the threat is shown from or to the same square there.
     */
    fun shownThreats(): List<Move> = threats().map { threat ->
        fun Pos.onBoard(): Pos {
            val end = timelines.getValue(l).end
            return if (t > end) copy(t = end) else this
        }
        threat.copy(from = threat.from.onBoard(), to = threat.to.onBoard())
    }

    /** Decides whether the side to move is checkmated or stalemated. */
    fun evaluateOutcome(nodeBudget: Int = 4_000): Outcome =
        when (TurnSearch(nodeBudget).findLegalTurn(this)) {
            is TurnSearchResult.Found, TurnSearchResult.Inconclusive -> Outcome.Ongoing
            TurnSearchResult.NoLegalTurn ->
                if (threats().isNotEmpty()) Outcome.Checkmate(sideToMove.opponent) else Outcome.Stalemate
        }

    companion object {
        fun initial(variant: Variant = Variant.STANDARD, timelineLimit: Int? = null, modes: Set<Mode> = emptySet()): GameState =
            GameState(mapOf(0 to Timeline(0, 0, listOf(variant.board()))), Side.WHITE, timelineLimit = timelineLimit, modes = modes)
    }
}

/**
 * What [mover] is once it has moved, taking [taken] if that isn't null: with Possession, a capture
 * makes it what it took, even where it would promote or be swapped. With Looking Glass, a piece
 * that [crosses] to another board becomes its reflection. Royal pieces never change, and nothing
 * becomes royal. A pawn taken [onLastRank], where only The Crumbling leaves any, makes it a queen:
 * as a pawn it would have nowhere to go.
 */
internal fun GameState.typeAfter(mover: Piece, taken: Piece?, promotion: PieceType?, crosses: Boolean, onLastRank: Boolean = false): PieceType = when {
    Mode.POSSESSION in modes && taken != null && !mover.type.isRoyal && !taken.type.isRoyal ->
        if (taken.type.isPawnLike && onLastRank) PieceType.QUEEN else taken.type
    promotion != null -> promotion
    Mode.LOOKING_GLASS in modes && crosses -> mover.type.reflection
    else -> mover.type
}

/** Whether [move] ends on what is then the last rank for the pawns of the side that makes it. */
internal fun GameState.landsOnLastRank(move: Move): Boolean = move.to.y == lastRank(Side.toMoveAt(move.from.t), move.to.t + 1)

/** This position with the given parts changed and the game's rules kept. Every copy of a position is made here. */
internal fun GameState.copy(
    timelines: Map<Int, Timeline> = this.timelines,
    sideToMove: Side = this.sideToMove,
    turnMoves: List<Move> = this.turnMoves,
    measurements: List<Measurement> = this.measurements,
): GameState = GameState(timelines, sideToMove, turnMoves, timelineLimit, modes, measurements)
