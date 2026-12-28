package com.andreaserick.multiversechess.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What must hold in every game with the Quantum rule, checked over many random ones, and the corners those rarely reach. */
class QuantumLawsTest {
    private fun GameState.last(l: Int = 0) = timelines.getValue(l).last
    private fun GameState.boards() = timelines.mapValues { it.value.boards }
    private fun at(square: String, t: Int = 0, l: Int = 0) = Pos.of(l, t, square)
    private fun half(type: PieceType, side: Side, pair: Int = 1) = Piece(type, side, moved = true, pair = pair)

    /** One board, White to move, with [halves] added to [rows]. */
    private fun position(vararg rows: String, halves: Map<String, Piece> = emptyMap()): GameState {
        val board = Board.parse(*rows).with(halves.map { (square, piece) -> Square.parse(square) to piece })
        assertTrue(Quantum.isConsistent(board))
        return GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, timelineLimit = 0, modes = setOf(Mode.QUANTUM))
    }

    /** The rules the random games are played with: each with neither, one or both of the modes that change pieces. */
    private fun mixes(vararg modes: Mode) =
        listOf(emptySet(), setOf(Mode.POSSESSION), setOf(Mode.LOOKING_GLASS), setOf(Mode.POSSESSION, Mode.LOOKING_GLASS)).map { modes.toSet() + it }

    private fun changesPieces(modes: Set<Mode>) = Mode.POSSESSION in modes || Mode.LOOKING_GLASS in modes

    /** Checks what every result of [move], measured by [measured], takes and puts on the board of a game with [state]'s modes. */
    private fun assertTypes(state: GameState, move: Move, measured: Measurement, message: String) {
        val mover = assertNotNull(state.pieceAt(move.from))
        val taken = state.pieceAt(move.to)
        val unchanged = Piece(move.promotion ?: mover.type, mover.side, moved = true)
        val crossed = if (Mode.LOOKING_GLASS in state.modes && !move.isSpatial) {
            unchanged.copy(type = REFLECTIONS[mover.type] ?: unchanged.type)
        } else {
            unchanged
        }
        val changes = Mode.POSSESSION in state.modes && taken != null && !mover.type.isRoyal
        val at = state.reached(move)
        for (result in measured.results) {
            assertEquals(if (result.moverReal && result.targetReal) taken?.copy(pair = 0) else null, result.taken, message)
            val landed = result.boards.getValue(at)[move.to.square]
            if (!result.moverReal) {
                // Nothing arrives, and the twin was the piece all along.
                assertEquals(taken, landed, message)
                val twin = Quantum.twin(assertNotNull(state.boardAt(move.from.l, move.from.t)), move.from.square)
                assertEquals(unchanged, result.boards.getValue(BoardId(move.from.l, move.from.t + 1))[twin], message)
            } else {
                assertEquals(if (changes && result.targetReal) unchanged.copy(type = taken.type) else crossed, landed, message)
            }
        }
        assertEquals(crossed, assertNotNull(state.apply(move).boardAt(at.l, at.t))[move.to.square]?.copy(pair = 0), "$message, still open")
    }

    @Test
    fun `in every variant, check with open measurements is what trying every result finds`() {
        for (modes in mixes(Mode.QUANTUM)) {
            var checks = 0
            var measured = 0
            var changed = 0
            // Where pieces change, fewer moves are checks, and fewest where rooks become dragons, so it takes more games to see enough of them.
            for (variant in Variant.entries) for (game in 0 until if (Mode.LOOKING_GLASS in modes) 150 else if (Mode.POSSESSION in modes) 60 else 30) {
                val random = Random(variant.ordinal * 100 + game)
                var state = GameState.initial(variant, timelineLimit = 1 + game % 3, modes = modes)
                for (turn in 0 until 20) {
                    val inCheck = state.isInCheck(state.sideToMove)
                    for (move in state.allMoves().shuffled(random).take(60)) {
                        val child = state.apply(move)
                        if (child.measurements.isEmpty() || !child.canSubmit) continue
                        assertTypes(state, move, child.measurements.single(), "$modes, $variant game $game turn $turn: $move")
                        if (state.changesPiece(move)) changed++
                        val expected = child.submitOutcomes().flatMapTo(HashSet()) { it.state.kingCaptures(state.sideToMove.opponent).map { m -> m.from to m.to } }
                        assertEquals(expected, child.kingCaptures(state.sideToMove.opponent).mapTo(HashSet()) { it.from to it.to }, "$variant game $game turn $turn: $move")
                        assertEquals(expected.isNotEmpty(), child.isInCheckAfter(state, inCheck) || (inCheck && expected.isNotEmpty()), "$variant: $move")
                        measured++
                        if (expected.isNotEmpty()) checks++
                    }
                    state = quantumTurn(state, random)?.fold(state, GameState::apply)?.settle(random.nextLong())?.state ?: break
                }
            }
            assertTrue(measured > 500 && checks > 50, "$checks checks among $measured with $modes")
            assertTrue(if (changesPieces(modes)) changed > 100 else changed == 0, "$changed moves could change a piece with $modes")
        }
    }

    @Test
    fun `a legal turn is found exactly when trying every move and every split finds one`() {
        val random = Random(11)
        var saved = 0
        var lost = 0
        repeat(60_000) {
            // White's king near a corner with a piece or two, and Black's heavy pieces around.
            val squares = (0 until 64).shuffled(random).map { Square(it % 8, it / 8) }.toMutableList()
            fun next(type: PieceType, side: Side) = squares.removeAt(0) to Piece(type, side, moved = true)
            val king = Square(random.nextInt(2), 0)
            squares -= king
            val pieces = listOf(king to Piece(PieceType.KING, Side.WHITE, moved = true)) +
                List(1 + random.nextInt(2)) { next(listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT).random(random), Side.WHITE) } +
                List(4) { next(listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.ROOK, PieceType.BISHOP).random(random), Side.BLACK) } +
                next(PieceType.KING, Side.BLACK)
            val board = Board.parse(*Array(8) { "........" }).with(pieces)
            val start = GameState(mapOf(0 to Timeline(0, 0, listOf(board))), Side.WHITE, timelineLimit = 0, modes = setOf(Mode.QUANTUM))
            val whole = start.allMoves().any { !start.apply(it).isInCheck(Side.WHITE) }
            if (whole) return@repeat
            val split = start.everySplit().any { !start.apply(it).isInCheck(Side.WHITE) }
            val found = TurnSearch().findLegalTurn(start)
            assertEquals(split, found is TurnSearchResult.Found, "$board")
            if (split) saved++ else lost++
        }
        assertTrue(saved > 10 && lost > 100, "$saved saved by a split, $lost lost")
    }

    @Test
    fun `random games come out the same on both devices, and on one that joins late`() {
        for (modes in mixes(Mode.INFERNO, Mode.QUANTUM)) {
            var collapses = 0
            var freed = 0
            var travelled = 0
            var changed = 0
            for (game in 0 until 40) {
                val random = Random(game)
                val mode = GameMode(variant = Variant.entries[game % Variant.entries.size], timelineLimit = 2, modes = modes)
                // Their own seeds differ, and mustn't matter.
                var white = GameSession(mode.copy(onlineSide = Side.WHITE), seed = random.nextLong())
                var black = GameSession(mode.copy(onlineSide = Side.BLACK), seed = random.nextLong())
                val events = ArrayList<Triple<Side, String, Long>>()
                fun send(sender: Side, event: OnlineEvent) {
                    val text = OnlineEvent.encode(event)
                    val decoded = assertNotNull(OnlineEvent.decode(text))
                    assertEquals(event, decoded)
                    val roll = random.nextLong()
                    events += Triple(sender, text, roll)
                    white = assertNotNull(white.applyEvent(decoded, sender, roll), "game $game: white refuses $text")
                    black = assertNotNull(black.applyEvent(decoded, sender, roll), "game $game: black refuses $text")
                    assertSame(white, black, "game $game after $text")
                }
                for (turn in 0 until 14) {
                    val side = white.state.sideToMove
                    val soul = white.souls.indexOfFirst { it.side == side && !it.freed }
                    if (soul >= 0 && random.nextBoolean()) {
                        (if (side == Side.WHITE) white else black).free(soul)?.let { send(side, OnlineEvent.Free(soul, it.returned!!)); freed++ }
                    }
                    val mover = if (side == Side.WHITE) white else black
                    val moves = quantumTurn(mover.state, random) ?: break
                    val played = moves.fold(mover, GameSession::play)
                    changed += mover.state.changesIn(played.state)
                    send(side, OnlineEvent.Turn(moves.map { it.from to it.to }, Outcome.Ongoing, false, moves.withIndex().filter { it.value.split != null }.associate { it.index to it.value.split!! }))
                    assertEquals(played.state.measurements.sumOf { listOfNotNull(it.mover, it.target).size } == 0, white.collapses.isEmpty())
                    white.state.timelines.values.forEach { t -> t.boards.forEach { assertTrue(Quantum.isConsistent(it), "game $game") } }
                    collapses += white.collapses.size
                    travelled += white.collapses.count { it.shown.map { pos -> pos.l }.distinct().size > 1 }
                }
                var late = GameSession(mode.copy(onlineSide = Side.BLACK))
                for ((sender, text, roll) in events) late = assertNotNull(late.applyEvent(OnlineEvent.decode(text)!!, sender, roll))
                assertSame(white, late, "game $game joined late")
            }
            assertTrue(collapses > 50 && freed > 10 && travelled > 5, "$collapses collapses, $freed freed, $travelled travelled with $modes")
            assertTrue(if (changesPieces(modes)) changed > 20 else changed == 0, "$changed moves could change a piece with $modes")
        }
    }

    private fun assertSame(a: GameSession, b: GameSession, message: String) {
        assertEquals(a.state.boards(), b.state.boards(), message)
        assertEquals(a.state.sideToMove, b.state.sideToMove, message)
        assertEquals(a.state.quantum, b.state.quantum, message)
        assertEquals(a.souls, b.souls, message)
        assertEquals(a.collapses, b.collapses, message)
        assertEquals(a.log, b.log, message)
        assertEquals(a.lastTurn.map { Triple(it.from, it.to, it.split) }, b.lastTurn.map { Triple(it.from, it.to, it.split) }, message)
    }

    @Test
    fun `a game saved in the middle of any turn goes on as if it hadn't been`() {
        for (modes in mixes(Mode.INFERNO, Mode.QUANTUM)) {
            var collapses = 0
            for (game in 0 until 30) {
                val random = Random(1_000 + game)
                var session = GameSession(GameMode(variant = Variant.entries[game % Variant.entries.size], timelineLimit = 1, modes = modes), seed = random.nextLong())
                for (turn in 0 until 10) {
                    val moves = quantumTurn(session.state, random) ?: break
                    val played = moves.fold(session, GameSession::play)
                    val restored = assertNotNull(SavedGame.decode(SavedGame.encode(played)), "game $game turn $turn")
                    assertSame(played.copy(collapses = emptyList()), restored, "game $game turn $turn")
                    // Judging each turn is slow and beside the point here.
                    val (state, found) = played.state.settle(played.seed).let { it.state to it.collapses }
                    val again = restored.state.settle(restored.seed)
                    assertEquals(state.boards(), again.state.boards(), "game $game turn $turn")
                    assertEquals(found, again.collapses)
                    collapses += found.size
                    session = played.copy(state = state, previous = null, lastTurn = moves)
                }
            }
            assertTrue(collapses > 30, "$collapses collapses with $modes")
        }
    }

    @Test
    fun `each pair is its own coin toss, on every timeline and at every time`() {
        // What one seed gives must tell nothing about the next board, time or pair.
        fun sameAs(other: Tested) = (0L until 2_000L).count { Tested(BoardId(0, 1), 1, first = true).isReal(it) == other.isReal(it) }
        for (other in listOf(Tested(BoardId(1, 1), 1, true), Tested(BoardId(0, 3), 1, true), Tested(BoardId(0, 1), 2, true), Tested(BoardId(-1, 1), 1, true))) {
            assertTrue(sameAs(other) in 850..1_150, "$other agrees ${sameAs(other)} times in 2000")
        }
        assertEquals(0, sameAs(Tested(BoardId(0, 1), 1, first = false)))
    }

    @Test
    fun `what a seed gives never changes, since saved games and other versions count on it`() {
        val results = (0L until 32L).joinToString("") { seed -> if (Tested(BoardId(-1, 5), 2, first = true).isReal(seed * 0x123456789ABCDEFL)) "1" else "0" }
        assertEquals("00101010110101011101001010110010", results)
    }

    private val mate = arrayOf("......rk", "......pp", "........", "........", "........", "........", "........", "KB......")

    /** White's queen half on h3 mates on h7, defended by the bishop on b1, if it's the real one; its twin is on a3. */
    private fun coinTossMate() = position(*mate, halves = mapOf("h3" to half(PieceType.QUEEN, Side.WHITE), "a3" to half(PieceType.QUEEN, Side.WHITE)))

    @Test
    fun `the computer doesn't call a mate that hangs on a coin toss a mate`() {
        val start = coinTossMate()
        fun mates(state: GameState) = ComputerPlayer(Random(1), thinkMillis = 60_000, threads = 1).shortlist(state, 200)
            .first { it.moves.single().from == at("h3") && it.moves.single().to == at("h7") }.mates
        assertFalse(mates(start))
        // With the queen whole, the same move is a mate.
        val whole = position(*mate, halves = mapOf("h3" to Piece(PieceType.QUEEN, Side.WHITE, moved = true)))
        assertTrue(mates(whole))
    }

    @Test
    fun `the computer's turns send exactly what they really took to the Inferno`() {
        val rows = arrayOf("....k...", "........", "...r....", "........", "........", "........", "........", "....K...")
        // White's knight halves on e4 and b5, and the one on e4 takes the rook.
        val start = position(*rows, halves = mapOf("e4" to half(PieceType.KNIGHT, Side.WHITE), "b5" to half(PieceType.KNIGHT, Side.WHITE)))
        val takes = assertNotNull(start.moveTo(at("e4"), at("d6")))
        val seen = (0L until 20L).map { seed ->
            val mode = GameMode(timelineLimit = 0, modes = setOf(Mode.INFERNO, Mode.QUANTUM))
            val byComputer = GameSession(mode.copy(computerSide = Side.WHITE), state = start, seed = seed).applyComputerTurn(listOf(takes))
            val byPlayer = GameSession(mode, state = start, seed = seed).play(takes).submit()
            val found = byComputer.collapses.single().found
            assertEquals(if (found) listOf(Soul(PieceType.ROOK, Side.BLACK)) else emptyList(), byComputer.souls)
            assertEquals(byPlayer.souls, byComputer.souls)
            assertEquals(byPlayer.log, byComputer.log)
            found
        }.toSet()
        assertEquals(setOf(true, false), seen)
    }

    @Test
    fun `a pawn that promotes by taking a half promotes either way, and a king that takes one stays king`() {
        val rows = arrayOf("....k...", "..P.....", "........", "........", "........", "........", "........", "....K...")
        val start = position(*rows, halves = mapOf("b8" to half(PieceType.ROOK, Side.BLACK), "d2" to half(PieceType.ROOK, Side.BLACK)))
        val promoted = (0L until 20L).map { seed ->
            val after = start.apply(assertNotNull(start.moveTo(at("c7"), at("b8")))).settle(seed)
            assertEquals(Piece(PieceType.QUEEN, Side.WHITE, moved = true), after.state.last()[Square.parse("b8")])
            after.state.last()[Square.parse("d2")]
        }.toSet()
        assertEquals(setOf(null, Piece(PieceType.ROOK, Side.BLACK, moved = true)), promoted)

        val takes = start.apply(assertNotNull(start.moveTo(at("e1"), at("d2"))))
        // The rook might turn out to be on b8, but not where it takes the king.
        assertFalse(takes.isInCheck(Side.WHITE))
        for (seed in 0L until 20L) assertEquals(Piece(PieceType.KING, Side.WHITE, moved = true), takes.settle(seed).state.last()[Square.parse("d2")])
    }

    @Test
    fun `a piece back from the Inferno leaves the game quantum and its halves alone`() {
        val rows = arrayOf("....k...", "........", "........", "........", "........", "........", "........", "....K...")
        val start = position(*rows, halves = mapOf("e4" to half(PieceType.KNIGHT, Side.WHITE), "b5" to half(PieceType.KNIGHT, Side.WHITE)))
        val session = GameSession(GameMode(timelineLimit = 0, modes = setOf(Mode.INFERNO, Mode.QUANTUM)), state = start, souls = listOf(Soul(PieceType.ROOK, Side.WHITE)))
        val freed = assertNotNull(session.free(0))
        val pos = assertNotNull(freed.returned)
        assertEquals(2, freed.state.last().pieces().count { it.second.isHalf })
        assertTrue(freed.tap(pos).canSplit)
    }

    @Test
    fun `saves with halves that can't be are refused`() {
        val start = position(
            "....k...", "........", "........", "........", "........", "........", "........", "....K...",
            halves = mapOf("a3" to half(PieceType.KNIGHT, Side.WHITE), "c3" to half(PieceType.KNIGHT, Side.WHITE)),
        )
        val text = SavedGame.encode(GameSession(GameMode(modes = setOf(Mode.QUANTUM)), state = start, seed = 1))
        val pair = "N*~1.N*~1"
        assertTrue(pair in text)
        assertNotNull(SavedGame.decode(text))
        for (bad in listOf("N*~1.N*", "N*~1.N*~2", "N*~1.n*~1", "N*~1.B*~1", "N*~1N*~1N*~1", "K*~1.K*~1", "P*~1.P*~1", "N*~0.N*~0", "N*~.N*~", "N*~-1.N*~-1", "N*~99999999999.N*~99999999999")) {
            assertNull(SavedGame.decode(text.replace(pair, bad)), bad)
        }
        assertNull(SavedGame.decode(text.replace("seed 1", "seed x")))
    }

    @Test
    fun `a pawn or a brawn gives check however an open measurement falls`() {
        for (type in listOf(PieceType.PAWN, PieceType.BRAWN)) {
            // On d2 it attacks the king. White's knight halves are on b3, which can take it, and h5, which can take the rook on g7.
            val start = position(
                "....k...", "......r.", "........", "........", "........", "........", "........", "....K...",
                halves = mapOf("b3" to half(PieceType.KNIGHT, Side.WHITE), "h5" to half(PieceType.KNIGHT, Side.WHITE), "d2" to Piece(type, Side.BLACK, moved = true)),
            )
            for ((from, to) in listOf("h5" to "g7", "b3" to "d2")) {
                val taken = start.apply(assertNotNull(start.moveTo(at(from), at(to))))
                assertTrue(taken.measurements.isNotEmpty())
                assertTrue(taken.isInCheck(Side.WHITE), "$from-$to leaves the ${type.displayName} there, at least if the half wasn't real")
            }
            // The king can take it for sure.
            assertFalse(start.apply(assertNotNull(start.moveTo(at("e1"), at("d2")))).isInCheck(Side.WHITE))
        }
    }

    @Test
    fun `no turn is offered that could uncover the king when a half turns out not to be there`() {
        // White's bishop halves stand on e2, shielding the king from the rook, and b5. If b5 travels and is real, the shield is gone.
        val board = Board.parse("....r..k", "........", "........", "........", "........", "........", "........", "....K...")
            .with(listOf("e2", "b5").map { Square.parse(it) to half(PieceType.BISHOP, Side.WHITE) })
        val start = GameState(mapOf(0 to Timeline(0, 0, List(5) { board })), Side.WHITE, timelineLimit = 2, modes = setOf(Mode.QUANTUM))
        val travels = start.legalMovesFrom(at("b5", t = 4)).filter { !it.isSpatial }
        assertTrue(travels.isNotEmpty() && travels.all { start.apply(it).isInCheck(Side.WHITE) })
        var offered = 0
        TurnWalker(20_000, maxOptionalMoves = 0).walk(start) { turn ->
            offered++
            assertTrue(turn.submitOutcomes().all { it.state.kingCaptures(Side.BLACK).isEmpty() }, "${turn.turnMoves}")
            false
        }
        assertTrue(offered > 5, "$offered turns")
    }

    @Test
    fun `castling works as ever beside halves`() {
        val castles = GameState(
            mapOf(0 to Timeline(0, 0, listOf(Board.parse("....k...", "........", "........", "........", "........", "........", "........", "....K..R").with(listOf("a3", "c3").map { Square.parse(it) to half(PieceType.KNIGHT, Side.WHITE) })))),
            Side.WHITE, timelineLimit = 0, modes = setOf(Mode.QUANTUM),
        )
        val castled = castles.apply(assertNotNull(castles.moveTo(at("e1"), at("g1"))))
        assertTrue(castled.measurements.isEmpty())
        assertEquals(PieceType.ROOK, castled.submit().last()[Square.parse("f1")]?.type)
        assertEquals(2, castled.last().pieces().count { it.second.isHalf })
        // A rook that split and came back whole has moved, so the king can't castle with it.
        val moved = castles.apply(assertNotNull(castles.splitMove(at("h1"), Square.parse("h2"), Square.parse("h3"))))
        assertTrue(moved.last().pieces().filter { it.second.type == PieceType.ROOK }.all { it.second.moved && it.second.pair == 2 })
    }

    /**
     * Three things at once. On L0, White's king on a1 is attacked down the file, which only the
     * knight can block, on a3. On L+5, White's king has one square left, d2, which Black's rook on
     * d2 of L-1 attacks through d2 of L0. So the knight has to split onto a3 and d2, though nothing
     * shows d2 needs blocking until the king has moved there. The rooks on L+2 and L+3 only make
     * for so many turns that the quick search gives up.
     */
    private fun splitNeededLater(): GameState {
        fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
            pieces.map { Square.parse(it.drop(1)) to Piece(PieceType.entries.first { type -> type.letter == it[0].uppercaseChar() }, if (it[0].isUpperCase()) Side.WHITE else Side.BLACK, moved = true) },
        )
        val empty = board()
        val latest = mapOf(0 to board("Ka1", "Nb1", "ra8", "rb8"), 2 to board("Rc5", "Rg6"), 3 to board("Rc5", "Rg6"), 5 to board("Ke1", "rh1", "re8", "rf8"))
        val timelines = (-4..5).associateWith { l ->
            // Black's timelines, L+1 and L+4 have been played already: no king can step onto them.
            val boards = latest[l]?.let { listOf(empty, it) } ?: listOf(empty, empty, if (l == -1) board("rd2") else empty)
            if (l == 0) Timeline(0, 0, listOf(empty) + boards) else Timeline(l, 1, boards, parent = 0)
        }
        return GameState(timelines, Side.WHITE, timelineLimit = 5, modes = setOf(Mode.QUANTUM))
    }

    @Test
    fun `it isn't checkmate when a split only blocks an attack that another board's move opens`() {
        val start = splitNeededLater()
        assertEquals(listOf(0, 2, 3, 5), start.mandatoryTimelines)
        assertNull(FixedBoardsSearch(100_000, splits = true) { false }.find(start), "the search for players at the limit can't see it")
        val found = TurnSearch(GameSession.OUTCOME_BUDGET).findLegalTurn(start)
        assertTrue(found is TurnSearchResult.Found, "$found")
        val split = found.result.turnMoves.single { it.split != null }
        assertEquals(setOf(Square.parse("a3"), Square.parse("d2")), setOf(split.to.square, split.split))
        // Without the rule, it is mate.
        assertEquals(Outcome.Checkmate(Side.BLACK), GameState(start.timelines, Side.WHITE, timelineLimit = 5).evaluateOutcome(GameSession.OUTCOME_BUDGET))
    }
}
