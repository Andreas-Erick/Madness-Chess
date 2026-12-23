# Quantum: design

Date: 2026-12-23. Status: approved in conversation.

**Why.** A second optional rule beside the Inferno: a twist that suits the theme and changes how you
play. Uncertainty is the point. It isn't a physics lesson.

**Goals.** Works in every kind of game except puzzles: computer, AI, pass and play, online. Saved with
the game. Can be on together with the Inferno.

**Non-goals.** Halves spread over several boards, splitting a half again, merging halves by choice,
quantum puzzles. **Anti-goals.** Luck deciding whether a king is in check; re-rolling a result by undoing.

## Approaches

1. **Chance, rolled at the end of the turn** (picked). Dramatic and true to the theme; a good plan can fail.
2. **No chance: the owner says which half was real.** Pure strategy, but a bluffing rule, and the game
   must stop to ask the other player.

## Rules

- **Split.** Instead of a move, a piece that isn't royal or pawn-like goes to two empty squares it could
  each move to on its own board. Two halves stand there. A half can't split again.
- **Halves are solid.** Each moves, blocks and gives check like a whole piece.
- **Measuring.** 50/50, when a half is attacked, when it captures, or when it leaves its board.
  - Attacked and real: taken, and its twin vanishes. Not real: the attacker lands on the empty square,
    and the twin becomes whole.
  - Capturing or leaving, and not real: it vanishes, its twin becomes whole, the move is spent, and what
    it attacked stays. A board it would have reached is still made, without it.
  - Real: it becomes whole and its twin vanishes.
- **End turn.** Every roll happens then. Undo within the turn is free. The turn is only allowed if the
  king is safe whichever way the rolls go.
- **No re-rolling.** Which half is real follows from the game's seed, the board and the pair, so the same
  turn gives the same result after an undo. Attacking the other half gives the matching answer.
- **Inferno.** Only a piece that was really there goes to it. Its trials stay ordinary puzzles.
- **Checkmate** takes splits into account: no mate if a split saves the king.

## Opponents

The computer splits pieces and scores a turn by the average over its rolls. It never sees the seed. AI
opponents choose from the computer's shortlist, with halves explained in the prompt.

## Online

The relay adds a random `roll` to each stored event of a quantum game, after the turn is sent, so neither
phone can know or pick it. A turn that measures claims no ending, since nobody knows it yet; the
sender's phone looks for one once the roll is back and sends it as an ending, which the friend's phone
checks. Needs the relay deployed again and both players on the new version. If the relay is too old to
know the rule, creating the game says so rather than quietly starting an ordinary one.

## What it looks like

- **Quantum** switch under **Inferno** in the menu.
- Halves are half-transparent with a ½ mark.
- With a piece selected that can split, a **Split** button; then tap the two squares.
- A short shimmer where halves were measured (none with reduced motion). The log says what was found.
- A Quantum section in the rules, the legend and the README.
