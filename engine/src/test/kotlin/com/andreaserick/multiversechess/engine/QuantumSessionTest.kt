package com.andreaserick.multiversechess.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuantumSessionTest {
    private val mode = GameMode(timelineLimit = 4, modes = setOf(Mode.QUANTUM))

    private fun GameSession.tap(square: String): GameSession = tap(Pos.of(0, state.timelines.getValue(0).end, square))
    private fun GameSession.move(from: String, to: String): GameSession {
        val next = tap(from).tap(to)
        assertEquals(state.turnMoves.size + 1, next.state.turnMoves.size, "$from-$to is legal")
        return next
    }

    /** White's knight splits onto a3 and c3; then Black's bishop, brought to b4, can take the half on c3 or a3. */
    private fun attackable(session: GameSession): GameSession =
        session.tap("b1").toggleSplit().tap("a3").tap("c3").submit()
            .move("e7", "e6").submit()
            .move("h2", "h3").submit()
            .move("f8", "b4").submit()
            .move("h3", "h4").submit()

    @Test
    fun `the player picks a piece, Split, and two squares`() {
        val selected = GameSession(mode).tap("b1")
        assertTrue(selected.canSplit)
        assertFalse(GameSession(mode).tap("e2").canSplit)
        val splitting = selected.toggleSplit()
        assertEquals(setOf("a3", "c3"), splitting.targets.map { it.to.square.toString() }.toSet())
        val first = splitting.tap("a3")
        assertEquals(Square.parse("a3"), first.splitting?.first)
        assertEquals(listOf("c3"), first.targets.map { it.to.square.toString() })
        // The first square again takes it back; Split again goes back to moving.
        assertNull(first.tap("a3").splitting?.first)
        assertNull(first.toggleSplit().splitting)
        val split = first.tap("c3")
        assertEquals(Square.parse("c3"), split.state.turnMoves.single().split)
        assertNull(split.splitting)
        assertEquals("White: (L0 T1) Nb1 splits to a3 and c3", split.log.single())
        assertTrue(split.undo().state.turnMoves.isEmpty())
        // Tapping elsewhere stops splitting and picks the piece tapped.
        val elsewhere = splitting.tap("g1")
        assertNull(elsewhere.splitting)
        assertEquals(Square.parse("g1"), elsewhere.selected?.square)
        assertNull(splitting.tap("b1").selected)
    }

    @Test
    fun `undoing a turn and playing it again gives the same result`() {
        for (seed in 0L until 20L) {
            val before = attackable(GameSession(mode, seed = seed))
            val once = before.move("b4", "c3").submit()
            val again = once.undo().undo().move("b4", "c3").submit()
            assertEquals(once.collapses, again.collapses)
            assertEquals(once.state.timelines.getValue(0).last, again.state.timelines.getValue(0).last)
            val other = once.undo().undo().move("b4", "a3").submit()
            assertEquals(!once.collapses.single().found, other.collapses.single().found)
        }
    }

    @Test
    fun `only a piece that was really there goes to the Inferno`() {
        val seen = HashSet<Boolean>()
        for (seed in 0L until 20L) {
            val played = attackable(GameSession(mode.copy(modes = mode.modes + Mode.INFERNO), seed = seed)).move("b4", "c3")
            assertEquals(emptyList(), played.souls, "nothing is known before the turn ends")
            val after = played.submit()
            val found = after.collapses.single().found
            seen += found
            assertEquals(if (found) listOf(Soul(PieceType.KNIGHT, Side.WHITE)) else emptyList(), after.souls)
            assertEquals(if (found) "Measured (L0 T3) Nc3: it was there" else "Measured (L0 T3) Nc3: not there, so it's on a3", after.log.last())
        }
        assertEquals(setOf(true, false), seen)
    }

    @Test
    fun `a saved game keeps its halves, its seed and the splits of the turn`() {
        val game = attackable(GameSession(mode, seed = -42)).move("b4", "c3")
        val restored = assertNotNull(SavedGame.decode(SavedGame.encode(game)))
        assertEquals(game.mode, restored.mode)
        assertEquals(game.seed, restored.seed)
        assertEquals(game.log, restored.log)
        assertEquals(game.submit().state.timelines.getValue(0).boards, restored.submit().state.timelines.getValue(0).boards)
        val splitting = GameSession(mode).tap("b1").toggleSplit().tap("a3").tap("c3")
        assertEquals(splitting.state.turnMoves, SavedGame.decode(SavedGame.encode(splitting))?.state?.turnMoves)
        assertEquals(splitting.submit().lastTurn, SavedGame.decode(SavedGame.encode(splitting.submit()))?.lastTurn)
        // A half on its own isn't a position the game can reach.
        val text = SavedGame.encode(game)
        assertTrue("N*~1" in text)
        assertNull(SavedGame.decode(text.replaceFirst("N*~1", "N*")))
        assertNull(SavedGame.decode(text.lines().filterNot { it.startsWith("seed") }.joinToString("\n")))
        // Nor are halves in a game without the rule, where nothing would measure them.
        val halves = SavedGame.encode(attackable(GameSession(mode)))
        assertNotNull(SavedGame.decode(halves))
        assertNull(SavedGame.decode(halves.lines().joinToString("\n") { if (it.startsWith("mode")) it.replace(" quantum", "") else it }))
        // Games without the rule are saved as they always were.
        assertFalse("quantum" in SavedGame.encode(GameSession(GameMode())) || "seed" in SavedGame.encode(GameSession(GameMode())))
    }

    /** Two devices playing through a relay that gives every event the number [roll] makes for its index. */
    private inner class Table(mode: GameMode, val roll: (Int) -> Long) {
        var white = GameSession(mode.copy(onlineSide = Side.WHITE))
        var black = GameSession(mode.copy(onlineSide = Side.BLACK))
        var events = 0

        fun send(sender: Side, event: OnlineEvent) {
            val received = assertNotNull(OnlineEvent.decode(OnlineEvent.encode(event)))
            assertEquals(event, received)
            val number = roll(events++)
            white = assertNotNull(white.applyEvent(received, sender, number), "white accepts $received")
            black = assertNotNull(black.applyEvent(received, sender, number), "black accepts $received")
            assertEquals(white.state.timelines.mapValues { it.value.boards }, black.state.timelines.mapValues { it.value.boards })
            assertEquals(white.souls, black.souls)
            assertEquals(white.log, black.log)
        }

        fun play(moves: (GameSession) -> GameSession) {
            val side = white.state.sideToMove
            val played = moves(if (side == Side.WHITE) white else black)
            send(side, assertNotNull(OnlineEvent.between(played, played.submit())))
        }
    }

    @Test
    fun `both devices find the same halves, as the relay rolls`() {
        val seen = HashSet<Boolean>()
        for (seed in 0L until 12L) {
            val table = Table(mode.copy(modes = mode.modes + Mode.INFERNO)) { seed * 1_000 + it }
            table.play { it.tap("b1").toggleSplit().tap("a3").tap("c3") }
            table.play { it.move("e7", "e6") }
            table.play { it.move("h2", "h3") }
            table.play { it.move("f8", "b4") }
            table.play { it.move("h3", "h4") }
            table.play { it.move("b4", "c3") }
            seen += table.white.collapses.single().found
            assertTrue(table.white.awaitsJudging && table.black.awaitsJudging)
            assertEquals(Outcome.Ongoing, table.white.judgeMeasured().outcome)
        }
        assertEquals(setOf(true, false), seen)
    }

    @Test
    fun `a turn that measures needs the relay's roll, and can't claim an ending`() {
        val black = attackable(GameSession(mode)).copy(mode = mode.copy(onlineSide = Side.WHITE), previous = null)
        val capture = OnlineEvent.Turn(listOf(Pos.of(0, 5, "b4") to Pos.of(0, 5, "c3")), Outcome.Ongoing, undecided = false)
        assertNotNull(black.applyEvent(capture, Side.BLACK, roll = 1))
        assertNull(black.applyEvent(capture, Side.BLACK))
        assertNull(black.applyEvent(capture.copy(outcome = Outcome.Checkmate(Side.BLACK)), Side.BLACK, roll = 1))
    }

    @Test
    fun `a split that isn't legal is refused`() {
        val session = GameSession(mode.copy(onlineSide = Side.BLACK))
        fun split(from: String, to: String, second: String) =
            OnlineEvent.Turn(listOf(Pos.of(0, 0, from) to Pos.of(0, 0, to)), Outcome.Ongoing, false, mapOf(0 to Square.parse(second)))
        assertNotNull(session.applyEvent(split("b1", "a3", "c3"), Side.WHITE, 1))
        assertNull(session.applyEvent(split("b1", "a3", "d2"), Side.WHITE, 1), "d2 is occupied")
        assertNull(session.applyEvent(split("b1", "a3", "a3"), Side.WHITE, 1))
        assertNull(session.applyEvent(split("e2", "e3", "e4"), Side.WHITE, 1), "pawns can't split")
        assertNull(GameSession(GameMode(onlineSide = Side.BLACK)).applyEvent(split("b1", "a3", "c3"), Side.WHITE, 1), "not without the rule")
        assertNull(OnlineEvent.decode("turn ongoing 0 0,0,1,0>0,0,0,2+z9"))
    }

    @Test
    fun `either player can say how a measured turn ended, and the other checks it`() {
        // White's queen half takes a pawn next to the king, defended by the bishop: when it's real, that's mate.
        val board = Board.parse(
            "......rk",
            "......pp",
            "........",
            "........",
            "........",
            "........",
            "........",
            "KB.....Q",
        )
        val half = Piece(PieceType.QUEEN, Side.WHITE, moved = true, pair = 1)
        val start = board.with(listOf(Square.parse("h1") to null, Square.parse("h3") to half, Square.parse("a3") to half))
        fun session(side: Side) = GameSession(
            mode.copy(onlineSide = side),
            state = GameState(mapOf(0 to Timeline(0, 0, listOf(start))), Side.WHITE, timelineLimit = 0, modes = setOf(Mode.QUANTUM)),
        )
        val turn = OnlineEvent.Turn(listOf(Pos.of(0, 0, "h3") to Pos.of(0, 0, "h7")), Outcome.Ongoing, false)
        val endings = (0L until 20L).map { roll ->
            val white = assertNotNull(session(Side.WHITE).applyEvent(turn, Side.WHITE, roll))
            val black = assertNotNull(session(Side.BLACK).applyEvent(turn, Side.WHITE, roll))
            val judged = white.judgeMeasured()
            assertEquals(if (white.collapses.single().found) Outcome.Checkmate(Side.WHITE) else Outcome.Ongoing, judged.outcome)
            assertEquals(judged.outcome, black.judgeMeasured().outcome)
            val end = OnlineEvent.End(Outcome.Checkmate(Side.WHITE))
            // The claim is allowed from either player, but only holds up if it's true.
            for (sender in Side.entries) assertEquals(judged.outcome == end.outcome, assertNotNull(black.applyEvent(end, sender)).confirmsOutcome())
            assertNull(black.applyEvent(OnlineEvent.End(Outcome.Checkmate(Side.BLACK)), Side.WHITE), "only the side to move can be mated")
            assertEquals(end.takeIf { judged.outcome != Outcome.Ongoing }, OnlineEvent.between(white, judged))
            judged.outcome
        }.toSet()
        assertEquals(setOf(Outcome.Ongoing, Outcome.Checkmate(Side.WHITE)), endings)
    }
}
