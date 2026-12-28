# Paradox: design

**Why.** The fifth of the six new modes, and the one that is about time travel itself: a piece taken in the past
can't have a future.

**Goals.** What will vanish can be seen a turn ahead, and its player can save it. The search for a legal turn stays reliable. Brings
level 8 of the notebook look.

**Non-goals.** Undoing what the piece did. Changing any board that exists. Fading on other timelines than the one it was taken from.

## Agreed with the user

- A piece taken in the past fades from the present of that timeline.

## My calls, open to change

- **The same piece** means the same kind and side, on that square on every board from the one it was taken on to the latest.
  A piece that has moved since isn't followed.
- **It gets a turn's grace.** It vanishes as its own side plays the board, and not if it's the piece that moves. Vanishing at once would make a
  move into the past take two pieces with no answer to it.
- **Fading starts when the turn ends,** so nothing in a turn depends on the order of its moves.
- Until it goes, a fading piece is as good as any. Kings, royal queens and halves don't fade.
- It doesn't go to the Inferno, as the piece taken in the past already did.
- With Quantum, only a capture that turned out to have happened counts.

## How it's built

- `Piece.fading` marks the piece on the latest board, so everything that follows is part of the position: undo, saves and other devices need nothing more.
  A save writes it as `!` after the piece, and is refused if it has one without the mode.
- `Paradox.kt`: `paradoxes` finds what a turn erased, `withParadoxes` marks it as the turn is passed, and `withoutFaded` is the first step of `finished`.
- With Quantum, `Measurement.move` says which move a result belongs to, so captures that took nothing are left out.
- The computer counts a fading piece as 0.6 of itself.

## Checked

- By hand-written positions, and against brute force: random positions with about one piece in four fading, alone and mixed with the other modes.
- The quick check for check against the full one, and that no board that exists changes.
- Two devices and a save in the middle of a turn, in every mix of modes.
