package com.andreaserick.multiversechess

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.andreaserick.multiversechess.ai.AiException
import com.andreaserick.multiversechess.ai.AiGames
import com.andreaserick.multiversechess.ai.AiSetup
import com.andreaserick.multiversechess.ai.Opponent
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.ui.Appearance
import com.andreaserick.multiversechess.ui.unknownToServer
import com.andreaserick.multiversechess.engine.InfernoProgress
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.OnlineEvent
import com.andreaserick.multiversechess.engine.OnlineSync
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.Parallel
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Puzzle
import com.andreaserick.multiversechess.engine.Puzzles
import com.andreaserick.multiversechess.engine.PuzzleCodec
import com.andreaserick.multiversechess.engine.PuzzleGenerator
import com.andreaserick.multiversechess.engine.SavedGame
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.engine.WaitingSoul
import com.andreaserick.multiversechess.online.Connecting
import com.andreaserick.multiversechess.online.Invitation
import com.andreaserick.multiversechess.online.JoinKeys
import com.andreaserick.multiversechess.online.OnlineStatus
import com.andreaserick.multiversechess.online.RelayClient
import com.andreaserick.multiversechess.online.RelayConnection
import com.andreaserick.multiversechess.online.RelayException
import com.andreaserick.multiversechess.online.RelayMessage
import com.andreaserick.multiversechess.online.StoredEvent
import com.andreaserick.multiversechess.online.Ticket
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class GameViewModel(private val platform: Platform) : ViewModel() {
    /** The current game, or null while a menu is showing. */
    var session by mutableStateOf<GameSession?>(null)
        private set

    /** Whether the puzzle list is showing (when there is no game). */
    var showingPuzzles by mutableStateOf(false)
        private set

    /** Busy computing: the computer's turn, or checking a puzzle answer. */
    var thinking by mutableStateOf(false)
        private set

    private val prefs = platform.values("progress")

    /** Ids of puzzles solved without looking at the solution. */
    var solvedPuzzles by mutableStateOf(prefs.getStringSet(KEY_SOLVED))
        private set

    /** Whether the activity is currently resumed in the foreground (pauses live timers when false). */
    @Volatile
    private var appInForeground: Boolean = true

    fun setAppInForeground(foreground: Boolean) {
        appInForeground = foreground
    }

    private var job: Job? = null

    /** The [job] that ends a turn, whether it still runs or not. */
    private var endingTurn: Job? = null

    /** Where the current game is kept, so it survives the app being closed. */
    private val saveFile = File(platform.filesDir, "game.txt")

    /** Saves run one at a time, in order, off the main thread. */
    private val saving = Dispatchers.IO.limitedParallelism(1)

    /** An unfinished game that can be continued from the menu. */
    var resumable by mutableStateOf<GameSession?>(null)
        private set

    /** Whether the saved game was replaced or thrown away since the app opened: what was read from the device then is out of date. */
    private var saveReplaced = false

    /** Light, dark, or whichever the device is. */
    var appearance by mutableStateOf(
        Appearance.entries.find { it.name == prefs.getString(KEY_APPEARANCE) } ?: Appearance.SYSTEM,
    )
        private set

    fun chooseAppearance(choice: Appearance) {
        appearance = choice
        prefs.edit { put(KEY_APPEARANCE, choice.name) }
    }

    /**
     * Turns a newcomer still gets a tip line for, on the board; it counts down as they end turns,
     * and is 0 once they've hidden the tips. Players from before the tips existed start at 0.
     */
    var tipTurnsLeft by mutableIntStateOf(
        prefs.getInt(KEY_TIPS, if (solvedPuzzles.isNotEmpty() || KEY_NAME in prefs) 0 else TIP_TURNS),
    )
        private set

    /** Whether this player has never ended a turn: the menu offers them a guided first game. */
    var firstSteps by mutableStateOf(!prefs.getBoolean(KEY_PLAYED, false) && tipTurnsLeft == TIP_TURNS)
        private set

    fun hideTips() {
        tipTurnsLeft = 0
        prefs.edit { put(KEY_TIPS, 0) }
    }

    fun showTipsAgain() {
        tipTurnsLeft = TIP_TURNS
        prefs.edit { put(KEY_TIPS, TIP_TURNS) }
    }

    /** A turn ended at this device: one fewer tip turn, and no more first-game offer. */
    private fun countTurnEnded() {
        if (tipTurnsLeft > 0) tipTurnsLeft--
        firstSteps = false
        prefs.edit {
            put(KEY_TIPS, tipTurnsLeft)
            put(KEY_PLAYED, true)
        }
    }

    init {
        viewModelScope.launch {
            val cid = AppLog.newCorrelationId()
            val started = System.nanoTime()
            val saved = withContext(saving) {
                val loaded = runCatching { saveFile.takeIf { it.exists() }?.readText()?.let(SavedGame::load) }
                    .onFailure { AppLog.warn("storage", "load_game_failed", cid, cause = it) }
                    .getOrNull()
                // Before 1.7, trials passed were kept apart, in inferno.txt.
                val legacy = runCatching { legacyTrialsFile.takeIf { it.exists() }?.readText()?.let(InfernoProgress::decode) }.getOrNull()
                runCatching { legacyTrialsFile.delete() }
                if (loaded != null && legacy != null && loaded.trials.solved.isEmpty()) loaded.copy(trials = legacy) else loaded
            }
            val ms = (System.nanoTime() - started) / 1_000_000
            if (saved != null) AppLog.info("storage", "load_game_ok", cid, durationMs = ms, context = mapOf("outcome" to saved.game.outcome.javaClass.simpleName))
            // A game saved from before the tips existed: this player knows their way around.
            if (saved != null && KEY_TIPS !in prefs) {
                tipTurnsLeft = 0
                firstSteps = false
            }
            if (!saveReplaced && saved != null && saved.game.isResumable) {
                resumable = saved.game
                resumableTrials = saved.trials
            }
        }
    }

    /** Puzzles made by [generatePuzzle], kept on the device. */
    var generatedPuzzles by mutableStateOf<List<Puzzle>>(emptyList())
        private set

    /** The built-in puzzles followed by the generated ones. */
    val allPuzzles: List<Puzzle> get() = Puzzles.all + generatedPuzzles

    /** New puzzles can be generated once every built-in one is solved. */
    val canGenerate: Boolean get() = Puzzles.all.all { it.id in solvedPuzzles }

    /** Busy making a new puzzle. */
    var generating by mutableStateOf(false)
        private set

    /** Set when generating gave up without a puzzle. */
    var generateFailed by mutableStateOf(false)
        private set

    private val puzzleFile = File(platform.filesDir, "puzzles.txt")
    private var generateJob: Job? = null

    init {
        viewModelScope.launch {
            val loaded = withContext(saving) {
                runCatching { puzzleFile.takeIf { it.exists() }?.readText()?.let(PuzzleCodec::decodeAll) }.getOrNull()
            }
            if (loaded != null) generatedPuzzles = loaded
        }
    }

    /** Makes a new puzzle in the background, keeps it, and opens it. */
    fun generatePuzzle() {
        if (generating || !canGenerate) return
        generating = true
        generateFailed = false
        generateJob = viewModelScope.launch {
            val number = generatedPuzzles.size + 1
            val puzzle = withContext(Dispatchers.Default) {
                val job = coroutineContext.job
                PuzzleGenerator(stop = { !job.isActive }, threads = Parallel.threads).generate(number)
            }
            generating = false
            if (puzzle == null) {
                generateFailed = true
                return@launch
            }
            generatedPuzzles = generatedPuzzles + puzzle
            val all = generatedPuzzles
            launch(saving) { runCatching { replace(puzzleFile, PuzzleCodec.encodeAll(all)) } }
            startPuzzle(puzzle)
        }
    }

    fun startGame(mode: GameMode) {
        aiRemark = null
        progress = InfernoProgress()
        show(GameSession(mode))
    }

    /** Throws away the game on offer under Continue game. */
    fun discardGame() {
        saveReplaced = true
        resumable = null
        resumableTrials = InfernoProgress()
        viewModelScope.launch(saving) { runCatching { saveFile.delete() } }
    }

    fun continueGame() {
        val game = resumable ?: return
        progress = resumableTrials
        show(game)
    }

    fun openPuzzles() {
        showingPuzzles = true
    }

    fun startPuzzle(puzzle: Puzzle) = startGame(GameMode(puzzle = puzzle))

    /** The puzzle after the current one, if any. */
    val nextPuzzle: Puzzle?
        get() {
            val current = session?.mode?.puzzle ?: return null
            val all = allPuzzles
            return all.getOrNull(all.indexOfFirst { it.id == current.id } + 1)
        }

    /**
     * Leaves the game, back to the puzzle list if it was a puzzle; from the puzzle list, to the
     * menu. Stops creating or joining an online game. A turn on its way to a friend gets there
     * first, unless the player goes back again. What covers the game, such as an invitation, only
     * closes: the game goes on, and so does whatever it's thinking about.
     */
    fun back() {
        when {
            showingAiSettings -> closeAiSettings()
            connecting != null -> {
                connectJob?.cancel()
                connecting = null
            }
            invitation != null -> invitation = null
            turnOnItsWay && leaving?.isActive != true -> leaving = viewModelScope.launch {
                awaitLastTurn()
                leaveGame()
            }
            else -> {
                if (session == null) {
                    showingPuzzles = false
                    stopMakingPuzzles()
                }
                leaveGame()
            }
        }
    }

    /** Leaving the game, once the turn just ended has reached the friend. */
    private var leaving: Job? = null

    /** Stops generating or designing a puzzle, which would open once it's made. */
    private fun stopMakingPuzzles() {
        generateJob?.cancel()
        generating = false
        cancelDesign()
    }

    /** Closes the game; an unfinished one stays on offer in the menu. */
    private fun leaveGame() {
        leaving?.cancel()
        stopJob()
        val current = session
        if (current != null && current.isResumable) {
            resumable = current
            resumableTrials = progress
        }
        leaveOnline()
        closeInferno()
        session = null
        aiRemark = null
        // A model on this phone holds hundreds of megabytes to gigabytes; don't keep it past its
        // game. The next AI game loads it again. (An AI puzzle design, if running, still needs it.)
        if (current != null && designJob?.isActive != true) releaseDeviceModel()
    }

    /** Unloads the model on this phone, if one is loaded; it's loaded again when next needed. */
    fun releaseDeviceModel() {
        viewModelScope.launch { platform.deviceModels?.release() }
    }

    /** Selects a piece or moves it. While [thinking], neither this nor the other ways to change the selection do anything: the result would be lost. */
    fun tap(pos: Pos) {
        infernoNotice = null
        if (!thinking) update { it.tap(pos) }
    }

    /** Starts choosing where the selected piece splits (the Quantum rule), or goes back to moving it. */
    fun toggleSplit() {
        if (!thinking) update { it.toggleSplit() }
    }

    fun deselect() {
        if (!sync.sending && !thinking) session = session?.clearSelection()
    }

    /** Checking whether the opponent has a legal reply (or a puzzle answer is mate) can take a moment. */
    fun submit() {
        infernoNotice = null
        val current = session?.takeIf { !sync.sending } ?: return
        if (current.outcome == Outcome.Ongoing && current.state.canSubmit) countTurnEnded()
        runInBackground(current) { session, _ -> session.submit() }
        endingTurn = job
    }

    /** Searches every turn; this can take a while, and Undo or leaving the game cancels it. */
    fun claimNoLegalTurn() {
        val current = session?.takeIf { !sync.sending } ?: return
        runInBackground(current) { session, stop -> session.claimNoLegalTurn(stop) }
    }

    fun showSolution() = update { it.showSolution() }

    fun restartPuzzle() {
        stopJob()
        update { it.restartPuzzle() }
    }

    fun resign() {
        stopJob()
        update { it.resign() }
    }

    fun undo() {
        stopJob()
        // The AI's remark was about the turn being taken back.
        aiRemark = null
        update { it.undo() }
    }

    private inline fun update(action: (GameSession) -> GameSession) {
        if (sync.sending) return
        session?.let { advance(it, action(it)) }
    }

    /**
     * Shows [next], reached from [from]. Online, a submitted turn or an ended game goes to the
     * relay instead, and shows once it comes back, so both players see the same game.
     */
    private fun advance(from: GameSession, next: GameSession) {
        val event = OnlineEvent.between(from, next)
        if (event == null) show(next) else send(event)
    }

    private fun show(next: GameSession) {
        val previous = session
        session = next
        recordSolved(previous, next)
        watchInferno(previous, next)
        save(next)
        if (next.isComputerTurn) playOpponent(next, Opponent.of(next, ai.model))
    }

    /** The computer's side plays its turn; it can take a while, and Undo or leaving the game abandons it. */
    private fun playOpponent(from: GameSession, opponent: Opponent) {
        stopJob()
        thinking = true
        job = viewModelScope.launch {
            val turn = opponent.play(from)
            // Cancelled by an undo or leaving the game: `thinking` may be another search's by now.
            ensureActive()
            thinking = false
            // Ignore the result if the game changed meanwhile.
            if (session === from) {
                aiRemark = turn.remark
                advance(from, turn.next)
            }
        }
    }

    /** Keeps [game] on disk, with the trials passed in it, while it's unfinished; a puzzle or an online game isn't kept. */
    private fun save(game: GameSession) {
        if (!game.mode.savedOnDevice) return
        saveReplaced = true
        resumable = null
        val trials = progress
        viewModelScope.launch(saving) {
            runCatching {
                if (game.isResumable) replace(saveFile, SavedGame.encode(game, trials)) else saveFile.delete()
            }
        }
    }

    /**
     * Waits until everything there is to save is on disk, for closing the app right after a move. An online
     * game's turns are kept by the relay, so one just ended has to get there, unless the connection is down.
     */
    suspend fun finishSaving() {
        awaitLastTurn()
        // Saves run in order, so this is after all that were started before it.
        withContext(saving) {}
    }

    /** Whether a turn, or another event of an online game, hasn't reached the relay. Ending a turn first searches for the friend's replies, and only then sends it. */
    private val turnOnItsWay: Boolean get() = online != null && (endingTurn?.isActive == true || sync.sending)

    private suspend fun awaitLastTurn() {
        withTimeoutOrNull(LAST_TURN_MILLIS) { while (turnOnItsWay) delay(20) }
    }

    private fun recordSolved(previous: GameSession?, next: GameSession) {
        val puzzle = next.mode.puzzle ?: return
        if (!next.solvesPuzzle(previous) || puzzle.id in solvedPuzzles) return
        solvedPuzzles = solvedPuzzles + puzzle.id
        prefs.edit { put(KEY_SOLVED, solvedPuzzles) }
    }

    /** Runs [action] off the main thread; its stop callback turns true once the job is cancelled. */
    private fun runInBackground(from: GameSession, action: (GameSession, () -> Boolean) -> GameSession) {
        stopJob()
        thinking = true
        job = viewModelScope.launch {
            val next = withContext(Dispatchers.Default) {
                val job = coroutineContext.job
                action(from) { !job.isActive }
            }
            // Cancelled by an undo or leaving the game: `thinking` may be another search's by now.
            ensureActive()
            thinking = false
            // Ignore the result if the game changed meanwhile.
            if (session === from) advance(from, next)
        }
    }

    private fun stopJob() {
        job?.cancel()
        job = null
        thinking = false
    }

    // The Inferno: with that rule, taken pieces go there, and the player wins them back by solving
    // puzzles ("trials") while the game goes on. Time there is limited on the player's own turn.

    /** Whether the player is in the Inferno. */
    var inHell by mutableStateOf(false)
        private set

    /** The puzzle being solved there; null while the next one is being made. */
    var trial by mutableStateOf<GameSession?>(null)
        private set

    /** Which soul (an index into the game's souls) the trials are for. */
    var trialSoul by mutableStateOf<Int?>(null)
        private set

    /** Trials passed for each soul, and time left in the Inferno this turn. */
    private var progress by mutableStateOf(InfernoProgress())

    /** Checking a trial's answer. */
    var trialChecking by mutableStateOf(false)
        private set

    /** Seconds left in the Inferno during this player's turn. */
    val hellSeconds: Int get() = progress.secondsLeft

    /** News for the player: from the board while in the Inferno, or from the Inferno on the board. */
    var infernoNotice by mutableStateOf<String?>(null)
        private set

    /** How the game ended while the player was in the Inferno, until they've taken it in. */
    var endedInHell by mutableStateOf<Outcome?>(null)
        private set

    /** Trials passed in the game on offer under Continue game. */
    private var resumableTrials = InfernoProgress()

    /** Puzzles made ahead of time for the trials, and puzzles from the list already used as one. */
    private val forged = ArrayDeque<Puzzle>()
    private val usedTrials = HashSet<String>()
    private var forgeJob: Job? = null
    private var trialJob: Job? = null
    private var clockJob: Job? = null
    private var freeing = false

    /** Souls of the player's side still in the Inferno, with the trials they've passed. */
    fun hellSouls(): List<WaitingSoul> = progress.souls(session)

    /** Why the Inferno can't be entered now, or null if it can. */
    val hellClosed: String? get() = progress.closedReason(session)

    /** Descends into the Inferno, with the trials counting for the soul at [soul], if given. */
    fun enterHell(soul: Int? = null) {
        if (hellClosed != null || inHell) return
        inHell = true
        infernoNotice = null
        val asked = soul?.takeIf { s -> progress.waiting(session).any { it.index == s } }
        trialSoul = progress.trialsFor(session, asked ?: trialSoul)
        if (trial == null) nextTrial()
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            while (inHell) {
                delay(1_000)
                val game = session ?: break
                // The clock only runs while the app is visible and it's this player's turn on the board.
                if (!appInForeground || !progress.clockRuns(game) || endedInHell != null) continue
                progress = progress.tick()
                if (progress.timeUp) {
                    leaveHell()
                    infernoNotice = "Your time in the Inferno is up. Play your turn; you can go back after it."
                }
            }
        }
    }

    fun leaveHell() {
        inHell = false
        endedInHell = null
        clockJob?.cancel()
    }

    /** Has the trials count for the soul at [index]. */
    fun chooseSoul(index: Int) {
        if (progress.waiting(session).any { it.index == index }) trialSoul = index
    }

    fun trialTap(pos: Pos) {
        if (!trialChecking) trial = trial?.tap(pos)
    }

    fun trialUndo() {
        if (!trialChecking) trial = trial?.undo()
    }

    fun restartTrial() {
        if (!trialChecking) trial = trial?.restartPuzzle()
    }

    /** Sets this trial aside for another. */
    fun skipTrial() {
        trialJob?.cancel()
        trialChecking = false
        nextTrial()
    }

    fun submitTrial() {
        val current = trial ?: return
        if (trialChecking) return
        trialChecking = true
        trialJob = viewModelScope.launch {
            val next = withContext(Dispatchers.Default) { current.submit() }
            trialChecking = false
            if (trial !== current) return@launch
            trial = next
            if (next.outcome is Outcome.Checkmate) trialPassed()
        }
    }

    /**
     * The next trial: a puzzle made for it if one is ready, or else one from the puzzle list, a
     * used one again once they've all been tried, rather than keep the player waiting.
     */
    fun nextTrial() {
        val list = allPuzzles
        val puzzle = forged.removeFirstOrNull()
            ?: list.filter { it.id !in usedTrials }.randomOrNull()
            ?: list.filter { it.id != trial?.mode?.puzzle?.id }.randomOrNull()
        if (puzzle != null && list.any { it.id == puzzle.id }) usedTrials += puzzle.id
        trial = puzzle?.let { GameSession(GameMode(puzzle = it)) }
        forge()
    }

    private fun trialPassed() {
        val game = session ?: return
        val passed = progress.pass(game, trialSoul) ?: return
        progress = passed.progress
        saveProgress(game)
        val soul = passed.soul
        val name = soul.soul.type.displayName.lowercase()
        infernoNotice = if (!soul.free) {
            "Trial passed: ${soul.solved} of ${soul.soul.trials} for your $name."
        } else {
            trialSoul = progress.trialsFor(game, null)
            "Your $name is free! It returns to the board at the start of your turn."
        }
        freeSouls()
    }

    /**
     * Keeps the Inferno in step with the game: each turn brings a new allowance of time, the
     * opponent's move or the end of the game is news in the Inferno, a piece of the friend's
     * returning online is news on the board, and freed pieces return.
     */
    private fun watchInferno(previous: GameSession?, next: GameSession) {
        if (!next.mode.inferno) return
        // A new turn brings a new allowance of time; undo can take a piece back out of the Inferno.
        progress = progress.follow(previous, next)
        if (inHell && previous != null && !replaying) {
            when {
                previous.outcome == Outcome.Ongoing && next.outcome != Outcome.Ongoing -> endedInHell = next.outcome
                previous.isOpponentsTurn && next.isPlayersTurn ->
                    infernoNotice = "${opponentName(next)} has played. It's your turn: " +
                        "${formatSeconds(progress.secondsLeft)} left here before you must go back."
            }
        }
        // The friend's piece came back from their Inferno.
        if (previous != null && next.mode.onlineSide != null && !replaying) {
            val returned = next.souls.indices.firstOrNull { i ->
                next.souls[i].freed && previous.souls.getOrNull(i)?.freed == false && next.souls[i].side != next.mode.onlineSide
            }
            val at = next.returned
            if (returned != null && at != null) {
                infernoNotice = "${opponentName(next)}'s ${next.souls[returned].type.displayName.lowercase()} has returned from the Inferno" +
                    if (next.sight?.sees(at) == false) "." else ": ${Notation.boardLabel(at.l, at.t)} ${at.square}."
            }
        }
        if (progress.waiting(next).isNotEmpty()) forge()
        freeSouls()
    }

    /** The other player, as this player knows them: the friend's name online, otherwise their side. */
    private fun opponentName(game: GameSession): String {
        val side = game.playerSide.opponent
        return online?.takeIf { game.mode.onlineSide != null }?.nameOf(side) ?: side.displayName
    }

    /**
     * Brings a piece that has passed its trials back to the board, at the start of its side's turn.
     * Online, the friend's device places it too, once the relay passes the news on.
     */
    private fun freeSouls() {
        val current = session ?: return
        if (freeing || sync.sending) return
        val ready = progress.readyToFree(current) ?: return
        freeing = true
        viewModelScope.launch {
            // Finding a safe square checks the opponent's replies across the multiverse.
            val next = withContext(Dispatchers.Default) { current.free(ready) }
            freeing = false
            // The game moved on meanwhile, such as while the turns before a rejoin are played again: look at it as it is now.
            if (session !== current) return@launch freeSouls()
            if (next == null) return@launch
            val pos = next.returned!!
            infernoNotice = "Your ${current.souls[ready].type.displayName.lowercase()} has returned from the Inferno: " +
                "${Notation.boardLabel(pos.l, pos.t)} ${pos.square}."
            if (current.mode.onlineSide != null) {
                if (!sync.sending) send(OnlineEvent.Free(ready, pos))
            } else {
                // A search still running (Stuck? Check for a legal turn) is about the position without the piece.
                stopJob()
                show(next)
            }
            saveProgress(next)
        }
    }

    /** Makes puzzles for the trials in the background, a couple ahead. */
    private fun forge() {
        if (forgeJob?.isActive == true || forged.size >= FORGED_AHEAD) return
        forgeJob = viewModelScope.launch {
            while (forged.size < FORGED_AHEAD && progress.waiting(session).isNotEmpty()) {
                val puzzle = withContext(Dispatchers.Default) {
                    val job = coroutineContext.job
                    // Two at once: it runs in the background while the game goes on.
                    PuzzleGenerator(stop = { !job.isActive }, threads = 2).generate(0)
                } ?: continue
                forged += puzzle
                if (inHell && trial == null) nextTrial()
            }
        }
    }

    /** Leaves the Inferno and sets its trials aside, as the game closes. */
    private fun closeInferno() {
        leaveHell()
        forgeJob?.cancel()
        trialJob?.cancel()
        trialChecking = false
        forged.clear()
        usedTrials.clear()
        trial = null
        trialSoul = null
        infernoNotice = null
        progress = InfernoProgress()
    }

    /**
     * Keeps the trials passed: with the saved game, or online, with the seat in the game, so they're
     * there when it's continued. The seat is given up once the game is over, which a trial's check can outlast.
     */
    private fun saveProgress(game: GameSession) {
        if (!game.mode.inferno || game.mode.puzzle != null) return
        if (game.mode.onlineSide == null) return save(game)
        val code = online?.ticket?.code?.takeIf { it == resumableOnline?.code } ?: return
        onlinePrefs.edit { put(KEY_TRIALS + code, progress.encode()) }
    }

    /** Before 1.7, trials passed in a game saved on the device were kept here. */
    private val legacyTrialsFile = File(platform.filesDir, "inferno.txt")

    // AI: a language model to play against, and to design puzzles.

    /** The language model set up to play and design puzzles, and its settings screen's state. */
    val ai = AiSetup(platform, viewModelScope, onTestEnded = ::releaseIdleDeviceModel)

    /** What the AI said with its last turn, shown under the status. */
    var aiRemark by mutableStateOf<String?>(null)
        private set

    var showingAiSettings by mutableStateOf(false)
        private set

    fun openAiSettings() {
        showingAiSettings = true
    }

    private fun closeAiSettings() {
        showingAiSettings = false
        // As with a design that's left, a test still waiting is given up, and unloads the model once it ends.
        if (ai.testing) ai.clearTest() else releaseIdleDeviceModel()
    }

    /** What designing an AI puzzle is doing now; null when not designing. */
    var designing by mutableStateOf<String?>(null)
        private set

    /** Why the last AI puzzle couldn't be made. */
    var designFailed by mutableStateOf<String?>(null)
        private set
    private var designJob: Job? = null

    /** Whether a design, the open game or a test message needs the language model. */
    private val modelInUse: Boolean get() = designJob?.isActive == true || session?.mode?.aiOpponent == true || ai.testing

    /** Unloads the model on this phone once the AI settings, where it's tested, are closed and nothing else needs it. */
    private fun releaseIdleDeviceModel() {
        if (!showingAiSettings && !modelInUse) releaseDeviceModel()
    }

    /** Stops designing an AI puzzle. */
    fun cancelDesign() {
        designJob?.cancel()
        designing = null
    }

    /** Has the AI design a puzzle, optionally on a [theme]; it's kept with the generated ones, and opened. */
    fun designPuzzle(theme: String?) {
        val model = ai.model ?: return
        if (designing != null) return
        designFailed = null
        designing = "${model.name} is designing a puzzle…"
        designJob = viewModelScope.launch {
            try {
                val puzzle = AiGames.designPuzzle(model, generatedPuzzles.size + 1, theme) { designing = it }
                ensureActive()
                generatedPuzzles = generatedPuzzles + puzzle
                val all = generatedPuzzles
                launch(saving) { runCatching { replace(puzzleFile, PuzzleCodec.encodeAll(all)) } }
                designing = null
                startPuzzle(puzzle)
            } catch (e: AiException) {
                // A model can still fail after its design was cancelled, which is no news.
                ensureActive()
                designFailed = e.message
                // This design is over, so only something else can still need the model on this phone.
                designJob = null
                if (!modelInUse) releaseDeviceModel()
            } finally {
                // Once cancelled, `designing` may be another design's. The model on this phone was
                // busy until now, and stays loaded only if something else has a use for it.
                if (isActive) designing = null else if (!modelInUse) releaseDeviceModel()
            }
        }
    }

    // Online games. Each is a list of events kept by the relay (see relay/); both players' apps
    // play every event in the relay's order, their own turns included, once the relay echoes them.

    private val relay = RelayClient(platform.relayUrl)

    /** The seat in an unfinished online game, and the keys to join with. Kept apart from progress, so backups leave it out (see backup_rules.xml). */
    private val onlinePrefs = platform.values("online")

    private val joinKeys = JoinKeys(onlinePrefs)

    /** Whether this build knows a relay to play online through. */
    val canPlayOnline: Boolean get() = relay.isConfigured

    /** The online game being played, or waited for in the lobby; null otherwise. */
    var online by mutableStateOf<OnlineStatus?>(null)
        private set

    /** Creating or joining an online game, before it opens. */
    var connecting by mutableStateOf<Connecting?>(null)
        private set

    /** An unfinished online game that can be rejoined from the menu. */
    var resumableOnline by mutableStateOf(onlinePrefs.getString(KEY_ONLINE)?.let(Ticket::decode))
        private set

    private var connectJob: Job? = null
    private var retry: (() -> Unit)? = null
    private var onlineJob: Job? = null

    /** Looks at how a turn that measured halves ended ([judgeMeasuredTurn]). */
    private var judgeJob: Job? = null
    private var connection: RelayConnection? = null

    /** Whether events from before are being caught up on, as the game opens or reconnects. */
    private var replaying = false

    /** Which of the online game's events [session] has played, and this player's event on its way. */
    private var sync = OnlineSync()

    /** A game this player was invited to, waiting for them to give their name and join. */
    var invitation by mutableStateOf<Invitation?>(null)
        private set

    /** The name this player gave last time, offered again. */
    var playerName by mutableStateOf(prefs.getString(KEY_NAME).orEmpty())
        private set

    /** Opens a game online, with this player, called [name], on [side], and a link to invite a friend to it. */
    fun inviteFriend(variant: Variant, timelineLimit: Int?, side: Side, name: String, modes: Set<Mode>) {
        rememberName(name)
        openOnline("Creating the game…") { startOnline(relay.create(variant, timelineLimit, side, name, modes)) }
    }

    /**
     * Looks up the game [code], from an invitation link or typed in, to show who invites this
     * player before they give their name ([acceptInvitation]). A game this player is already in
     * just opens. One that's full may be so because the relay gave this player the seat and they
     * never heard of it, so with a key kept for it they can still ask.
     */
    fun joinFriend(code: String) {
        val wanted = Ticket.parseCode(code) ?: return
        // They would cover whatever opens now.
        if (showingAiSettings) closeAiSettings()
        if (online?.ticket?.code == wanted) return
        val saved = resumableOnline
        if (saved?.code == wanted) {
            connectJob?.cancel()
            connecting = null
            return startOnline(saved)
        }
        openOnline("Looking up game ${Ticket.displayCode(wanted)}…") {
            val found = askAbout(wanted) { relay.invitation(wanted) }
            if (found.full && wanted !in joinKeys) throw RelayException("Full", 409)
            invitation = found
        }
    }

    /** Joins the game of the [invitation] as [name]. */
    fun acceptInvitation(name: String) {
        val accepted = invitation ?: return
        invitation = null
        rememberName(name)
        openOnline("Joining ${accepted.hostName}'s game…") {
            startOnline(askAbout(accepted.code) { relay.join(accepted.code, name, joinKeys.of(accepted.code)) })
            // Only now that the ticket is stored.
            joinKeys.drop(accepted.code)
        }
    }

    /** Runs [request] about the game [code]. If the game is gone or someone else has the seat, the key kept to join it is of no more use. */
    private suspend fun <T> askAbout(code: String, request: suspend () -> T): T = try {
        request()
    } catch (e: RelayException) {
        if (e.status == 404 || e.status == 409) joinKeys.drop(code)
        throw e
    }

    private fun rememberName(name: String) {
        playerName = name
        prefs.edit { put(KEY_NAME, name) }
    }

    /** Forgets the online game on offer under Continue game with a friend; it can't be rejoined. */
    fun discardOnline() = forgetOnline()

    fun continueOnline() {
        resumableOnline?.let(::startOnline)
    }

    fun retryConnecting() {
        retry?.invoke()
    }

    /** Runs [action], a request to the relay, showing [title] meanwhile, and what went wrong if it fails. */
    private fun openOnline(title: String, action: suspend () -> Unit) {
        connectJob?.cancel()
        val cid = AppLog.newCorrelationId()
        retry = { openOnline(title, action) }
        connecting = Connecting(title)
        connectJob = viewModelScope.launch {
            val started = System.nanoTime()
            try {
                action()
                AppLog.info("online", "open_online_ok", cid, durationMs = (System.nanoTime() - started) / 1_000_000)
            } catch (e: IOException) {
                AppLog.warn("online", "open_online_failed", cid, durationMs = (System.nanoTime() - started) / 1_000_000, context = mapOf("status" to (e as? RelayException)?.status), cause = e)
                connecting = Connecting(title, describe(e))
                return@launch
            }
            connecting = null
        }
    }

    private fun describe(e: IOException): String = when ((e as? RelayException)?.status) {
        404 -> "There's no game with this code. Check it, or ask for a new invitation: games are forgotten after a month."
        409 -> "This game already has two players."
        RelayException.RULE_UNKNOWN -> unknownToServer(e.unknown)
        null -> "Couldn't reach the server. Check your internet connection."
        else -> "The game server had a problem. Try again in a minute."
    }

    /** Enters the online game [ticket] has a seat in, and stays connected while it's open. */
    private fun startOnline(ticket: Ticket) {
        stopMakingPuzzles()
        leaveGame()
        showingPuzzles = false
        invitation = null
        val replaced = resumableOnline?.code?.takeIf { it != ticket.code }
        resumableOnline = ticket
        onlinePrefs.edit {
            put(KEY_ONLINE, ticket.encode())
            if (replaced != null) put(KEY_TRIALS + replaced, null)
        }
        online = OnlineStatus(ticket, relay.inviteLink(ticket.code))
        session = GameSession(ticket.mode)
        progress = onlinePrefs.getString(KEY_TRIALS + ticket.code)?.let(InfernoProgress::decode) ?: InfernoProgress()
        sync = OnlineSync()
        onlineJob = viewModelScope.launch {
            var wait = RECONNECT_MIN_MILLIS
            while (true) {
                try {
                    relay.connect(ticket).collect { message ->
                        wait = RECONNECT_MIN_MILLIS
                        receive(message)
                    }
                } catch (e: RelayException) {
                    if (e.isFinal) {
                        stopOnline("This game no longer exists.")
                        return@launch
                    }
                } catch (_: IOException) {
                }
                connection = null
                online = online?.copy(connected = false)
                delay(wait + Random.nextLong(wait / 4 + 1))
                wait = (wait * 2).coerceAtMost(RECONNECT_MAX_MILLIS)
            }
        }
    }

    private suspend fun receive(message: RelayMessage) {
        when (message) {
            is RelayMessage.Hello -> {
                connection = message.connection
                online = online?.copy(connected = true, opponentJoined = message.opponentJoined, opponentPresent = message.opponentPresent)
                learnNames(message.names)
                // Catching up on events from before: what they did is no news.
                replaying = true
                try {
                    for (index in sync.applied until message.events.size) {
                        if (!play(index, message.events[index])) return
                    }
                } finally {
                    replaying = false
                }
                // A turn sent before the connection dropped: send it again, unless it got there.
                val (caughtUp, resend) = sync.afterCatchingUp()
                sync = caughtUp
                resend?.let { message.connection.send(it.index, it.text) }
                judgeMeasuredTurn()
            }
            is RelayMessage.Event -> if (play(message.index, message.event)) judgeMeasuredTurn()
            is RelayMessage.Joined -> {
                online = online?.copy(opponentJoined = true)
                online?.let { learnNames(mapOf(it.ticket.side.opponent to message.name)) }
            }
            is RelayMessage.Presence -> online = online?.copy(opponentPresent = message.opponentPresent)
        }
        online = online?.copy(sending = sync.sending)
    }

    /**
     * With the Quantum rule, nobody could tell how a turn that measured halves ended until the
     * relay rolled for it. Both players' devices look now, and tell the other if the game is over;
     * the player to move can go on meanwhile, since with a turn to play it isn't.
     */
    private fun judgeMeasuredTurn() {
        judgeJob?.cancel()
        val measured = session?.takeIf { it.awaitsJudging } ?: return
        val played = sync.applied
        judgeJob = viewModelScope.launch {
            val judged = withContext(Dispatchers.Default) {
                val job = coroutineContext.job
                measured.judgeMeasured { !job.isActive }
            }
            // Something was played meanwhile (or the game was left): it's about a position that's gone.
            if (sync.applied != played || sync.sending || session?.mode != measured.mode) return@launch
            OnlineEvent.between(measured, judged)?.let(::send)
            // It's only a hint, so not worth disturbing a search that's waiting for this very session.
            if (judged.undecided && !thinking && !freeing) session = session?.copy(undecided = true)
        }
    }

    /** Shows the players' [names], and keeps the friend's for the menu's Continue button. */
    private fun learnNames(names: Map<Side, String>) {
        val status = online ?: return
        online = status.copy(names = status.names + names)
        val opponent = names[status.ticket.side.opponent] ?: return
        val saved = resumableOnline?.takeIf { it.code == status.ticket.code && it.opponentName != opponent } ?: return
        val updated = saved.copy(opponentName = opponent)
        resumableOnline = updated
        onlinePrefs.edit { put(KEY_ONLINE, updated.encode()) }
    }

    /**
     * Plays the online game's event number [index]; false if it can't
     * be played: it breaks the rules, which stops the game, or events before it were missed, which
     * reconnects. A checkmate or stalemate the friend's app claims is searched for here before it counts.
     */
    private suspend fun play(index: Int, event: StoredEvent): Boolean {
        val current = session ?: return false
        var result = sync.receive(current, index, event.sender, event.text, event.roll)
        if (result is OnlineSync.Received.Played && result.needsConfirming) {
            val played = result
            thinking = true
            result = withContext(Dispatchers.Default) {
                val job = coroutineContext.job
                played.confirm { !job.isActive }
            }
            thinking = false
        }
        return when (result) {
            OnlineSync.Received.Repeated -> true
            OnlineSync.Received.Missed -> {
                // Connecting again brings them all.
                connection?.close()
                false
            }
            is OnlineSync.Received.Rejected -> {
                stopOnline(result.problem)
                false
            }
            is OnlineSync.Received.Played -> {
                sync = result.sync
                // A search still running (Stuck? Check for a legal turn) is about a position that's gone.
                stopJob()
                session = result.game
                watchInferno(current, result.game)
                if (result.game.outcome != Outcome.Ongoing) forgetOnline()
                true
            }
        }
    }

    /** Offers [event] to the relay; it's played once the relay echoes it back. */
    private fun send(event: OnlineEvent) {
        sync = sync.send(event)
        sync.outbox?.let { connection?.send(it.index, it.text) }
        online = online?.copy(sending = true)
    }

    /** The online game can't go on: says why, and stops connecting. */
    private fun stopOnline(problem: String) {
        onlineJob?.cancel()
        judgeJob?.cancel()
        connection?.close()
        connection = null
        sync = sync.copy(outbox = null)
        online = online?.copy(connected = false, sending = false, problem = problem)
        forgetOnline()
    }

    private fun forgetOnline() {
        val code = resumableOnline?.code ?: online?.ticket?.code
        resumableOnline = null
        onlinePrefs.edit {
            put(KEY_ONLINE, null)
            if (code != null) put(KEY_TRIALS + code, null)
        }
    }

    /** Disconnects from the online game, if any; an unfinished one can be rejoined from the menu. */
    private fun leaveOnline() {
        onlineJob?.cancel()
        onlineJob = null
        judgeJob?.cancel()
        connection?.close()
        connection = null
        sync = OnlineSync()
        online = null
    }

    override fun onCleared() {
        stopJob()
        connectJob?.cancel()
        generateJob?.cancel()
        designJob?.cancel()
        leaveOnline()
        closeInferno()
        platform.deviceModels?.closeIdle()
    }

    private companion object {
        const val KEY_SOLVED = "solved_puzzles"
        const val KEY_ONLINE = "game"

        /** Trials passed in an online game, by its code. */
        const val KEY_TRIALS = "trials:"
        const val KEY_NAME = "player_name"
        const val KEY_TIPS = "tip_turns_left"
        const val KEY_APPEARANCE = "appearance"
        const val KEY_PLAYED = "ended_a_turn"

        /** How many of a newcomer's turns get the tip line. */
        const val TIP_TURNS = 6
        const val RECONNECT_MIN_MILLIS = 1_000L
        const val RECONNECT_MAX_MILLIS = 15_000L

        /** How long closing the app or the game waits for a turn on its way to the friend. Checking it takes up to three seconds. */
        const val LAST_TURN_MILLIS = 5_000L

        const val FORGED_AHEAD = 2

        fun formatSeconds(seconds: Int) = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
    }
}
