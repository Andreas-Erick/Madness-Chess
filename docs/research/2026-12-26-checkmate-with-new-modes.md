# Keeping checkmate reliable with new modes

Date: 2026-12-26. The research itself changed no product code; "Ruling out any number of extra moves" describes a
search built from it afterwards. Code references are to commit `00bc7b2`,
in `engine/src/main/kotlin/com/andreaserick/multiversechess/engine/` unless a path is given.

**Verified** means run or read directly in code. **Inferred** means reasoned, not run.

## Summary

1. The current search can declare a **false checkmate** today, with no new mode (verified, below).
2. All five rule-changing modes can keep the present search sound if they obey one law: **an effect may only
   shape a board as it's made, using that board, the board before it, its place, and facts fixed before the turn
   began.** It may never alter an existing board or look at other boards.
3. A prototype of the five modes under that law agreed with a brute-force search in all 32 combinations. The
   Grandfather Paradox as first worded (the piece vanishes at once) produced false checkmates.
4. Amnesia changes nothing about the result, only what a player is told.
5. Quantum with the new modes was not prototyped. It needs the most new work, above all with Treachery.

## 1. How detection works today

`TurnSearch.findLegalTurn` looks for one legal turn (`TurnSearch.kt:28`). None found, with a royal piece
threatened if the player passed, is checkmate; without a threat, stalemate (`GameSession.kt:524`,
`GameState.kt:281`). It runs in stages (`TurnSearch.kt:35-49`):

| Stage | When | Limit |
|---|---|---|
| Quick depth-first walk | always | 2,000 positions (`TurnSearch.kt:62`) |
| `FixedBoardsSearch` | the player can't create timelines | the caller's budget |
| Thorough walk, passing losing moves down | otherwise | the caller's budget |
| All again with blocking splits | Quantum, nothing found | the caller's budget |

### What the proof relies on

| # | Assumption | Where |
|---|---|---|
| A1 | Moves only add boards; an existing board never changes | `TurnSearch.kt:143-146`, `GameState.kt:235-239` |
| A2 | Every added board has the opponent to move, so the mover can't use it this turn | `TurnSearch.kt:150-151`, `GameState.kt:235` |
| A3 | So threats only grow in a turn, and a partial turn in check can be dropped | `TurnSearch.kt:143`, `:221` |
| A4 | A new threat starts on, crosses or lands on a new board | `GameState.kt:236-239`, `:254` |
| A5 | A move that lost above still loses below, unless its destination advanced or branch numbers shifted | `TurnSearch.kt:156-163`, `:277` |
| A6 | An extra move helps only by branching, or by leaving behind a board another move lands on | `TurnSearch.kt:148-154`, `:285` |
| A7 | Index, end and latest board identify each touched timeline | `TurnSearch.kt:300-313` |
| A8 | At the timeline limit, order doesn't matter and extra moves can't help | `TurnSearch.kt:69-73` |
| A9 | Danger to a king is always a capture the opponent could make | `GameState.kt:186`, `:229` |
| A10 | A split helps only by blocking two attacks at once | `TurnSearch.kt:30`, `Quantum.kt:248-253` |
| A11 | One extra move is enough | `TurnSearch.kt:20` |

### Budgets and "undecided"

- After each turn: 2,000,000 positions or 3 seconds (`GameSession.kt:557-558`). Running out leaves the game going,
  marked undecided (`GameSession.kt:513`); the player can then ask for an unlimited search (`GameSession.kt:381`).
- Puzzles use 60,000 positions and two extra moves (`Puzzle.kt:27`, `:35`). The computer uses 5,000 and 3,000 to
  spot mates (`ComputerPlayer.kt:251-252`). In all of these, running out never counts as mate.
- Online, the other device checks a claimed ending, but accepts it if its own search runs out
  (`GameSession.kt:488-490`).

### A11 is false: an existing bug

Verified on an unmodified copy of the engine, with a hand-made position:

- White's only present board is mated. White has two more pieces on inactive timelines ahead of the present.
- Playing **two** extra moves (a branch that wakes one of Black's dormant timelines, then a second branch that
  wakes an earlier one) pulls the present back and makes a legal turn.
- `TurnSearch` with one extra move says there is no legal turn. With two, it finds one. So does brute force.
- `claimNoLegalTurn()` returned `Checkmate(winner=BLACK)`, although the README says it "searches every turn"
  (`README.md:649`). The one-move limit itself is listed as a known simplification (`README.md:646-647`).

I didn't show that the position can arise in play. In about 33,000 random plain positions that brute force
settled, it never happened. In a first run of the prototype it did, once in each of the eight combinations that have both
Crumbling and Treachery, and allowing more extra moves fixed every case.

An independent engine documents the same trap, with a position where every legal turn needs two extra moves
([optional-moves.md](https://github.com/ftxi/5dchess_engine/blob/8b36690aef95d4846bd9905f69acd2c85d6cf2de/docs/reports/optional-moves.md),
"Advancing a newly activated timeline"). A safe bound exists: a turn has at most as many moves as there were
timelines at its start
([mechanics, 10.5](https://github.com/ftxi/5dchess_engine/blob/8b36690aef95d4846bd9905f69acd2c85d6cf2de/docs/5d-chess-mechanics.md)).

### Ruling out any number of extra moves

Added after the extra-move limit was fixed. `TurnSearch.exact` now runs `WholeTurnSearch`, whose "none" is final.
This is why. M is the player to move, O the opponent, and "end" a timeline's latest board.

**Facts relied on.** Nothing else about the rules is used:

- F1. A move only adds boards, and each has O to move. It never changes a board.
- F2. What is on an added board depends only on the move, the board before it, its place (timeline and time) and facts
  fixed before the turn. This is the law above: an effect only shapes a board as it's made.
- F3. M's pieces move from latest boards with M to move, through and onto boards with M to move. O's captures start,
  pass and land on boards with O to move. A piece can go no further where a board is missing.
- F4. New timelines are numbered in order. Which are active, and so the present, follows from the two counts and the ends.
- F5. At the start of a turn, the present has M to move.

**The argument.**

1. *A turn is a set, not a sequence.* By F1 and F3 all of M's moves already exist when the turn starts, and none
   blocks another except by using up its timeline. A move can only differ in whether it branches, and in the number
   of its new timeline. With both fixed it's a **play**, and by F2 it adds the same boards whatever else is played.
2. *Which sets are turns.* Each timeline is played at most once, from it or onto its latest board. The new timelines
   take the next numbers, one play each. A play that branches from a latest board needs that board's timeline played
   first: by a play that doesn't branch, or by one with a lower number. So the plays that don't branch can always go
   first, then the others by number, and no other order needs trying.
3. *Threats only grow.* A bigger set of plays has all the boards of a smaller one. By F1 and F3 every capture O had is
   still there. So plays that lose together lose in every turn that has them, and one that loses alone is hopeless.
   This now holds for branches too, because their number is part of the play.
4. *What a turn has to do.* Say it makes `n` timelines. By F4 that fixes which old timelines are active. Take the
   earliest of their ends. If O is to move there, any safe set with `n` branches is a legal turn. If M is, call the
   active timelines that end there `must(n)`. Then the turn is legal exactly if it plays all of `must(n)`, or if one
   of its new timelines is active and starts earlier. (Playing them leaves the present one half-move later, with O to
   move: the other ends with M to move are at least two later.)
5. *Everything else can go.* Drop each play that doesn't branch, doesn't play one of `must(n)` and doesn't clear a
   latest board for a branch. No number changes, so by 3 and 4 the rest is still a legal turn.
6. *The last branch must earn its place.* If `must(n)` is the same as `must(n - 1)`, and the last new timeline neither
   comes from one of `must(n)` nor is the early active one, drop it too. Nothing depends on the last one, so what is
   left is a legal turn with `n - 1`. Repeating this, it's enough to look at turns whose last branch does one of
   those things or changes `must`.
7. For each `n` that leaves a finite list of jobs: play these timelines, fill these numbers. Every job must be done by
   exactly one play, so trying each play for one job, then for the next, reaches every such turn. If some job has no
   safe play left, nothing below can work, by 3.

`n` is at most the number of timelines with a piece that can leave them, and at most what the timeline limit leaves.

**What was wrong with the first idea.** It said an extra branch can only help by waking a dormant timeline. It can
also help by **taking a number**. White's king may be safe on the third new timeline but not on the first or second,
so two pointless branches elsewhere save it, with no timeline woken. `CheckmateTest` has two such positions. Several
present boards may also each need a latest board cleared before they can branch from it. So dormant timelines give no
bound on the number of extra moves; steps 4 to 6 replace it. Its other parts were right: a safe branch
that is active and early ends the turn, unless it wakes something earlier still, which `must(n)` covers.

**Cases checked on purpose:** timelines that wake with M to move (they join `must(n)`), present boards whose moves
branch, landing on a board the turn already played, a start in the middle of a turn (F1 to F4 hold from there), and
open measurements (a play's results depend only on its own boards, and the check test tries them all). With Quantum
every split is a play, so this search doesn't need A10. The quicker searches before it do: they only try splits that
block an attack. So with Quantum their "none" is never final, and this search always has the last word.

**Checks outside the repository**, all against brute force that tries every move and split in any order:

| Positions | Settled by brute force | No legal turn | Need 2 or more extra moves | Wrong |
|---|---|---|---|---|
| King mated in the present, 2 to 4 more timelines | 393,217 | 32,786 | 2,188 | 0 |
| The same with Quantum (5,326 need a split) | 183,275 | 10,430 | 593 | 0 |
| The same, starting in the middle of a turn, plain and Quantum | 197,899 | 19,288 | 178 | 0 |
| Kings on several boards, plain and Quantum | 291,854 | 19,081 | 58 | 0 |

Both `exact` and the whole search settled every one. 33,755 more positions were too big for brute force. A copy of the
engine where pieces vanish, change type or change sides depending on their board, the board before it and its place
gave 296,399 more settled positions, also without a wrong answer: so the argument needs no more than F2.
With Quantum and effects like those, the whole search was wrong in 210 of 90,671 positions while it still trusted the
quicker searches. Since `exact` has the last word: 0 of 280,229.

**Cost**, on the games of the cost measurement (computer against itself, up to 80 turns, 2,000,000 positions and 3
seconds). "Before" is the search that allowed many extra moves without this argument:

| | Before | Now |
|---|---|---|
| The 30 mates of the 60 games (limits 1, 4, none) | 26 proved, 4 undecided | 30 proved |
| The four long games without a limit | 1 proved in 2.9 s, 3 undecided | all proved, at most 0.2 s |
| 23 more mates at limits 4 and 8 | 23 proved, slowest 2.4 s | 23 proved, slowest 0.5 s |
| Those 30 mates, 60,000 positions | 25 proved | 30 proved |

The games were then played again (they differ, since the computer thinks for a fixed time):

| Limit | Games | Positions | Mates proved | Undecided |
|---|---|---|---|---|
| 1 | 20 | 1,465 | 5 | 0 |
| 4 | 60 | 3,327 | 30 | 9 |
| 8 | 20 | 837 | 11 | 8 |
| none | 20 | 786 | 17 | 1 |

A one-off search with luckier choices found a legal turn in all 9 undecided positions at limit 4, the one without a limit and 6 of
the 8 at limit 8, so those aren't missed mates. For 2 at limit 8, and for one position of the first run (game 5, turn 34, no limit),
it isn't known. All puzzles are still judged as before with 60,000 positions.

The rows of "What the proof relies on" describe the search as it was. A5 now holds without its exception, A7 only
matters to the quick search, and A11 is no longer assumed.

### Why `FixedBoardsSearch` stays

`WholeTurnSearch` covers everything `FixedBoardsSearch` does, so on paper it could decide every ending alone. Measured at
the timeline limit, it can't replace it as it is: it runs out of time in positions the older search settles.
Both judged the same positions, taking turns to go first. "Without" is the whole search with the `FixedBoardsSearch`
stage left out. No two answers ever contradicted each other.

New computer games: 331, at limits 1, 4 and 8, plain, with Quantum, with Possession and with both (fewer at 4 and 8 with
Quantum). Of 11,202 positions at the limit, the quick search settled all but these 624:

| Positions and time | Settled by both | Only with the old search | Only without | By neither | Median ms, with and without | Slowest ms |
|---|---|---|---|---|---|---|
| 2,000,000 and 3 s | 583 (119 without a legal turn) | **11** | 13 | 17 | 37, 42 | 3,009, 3,000 |
| 200,000 | 582 | 11 | 14 | 17 | 36, 42 | 10,605, 11,249 |
| 60,000 | 565 | 14 | 19 | 26 | 36, 41 | 4,361, 3,099 |
| 5,000 | 447 | 73 | 24 | 80 | 36, 41 | 876, 540 |
| 3,000 | 373 | 68 | 27 | 156 | 35, 38 | 562, 490 |

- All 11 have a legal turn, so no ending would be missed. The player would wait three seconds and the game would go on
  undecided. Played again on an idle computer, the old search settled each in 0.02 to 1.5 s; without it, 8 were still
  undecided both times and 3 took 2 to 3 s.
- The 11 are 9 at limit 4 and 8 without Quantum, and 2 with it. None were at limit 1.
- The saved positions of the earlier measurements (57 at the limit, and 43 more given the number of timelines they had
  reached as their limit, each in the four mode combinations) lost nothing at 2,000,000 and 3 s, and 29 more were settled.
  They flatter the newer search: many were saved because the older one had failed on them.

The computer looks for mates with 5,000 and 3,000 positions, and there only "no legal turn" counts. Among 13,462 positions
after a turn that attacks a king, which the quick search didn't settle:

| Positions | No legal turn, proved by both | Only with the old search | Only without |
|---|---|---|---|
| 5,000 | 1,560 | 1 | 6 |
| 3,000 | 1,534 | 20 | 6 |

It looks for its own mates with 5,000 and for the ones it could walk into with 3,000. So it would overlook about one in
a hundred of the latter, and hardly any of its own. When it finds no turn quickly it searches 200,000 positions, and resigns if
that fails: the two are about even there.

**It's the order, not the idea.** Both play the board with the fewest safe moves first, but they break ties, and list a
board's moves, in a different order. A copy of `WholeTurnSearch` with the older one's order gave the same answer as the
older one in all 639 comparisons, on positions picked where the two differ or are hard. The usual order differed in 186. So
neither is the stronger search: each has lucky positions. One search could still do both jobs by keeping the older order at the limit.

### No search can always be quick

The same project has a draft proof, marked for review, that checkmate detection on 8×8 boards is coNP-complete
when the number of timelines is unbounded
([checkmate-complexity.md](https://github.com/ftxi/5dchess_engine/blob/8b36690aef95d4846bd9905f69acd2c85d6cf2de/docs/checkmate-complexity.md)).
So "undecided" must stay a real answer, and the timeline limit is what makes detection dependable.

## 2. Each mode

"Safe wording" is the version that was prototyped.

### Possession

- **Breaks:** nothing. Only the mover's own piece changes, on a board the opponent plays next.
- **Settle:** taking wins over promoting, or the reverse. Royal pieces never change.
- **Watch:** with Quantum, the new type depends on whether the target was real, so each `Measurement.Result`
  needs its own arriving piece. `Quantum.measure` uses one for all (`Quantum.kt:56-78`).

### Looking Glass

- **Breaks:** nothing, for the same reason.
- **Safe wording:** *every* crossing swaps knight with unicorn and rook with dragon. "Changes back on return
  home" would need each piece to remember its home, which `Piece` doesn't hold (`Model.kt:79`).
- Travelling into the past always makes a new timeline, so it counts as crossing.

### The Crumbling

- **Breaks:** A9, if a king can fall. A fallen king can't be captured, so the engine would call it safe.
- **Safe wording:** which squares are gone depends only on a board's time, and **the ground holds under a royal
  piece** until it moves. Then every danger is still a capture, and nobody is mated by the floor.
- **Alternative:** a falling king loses. It's workable, since a fallen king stays fallen (A3 holds), but every
  check test must learn it: `kingCaptures`, `isInCheckAfter`, `threats` and `kingCapturesWhateverFalls`.
- **Must change:** sliding stops at missing squares; no landing where the new board has no square, except to
  capture a royal piece; castling needs its squares; the Inferno mustn't return a piece to a missing square.
- **Settle:** where pawns promote once the last rank is gone. Otherwise they get stuck, and stalemates rise.

### Grandfather Paradox

- **Breaks, as first worded:** A1, A3, A4, A5 and A7. Removing a piece at once can lift a threat, or open a line
  on a board the quick check doesn't look at.
- **Verified:** over 1,000 random games that wording gave 3 false "no legal turn" results, at any number of extra
  moves, and 1 wrong quick check, against 10,290 positions settled by brute force.
- **Safe wording:** the piece **starts to fade when the turn ends**, and is gone from the next board made in that
  timeline unless its owner moves it first. Nothing changes during the turn that causes it.
- Until then it still blocks, captures and gives check. If it couldn't, the paradox would lift threats at once,
  and A3 would break again.
- **Needs:** the fading squares in the position, in saves and in what both devices compare.
- **Royal pieces:** no rule needed. Capturing one is never a move in a legal game.
- At the timeline limit nobody can capture in the past, so the mode does nothing. Say so in the rules.
- "Hasn't moved" can be read as: the same piece stands on that square on every board since.

### Treachery

- **Breaks, if judged across boards at the end of the turn:** A6, A8 and A11. A piece that turns can attack its
  old king, so any extra move that defends it could save the game. Hardly anything could then be skipped.
- **Safe wording:** judged **on each board by itself**. A piece attacked and undefended by pieces on its board,
  which still stands there attacked and undefended once that board is played, turns on the new board.
- All pieces are judged at once, before any turns. Royal pieces never turn. A piece that turned can give check
  immediately, so a turn that lets that happen isn't legal.
- It's also easier to show: every waverer can be marked on its own board.

### Amnesia

- **Breaks:** nothing. Moves, threats and endings are judged on the full position; only the display hides.
- Fog of War on chess.com avoids the problem by
  [having no checkmate: you capture the king](https://support.chess.com/en/articles/8708650-what-is-fog-of-war-chess).
  Doing that here would mean a different ending rule for one mode, so I advise against it.
- **Leaks to settle:** the refusal "Your king could be captured" (`GameSession.kt:531`), the red threat arrows,
  the first move shown by the legal-turn check (`GameSession.kt:387`), the move log and the taken pieces.
- Online, both devices hold the whole position, so a modified app could see everything (ADR 0003's relay doesn't
  know the rules). In pass and play the screen has to be covered between turns.

## 3. Combinations and order

### Order of effects

Inferred to be the least surprising order; steps 1 to 4 are what the prototype ran.

While a move makes its board or boards:

1. Move the piece. A capture gives it the type it took (Possession); otherwise a crossing swaps it (Looking Glass).
2. Remove pieces on squares that are gone (Crumbling), and faded pieces still on their square (Paradox).
3. Turn waverers (Treachery), judged on what is left.
4. Test for check on the finished boards.

When the turn ends:

5. Quantum results fall, choosing among boards **already finished** through steps 1 to 3.
6. Record which pieces start to fade, using what was really captured.
7. Pass the turn, then judge the ending.

None of the five uses chance, so both devices reach the same position by replaying the moves. Only Quantum needs
the relay's roll.

### Dangerous combinations

| Combination | Problem | Answer |
|---|---|---|
| Quantum + Treachery | Halves must share a side (`Quantum.kt:37-40`). A split can also rescue two waverers, so A10 fails | Halves never turn; try every split, not only blocking ones |
| Quantum + Crumbling | If one half falls, looking up its twin throws (`Quantum.kt:22-25`) | The other half becomes whole, with no roll |
| Quantum + Paradox | Whether the past capture happened isn't known until the roll | Recording fades after the roll settles it |
| Quantum + Possession | The type gained depends on the roll | A finished board for each result |
| Crumbling + Treachery | More tight positions, where the one-extra-move limit was seen to fail | Lift the limit first |
| Inferno + any | `returnSquare` builds its own passed boards (`Inferno.kt:52-59`) | Use the shared board maker |
| Inferno + Possession or Treachery | Which piece goes to the Inferno? | Its type and side when taken |

## 4. Recommended design

**One place that finishes boards.** Every new board goes through one function: raw board, board before, place, and
facts fixed at the start of the turn. Modes get no other way to change a position. Today boards are also built
directly in `GameState.apply`, `threats`, `Quantum.measure`, `blockingSplits` and `Inferno.isSafe`; each must use
it, or "check if you passed" will disagree with play.

**Let each mode declare what it can't promise.** For instance "splits may help in other ways". The search picks its
shortcuts from those declarations, and with an unknown mode it uses none.

**Fix the extra-move limit first.** Search with one, as now. Before declaring mate or stalemate, search again
allowing as many as there are playable timelines. The cost on large positions wasn't measured. If it runs out, the
answer is undecided.

**Undecided stays "the game goes on".** Never turn it into mate. Online, a claim the checker couldn't settle is now
accepted; with more modes that will come up more often, so the checker should keep searching in the background and
only stop the game if it finds a legal turn.

**If speed becomes a problem,** the published
[hypercuboid search](https://github.com/ftxi/5dchess_engine/blob/8b36690aef95d4846bd9905f69acd2c85d6cf2de/docs/hypercuboid.md)
rules out whole families of turns at once. Its reasons for rejecting a turn also assume today's rules, so it would
need the same law.

### Tests

1. **Brute force against the fast search**, on small random positions, for every combination of modes. Brute force
   uses no shortcuts and judges only finished turns by the full check.
2. **Call the thorough walk and `FixedBoardsSearch` directly.** On small positions the quick walk answers first and
   hides their mistakes.
3. **Quick check against full check** after every move, as `IncrementalCheckTest` does now.
4. **Count how often each effect happens**, and fail if it's too rare. My first run missed the Paradox bug because
   the games hardly ever triggered it.
5. **Existing boards never change:** compare every earlier board before and after each move.
6. **Two devices, a late joiner and a save halfway** all agree, as in `QuantumLawsTest`.
7. Keep the two-extra-move position as a permanent test.

### What the prototype showed

A copy of the engine, 100 to 300 random games for each of the 32 combinations of the five modes, no Quantum:

| | Count |
|---|---|
| Positions settled by brute force | 47,444 (1,822 with no legal turn) |
| Wrong answers: normal search, thorough walk or fixed-board search | 0 |
| Quick checks compared, all equal | 680,173 |
| Positions too big for brute force, not compared | 2,313 |

Limits: few pieces, at most three timelines each, up to 14 turns, a fast crumbling schedule, and no Inferno or
Quantum. It supports the law; it doesn't prove it.

## 5. Build order

| Step | What | Risk |
|---|---|---|
| 0 | Fix the extra-move limit; add the brute-force tests; one place that finishes boards | Fixes a real bug |
| 1 | Possession | Low |
| 2 | Looking Glass | Low |
| 3 | The Crumbling | Medium: movement, castling, promotion, Inferno |
| 4 | Treachery, on each board by itself | Medium; high with Quantum |
| 5 | Grandfather Paradox, fading | Medium: new information to save and send |
| 6 | Amnesia | Low for checkmate, high for the interface and fairness |

Each mode also needs its flag in saves (`SavedGame.kt`) and in the relay's settings (`relay/src/protocol.js:33-45`),
which drops flags it doesn't know. As with Quantum, the app should refuse to start a game on a relay that's too old.

## Choices only the owner can make

1. Paradox: does the piece fade, with one chance to escape, instead of vanishing at once?
2. Treachery: is it judged on each board by itself?
3. Crumbling: does the ground hold under a king, or can a king fall and lose?
4. Crumbling: where do pawns promote once the last rank is gone?
5. Possession: does a pawn that captures on the last rank become a queen, or what it took?
6. Amnesia: when your king is in danger, are you told only that, or also from where?
