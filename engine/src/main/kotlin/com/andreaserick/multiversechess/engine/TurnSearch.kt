package com.andreaserick.multiversechess.engine

sealed interface TurnSearchResult {
    /** [result] is the state after the legal turn's moves, ready to submit. */
    data class Found(val result: GameState) : TurnSearchResult
    data object NoLegalTurn : TurnSearchResult
    data object Inconclusive : TurnSearchResult
}

/**
 * Looks for any legal turn: one move on (or onto) each present board, plus any number of extra
 * moves elsewhere.
 *
 * One extra move is nearly always enough, so turns with at most one are searched first. But a turn
 * can need more (one to wake a timeline, another to pull the present back from it), so
 * [TurnSearchResult.NoLegalTurn] is only the answer once turns with any number are ruled out.
 *
 * A full turn can combine many moves across many boards, so each stage of the search is capped at
 * [nodeBudget] positions and reports [TurnSearchResult.Inconclusive] if it runs out, or if
 * [stop] returns true (checked at every position, so a long search can be cancelled).
 */
class TurnSearch(
    private val nodeBudget: Int = 4_000,
    private val stop: () -> Boolean = { false },
) {
    /**
     * A quick depth-first search usually finds a legal turn within a few positions. If it doesn't,
     * [exact] has the last word, or [FixedBoardsSearch] for a player who can't create timelines.
     * With the Quantum rule, only [exact] can say there's none, as it alone tries every split.
     */
    fun findLegalTurn(start: GameState): TurnSearchResult {
        val whole = find(start, splits = false)
        // Splits are many and seldom needed, so they're only tried once nothing else works.
        return if (start.quantum && whole == TurnSearchResult.NoLegalTurn) find(start, splits = true) else whole
    }

    /** [findLegalTurn], with [splits] also trying those that block attacks (see [blockingSplits]). */
    private fun find(start: GameState, splits: Boolean): TurnSearchResult {
        val quick = quick(start, splits)
        if (quick is TurnSearchResult.Found) return quick
        if (quick == TurnSearchResult.Inconclusive && nodeBudget <= QUICK_BUDGET) return quick
        if (start.atTimelineLimit(start.sideToMove) && start.turnMoves.isEmpty()) {
            val fixed = try {
                FixedBoardsSearch(nodeBudget, splits, stop).find(start)?.let { TurnSearchResult.Found(it) } ?: TurnSearchResult.NoLegalTurn
            } catch (_: BudgetExceeded) {
                TurnSearchResult.Inconclusive
            }
            // Finding none proves nothing with splits: only those that block an attack were tried,
            // and a split may help in another way, or block one that another board's move opens.
            if (!splits || fixed != TurnSearchResult.NoLegalTurn) return fixed
        }
        // With a single board to play, turns with one extra move are all there are, except with splits (as above).
        return if (!splits && quick == TurnSearchResult.NoLegalTurn && start.playableTimelines().size <= 1) quick else exact(start, splits)
    }

    /** Whether there's a legal turn with any number of extra moves (see [WholeTurnSearch]). */
    internal fun exact(start: GameState, splits: Boolean = false): TurnSearchResult = try {
        WholeTurnSearch(start, nodeBudget, splits, stop).find()?.let { TurnSearchResult.Found(it) } ?: TurnSearchResult.NoLegalTurn
    } catch (_: BudgetExceeded) {
        TurnSearchResult.Inconclusive
    }

    /** Looks for a legal turn with at most one extra move. */
    private fun quick(start: GameState, splits: Boolean): TurnSearchResult = try {
        val extra: (GameState) -> List<Move> = if (splits) { state -> state.blockingSplits() } else { _ -> emptyList() }
        TurnWalker(minOf(nodeBudget, QUICK_BUDGET), maxOptionalMoves = 1, onlyUsefulOptional = true, extraMoves = extra, stop = stop)
            .walk(start) { true }
            ?.let { TurnSearchResult.Found(it) }
            ?: TurnSearchResult.NoLegalTurn
    } catch (_: BudgetExceeded) {
        TurnSearchResult.Inconclusive
    }

    private companion object {
        const val QUICK_BUDGET = 2_000
    }
}

internal class BudgetExceeded : RuntimeException(null, null, false, false)

/**
 * Finds a legal turn when the side to move can't create timelines (it has reached the
 * [GameState.timelineLimit]). Then order no longer matters: landing on a board that was already
 * played would branch, so such moves simply aren't available, and a move elsewhere can't help (its
 * only use would be to enable a branch). A legal turn is just one move playing each present board
 * (from it, or jumping onto it), with no royal piece left capturable.
 *
 * That makes it a constraint problem, solved by playing the board with the fewest safe moves
 * first, rechecking the others after each move, and backing off as soon as one has none left.
 * Moves found losing stay losing below (threats only grow), so they're never checked twice.
 * Every move checked counts towards [nodeBudget].
 *
 * [WholeTurnSearch] covers all of this too, but tries moves in another order, and in some positions
 * runs out of budget or time where this one finds a turn (measured in
 * docs/research/2026-12-26-checkmate-with-new-modes.md).
 */
internal class FixedBoardsSearch(private val nodeBudget: Int, private val splits: Boolean = false, private val stop: () -> Boolean) {
    private var nodes = 0
    /** Sets of moves already explored: here the same moves in any order give the same position. */
    private val seen = HashSet<Set<Move>>()

    /** Whether the position the search started from was already in check. */
    private var startInCheck = false
    private var start: GameState? = null

    /** A legal turn from [start] (at the beginning of a turn), or null if there is none. */
    fun find(start: GameState): GameState? {
        this.start = start
        startInCheck = start.isInCheck(start.sideToMove)
        return search(start, start.mandatoryTimelines.toSet(), emptySet())
    }

    private fun search(state: GameState, open: Set<Int>, refutedAbove: Set<Move>): GameState? {
        if (open.isEmpty()) return state
        if (seen.size < MAX_REMEMBERED && !seen.add(state.turnMoves.toSet())) return null
        val all = if (splits) state.allMoves() + state.blockingSplits() else state.allMoves()
        val refuted = HashSet<Move>(refutedAbove)
        val safe = HashSet<Move>()
        // The moves that play one of the boards still to play without leaving a royal piece capturable.
        // Only the board with the fewest matters, so counting stops at the fewest so far.
        var fewest: List<Move>? = null
        for (l in open) {
            val end = state.timelines.getValue(l).end
            val moves = all.asSequence()
                .filter { move -> (move.from.l == l || (move.to.l == l && move.to.t == end && !move.isSpatial)) && !move.branches(state) }
                .filter { move ->
                    when (move) {
                        in safe -> true
                        in refuted -> false
                        else -> isSafe(state, move).also { if (it) safe += move else refuted += move }
                    }
                }
                .take(fewest?.size ?: Int.MAX_VALUE).toList()
            if (moves.isEmpty()) return null
            if (moves.size < (fewest?.size ?: Int.MAX_VALUE)) fewest = moves
        }
        for (move in fewest!!) {
            val played = setOf(move.from.l, move.to.l)
            search(state.apply(move), open - played, refuted.filterTo(HashSet()) { it.from.l !in played && it.to.l !in played })
                ?.let { return it }
        }
        return null
    }

    private fun isSafe(state: GameState, move: Move): Boolean {
        if (++nodes > nodeBudget || stop()) throw BudgetExceeded()
        return !state.apply(move).isInCheckAfter(state, parentInCheck = state === start && startInCheck)
    }
}

/**
 * Finds a legal turn from [start] whatever number of moves it takes, or proves there is none. It
 * relies only on moves adding boards for the opponent to play, each made from the board before it
 * and its place, and never changing one that exists.
 *
 * So the player's other moves can't touch what a move does, apart from two things that are settled
 * before anything is tried: whether it branches, and which place its new timeline then takes. With
 * both, a move is a [Play], which adds the same boards in any turn. A turn is a set of plays that
 * use each timeline once and fill the places for new timelines in order. Threats only grow as
 * plays are added, so one that loses beside some of a turn's plays loses beside all of them.
 *
 * How many timelines a turn creates decides which are active, and with that all it has to do: play
 * the earliest boards among those ([must]), or start an active timeline before them. Whatever else
 * it plays can be left out, except a move that takes a timeline's latest board out of the way for a
 * play that branches from it. A last new timeline that changes nothing about which boards must be
 * played can be left out too, unless it's itself what plays one or comes before them.
 *
 * What a turn has to do is searched like in [FixedBoardsSearch]: whatever has the fewest safe plays
 * comes first. Every play checked counts towards [nodeBudget]. The proof is in
 * docs/research/2026-12-26-checkmate-with-new-modes.md.
 */
internal class WholeTurnSearch(
    private val start: GameState,
    private val nodeBudget: Int,
    splits: Boolean,
    private val stop: () -> Boolean,
) {
    /** [move], creating the turn's [branch]th new timeline, or none if that's 0. */
    private data class Play(val move: Move, val branch: Int)

    /**
     * What a turn still has to do: create its new timelines [branches], and play the timelines
     * [open], each before the new timeline it's mapped to.
     */
    private class Todo(val open: Map<Int, Int>, val branches: Set<Int>)

    private var nodes = 0
    private val direction = if (start.sideToMove == Side.WHITE) 1 else -1
    private val created = if (start.sideToMove == Side.WHITE) start.whiteTimelines else start.blackTimelines
    private val createdByOpponent = start.timelines.size - 1 - created
    private val playable = start.playableTimelines().associate { it.index to it.end }
    private val moves = start.allMoves() + if (splits) everySplit() else emptyList()
    private val from = moves.groupBy { it.from.l }
    private val onto = moves.filter { landsOnLatest(it) }.groupBy { it.to.l }
    private val jumps = moves.filter { !it.isSpatial }

    /** Plays that lose whatever else is played. */
    private val hopeless = HashSet<Play>()

    /** The new timeline that only some moves may create, if any, and which moves those are. */
    private var restricted = 0
    private var restriction: (Move) -> Boolean = { true }

    fun find(): GameState? {
        if (start.isInCheck(start.sideToMove)) return null
        val room = start.timelineLimit?.let { maxOf(0, it - created) } ?: Int.MAX_VALUE
        var before: Set<Int>? = null
        // Each move that creates a timeline leaves from a different one.
        for (count in 0..minOf(room, jumps.distinctBy { it.from.l }.size)) {
            val must = must(count)
            // If one timeline more changes nothing, the turns to look at are those that need it.
            val same = must == before
            before = must
            if (must.isEmpty()) {
                if (!same) search(count, must)?.let { return it }
                continue
            }
            search(count, must, if (same) count else 0) { it.from.l in must }?.let { return it }
            // Or an active new timeline starts before the boards that must be played.
            val present = playable.getValue(must.first())
            for (early in (if (same) count else 1)..minOf(count, createdByOpponent + 1 - created)) {
                search(count, emptySet(), early) { it.to.t + 1 < present }?.let { return it }
            }
        }
        return null
    }

    /** The timelines that stop a turn which creates [count] timelines from ending, or none if the present is the opponent's. */
    private fun must(count: Int): Set<Int> {
        val active = start.timelines.values.filter { timeline ->
            val l = timeline.index * direction
            if (l >= 0) l <= createdByOpponent + 1 else -l <= created + count + 1
        }
        val present = active.minOf { it.end }
        return active.filter { it.end == present && it.index in playable }.mapTo(HashSet()) { it.index }
    }

    private fun search(count: Int, open: Set<Int>, restricted: Int = 0, restriction: (Move) -> Boolean = { true }): GameState? {
        this.restricted = restricted
        this.restriction = restriction
        return search(start, emptyList(), Todo(open.associateWith { count + 1 }, (1..count).toSet()), hopeless)
    }

    /** A legal turn with [played], whose boards [state] has, and plays that do what's left [todo], or null; [losing] ones are skipped. */
    private fun search(state: GameState, played: List<Play>, todo: Todo, losing: MutableSet<Play>): GameState? {
        if (todo.open.isEmpty() && todo.branches.isEmpty()) return inOrder(played)
        val used = HashMap<Int, Int>()
        for ((move, branch) in played) {
            used[move.from.l] = branch
            if (branch == 0) used[move.to.l] = 0
        }
        // Each timeline still to create takes a move from one not used yet.
        if (jumps.filter { it.from.l !in used }.distinctBy { it.from.l }.size < todo.branches.size) return null

        fun fits(play: Play): Boolean {
            val (move, branch) = play
            if (move.from.l in used || branch >= (todo.open[move.from.l] ?: Int.MAX_VALUE)) return false
            if (branch == 0) return move.isSpatial || move.to.l !in used
            if (branch == restricted && !restriction(move)) return false
            // Only branches from a latest board that's been played by then.
            return !landsOnLatest(move) || (used[move.to.l] ?: 0) < branch
        }
        fun plays(move: Move) = sequence {
            if (move.isSpatial || landsOnLatest(move)) yield(Play(move, 0))
            if (!move.isSpatial) for (branch in todo.branches) yield(Play(move, branch))
        }
        val safe = HashMap<Play, GameState>()
        fun isSafe(play: Play): Boolean {
            if (play in safe) return true
            if (play in losing) return false
            if (++nodes > nodeBudget || stop()) throw BudgetExceeded()
            val after = state.with(play)
            return if (after.isInCheckAfter(state, parentInCheck = false)) {
                losing += play
                false
            } else {
                safe[play] = after
                true
            }
        }

        val tasks = todo.open.keys.map { l -> from[l].orEmpty().asSequence().flatMap(::plays) + onto[l].orEmpty().asSequence().map { Play(it, 0) } } +
            todo.branches.sortedBy { it != restricted }.map { branch -> jumps.asSequence().map { Play(it, branch) } }
        var fewest: List<Play>? = null
        for (task in tasks) {
            // Counting stops at the fewest so far.
            val options = task.filter { fits(it) && isSafe(it) }.take(fewest?.size ?: Int.MAX_VALUE).toList()
            if (options.isEmpty()) return null
            if (options.size < (fewest?.size ?: Int.MAX_VALUE)) fewest = options
        }
        for (play in fewest!!) {
            val (move, branch) = play
            val open = todo.open - move.from.l - (if (branch == 0) setOf(move.to.l) else emptySet())
            val needed = if (branch > 0 && landsOnLatest(move) && move.to.l !in used) mapOf(move.to.l to minOf(branch, open[move.to.l] ?: branch)) else emptyMap()
            search(safe.getValue(play), played + play, Todo(open + needed, todo.branches - branch), HashSet(losing))?.let { return it }
        }
        return null
    }

    private fun landsOnLatest(move: Move) = !move.isSpatial && playable[move.to.l] == move.to.t && move.to.l != move.from.l

    /** This position with the boards [play] adds, which are the same whatever was played before it. */
    private fun GameState.with(play: Play): GameState {
        val (move, branch) = play
        // Stand-ins for the timelines created before this one and the move that played the board it branches from.
        val standIn = start.timelines.getValue(move.from.l)
        val before = start.timelines.toMutableMap()
        for (i in 1 until branch) before[direction * (created + i)] = standIn
        if (branch > 0 && landsOnLatest(move)) before[move.to.l] = before.getValue(move.to.l).let { it.appended(it.last) }
        val made = copy(timelines = before, turnMoves = emptyList(), measurements = emptyList()).apply(move)
        val changed = listOf(move.from.l, if (branch > 0) direction * (created + branch) else move.to.l)
        return copy(
            timelines = timelines + changed.associateWith { made.timelines.getValue(it) },
            measurements = measurements + made.measurements,
        )
    }

    /** The position after [played], in an order that makes each do what it was meant to: those that create a timeline last. */
    private fun inOrder(played: List<Play>): GameState = played.sortedBy { it.branch }.fold(start) { state, play -> state.apply(play.move) }

    private fun everySplit(): List<Move> = start.playableTimelines().flatMap { timeline ->
        timeline.last.pieces().flatMap { (square, _) ->
            val piece = Pos(timeline.index, timeline.end, square.x, square.y)
            val squares = start.splitsFrom(piece)
            squares.flatMap { a -> squares.filter { b -> Quantum.isFirst(a, b) }.map { b -> Move(piece, piece.copy(x = a.x, y = a.y), split = b) } }
        }
    }
}

/** Positions a [TurnWalker] remembers at most, so even an unlimited search has bounded memory. */
private const val MAX_REMEMBERED = 200_000

/**
 * Walks the ways to complete a turn from a position and reports each legal one (submittable, with
 * no king left capturable).
 *
 * The present boards are tried in every order, because order changes what a move does: a piece
 * sent to another present board advances that timeline if the board hasn't been played yet, but
 * branches a new timeline from it if it has. Up to [maxOptionalMoves] moves on other boards may
 * come at any point, but aren't added to a finished legal turn unless [extendLegalTurns]. A
 * position reached by different orders is explored once.
 *
 * A partial turn that already leaves a royal piece capturable is abandoned: further moves can't
 * help. A threat comes from a board the opponent can play, which this turn can't touch, against a
 * board that already exists, which can't change; and new boards only ever extend a line of attack,
 * since before they existed it ended there.
 *
 * With [onlyUsefulOptional], for finding whether any legal turn exists, moves on other boards are
 * only tried if they could make one possible. Such a move can't change which boards must be played
 * (unless it branches), can't remove a threat, and can't open a path for a later move, since the
 * mover's pieces only travel through boards with the mover to move. What it can do is branch a new
 * timeline, which may pull the present back; or leave behind a timeline's latest board that
 * another move lands on, which then branches instead of continuing that timeline. Other moves
 * elsewhere are skipped.
 *
 * [extraMoves] gives moves to try at a position besides [GameState.allMoves], such as splits.
 * [order] sorts each position's moves to choose which are tried first.
 * Throws [BudgetExceeded] after expanding [nodeBudget] positions, or once [stop] returns true.
 */
internal class TurnWalker(
    private val nodeBudget: Int,
    private val maxOptionalMoves: Int,
    private val extendLegalTurns: Boolean = false,
    private val onlyUsefulOptional: Boolean = false,
    private val extraMoves: (GameState) -> List<Move> = { emptyList() },
    private val order: (GameState, List<Move>) -> List<Move> = { _, moves -> moves },
    private val stop: () -> Boolean = { false },
) {
    /** Positions expanded so far. */
    internal var nodes = 0
        private set

    /** Positions already explored, with the most optional moves they had left then. */
    private val seen = HashMap<List<Long>, Int>()

    /** Legal turns already reported. */
    private val reported = HashSet<List<Long>>()

    /** The timelines at the start of the turn. */
    private var origin: Map<Int, Timeline> = emptyMap()

    /**
     * Calls [visit] with each legal turn (the state after its moves) until it returns true, and
     * returns that state, or null once every turn has been visited.
     */
    fun walk(start: GameState, visit: (GameState) -> Boolean): GameState? {
        origin = start.timelines
        // Below the start, a position is checked against the one it came from, which wasn't in
        // check (or the walk would have turned back), so only the start needs a full check.
        val inCheck = start.isInCheck(start.sideToMove)
        if (inCheck && start.turnMoves.isNotEmpty()) return null
        return walk(start, null, inCheck, maxOptionalMoves, visit)
    }

    /** [state], reached from [parent] (null at the start) whose check was [parentInCheck]. */
    private fun walk(
        state: GameState,
        parent: GameState?,
        parentInCheck: Boolean,
        optionalLeft: Int,
        visit: (GameState) -> Boolean,
    ): GameState? {
        val key = state.turnKey()
        if ((seen[key] ?: -1) >= optionalLeft) return null
        // Remembering positions only saves time; past a point, stop to keep memory bounded.
        if (seen.size < MAX_REMEMBERED) seen[key] = optionalLeft
        if (++nodes > nodeBudget || stop()) throw BudgetExceeded()
        if (parent != null && state.isInCheckAfter(parent, parentInCheck)) return null
        // Positions below this one are checked against it: past the start, it isn't in check.
        val inCheck = parent == null && parentInCheck

        val mandatory = state.mandatoryTimelines
        if (mandatory.isEmpty() && state.canSubmit) {
            if (reported.add(key) && visit(state)) return state
            if (!extendLegalTurns) return null
        }
        if (mandatory.isEmpty() && optionalLeft == 0) return null
        val required = mandatory.associateWith { state.timelines.getValue(it).end }
        val all = state.allMoves() + extraMoves(state)
        val (advancing, optional) = all.partition { move ->
            move.from.l in required || required[move.to.l] == move.to.t
        }
        val tried = when {
            optionalLeft == 0 -> emptyList()
            onlyUsefulOptional -> usefulOptional(state, all, optional)
            else -> optional
        }
        for (move in order(state, advancing)) {
            walk(state.apply(move), state, inCheck, optionalLeft, visit)?.let { return it }
        }
        for (move in order(state, tried)) {
            walk(state.apply(move), state, inCheck, optionalLeft - 1, visit)?.let { return it }
        }
        return null
    }

    /** The moves in [optional] that could help complete a legal turn (see [onlyUsefulOptional]). */
    private fun usefulOptional(state: GameState, all: List<Move>, optional: List<Move>): List<Move> {
        fun continues(move: Move) = move.to.l != move.from.l && state.timelines.getValue(move.to.l).end == move.to.t

        // For each timeline, the timelines with a move landing on its latest board.
        val landers = HashMap<Int, MutableSet<Int>>()
        for (move in all) if (continues(move)) landers.getOrPut(move.to.l) { HashSet() } += move.from.l
        return optional.filter { move ->
            if (move.branches(state)) return@filter true
            // It advances its own timeline (and a jump, the one it lands on): useful only if a move
            // from a board still playable afterwards lands on a latest board it leaves behind.
            val advanced = if (move.isSpatial) setOf(move.from.l) else setOf(move.from.l, move.to.l)
            advanced.any { l -> landers[l]?.any { it !in advanced } == true }
        }
    }

    /**
     * Identifies a position within a turn by the timelines its moves have touched: each gains at
     * most one board per turn, so its index, end and latest board determine it. Boards are kept
     * as fingerprints, so remembering many positions stays cheap however big the multiverse is.
     * With open measurements, the boards each can leave count too: those shown don't tell, for
     * one, what stood where a half lands.
     */
    private fun GameState.turnKey(): List<Long> = buildList {
        for (l in timelineIndices) {
            val timeline = timelines.getValue(l)
            if (origin[l] === timeline) continue
            add(l.toLong())
            add(timeline.end.toLong())
            add(timeline.last.fingerprint())
        }
        // Sorted, so the order of the moves doesn't matter: no two leave from the same timeline.
        for (measurement in measurements.sortedBy { it.results.first().boards.keys.first().l }) addAll(measurement.fingerprints())
    }
}
