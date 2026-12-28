package com.andreaserick.multiversechess

import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.OnlineEvent
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.engine.WaitingSoul
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.io.TempDir

/**
 * Random online games with the Inferno, whose player leaves and comes back at any moment while the
 * friend plays on. Whatever happened in between, it must be the game of someone who never left.
 */
class OnlineRejoinTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()

    @AfterTest
    fun close() = games.close()

    /** How often what makes these games interesting came up, so a run that had none of it can't pass. */
    private val seen = sortedMapOf<String, Int>()

    private fun count(what: String) = seen.merge(what, 1, Int::plus)

    @Test
    fun `whoever leaves an online game and rejoins it finds the game, the trials and the pieces of one who stayed`() = runBlocking {
        withContext(Dispatchers.Main) {
            // All at once, as most of the time goes into waiting to connect again. They don't share anything.
            for (seed in 0 until GAMES) launch {
                val variant = Variant.entries[seed % Variant.entries.size]
                val modes = setOfNotNull(Mode.INFERNO, Mode.QUANTUM.takeIf { seed and 2 != 0 }, Mode.POSSESSION.takeIf { seed and 4 != 0 }, Mode.LOOKING_GLASS.takeIf { seed and 8 != 0 }, Mode.CRUMBLING.takeIf { seed and 1 != 0 }, Mode.TREACHERY.takeIf { seed % 3 == 0 }, Mode.PARADOX.takeIf { seed % 5 == 0 }, Mode.AMNESIA.takeIf { seed % 7 == 0 })
                InvitingRelay(modes, variant, rolls = Random(seed)).use { relay ->
                    Played(seed, relay, Ticket(CODE, if (seed % 2 == 0) "host" else "guest", Side.entries[seed % 2], variant, timelineLimit = 2, modes = modes)).play()
                }
            }
        }
        assertTrue(seen.getValue("trials") > 80 && seen.getValue("returned") > 50 && seen.getValue("dropped") > 10, "$seen")
        val needed = mapOf("left" to 50, "closed" to 80, "lost EVENT" to 15, "lost ECHO" to 15)
        assertTrue(needed.all { (what, times) -> (seen[what] ?: 0) > times }, "$seen")
    }

    /** One game, between a player on this device and a friend whose turns are made up here. */
    private inner class Played(private val seed: Int, private val relay: InvitingRelay, private val ticket: Ticket) {
        private val random = Random(seed)
        private val platform = FakePlatform(File(dir, "$seed").apply { mkdirs() }, relay.url)
            .also { it.values("online").edit { put("game", ticket.encode()) } }
        private var game = games.open(platform)

        /** The game as someone sees it who has been there for all of its events so far. */
        private var stayed = GameSession(ticket.mode)
        private var watched = 0

        /** The trials passed for each piece, by its place among the game's souls. */
        private val passed = HashMap<Int, Int>()
        private var step = "opening the game"

        suspend fun play() {
            game.continueOnline()
            caughtUp()
            for (turn in 0 until TURNS) {
                if (stayed.isRemoteTurn) friendsTurn(turn) else ownTurn(turn)
                if (stayed.outcome != Outcome.Ongoing) return
            }
        }

        private suspend fun friendsTurn(turn: Int) {
            if (random.nextInt(4) > 0) passTrials("turn $turn, the friend's")
            val away = random.nextInt(4)
            step = "turn $turn, the friend's, away $away"
            when (away) {
                0 -> leave()
                1 -> reopenApp()
                2 -> if (random.nextInt(3) == 0) relay.disconnect(CODE).also { count("dropped") }
            }
            friendPlays()
            if (game.online == null) rejoin()
            caughtUp()
        }

        private suspend fun ownTurn(turn: Int) {
            if (random.nextInt(3) == 0) {
                passTrials("turn $turn, the player's")
                caughtUp()
            }
            val moves = stayed.state.randomTurn(random) ?: return
            if (random.nextInt(4) == 0) {
                step = "turn $turn, the player's, leaving after ${moves.first()}"
                game.tapTurn(moves.take(1))
                if (random.nextBoolean()) leave() else reopenApp()
                rejoin()
                caughtUp()
                if (stayed.outcome != Outcome.Ongoing) return
            }
            val loss = if (random.nextInt(4) == 0) InvitingRelay.Loss.entries.random(random) else null
            step = "turn $turn, the player's, playing $moves, losing $loss"
            relay.toLose = loss
            game.tapTurn(moves)
            assertEquals(moves, game.session?.state?.turnMoves, at())
            game.submit()
            if (loss != null) {
                until { relay.toLose == null }
                count("lost $loss")
                // Without closing the app, it connects again by itself, and sends its turn again if it has to.
                if (random.nextInt(3) > 0) {
                    reopenApp()
                    rejoin()
                }
            } else {
                until { relay.events(CODE).size > watched }
            }
            caughtUp()
        }

        /** Solves trials for one of the player's pieces: as many as it needs, or fewer. */
        private suspend fun passTrials(whose: String) {
            val soul = game.hellSouls().filter { !it.free }.randomOrNull(random) ?: return
            val trials = 1 + random.nextInt(soul.soul.trials - soul.solved)
            step = "$whose, passing $trials trials for ${soul.soul} (${soul.index})"
            game.enterHell(soul.index)
            assertNull(game.hellClosed, at())
            repeat(trials) {
                val trial = assertNotNull(game.trial, at())
                for ((from, to) in assertNotNull(trial.mode.puzzle).solution) {
                    game.trialTap(from)
                    game.trialTap(to)
                }
                game.submitTrial()
                until { !game.trialChecking }
                assertTrue(game.trial?.outcome is Outcome.Checkmate, "${at()}: ${game.trial?.message}")
                passed.merge(soul.index, 1, Int::plus)
                count("trials")
                game.nextTrial()
            }
            game.leaveHell()
        }

        private suspend fun leave() {
            game.back()
            until { game.online == null }
            count("left")
        }

        private fun reopenApp() {
            game.closeApp()
            game = games.open(platform)
            count("closed")
        }

        /** Goes back to the game, unless it ended before the player left: then the app has forgotten it, and there's nothing to go back to. */
        private fun rejoin() {
            val fromMenu = random.nextBoolean()
            if (forgotten()) return
            if (fromMenu) game.continueOnline() else game.joinFriend(CODE)
        }

        /** Whether the game is over, by the relay's events, and the player has left it knowing that. */
        private fun forgotten(): Boolean {
            watch()
            return stayed.outcome != Outcome.Ongoing && game.online == null && game.resumableOnline == null
        }

        /** The friend plays a turn, after bringing back a piece of theirs if they've won one back. */
        private fun friendPlays() {
            watch()
            if (stayed.outcome != Outcome.Ongoing) return
            val friend = stayed.copy(mode = stayed.mode.copy(onlineSide = ticket.side.opponent))
            val soul = friend.souls.indices.filter(friend::canFree).randomOrNull(random)?.takeIf { random.nextInt(3) == 0 }
            soul?.let { friend.free(it)?.returned }?.let { send(OnlineEvent.Free(soul, it)) }
            watch()
            stayed.state.randomTurn(random)?.let { send(turnEvent(it)) }
        }

        private fun send(event: OnlineEvent) = relay.pass(CODE, ticket.side.opponent, event)

        /** Has the one who stayed play the events they haven't seen yet. */
        private fun watch() {
            for (event in relay.events(CODE).drop(watched)) {
                stayed = assertNotNull(stayed.after(event), "${at()}: event $watched, $event")
                watched++
                if (event.getString("event").startsWith("free") && !stayed.isRemoteTurn) count("returned")
            }
        }

        /** Whether a piece that has passed its trials can return now. */
        private fun pieceIsDue() = stayed.souls.withIndex().any { (i, soul) -> (passed[i] ?: 0) >= soul.trials && stayed.free(i) != null }

        /** Waits until the player's game is where it should be, and compares it with the one who stayed. */
        private suspend fun caughtUp() {
            if (forgotten()) return
            until {
                val before = watched
                watch()
                val here = game.session
                game.online?.connected == true && game.online?.sending == false && !game.thinking && here != null &&
                    here.log == stayed.log && here.outcome == stayed.outcome && here.state.turnMoves.isEmpty() && before == watched && !pieceIsDue()
            }
            val here = assertNotNull(game.session)
            assertEquals(stayed.mode, here.mode, at())
            assertEquals(stayed.state.sideToMove, here.state.sideToMove, at())
            assertEquals(stayed.state.timelines.mapValues { it.value.boards }, here.state.timelines.mapValues { it.value.boards }, at())
            assertEquals(stayed.souls, here.souls, at())
            assertEquals(stayed.returned, here.returned, at())
            assertEquals(stayed.lastTurn, here.lastTurn, at())
            assertEquals(stayed.collapses, here.collapses, at())
            assertNull(game.online?.problem, at())
            val waiting = stayed.souls.withIndex().filter { (_, soul) -> soul.side == ticket.side && !soul.freed }
            assertEquals(waiting.map { (i, soul) -> WaitingSoul(i, soul, passed[i] ?: 0) }, game.hellSouls(), "${at()}: trials")
        }

        private suspend fun until(condition: () -> Boolean) {
            withTimeoutOrNull(LONGEST_WAIT_MILLIS) { while (!condition()) delay(10) } ?: fail(
                "${at()}: still waiting, after event $watched of ${relay.events(CODE).size}, losing ${relay.toLose}, moves tried ${game.session?.state?.turnMoves?.size}, side ${game.session?.state?.sideToMove}. Online: ${game.online}, thinking: ${game.thinking}, trials passed: $passed.\n" +
                    "Here: ${game.session?.message}, ${game.session?.log}, ${game.session?.souls}\nThere: ${stayed.log}, ${stayed.souls}",
            )
        }

        private fun at() = "game $seed, ${ticket.modes}, ${ticket.variant}, ${ticket.side}, $step"
    }

    private companion object {
        const val CODE = "ABCDEFGHJK"
        const val GAMES = 24
        const val TURNS = 24

        /** Long enough for a slow machine playing all the games at once; a game that's stuck stays so. */
        const val LONGEST_WAIT_MILLIS = 90_000L
    }
}
