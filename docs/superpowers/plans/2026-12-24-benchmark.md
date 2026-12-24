# Benchmark Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A command that scores language models on multiverse chess puzzles and games they play unaided.

**Architecture:** A new `:bench` JVM module on top of `:engine`. Text in and out (`Rules`, `PositionText`, `TurnReader`) is separate from judging (`Judge`, `PuzzleRun`, `GameRun`), from the providers (`Model`), and from files and reports (`RunFolder`, `Report`). Every question is a fresh conversation holding the whole position, so a run can stop and resume anywhere.

**Tech Stack:** Kotlin/JVM 17, `com.anthropic:anthropic-java:3.24.0`, `java.net.http`, `org.json` (already in the catalog), JUnit 5.

**Spec:** docs/superpowers/specs/2026-12-24-benchmark-design.md

## Global Constraints

- `:engine` keeps depending on nothing but the Kotlin standard library; `:app` behaves as before. Existing tests aren't changed or weakened.
- No shortlist, legal move or engine move ever reaches a model. No fallback to another model.
- API keys come only from environment variables and are never written to a file, a log or an error message.
- No live API call in tests: they use a scripted `Model` or a local `com.sun.net.httpserver.HttpServer`.
- Fixed values: 20 puzzles per group, 10 games, timeline limit 2 per player, 40 model turns per game, 32,000 output tokens, one retry, mate budget 500,000 positions.
- Code is in `bench/src/main/kotlin/com/andreaserick/multiversechess/bench/`, tests in the matching `src/test/kotlin` folder.
- Set `JAVA_HOME="C:/Users/andre/AppData/Local/Programs/Android Studio/jbr"`. Verify with `./gradlew verify`.

## Review Focus

- The reply mentions several turns while reasoning: only the last `TURN:` line counts (Task 2).
- A connection drops in the middle of a game: the next run continues that game, and the model isn't given a loss (Task 5).
- The folder holds results from another puzzle set or other model settings: the run refuses, rather than mixing them (Task 5).
- A correct mate the solver didn't list, or one played in another order: solved (Task 3).
- An error body from a provider that echoes the API key: the key isn't shown or saved (Task 4).

## Tasks

### Task 1: Read moves without giving hints (engine)

**Files:** Create `engine/.../engine/MoveText.kt`; modify `AiText.kt` (`PuzzleDrafts` uses it); test `MoveTextTest.kt`.

**Interfaces.** Produces:
```kotlin
sealed interface ReadMove {
    class Ok(val state: GameState, val move: Move) : ReadMove
    /** [problem] names no legal move; [detail] is the fuller message, which may. */
    class Wrong(val problem: String, val detail: String = problem) : ReadMove
}
object MoveText { fun read(state: GameState, text: String): ReadMove }
```

- [ ] Failing tests: from the initial position `e2e4`, `e4` and `L0 e2e4` give the same move; for `g1g3`, `problem` is `'g1g3' isn't legal.` and `detail` contains `f3`; for an ambiguous short move, `problem` contains neither candidate's from-square and `detail` contains both.
- [ ] Move `play`, `short`, `Played` and the three patterns out of `PuzzleDrafts` into `MoveText`; `PuzzleDrafts` shows `detail`, so its messages stay the same.
- [ ] `./gradlew :engine:test --tests '*MoveTextTest' --tests '*AiTextTest' --tests '*BoundaryAndFuzzTest'` passes; commit.

### Task 2: What a model reads and writes

**Files:** Create `bench/build.gradle.kts`, `Rules.kt`, `PositionText.kt`, `TurnReader.kt`; modify `settings.gradle.kts`, `gradle/libs.versions.toml`, root `build.gradle.kts` (`verify` depends on `:bench:test`); tests `PositionTextTest.kt`, `TurnReaderTest.kt`.

**Interfaces.** Produces:
```kotlin
object Rules { const val VERSION = 1; val SYSTEM: String; const val PUZZLE_TASK: String; fun gameTask(side: Side): String; fun retry(problem: String): String }
object PositionText { fun describe(state: GameState): String }
sealed interface ReadTurn { class Legal(val state: GameState) : ReadTurn; class Wrong(val problem: String) : ReadTurn }  // state: moves applied, not submitted
object TurnReader { fun read(state: GameState, reply: String): ReadTurn }
```
`Rules.SYSTEM` covers everything in the README's *How to play* for the six ordinary pieces, plus castling written as the king's move, promotion always to a queen, and the answer format: a last line `TURN: ` with the moves in order, separated by commas, as `e2e4`, `L+1 e2e4` or `L0 T3 c3 > L0 T2 c3`.

- [ ] Failing tests for `describe`: every board of every timeline appears once, with whose move it is; unmoved pawns, kings and rooks and the en passant square are listed; the timeline limit, active timelines and boards that must be played are stated; the text contains no `Notation.describe` of any legal move.
- [ ] Failing tests for `read`: the last of two `TURN:` lines wins; `**TURN:** e2e4` is read; no `TURN:` line, an illegal move, an unplayed present board and a king left capturable are each `Wrong` with their own problem, none naming a legal move; moves on two boards apply in the order given.
- [ ] Implement; `./gradlew :bench:test` passes; commit.

### Task 3: Judging puzzles and playing games

**Files:** Create `Model.kt` (interface only), `Judge.kt`, `PuzzleSet.kt`, `PuzzleRun.kt`, `GameRun.kt`; tests `JudgeTest.kt`, `PuzzleSetTest.kt`, `PuzzleRunTest.kt`, `GameRunTest.kt`.

**Interfaces.** Produces:
```kotlin
enum class Stop { COMPLETE, CUT_OFF, REFUSED }
class Reply(val text: String, val inputTokens: Long, val outputTokens: Long, val stop: Stop)
class Message(val fromModel: Boolean, val text: String)
fun interface Model { fun ask(system: String, messages: List<Message>): Reply }  // throws ModelUnavailable
class ModelUnavailable(message: String) : IOException(message)

enum class Verdict { MATE, NOT_MATE, UNJUDGED }
object Judge { fun mate(turn: GameState): Verdict }  // no threat: NOT_MATE; TurnSearch(500_000, maxOptionalMoves = 2)

enum class Group { ONE_BOARD, THROUGH_TIME, SEVERAL_TIMELINES }
class PuzzleSet(val seed: Long, val puzzles: Map<Group, List<Puzzle>>) { val hash: String; fun encode(): String
    companion object { fun decode(text: String): PuzzleSet; fun generate(seed: Long, perGroup: Int, threads: Int): PuzzleSet } }

class Exchange(val prompt: String, val reply: Reply, val problem: String?)
enum class PuzzleResult { SOLVED, NOT_MATE, ILLEGAL, CUT_OFF, REFUSED, UNJUDGED }
class PuzzleOutcome(val result: PuzzleResult, val exchanges: List<Exchange>)
object PuzzleRun { fun play(model: Model, puzzle: Puzzle): PuzzleOutcome }

enum class GameResult { WIN, LOSS, DRAW, UNFINISHED, LOSS_ILLEGAL, LOSS_CUT_OFF, LOSS_REFUSED }
class GameRecord(val side: Side, val seed: Long, val turns: List<String>, val exchanges: List<Exchange>, val result: GameResult?)
object GameRun { fun play(model: Model, record: GameRecord, save: (GameRecord) -> Unit): GameRecord }
```
`generate` tries seeds `seed * 1_000_003 + i` on several threads and accepts them in order of `i`, so the thread count never changes the set. A puzzle's group comes from all its mates, by the spec's definition. The computer plays ply `n` with `ComputerPlayer(Random(record.seed * 1_000 + n), thinkMillis = 86_400_000, threads = 1)`. A game's `turns` replay it completely.

- [ ] Failing tests, puzzles: a built-in puzzle's solution is `SOLVED`, and so is any other turn from `PuzzleSolver.mates`; a legal quiet turn is `NOT_MATE` after one question; illegal then right is `SOLVED` with two exchanges; illegal twice is `ILLEGAL`; `CUT_OFF` and `REFUSED` aren't retried; `ModelUnavailable` passes through.
- [ ] Failing tests, sets: `generate(7, 1, threads = 1)` and `threads = 4` give the same `hash`; encode and decode round-trip; each puzzle is in its right group.
- [ ] Failing tests, games: two games with the same seed and scripted replies are identical; two illegal turns are `LOSS_ILLEGAL`; the cap gives `UNFINISHED`; a model that throws on turn 3 leaves a saved record, and playing on from it gives the same game as one never interrupted.
- [ ] Implement; tests pass; commit.

### Task 4: The providers

**Files:** Create `ModelConfig.kt`, `ClaudeModel.kt`, `GeminiModel.kt`, `ServerModel.kt`, `Http.kt`; tests `ModelConfigTest.kt`, `ProvidersTest.kt`.

**Interfaces.** Produces:
```kotlin
class ModelConfig(val name: String, val provider: String, val model: String, val baseUrl: String?, val keyEnv: String?, val effort: String?,
    val maxTokens: Long, val extra: JSONObject?, val inputPrice: Double?, val outputPrice: Double?) {
    val fingerprint: String  // everything but the prices
    fun connect(env: (String) -> String?): Model
    companion object { fun readAll(json: String): List<ModelConfig> } }
```
- `anthropic`: the SDK's `messages().createStreaming` with `MessageAccumulator`, `fromEnv()` unless `keyEnv` is set, `effort` in `OutputConfig`, no `thinking`, temperature or fallbacks. Stop reasons: `max_tokens` is `CUT_OFF`, `refusal` is `REFUSED`.
- `gemini`: `generateContent`, key in `x-goog-api-key`; output tokens include `thoughtsTokenCount`; `MAX_TOKENS` is `CUT_OFF`; a blocked prompt or `SAFETY` is `REFUSED`.
- `openai`: `{baseUrl}/chat/completions`, for hosted and local servers; `finish_reason` `length` is `CUT_OFF`, `content_filter` is `REFUSED`. `extra` is merged into the body, as it is for Gemini; that's how a server that wants `max_completion_tokens` gets it.
- `Http` waits up to 30 minutes for an answer and tries 5 times on 408, 429, 5xx and dropped connections, honouring `Retry-After`. Then it throws `ModelUnavailable`, as it does at once for 400, 401, 403 and 404. Keys are blanked out of every message.

- [ ] Failing tests against a local server, for all three: the request carries the system text, messages and key; tokens and each `Stop` are read; 429 then 200 succeeds; 401 fails after one request; an error body echoing the key doesn't show it. Config: duplicate names, an unknown provider and a missing key are refused with a message naming the model.
- [ ] Check the SDK call against its current documentation; implement; tests pass; commit.

### Task 5: Running, resuming, reporting

**Files:** Create `RunFolder.kt`, `Report.kt`, `Main.kt`, `bench/models.example.json`; tests `RunFolderTest.kt`, `ReportTest.kt`, `MainTest.kt`.

**Interfaces.** Consumes everything above. Produces the commands:
```
./gradlew :bench:run --args="puzzles --seed 7 --out set.txt"
./gradlew :bench:run --args="run --models models.json --puzzles set.txt --out results/first"
```
Options: `--per-group 20`, `--games 10`. Models run side by side, each one question at a time. Before starting, `run` prints how many questions it may ask at most. The folder holds `run.json` (set hash, `Rules.VERSION`, limits, model fingerprints), one JSON file per puzzle and game with its transcript, and `results.md`, rewritten at the end. Files are written to a temporary name, then moved into place.

- [ ] Failing tests: a second run asks nothing already answered; `ModelUnavailable` leaves that item missing and reported as *not run*, and the next run asks it; a different set hash, rules version or fingerprint is refused by name; new models can be added to a folder.
- [ ] Failing tests, report: solved over judged per group, such as `7/20 (35%)`; `UNJUDGED` and *not run* are left out of the percentage and counted beside it; a draw and an unfinished game are half a point; illegal answers, cut-off answers, refusals and tokens are counted over all exchanges; cost is `–` without prices.
- [ ] Implement; tests pass; commit.

### Task 6: Try it and document it

**Files:** README (features, architecture, building), GLOSSARY, `docs/adr/0006-the-benchmark-gives-models-no-help.md`, `.gitignore` (`/results/`), `.github/workflows/ci.yml` (keep `bench/build/reports/`).

- [ ] Make a full set from seed 7 and check that every puzzle is solvable by reading its own solution through `TurnReader`.
- [ ] Run the whole command against a local scripted server: stop it halfway, resume, and read the transcripts and table by eye.
- [ ] Write the documentation; `./gradlew verify` passes; commit. A run with real models costs money, so it waits for the user.
