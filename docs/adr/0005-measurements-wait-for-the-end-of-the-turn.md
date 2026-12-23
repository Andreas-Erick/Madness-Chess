# 5. Measurements wait for the end of the turn

Date: 2026-12-23

## Context

The Quantum rule lets a piece split into two halves, one of which is really there. Something has to
decide which: until then, a move's result isn't known. Everything else in the engine assumed it was:
undo, the search for checkmate, the computer's scores, and online games, where each phone replays
the same moves and judges the ending before sending its turn.

## Options

- **Roll as each move is played.** Simple, but Undo within a turn would show the result and take it
  back, and a turn could turn out illegal halfway through.
- **No chance: the owner says which half was real.** Pure strategy, but it stops the game to ask.
- **Roll when the turn is submitted.** Chosen.

## Decision

- A pair of halves always shares a board. A half that leaves its board is measured first.
- `GameState.measurements` holds what the turn's moves measure, with every result each can have. No
  later move of the turn depends on them: a turn only adds boards where the opponent moves next,
  which the mover's pieces can't reach or pass through. Only the test for check looks at the
  results (`kingCapturesWhateverFalls`), because the king must be safe whichever way they fall.
- `GameState.settle(seed)` picks the results. Which half is real follows from the seed, the board and
  the pair, so replaying a turn after Undo gives the same result.
- Online, the relay adds a random roll to each event once it has it, and that's the seed for the
  event. Neither phone can know or choose it.

## Consequences

- Without the rule, nothing is measured and the engine takes the same paths as before.
- The computer never sees the seed. It averages over the positions a turn can lead to
  (`submitOutcomes`).
- Undo still shows what a turn led to, as it does in any game against the computer. It can't be used
  to roll again.
- Online, a turn that measures claims no ending. Both phones look for one once the roll is in
  (`GameSession.judgeMeasured`), and either may send it; the other checks it as usual.
- Checkmate has to consider splits, since two halves can block two attacks at once. They're only
  searched when no single move helps (`blockingSplits`).
- An online game with the rule needs a relay that rolls. The app refuses to start one on a relay that
  doesn't know the rule.
