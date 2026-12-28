# Looking Glass: design

Date: 2026-12-27. Status: the rule was agreed in conversation; the details below are decided by Claude, as asked,
and are open to change.

**Why.** The second of six new modes. Time travel should change you: a piece that goes through to another board
comes out as its reflection.

**Goals.** Works in every kind of game except puzzles, in every variant, and with every other mode. No false
mate or stalemate. Brings level 5 of the notebook look.

**Non-goals.** Pieces that remember what they were. Looking Glass in puzzles, including the Inferno's trials.

**Anti-goals.** A result that differs between two devices. A swap the player couldn't have foreseen.

## The rule

- **A piece that lands on another board, in the past or on another timeline, is swapped for its reflection:**
  knight and unicorn, rook and dragon. Every crossing swaps it, there and back alike.
- Every other piece stays what it is, kings included.
- Moves on a piece's own board change nothing.
- A unicorn and a dragon can only move by leaving their board, so they always come out as a knight and a rook.
- A swapped piece counts as having moved: a dragon that becomes a rook can't castle.

## Approaches

1. **Swap where a move is applied** (picked), in the one place that already decides what a piece becomes with
   Possession. Saves, undo, online games and the search all go through it.
2. **Remember each piece's home and swap back there.** Needs a new field in every piece and save, and is harder
   to foresee.
3. **Mirror the move itself** (a knight that crosses moves like a unicorn). Harder to show on the boards, and
   check would depend on where a piece is going.

## With the other modes

- **Possession:** a capture makes the piece what it took, and it isn't swapped as well. A king that's captured
  ends the game, so nothing becomes one.
- **Promotion** wins too: a pawn or brawn that promotes as it crosses becomes what it promotes to.
- **Quantum:** a half that crosses is measured, as always. If it was there, it arrives swapped. If it wasn't, it
  vanishes and its twin becomes whole, unswapped, since that one never crossed. With Possession too, a capture
  of a half that wasn't there is a crossing with nothing taken, so the piece arrives swapped.
- **Inferno:** a taken piece goes there as what it was when it was taken, with that piece's trials. One that
  comes back hasn't crossed.

## Checkmate

[The research](../../research/2026-12-26-checkmate-with-new-modes.md) found nothing to change: a crossing piece
lands on a board the opponent plays next, so what it becomes can't expose its own king this turn. The comparison
with the slow search runs with Looking Glass too, alone and with Possession.

## Opponents

- The computer counts what a capture that crosses gains or loses by the swap: a rook that becomes a dragon is
  worth less.
- AI opponents get the rule in their prompt.

## Online and saved games

As with Possession: the mode has its own key, `looking_glass`. The relay has to be deployed before the app is
released, and both players need the new version; an older relay is noticed and explained.

## What it looks like

- A tile in the menu, in blue (#4F86C0), and blue squares on the wallpaper, in the squares that were plain.
- The move log shows the change: `(L0 T3) Nb1 → (L0 T2) b3=U`.
- **Level 5, Crumbling:** the page's proofs break off in the middle, and the title's letters begin to fall. It's named
  for the look, not for the mode called The Crumbling.

## Tests

- Each of the four swaps, on another timeline and in the past, and back again; every other piece unchanged.
- With Possession, promotion, and Quantum in all its outcomes.
- The slow search, undo, saves, the relay, the move log and reading moves back.
