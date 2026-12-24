package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Puzzle
import com.andreaserick.multiversechess.engine.PuzzleCodec
import com.andreaserick.multiversechess.engine.PuzzleGenerator
import com.andreaserick.multiversechess.engine.PuzzleSolver
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.random.Random

/** How hard a puzzle is, judged by all its mates, not just the one it was made with. */
enum class Group(val title: String) {
    /** One timeline, and a mate that stays on its board. */
    ONE_BOARD("One board"),

    /** One timeline, and every mate travels through time. */
    THROUGH_TIME("Through time"),
    SEVERAL_TIMELINES("Several timelines"),
}

/** The puzzles every model gets. Made from a [seed], so anyone can make the same ones, or new ones nobody has seen. */
class PuzzleSet(val seed: Long, val puzzles: Map<Group, List<Puzzle>>) {
    /** Tells sets apart. */
    val hash: String by lazy {
        MessageDigest.getInstance("SHA-256").digest(encode().toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    fun encode(): String = buildString {
        appendLine(HEADER)
        appendLine("seed $seed")
        for ((group, list) in puzzles) {
            appendLine("group ${group.name} ${list.size}")
            appendLine(PuzzleCodec.encodeAll(list).trimEnd())
        }
    }.replace("\r\n", "\n")

    companion object {
        private const val HEADER = "puzzle set 1"
        private const val SOLVER_BUDGET = 200_000

        /** The set in [text]. Throws [IllegalArgumentException] if anything in it can't be read. */
        fun decode(text: String): PuzzleSet {
            val clean = text.replace("\r\n", "\n")
            val parts = clean.split(Regex("(?m)^(?=group [A-Z_]+ \\d+$)"))
            val head = parts.first().lines()
            require(head.first() == HEADER) { "This isn't a puzzle set." }
            val seed = requireNotNull(head.getOrNull(1)?.removePrefix("seed ")?.toLongOrNull()) { "The puzzle set has no seed." }
            val puzzles = parts.drop(1).associate { part ->
                val (_, name, size) = part.lineSequence().first().split(' ')
                val group = requireNotNull(Group.entries.firstOrNull { it.name == name }) { "Unknown puzzle group $name." }
                val list = PuzzleCodec.decodeAll(part.substringAfter('\n'))
                require(list.size == size.toInt()) { "Only ${list.size} of the $size puzzles in $name can be read." }
                group to list
            }
            require(puzzles.isNotEmpty()) { "The puzzle set is empty." }
            return PuzzleSet(seed, puzzles)
        }

        /** [perGroup] puzzles for each group. The number of [threads] changes only how long it takes. */
        fun generate(seed: Long, perGroup: Int, threads: Int): PuzzleSet {
            val found = Group.entries.associateWith { ArrayList<Puzzle>() }
            val executor = Executors.newFixedThreadPool(threads)
            try {
                // Attempts run side by side but are taken in order, so the set is always the same.
                val waiting = ArrayDeque<Future<Pair<Group, Puzzle>?>>()
                var next = 0L
                while (found.values.any { it.size < perGroup }) {
                    while (waiting.size < threads * 2) {
                        val i = next++
                        waiting += executor.submit(Callable { attempt(seed * 1_000_003 + i) })
                    }
                    val (group, puzzle) = waiting.removeFirst().get() ?: continue
                    val list = found.getValue(group)
                    if (list.size < perGroup) list += puzzle
                }
            } finally {
                executor.shutdownNow()
            }
            return PuzzleSet(seed, found)
        }

        private fun attempt(seed: Long): Pair<Group, Puzzle>? {
            val puzzle = PuzzleGenerator(Random(seed)).generate(1) ?: return null
            val start = puzzle.start()
            val mates = PuzzleSolver.matesWithin(start, SOLVER_BUDGET) ?: return null
            val group = when {
                start.timelines.size > 1 -> Group.SEVERAL_TIMELINES
                mates.any { mate -> mate.all { it.isSpatial } } -> Group.ONE_BOARD
                else -> Group.THROUGH_TIME
            }
            return group to puzzle
        }
    }
}
