package com.andreaserick.multiversechess

import androidx.lifecycle.viewModelScope
import com.andreaserick.multiversechess.ai.AiException
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.InfernoProgress
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Puzzles
import com.andreaserick.multiversechess.engine.SavedGame
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.OnlineStatus
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.io.TempDir

/**
 * A player who presses anything the screen offers, often before the last thing has finished, while a
 * friend plays, invitations are opened and a language model takes its time. What they press comes
 * from a seed. Presses follow each other at once, so nothing gets in between, until the player waits
 * for the app to finish; that way a run is the same every time, but for the computer's turns, which
 * nothing after them depends on.
 */
class GameViewModelMonkeyTest {
    @TempDir
    lateinit var dir: File
    private val games = Games()
    private val escaped = CopyOnWriteArrayList<Throwable>()
    private val handler = Thread.getDefaultUncaughtExceptionHandler()

    @AfterTest
    fun close() {
        games.close()
        Thread.setDefaultUncaughtExceptionHandler(handler)
    }

    /** How often each thing was pressed, so a run that never got to some of them can't pass. */
    private val pressed = sortedMapOf<String, Int>()

    private fun count(what: String) = pressed.merge(what, 1, Int::plus)

    @Test
    fun `whatever is pressed, in any order, the app finishes what it does and keeps every game`() = runBlocking {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> escaped += e }
        withContext(Dispatchers.Main) {
            for (seed in 0 until RUNS) {
                // Spread over all the mixes, so each mode is on in some of the runs and off in others.
                val modes = Mode.entries.filterIndexedTo(mutableSetOf()) { i, _ -> seed * 13 shr i and 1 == 0 }
                InvitingRelay(modes, rolls = Random(seed)).use { Monkey(seed, it, modes).run() }
            }
        }
        val needed = listOf(
            "play a turn", "check for a legal turn", "tap anywhere", "play the computer", "play the AI", "solve the trial", "design a puzzle", "test the model",
            "the model answers", "accept the invitation", "accept the invitation, unheard", "open an invitation and go back", "open the link to the seat", "the friend plays", "reopen the app",
        )
        assertTrue(needed.all { (pressed[it] ?: 0) >= 10 }, "$pressed")
        assertTrue(pressed.getValue("(go online while a puzzle is made)") >= 3, "$pressed")
        assertTrue(listOf("computer", "AI").all { (pressed["(the $it plays its turn)"] ?: 0) >= 10 }, "$pressed")
    }

    private inner class Monkey(private val seed: Int, private val relay: InvitingRelay, private val modes: Set<Mode>) {
        private val random = Random(seed)
        private var model = FakeDeviceModel()
        private var platform = platform(emptyMap())
        private lateinit var game: GameViewModel

        /** The codes of the games this player has had a seat in: whoever forgets one can't have it back. */
        private val seated = mutableSetOf<String>()
        private var invited = 0

        /** What the last press to go back, to design a puzzle and to test the model set going. */
        private var leaving = emptySet<Job>()
        private var designing = emptySet<Job>()
        private var testing = emptySet<Job>()
        private var makingPuzzle = false
        private var searches = CountDownLatch(0)
        private val steps = mutableListOf<String>()

        /** The app's files stay in one folder, and [stored] is what else it had kept when it was last closed. */
        private fun platform(stored: Map<String, MutableMap<String, Any?>>) =
            FakePlatform(File(dir, "$seed").apply { mkdirs() }, relay.url, model).also {
                it.stored += stored
                model.chosenOn(it)
            }

        suspend fun run() {
            // They've been here before: there's a game with a friend, with a trial passed for each piece lost, and one like it on the device.
            val ticket = Ticket("23456789AB", "host", Side.WHITE, Variant.STANDARD, timelineLimit = 2, modes = modes)
            repeat(TURNS_BEFORE) {
                val now = played(ticket)
                now.state.randomTurn(random)?.let { relay.pass(ticket.code, now.state.sideToMove, turnEvent(it)) }
            }
            val before = played(ticket)
            platform.values("online").edit {
                put("game", ticket.encode())
                put("trials:${ticket.code}", before.souls.indices.joinToString("\n") { "$it 1" }.ifEmpty { null })
            }
            platform.values("progress").edit { put("solved_puzzles", Puzzles.all.map { it.id }.toSet()) }
            File(platform.filesDir, "game.txt").writeText(SavedGame.encode(before.copy(mode = before.mode.copy(onlineSide = null), seed = seed.toLong())))
            open()
            try {
                repeat(ACTIONS) {
                    press()
                    if (random.nextInt(5) < 2) settle(answered = random.nextBoolean())
                }
            } finally {
                searches.countDown()
            }
            settle(answered = true)
            // Or it would go on in the background of the runs after it.
            game.closeApp()
        }

        private suspend fun press() {
            // While a puzzle is made, a player has time to look around.
            val offered = if (random.nextInt(if (makingPuzzle) 2 else 4) == 0) offeredOutside() else offered()
            val (name, action) = offered[random.nextInt(offered.size)]
            steps += name
            count(name)
            holdSearches()
            action()
            checkNow()
        }

        /** What the screen this player is on offers. */
        private fun offered(): List<Pair<String, suspend () -> Unit>> = buildList {
            fun offer(name: String, times: Int = 1, action: suspend () -> Unit) = repeat(times) { add(name to action) }
            val session = game.session
            when {
                game.showingAiSettings -> {
                    offer("back", 2) { back() }
                    offer("test the model", 6) { testing = started { game.ai.test(game.ai.settings) } }
                    if (game.ai.testing) offer("test another message", 6) {
                        testing = started { game.ai.test(game.ai.settings) }
                        answer()
                    }
                    offer("change the settings") {
                        game.ai.clearTest()
                        game.ai.save(game.ai.settings)
                    }
                }
                game.connecting != null -> {
                    offer("back") { back() }
                    if (game.connecting?.error != null) {
                        offer("try again") { game.retryConnecting() }
                        offer("open the invitation again") { game.joinFriend(invitation()) }
                    }
                }
                game.invitation != null -> {
                    offer("back") { back() }
                    offer("accept the invitation", 3) { game.acceptInvitation("Bo") }
                    offer("accept the invitation, unheard", 2) {
                        relay.answersToLose = 100
                        game.acceptInvitation("Bo")
                    }
                }
                session != null && game.inHell -> offerInferno(::offer)
                session != null -> offerGame(session, ::offer)
                game.showingPuzzles -> {
                    offer("back") { back() }
                    offer("AI settings") { game.openAiSettings() }
                    offer("open a puzzle") { game.startPuzzle(Puzzles.all.random(random)) }
                    if (!game.generating) offer("generate a puzzle") { game.generatePuzzle() }
                    if (game.designing == null) offer("design a puzzle", 10) { designing = started { game.designPuzzle(null) } }
                    if (game.designing != null) {
                        offer("cancel the design") { game.cancelDesign() }
                        offer("design another puzzle", 5) {
                            game.cancelDesign()
                            designing = started { game.designPuzzle(null) }
                        }
                    }
                }
                else -> {
                    // Not with the Quantum rule: a new game's halves would fall differently every time. The one that was there has its seed.
                    offer("start a game", 4) { game.startGame(GameMode(variant = Variant.entries.random(random), timelineLimit = 2, modes = modes - Mode.QUANTUM)) }
                    offer("play the computer", 5) { game.startGame(GameMode(computerSide = Side.entries.random(random), timelineLimit = 2, modes = modes)) }
                    offer("play the AI", 4) { game.startGame(GameMode(computerSide = Side.entries.random(random), aiOpponent = true, timelineLimit = 2, modes = modes)) }
                    offer("puzzles", 6) { game.openPuzzles() }
                    offer("AI settings") { game.openAiSettings() }
                    offer("invite a friend") { game.inviteFriend(Variant.STANDARD, 2, Side.WHITE, "Ada", modes) }
                    if (game.resumable != null) {
                        offer("continue game", 8) { game.continueGame() }
                        offer("discard game") { game.discardGame() }
                    }
                    if (game.resumableOnline != null) {
                        offer("continue online", 8) { game.continueOnline() }
                        offer("discard online") { game.discardOnline() }
                    }
                }
            }
        }

        /** What can happen whatever the screen: a link opened, the app closed, the friend, the model or the connection. */
        private fun offeredOutside(): List<Pair<String, suspend () -> Unit>> = buildList {
            fun offer(name: String, times: Int = 1, action: suspend () -> Unit) = repeat(times) { add(name to action) }
            offer("open an invitation") { game.joinFriend(invitation()) }
            offer("open the link to the seat", 2) { game.joinFriend(game.resumableOnline?.code ?: invitation()) }
            offer("reopen the app") { reopen() }
            if (model.asked.any { !it.isCompleted }) offer("the model answers", 4) { answer() }
            val online = game.online
            // Not while this player's own turn is on its way: which of the two gets there first would be chance.
            if (online?.sending == false && !game.thinking) offer("the friend plays", 6) { friendPlays(online.ticket) }
        }

        private fun offerGame(session: GameSession, offer: (String, Int, suspend () -> Unit) -> Unit) {
            val sending = game.online?.sending == true
            val ongoing = session.outcome == Outcome.Ongoing
            offer("back", 1) { back() }
            offer("tap anywhere", 1) { game.tap(session.state.timelines.values.random(random).let { Pos(it.index, it.end, random.nextInt(8), random.nextInt(8)) }) }
            offer("deselect", 1) { game.deselect() }
            if (ongoing && !session.isOpponentsTurn && session.state.turnMoves.isEmpty()) {
                offer("play a turn", 6) {
                    game.deselect()
                    game.tapTurn(session.state.randomTurn(random).orEmpty())
                    if (canEndTurn()) game.submit()
                }
            }
            if (session.isComputerTurn) {
                offer("open an invitation and go back", 3) {
                    game.joinFriend(invitation())
                    back()
                }
            }
            if (session.canSplit) offer("split", 1) { game.toggleSplit() }
            if (canEndTurn()) offer("end turn", 3) { game.submit() }
            if (session.previous != null && !sending) offer("undo", 2) { game.undo() }
            if (session.mode.puzzle != null) {
                if (!game.thinking) offer("restart puzzle", 1) { game.restartPuzzle() }
                if (!game.thinking && ongoing) offer("show solution", 2) { game.showSolution() }
                game.nextPuzzle?.let { offer("next puzzle", 1) { game.startPuzzle(it) } }
            } else {
                if (session.isPlayersTurn && !game.thinking && !sending) offer("check for a legal turn", 2) { game.claimNoLegalTurn() }
                if (ongoing && !sending) offer("resign", 1) { game.resign() }
            }
            if (game.hellClosed == null) offer("descend", 30) { game.enterHell(game.hellSouls().filter { !it.free }.random(random).index) }
        }

        private fun canEndTurn() = !game.thinking && game.online?.sending != true && game.session?.let { it.state.canSubmit && !it.isOpponentsTurn } == true

        private fun offerInferno(offer: (String, Int, suspend () -> Unit) -> Unit) {
            val trial = game.trial
            val passed = trial?.outcome is Outcome.Checkmate
            offer("leave the Inferno", 1) { game.leaveHell() }
            if (passed) offer("next trial", 3) { game.nextTrial() }
            if (trial == null || passed || game.trialChecking) return
            offer("skip the trial", 1) { game.skipTrial() }
            offer("restart the trial", 1) { game.restartTrial() }
            offer("solve the trial", 5) {
                game.restartTrial()
                for ((from, to) in assertNotNull(trial.mode.puzzle).solution) {
                    game.trialTap(from)
                    game.trialTap(to)
                }
                game.submitTrial()
            }
        }

        /** Goes back. From an online game, that can wait until the player's turn has reached the friend. */
        private fun back() {
            leaving = started { game.back() }
        }

        /** The work [action] sets going. */
        private fun started(action: () -> Unit): Set<Job> {
            fun jobs() = game.viewModelScope.coroutineContext.job.children.toSet()
            val before = jobs()
            action()
            return jobs() - before
        }

        /** An invitation to a game this player hasn't had a seat in; usually the one opened last, if so. */
        private fun invitation(): String {
            val last = "ABCDEFGH${Ticket.CODE_ALPHABET[invited / 31]}${Ticket.CODE_ALPHABET[invited % 31]}"
            if (last in seated || random.nextInt(4) == 0) invited++
            return "ABCDEFGH${Ticket.CODE_ALPHABET[invited / 31]}${Ticket.CODE_ALPHABET[invited % 31]}"
        }

        /** Closes the app once it has saved, and opens it again; the presses after this come before it has read what it kept. */
        private suspend fun reopen() {
            settle(answered = false)
            game.closeApp()
            model = FakeDeviceModel()
            platform = platform(platform.stored)
            open()
        }

        /** Opens the app; should it have read what it kept already, before the next press, once more. */
        private fun open() {
            do game = games.open(platform) while (game.resumable != null)
        }

        /**
         * Searches wait until the next [settle]: they're only looked at then, but one that's over before anyone can wait
         * for it would count at once, and which ones are is chance. Whatever starts them queues behind what holds the threads.
         */
        private fun holdSearches() {
            if (searches.count > 0) return
            val held = CountDownLatch(1).also { searches = it }
            repeat(Runtime.getRuntime().availableProcessors().coerceAtLeast(2)) { CoroutineScope(Dispatchers.Default).launch { held.await() } }
        }

        /** The model answers the first of its questions that is still open: with a puzzle, which passes for a remark too, or not at all. */
        private fun answer() {
            val open = model.asked.first { !it.isCompleted }
            // Not by how much it was asked: a computer's turn may or may not have got that far before it was left.
            if (Random(seed * ACTIONS + steps.size).nextInt(4) == 0) open.completeExceptionally(AiException("No memory")) else open.complete(PUZZLE_DRAFT)
        }

        private fun friendPlays(ticket: Ticket) {
            val friend = ticket.side.opponent
            val now = played(ticket)
            if (now.outcome != Outcome.Ongoing || now.state.sideToMove != friend) return
            now.state.randomTurn(random)?.let { relay.pass(ticket.code, friend, turnEvent(it)) }
        }

        /** The game of [ticket], played from the events the relay has. */
        private fun played(ticket: Ticket) = relay.events(ticket.code).fold(GameSession(ticket.mode)) { session, event ->
            assertNotNull(session.after(event), "${at()}: $event")
        }

        /** Waits until the app has nothing left to do but wait for the player, or if not [answered], for the model; then looks at everything. */
        private suspend fun settle(answered: Boolean) {
            searches.countDown()
            // What's generated and what the computer plays aren't the same every time. So a puzzle being generated is left,
            // and so is the computer's turn one time in three; and a game it may have played on in is thrown away below.
            while (game.generating && game.online == null) game.back()
            val patient = random.nextInt(3) > 0
            val computerPlays = game.thinking && againstComputer()
            var computersTurn: GameSession? = null
            val answers = answered || game.session?.mode?.aiOpponent == true
            do {
                withTimeoutOrNull(LONGEST_WAIT_MILLIS) {
                    do {
                        val toMove = game.session?.takeIf { it.isComputerTurn }
                        if (patient && toMove != null) computersTurn = toMove
                        if (!patient && toMove != null) game.back()
                        delay(1)
                        if (answers) while (model.asked.any { !it.isCompleted }) answer()
                    } while (busy())
                } ?: fail("${at()}: still busy: ${state()}")
                game.finishSaving()
            } while (busy())
            computersTurn?.let {
                assertTrue(game.session!!.log.size > it.log.size, "${at()}: the computer's turn")
                count("(the ${if (it.mode.aiOpponent) "AI" else "computer"} plays its turn)")
            }
            relay.answersToLose = 0
            checkNow()
            assertEquals(designing.any { it.isActive }, game.designing != null, "${at()}: a puzzle being designed: ${game.designing}")
            assertEquals(testing.any { it.isActive }, game.ai.testing, "${at()}: a test message on its way")
            checkSaved()
            game.online?.let(::checkOnline)
            if (computerPlays) {
                while (againstComputer()) game.back()
                game.discardGame()
            }
        }

        private fun againstComputer() = game.session?.mode?.computerSide != null

        private fun busy(): Boolean {
            val waitsForModel = model.asked.any { !it.isCompleted }
            return leaving.any { it.isActive } || game.thinking || game.trialChecking || game.generating ||
                // The computer's turn, but nobody is thinking about it.
                game.session?.isComputerTurn == true ||
                (game.designing != null || game.ai.testing) && !waitsForModel ||
                game.connecting?.let { it.error == null } == true ||
                // At the menu, nothing needs the model any more once it has answered, and it's unloaded.
                game.session == null && !game.showingAiSettings && !waitsForModel && model.loaded ||
                game.online?.let { !it.connected && it.problem == null || it.sending } == true ||
                game.online?.let { played(it.ticket).log.size > game.session!!.log.size } == true ||
                // A piece that has passed its trials returns.
                game.hellSouls().any { it.free && game.session!!.free(it.index) != null }
        }

        /** What holds at every moment. */
        private fun checkNow() {
            game.resumableOnline?.let { seated += it.code }
            assertEquals(emptyList(), escaped.toList(), at())
            val online = game.online
            if (online != null && makingPuzzle) count("(go online while a puzzle is made)")
            makingPuzzle = game.generating || game.designing != null
            assertEquals(online?.ticket?.mode, game.session?.mode?.takeIf { online != null || it.onlineSide != null }, "${at()}: the game that's open")
            if (online != null) assertTrue(!game.generating && game.designing == null, "${at()}: a puzzle would replace the online game")
            assertFalse(game.showingAiSettings && (game.connecting != null || game.invitation != null), "${at()}: an invitation under the AI settings")
            assertFalse(game.connecting?.error.orEmpty().contains("two players"), "${at()}: nobody else has taken a seat")
        }

        /** What's on the device is the game that's open there, or else the one on offer. */
        private fun checkSaved() {
            val open = game.session?.takeIf { it.mode.savedOnDevice }
            if (open != null) assertNull(game.resumable, at())
            val kept = if (open != null) open.takeIf { it.isResumable } else game.resumable
            val saved = File(platform.filesDir, "game.txt").takeIf { it.exists() }?.let { assertNotNull(SavedGame.load(it.readText()), at()) }
            assertEquals(kept?.let { SavedGame.encode(it) }, saved?.let { SavedGame.encode(it.game) }, "${at()}: the saved game")
            if (open != null && saved != null) assertEquals(game.hellSouls(), saved.trials.souls(open), "${at()}: the trials saved")

            assertEquals(game.resumableOnline, platform.values("online").getString("game")?.let(Ticket::decode), at())
            val trials = platform.stored["online"].orEmpty().filterKeys { it.startsWith("trials:") }
            assertTrue(trials.keys.all { it == "trials:${game.resumableOnline?.code}" }, "${at()}: trials of games that are gone: $trials")
        }

        /** The online game that's open is the one the relay has, with nothing but the player's moves tried since. */
        private fun checkOnline(online: OnlineStatus) {
            val session = game.session!!
            val there = played(online.ticket)
            assertNull(online.problem, at())
            assertEquals(there.log, session.log.dropLast(session.state.turnMoves.size), at())
            assertEquals(there.outcome, session.outcome, at())
            assertEquals(if (there.outcome == Outcome.Ongoing) online.ticket.code else null, game.resumableOnline?.code, at())
            val trials = platform.values("online").getString("trials:${online.ticket.code}")?.let(InfernoProgress::decode) ?: InfernoProgress()
            if (there.outcome == Outcome.Ongoing) assertEquals(trials.souls(session), game.hellSouls(), "${at()}: the trials kept")
        }

        private fun state() = "the model loaded ${model.loaded}, thinking ${game.thinking}, checking ${game.trialChecking}, designing ${game.designing}, testing ${game.ai.testing}, " +
            "connecting ${game.connecting}, online ${game.online}, ${game.session?.mode}, ${game.session?.log}, ${game.hellSouls()}"

        private fun at() = "run $seed, $modes, press ${steps.size}, after ${steps.takeLast(12)}"
    }

    private companion object {
        const val RUNS = 30
        const val ACTIONS = 100
        const val TURNS_BEFORE = 16
        const val LONGEST_WAIT_MILLIS = 20_000L
    }
}
