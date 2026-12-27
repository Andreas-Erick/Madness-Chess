# Possession Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stop the checkmate check from ever declaring a false mate, then add Possession, a mode where a capturing piece becomes what it took.

**Architecture:** `TurnSearch` keeps its fast search with one extra move, but only answers "no legal turn" after a search that allows as many extra moves as there are playable boards. Modes become a `Set<Mode>` carried by `GameMode` and `GameState`. Possession is one decision in `GameState.apply`, with a second version of the landing piece passed to `Quantum.measure`.

**Tech Stack:** Kotlin/JVM engine, Compose Multiplatform app (Android and Windows), Cloudflare Worker relay (JavaScript).

**Spec:** docs/superpowers/specs/2026-12-26-possession-design.md (background: docs/research/2026-12-26-checkmate-with-new-modes.md)

Paths: `E/` is `engine/src/main/kotlin/com/andreaserick/multiversechess/engine/`, `ET/` is `engine/src/test/kotlin/com/andreaserick/multiversechess/engine/`, `S/` is `shared/src/commonMain/kotlin/com/andreaserick/multiversechess/`, `ST/` is `shared/src/desktopTest/kotlin/com/andreaserick/multiversechess/`.

## Global Constraints

- Running out of budget or time is always "undecided", never mate or stalemate.
- Games without Possession behave and are saved exactly as before. Old saves and tickets load.
- Existing assertions aren't changed or weakened. Two exceptions: constructor arguments in Task 3, and `MadnessTest`'s maximum, which rises because there is a new mode.
- No new dependencies, no suppressions, no yellow. Nothing on screen moves or flashes that didn't before.
- Work on the branch `possession`. No push, merge, release or relay deployment.
- Full check: `./gradlew verify` and `npm --prefix relay test`. One engine test class: `./gradlew :engine:test --tests "*ClassName"`.

## Review Focus

- A pawn takes a half on the last rank and the half wasn't there: it promotes to a queen, never stays a pawn (Task 5).
- A puzzle that could be solved before can still be solved (Task 2).
- Undoing a capture gives the capturer its old type back (Task 5).
- A game saved in the middle of a turn, after a capture, reopens with the changed piece (Task 5).
- A relay that's too old for Possession: creating the game is refused and names the mode, instead of starting an ordinary game (Task 8).

---

### Task 1: No false mates

**Files:** Modify `E/TurnSearch.kt`, `E/GameState.kt` (`evaluateOutcome`), `E/Puzzle.kt`, `E/GameSession.kt` (`submitPuzzle`), `E/AiText.kt`, `bench/src/main/kotlin/com/andreaserick/multiversechess/bench/Judge.kt`, `README.md` ("Known simplifications"). Create `ET/BruteForce.kt`, `ET/CheckmateTest.kt`.

**Interfaces:**
- Produces: `class TurnSearch(nodeBudget: Int = 4_000, stop: () -> Boolean = { false })`: `maxOptionalMoves` is gone. `GameState.evaluateOutcome(nodeBudget: Int = 4_000): Outcome`. `PuzzleSolver` and `TurnWalker` keep their own `maxOptionalMoves`.
- Produces for tests: `class BruteForce(cap: Int) { fun hasLegalTurn(state: GameState): Boolean }` (throws `BudgetExceeded` past `cap` positions), `fun randomPosition(random: Random): GameState`, `fun randomStep(state: GameState, random: Random): GameState?`.

- [ ] **Step 1: Write `BruteForce.kt`.** `hasLegalTurn` tries every order of `allMoves()` with no pruning, judging only finished turns: true when `canSubmit && !isInCheck(sideToMove)`. It skips positions already seen, by each touched timeline's index, start, size and last two board fingerprints. `randomPosition`: one board, a king and 2 to 3 random other pieces a side (pawns only on ranks 2 to 7), all marked moved, `timelineLimit = random.nextInt(4)`. `randomStep`: a random legal turn from `TurnWalker(3_000, 1, order = …)` that prefers travel and captures, submitted; null if none.

- [ ] **Step 2: Write the failing tests in `CheckmateTest.kt`**

```kotlin
private fun board(vararg pieces: String) = Board.parse(*Array(8) { "........" }).with(
    pieces.map { p -> Square.parse(p.drop(1)) to Piece(
        PieceType.entries.first { it.letter == p[0].uppercaseChar() }, if (p[0].isUpperCase()) Side.WHITE else Side.BLACK, moved = true) })

/** White's only legal turns make two extra moves: the first wakes a timeline, the second pulls the present back. */
private val needsTwoExtra: GameState = board().let { empty ->
    val pawns = arrayOf("Pa1", "Pa2", "Pb1", "Pb2")
    GameState(mapOf(
        0 to Timeline(0, 4, listOf(board("Ka1", "ra8", "rb8", "kh8"))),
        -1 to Timeline(-1, 3, listOf(empty, board(*pawns), empty, board("Rd4", *pawns)), 0),
        -2 to Timeline(-2, 3, listOf(empty, empty, empty, board("Rf5")), 0),
        -3 to Timeline(-3, 1, listOf(empty), 0),
    ), Side.WHITE, timelineLimit = 4)
}

@Test fun `a turn that needs two extra moves is found`() {
    assertTrue(BruteForce(2_000_000).hasLegalTurn(needsTwoExtra))
    assertIs<TurnSearchResult.Found>(TurnSearch(2_000_000).findLegalTurn(needsTwoExtra))
    val claimed = GameSession(GameMode(timelineLimit = 4), state = needsTwoExtra).claimNoLegalTurn()
    assertEquals(Outcome.Ongoing, claimed.outcome)
}

@Test fun `running out of budget is never an ending`() {
    for (budget in listOf(1, 10, 100, 2_001, 3_000))
        assertNotEquals(TurnSearchResult.NoLegalTurn, TurnSearch(budget).findLegalTurn(needsTwoExtra), "budget $budget")
}
```

  And `the search agrees with brute force`: for seeds 0 until 400, up to 14 steps each, wherever `BruteForce(8_000)` settles a position, compare it with four searches: `TurnSearch(20_000)`; the exact stage called directly; and at the timeline limit `FixedBoardsSearch(20_000) { false }`. A search that runs out is skipped; any other disagreement fails with seed and step. The test must also assert at least 2,000 settled positions and at least 50 with no legal turn. If the counts fall short, raise the number of seeds, not the caps.

- [ ] **Step 3: Run** `./gradlew :engine:test --tests "*CheckmateTest"`. Expected: the first two tests fail with `NoLegalTurn` / `Checkmate(winner=BLACK)`.

- [ ] **Step 4: Change `TurnSearch`.** Order of stages inside `find`, for each value of `splits`:
  1. Quick walk, one extra move, `min(nodeBudget, 2_000)`. Found: return it.
  2. At the timeline limit, at the start of a turn: `FixedBoardsSearch`, exactly as now.
  3. Thorough walk, one extra move, `nodeBudget`, skipped if stage 1 already proved there's none with one. Found or Inconclusive: return it.
  4. `internal fun exact(start: GameState, splits: Boolean = false): TurnSearchResult`: thorough walk with `maxOptionalMoves = start.playableTimelines().size` and `nodeBudget`. Its answer is final. Skip it if that number is at most 1.

  Keep the rule that a budget of 2,000 or less never goes past stage 1, except that stage 1's "none" must still be confirmed by stage 2 or 4. Update the class comments: why the number of playable timelines is enough (each move uses up one, and new boards are the opponent's to play). Remove `maxOptionalMoves` from all callers listed above.

- [ ] **Step 5: Run** `./gradlew :engine:test :bench:test`. Expected: PASS, including `PuzzlesTest` and `PuzzleGeneratorTest`.

- [ ] **Step 6: README.** In "Known simplifications", replace "allowing at most one extra move on a non-present board (two when checking puzzles)" so it says every number of extra moves is searched before a game is ended.

- [ ] **Step 7: Commit** "Never end a game while a legal turn needs more than one extra move".

### Task 2: What the fix costs

**Files:** Create `ET/MateCostMeasurement.kt` (temporary, not committed). Append the numbers to `docs/research/2026-12-26-checkmate-with-new-modes.md`.

- [ ] **Step 1: Measure.** Play 60 computer games (`ComputerPlayer(Random(game), thinkMillis = 100, candidates = 20, deepened = 2, replies = 10)`), 20 each with `timelineLimit` 1, 4 and null, up to 80 turns. At every position the old search calls lost (a thorough `TurnWalker` with one extra move finds nothing), record what the new `TurnSearch` answers and how long it takes, at 2,000,000 positions with a 3-second stop, and at 60,000, 5,000 and 3,000 positions. Then do the same for the position after the solution of every puzzle in `Puzzles.all` and of 50 from `PuzzleGenerator`, at 60,000.
- [ ] **Step 2: Judge.**
  - Every puzzle solution must still be mate at 60,000. If one isn't, raise `Puzzle.VERIFY_BUDGET` to the smallest round number that passes, check that generating a puzzle is at most twice as slow as before, and run Task 1's tests again.
  - In games: if **any** position that was mate is now undecided at 2,000,000 positions and 3 seconds, **stop and bring the user the numbers** before Task 3.
  - At the computer's own budgets (5,000 and 3,000), report how many mates it no longer sees; don't change them without asking.
- [ ] **Step 3: Add the table** to the research note, delete the temporary file, commit "Measure what the safer checkmate check costs".

### Task 2b: A full search that settles long games

Added after Task 2 stopped: with no timeline limit, 4 of 11 mates came out undecided. The user chose a smarter last stage, and accepts the undecided cases if this doesn't work out.

**Files:** Modify `E/TurnSearch.kt`, `ET/CheckmateTest.kt`, `README.md` ("Known simplifications"), the comment on `GameSession.DEFAULT_TIMELINE_LIMIT`, `docs/research/2026-12-26-checkmate-with-new-modes.md`. Create test resources under `engine/src/test/resources/mates/`.

**Interfaces:** `TurnSearch.exact(start, splits)` keeps its signature and its meaning: its "none" is final.

**The idea, to be proved or corrected before it's built.** Threats only grow during a turn, so an extra move can only help by changing which boards must be played, or by turning a later move into a branch.

- A branch whose new timeline is active and ends before the present hands the present to the opponent. If it's safe, the turn is already legal, so one extra move was enough.
- Any other branch can only help by raising the mover's timeline count, which wakes dormant timelines of the opponent. Only a dormant timeline that ends before the present can pull it back.
- A move that doesn't branch can only help by making a later move branch.
- So the number of extra branches worth trying is bounded by how many are needed to wake such timelines. In most positions that's none, and the search with one extra move is already final.

- [ ] **Step 1: Write the argument down** in the research note: each claim, why it holds, and which facts about the game it relies on (moves only add boards, new boards are the opponent's to play). Look for counterexamples: timelines that wake with the mover to play, mandatory moves that branch, landing on a board the turn already advanced, Quantum splits and open measurements, a start in the middle of a turn. If the idea is wrong or incomplete, correct it; if it can't be made sound, stop and report BLOCKED.
- [ ] **Step 2: Write the failing tests.** The four saved positions from Task 2 (games 1, 9, 10 and 12, no limit) as resources, each settled by `TurnSearch(2_000_000)` within its budget. And brute force against the search on positions built to need several extra moves: timeline 0 mated in the present, 2 to 4 more timelines, some dormant and some ahead of the present, plain and with Quantum (there brute force must also try every split). Require at least 3,000 settled positions, at least 100 with no legal turn, and at least 10 whose legal turns all need two or more extra moves. The class may take up to 60 seconds.
- [ ] **Step 3: Implement the bound or pruning.** Keep it in `TurnSearch.kt`, small and explained. No new setting for callers.
- [ ] **Step 4: Check harder, outside the repository:** at least 200,000 such positions against brute force. Zero disagreements, or find the cause.
- [ ] **Step 5: Measure again** with Task 2's harness: the same games at every limit, the puzzles, and the four positions.
- [ ] **Step 6: Correct the README sentence and the comment** with the new numbers, add the table to the research note, run `./gradlew verify`, commit "Settle long games: skip extra moves that can't help".

**Done when** no mate in the brief's 60 games is undecided at 2,000,000 positions and 3 seconds. If the search is sound and better but some remain, that is accepted: keep it, report which, and say so in the README.

### Task 3: Modes as a set

**Files:** Create `E/Mode.kt`. Modify `E/GameSession.kt`, `E/GameState.kt`, `E/Quantum.kt`, `E/Inferno.kt`, `E/SavedGame.kt`, `S/online/RelayClient.kt`, `S/GameViewModel.kt`, `S/App.kt`, `S/ui/` (`MenuScreen`, `OnlineScreen`, `GameScreen`, `Madness`, `Wallpaper`), create `S/ui/Modes.kt`. Tests: constructor arguments only, plus `ET/MadnessTest.kt`, `ET/SavedGameTest.kt`, `ST/OnlineTicketTest.kt`.

**Interfaces — Produces:**

```kotlin
/** An optional rule that changes the game, each making it one level madder. [key] names it in saves and to the relay. */
enum class Mode { INFERNO, QUANTUM; val key: String get() = name.lowercase() }

GameMode(…, val modes: Set<Mode> = emptySet())      // replaces the inferno and quantum parameters
GameMode.inferno: Boolean; GameMode.quantum: Boolean // now derived from modes
GameMode.madness = 1 + modes.size; GameMode.MAX_MADNESS = 1 + Mode.entries.size
GameState(timelines, sideToMove, turnMoves, timelineLimit, modes: Set<Mode> = emptySet(), measurements)
GameState.quantum: Boolean                           // derived
GameState.initial(variant, timelineLimit, modes: Set<Mode> = emptySet())
Ticket.modes: Set<Mode>; Invitation.modes: Set<Mode>
RelayClient.create(variant, timelineLimit, side, name, modes: Set<Mode>)
// S/ui/Modes.kt
internal val Mode.label: String     // "Inferno", "Quantum"
internal val Mode.summary: String   // the menu's sentences, unchanged
internal val Mode.colour: Color     // Palette.inferno, Palette.quantum
internal fun ruleNames(modes: Set<Mode>): String   // " · Inferno · Quantum", in enum order
Wallpaper(title, modes: Set<Mode>, modifier); FloorPattern(modes: Set<Mode>)
```

- [ ] **Step 1: Write the failing tests:** `Mode.entries.map { it.key }` starts with `"inferno", "quantum"`; a game with both modes is saved with the mode line ending in ` inferno quantum`, exactly as today; `OnlineTicketTest` covers every subset of `Mode.entries`, and a ticket whose JSON lacks a mode's key decodes without that mode.
- [ ] **Step 2: Implement.** Every place that copies a `GameState` goes through one function, `internal fun GameState.copy(timelines = …, sideToMove = …, turnMoves = …, measurements = …): GameState`, which keeps everything else (`modes`, `timelineLimit`), so a later field can't be lost in one of them (`TurnSearch.kt`, `Quantum.kt`, `Inferno.kt` and `GameState.kt` build copies by hand today). JSON keeps one true/false key per mode. The menu shows one `ToggleRow` per mode by looping over `Mode.entries`, and keeps its choice in one `rememberSaveable` with a saver that stores the names.
- [ ] **Step 3: Update constructor arguments in tests** (`quantum = true` becomes `modes = setOf(Mode.QUANTUM)`, and so on), nothing else.
- [ ] **Step 4: Run** `./gradlew verify`. Expected: PASS. Compare the screenshots `ScreensTest` writes with ones from before this task: they must look the same.
- [ ] **Step 5: Commit** "Keep a game's modes in a set".

### Task 4: Possession in the engine

**Files:** Modify `E/Mode.kt` (add `POSSESSION` last), `E/GameState.kt`. Create `ET/PossessionTest.kt`. Modify `ET/MadnessTest.kt`, `ET/CheckmateTest.kt`, `ET/IncrementalCheckTest.kt`, `S/ui/Modes.kt` (so its `when`s compile; the wording is in Task 8).

**Interfaces — Produces:** `Mode.POSSESSION`; `internal fun GameState.typeAfter(mover: Piece, taken: Piece?, promotion: PieceType?): PieceType`: the taken piece's type if Possession is on, something was taken and neither piece is royal; otherwise `promotion ?: mover.type`. `apply` uses it with `capturedBy(move)`.

- [ ] **Step 1: Write the failing tests** in `PossessionTest.kt`. Positions have a white king on h1 and a black king on h8 unless the test needs otherwise.

| Test | Move | Expected |
|---|---|---|
| a pawn that takes a queen is a queen | Pd4xe5 (queen) | white queen on e5, `moved = true` |
| a queen that takes a pawn is a pawn, and can promote again | Qd1xd7, then d7-d8 on White's next turn | white pawn on d7, then white queen on d8 |
| a king never changes | Kh1xh2 (rook) | white king on h2 |
| a royal queen never changes, a common king does | Royal Queens pieces: Y takes a rook; C takes a rook | Y stays; C becomes a rook |
| capturing beats promoting | Pa7xb8 (knight); Pa7-a8 | white knight on b8; white queen on a8 |
| en passant counts | White pawn e5, black brawn d7-d5, exd6 | white brawn on d6, d5 empty |
| a rook made by possession can't castle | Ke1 and Rh1 unmoved; a knight takes a rook, becoming one | castling only with the original rook |
| the past isn't changed | a rook takes a knight one turn back | the new timeline's board has a white knight there; the past board is the same object as before |
| without the mode nothing changes | Pd4xe5 | white pawn on e5 |

- [ ] **Step 2: Extend the wide tests.** `CheckmateTest`'s comparison runs with and without Possession, and asserts at least 200 captures that changed a piece. `IncrementalCheckTest` runs every other game with Possession. Add a law over random games in every variant: no pawn or brawn ever stands on a first or last rank, and a move never changes the type of a royal piece or creates one. `MadnessTest`: `MAX_MADNESS` is 4, Inferno with Quantum is 3, all three are 4.
- [ ] **Step 3: Run** `./gradlew :engine:test`. Expected: the new tests fail on piece types.
- [ ] **Step 4: Implement**, run again, expected PASS. If brute force disagrees anywhere, stop and find out why; don't change the comparison.
- [ ] **Step 5: Commit** "Add Possession to the engine".

### Task 5: Possession with Quantum, the Inferno, saves and online play

**Files:** Modify `E/Quantum.kt` (`measure`), `E/GameState.kt` (its call). Create `ET/PossessionSessionTest.kt`. Modify `ET/PossessionTest.kt`, `ET/QuantumLawsTest.kt`.

**Interfaces — Produces:** `Quantum.measure(move, source, destination, left, reached, arrived: Piece, changed: Piece)`. `arrived` lands if nothing is taken; `changed` lands if the capture happens. A twin that becomes whole always has the old type. While a measurement is open, the board shows `arrived`.

- [ ] **Step 1: Write the failing tests.** Collect what `settle(seed)` gives for seeds 0 until 200; the set must be exactly:

| Position | Results |
|---|---|
| White rook d1 takes a half of a black queen on d5, twin on a5 | white queen d5, a5 empty / white rook d5, whole black queen a5 |
| Half of a white bishop on c1, twin f1, takes a black knight on g5 | white knight g5, f1 empty / black knight g5, whole white bishop f1 |
| White pawn a7 takes a half of a black knight on b8, twin c6 | white knight b8, c6 empty / white queen b8, whole black knight c6 |

  In `PossessionSessionTest.kt`: undoing Pd4xe5 (queen) puts a white pawn back on d4; saving after that capture but before ending the turn, then loading, gives a white queen on e5; with the Inferno, a white queen that became a pawn and is then taken gives `Soul(PAWN, WHITE)` with 1 trial; two online sessions with all three modes that replay 20 random games of events with the same rolls have equal boards after each.

  `QuantumLawsTest`: its random-game tests also run with Possession on.
- [ ] **Step 2: Run** `./gradlew :engine:test`. Expected: the Quantum rows fail on types. The session tests may already pass, since saves replay moves; keep them.
- [ ] **Step 3: Implement, run again:** PASS. **Step 4: Commit** "Make Possession work with the other modes".

### Task 6: The computer, the log and AI opponents

**Files:** Modify `E/ComputerPlayer.kt`, `E/Notation.kt`, `E/AiText.kt`. Test: `ET/PossessionTest.kt`.

**Interfaces — Produces:** `internal fun GameState.captureWorth(move: Move): Double`: without Possession, what `bestCaptureValue` counts today. With it, the taken piece's value plus (type afterwards minus type before), each scaled by presence as now. `bestCaptureValue` and `ordered` use it; the best is never below 0.

- [ ] **Step 1: Write the failing tests:** with Possession, `captureWorth` is 17.0 for a pawn taking a queen, -7.0 for a queen taking a pawn, and 5.0 for a king taking a rook; without it, 9.0, 1.0 and 5.0. `Notation.describe` gives `(L0 T1) d4xe5=Q`, `(L0 T1) Qd1xd7=P` and `(L0 T1) a7xb8=N`, but no `=` when the type stays the same or when either piece is a half. A computer that can take a protected pawn with its queen or a free rook with its knight takes the rook. `AiText.choosePrompt` contains "becomes the kind of piece it took" only with Possession on.
- [ ] **Step 2: Implement**, with this rule for the prompt: "This game has possession: a piece that captures becomes the kind of piece it took and stays on its own side. A pawn that takes a queen is a queen; a queen that takes a pawn is a pawn. Kings and royal queens never change. A pawn that captures on the last rank becomes what it took instead of promoting."
- [ ] **Step 3: Run** `./gradlew :engine:test`: PASS. **Step 4: Commit** "Teach the computer and the log about Possession".

### Task 7: Relay

**Files:** Modify `relay/src/protocol.js` (`validSettings`), `relay/src/index.js` (the settings it hands out, and the API comments), `relay/README.md`, `relay/test/relay.test.mjs`, `relay/test/room.test.mjs`.

**Interfaces — Produces:** `possession: boolean` wherever `quantum` appears in settings, invitations and `hello`. True only for a literal `true`. It adds no rolls.

- [ ] **Step 1: Write the failing tests:** `validSettings` keeps `possession: true`, turns `"yes"` or a missing value into false (the existing `deepEqual`s gain `possession: false`), and a room made with `{ possession: true }` shows it to host, invitation, guest and both `hello`s, with no `roll` on events.
- [ ] **Step 2: Implement, run** `npm --prefix relay test`: PASS. **Step 3: Commit** "Let the relay carry Possession".

### Task 8: The app and the documents

**Files:** Modify `S/ui/` (`Modes`, `Theme`, `Madness`, `Wallpaper`, `RulesDialog`), `S/online/RelayClient.kt`, `S/GameViewModel.kt`, `README.md`, `GLOSSARY.md`. Tests: `ST/OnlineTicketTest.kt`, `ST/ui/ScreensTest.kt`.

**Interfaces — Produces:** `Palette.possession = Color(0xFF3F8F8A)`; `internal fun requireModes(asked: Set<Mode>, known: Set<Mode>)` in `RelayClient.kt`, which throws `RelayException` with status `RULE_UNKNOWN` and a new field `unknown: Set<Mode>`.

- [ ] **Step 1: Write the failing tests:** `requireModes(setOf(INFERNO, POSSESSION), setOf(INFERNO))` throws with `unknown == setOf(POSSESSION)`, and equal sets don't throw. `ScreensTest` gains `possession`: a game with all three modes after `e2e4`, `d7d5`, `e4d5`.
- [ ] **Step 2: Implement.** Fixed wording:
  - Menu: "Possession", "A piece that captures becomes what it took. A pawn that takes a queen is a queen, and a queen that takes a pawn is a pawn."
  - Error: "The game server doesn't know Possession yet. Switch it off to play a friend.", with the unknown modes' names.
  - `madnessName`: 1 Strange, 2 Unhinged, 3 Raving mad, 4 Possessed.
  - Rules, new section "Possession": the rules from the spec, including royal pieces, the last rank, the Inferno and Quantum. "Madness" becomes: each mode adds one, with the four names.
  - Title: level 4 uses level 3's lettering. Backdrop: a third set of coloured squares in teal, chosen so it never overlaps the red and violet sets, and one more step of winding.
- [ ] **Step 3: README and GLOSSARY.** A Possession section after Quantum (needs a newer version than 2.1.0 on both sides online), the madness table with four levels, the feature list, and `Mode`, `Possession` and `Madness` in the glossary.
- [ ] **Step 4: Run** `./gradlew verify` and `npm --prefix relay test`: PASS. Look at the `possession` and `menu` screenshots, wide and narrow, light and dark: three switches fit, the teal is told apart from the green last-move mark and the blue targets, and nothing is clipped.
- [ ] **Step 5: Try it** in the PC app (`./gradlew :desktop:run`): switch on all three modes, take a piece, check the log, undo, save, reopen.
- [ ] **Step 6: Commit** "Bring Possession to the app".

### Task 9: One search decides endings

Approved by the user after Task 2b, which made `FixedBoardsSearch` a special case of `WholeTurnSearch`.

**Files:** Modify `E/TurnSearch.kt`, `ET/CheckmateTest.kt`, `ET/TurnRulesTest.kt`, `ET/QuantumLawsTest.kt`, and any comment that names `FixedBoardsSearch`.

- [ ] **Step 1: Measure** both searches at the timeline limit, on the same saved games (limits 1, 4 and 8, with and without Quantum and Possession), at 2,000,000 positions and 3 seconds, and at 5,000 and 3,000 positions. If `exact` leaves any more positions undecided at 2,000,000 and 3 seconds, stop: the old search stays, and the numbers go in the research note.
- [ ] **Step 2: Point the existing tests at `TurnSearch.exact`.** Every check stays as strict: the same positions, the same comparisons, the same expected answers. A comparison between the two searches becomes one between `exact` and `BruteForce`, where brute force settles the position, or between `exact` and the quick search's turns otherwise.
- [ ] **Step 3: Delete `FixedBoardsSearch`** and let `find` go from the quick search to `exact`. Run `./gradlew verify`: PASS.
- [ ] **Step 4: Commit** "Let one search decide every ending".

### Task 10: Break it, then fix what breaks

Asked for by the user: run the code-breaker audit on the finished project and fix everything it proves.

- [ ] **Step 1: Run the audit** (`/code-breaker`, whole project) and give the user its report.
- [ ] **Step 2: Plan the fixes** in a section here: one task for each group of breakages that share files, each with a test that fails first, plus the stress tests the audit suggests. Scenarios the audit rejects stay rejected.
- [ ] **Step 3: Build and review them** like the tasks above. No existing assertion is weakened; no relay deployment, push or release.

## Fixes from the audit

The audit found 10 breakages, all in code from before Possession; CB numbers are its own. `VM` is `shared/src/commonMain/kotlin/com/andreaserick/multiversechess/GameViewModel.kt`. Every fix starts with a test that fails without it.

### Task 11: Online progress and the view model's locks

**Files:** Modify `E/Inferno.kt`, `VM`. Test: `ET/InfernoProgressTest.kt`, `ST/GameViewModelTest.kt`, `ST/OnlineTicketTest.kt`.

- [ ] **CB-B1:** `InfernoProgress.follow` drops trials only when `next` has fewer souls than `previous`. `freeSouls` looks again when the session moved on during its search. Tests: following from no souls to one keeps `{0: 1}`, undo still drops; rejoining with saved trials `0 2` sends the piece's return.
- [ ] **CB-B3:** `startOnline` cancels a puzzle being generated or designed. Test: a slow design, then joining; the online game is still there and takes the friend's next event.
- [ ] **CB-B4:** `runInBackground` and `playOpponent` always end `thinking`; `tap`, `toggleSplit` and `deselect` do nothing while thinking about the player's own turn; `resign` stops the search. Tests: a tap during `claimNoLegalTurn()`, and resigning during the computer's turn.
- [ ] **CB-B5:** the saved game is offered unless the open session is itself saved on the device. Test: `joinFriend` with the player's own code before loading ends, then back.
- [ ] Commit "Keep trials, saves and turns when things happen out of order".

### Task 12: Joining twice, and a second online game

**Files:** Modify `relay/src/index.js`, `relay/src/protocol.js`, `relay/README.md`, `online/RelayClient.kt`, `VM`, `ui/InvitationScreen.kt`, the invite dialog. Test: `relay/test/room.test.mjs`, `relay/test/relay.test.mjs`, `ST/OnlineTicketTest.kt`, a screen test.

- [ ] **CB-B2:** joining sends `key`, a random string the app makes once for each code and keeps until the seat is taken, also across a restart. The relay stores it with the seat; the same key gets the same token and side back, and any other join gets 409. It must be a string of 16 to 64 letters, digits or hyphens, or it counts as missing. Joining without a key works as before, so older apps keep working; an older relay ignores the key.
- [ ] **CB-B6:** with another unfinished online game saved, accepting an invitation or starting an online game first says that game will be forgotten, in the words and form of "Forget this online game?". Nothing changes without one, or for reopening the same game.
- [ ] Test that a stored room without `possession`, `quantum` or `inferno` reads them as false.
- [ ] Commit "Let a join be repeated, and ask before forgetting an online game". Don't deploy.

### Task 13: The board on a phone held sideways

**Files:** Modify `ui/MultiverseLayout.kt`, `ui/GameScreen.kt`. Test: `ST/ui/CameraStatePropertyTest.kt`, `ST/ui/ScreensTest.kt`.

- [ ] **CB-A1:** `regions` leaves out an area lower than a fifth of the view; the card docks from 700 dp wide when the view is wider than high. The camera's scale is always positive and finite, and its offset finite, whatever covers the view. Tests: the 780x360 case; a property test over random sizes, covers, focuses and drags; screenshots at 740x360, 780x360 and 830x393 with system bars, all modes on. The card must not cover the slice buttons.
- [ ] Commit "Keep the board in view on a phone held sideways".

### Task 14: Model downloads and lists

**Files:** Modify `ai/DeviceModels.kt`, `ai/LanguageModel.kt`. Test: `ST/AppBoundaryAndLogTest.kt` or a new `ST/DeviceModelsTest.kt`.

- [ ] **CB-B7:** a complete `.part` file goes straight to the check, without a request. Tests: right bytes are installed; wrong bytes are deleted and reported as damaged.
- [ ] **CB-B8:** cancelling a stalled download ends within two seconds, and keeps what was downloaded.
- [ ] **CB-A2:** model lists of an unexpected shape, from a server or Gemini, give the entries that can be read, or none. Test: `{"data":["x"]}`, `{"data":[{"name":"x"}]}`, `{"data":[null]}`, `{"data":[{"id":7}]}`.
- [ ] Commit "Finish, pause and list models whatever the server answers".

### Task 15: Stress tests

**Files:** Create `ET/ModeMixPropertyTest.kt`, `ST/OnlineRejoinTest.kt`, `ST/GameViewModelMonkeyTest.kt`.

- [ ] **ModeMixPropertyTest:** seeded random games over all mixes of modes, the variants and limits none, 1, 4 and 99, with splits and freed souls: a save made mid-turn reads back the same and settles the same, and a White and a Black online session given the same events and rolls stay identical.
- [ ] **OnlineRejoinTest:** seeded online games with trials and rejoins at random moments: the rejoined session equals one that never left, trials for souls still in the Inferno are unchanged, and a piece that's earned returns on its owner's turn.
- [ ] **GameViewModelMonkeyTest:** seeded runs of 100 random actions, also with a puzzle being made and an invitation opened: afterwards nothing is still thinking or sending, no exception escaped, the save matches the session, and an online session is always its ticket's game.
- [ ] Each fails when the fix it guards is taken out, and each takes at most 15 seconds. Commit "Test games in every mix of modes, rejoins and random taps".
