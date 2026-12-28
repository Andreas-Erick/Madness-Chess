# The Crumbling: design

Date: 2026-12-28. Status: the rules for kings and pawns were agreed in conversation; the details below, the pace
above all, are decided by Claude and are open to change.

**Why.** The third of six new modes. The world gives way at the edges, so a game can't drag on, and the past,
which is still whole, becomes a way out.

**Goals.** Works in every kind of game except puzzles, in every variant, and with every other mode. No false
mate or stalemate. Brings level 6 of the notebook look.

**Non-goals.** The Crumbling in puzzles, including the Inferno's trials. A choice of pace in the menu.

**Anti-goals.** A result that differs between two devices. A fall the player couldn't have foreseen. Losing
because the floor gave way under a king.

## The rule

- **From turn 11, boards have lost their outermost ring of squares**, and from turn 21 the next one too. The
  4 by 4 squares in the middle always stay.
- It goes by a board's own turn number, on every timeline. Boards in the past keep the squares they had.
- **A piece on a square that goes falls, and is gone for good.** Nobody has taken it, so it doesn't go to the
  Inferno.
- **The ground holds under a king or royal queen until it moves away.** It can be captured there like anywhere
  else, and nothing else can land there.
- Missing squares can't be crossed or landed on. A piece arrives half a move later than it left, so nothing can
  move to a square that will be gone by then.
- **Pawns promote on the last rank that's still there.** One that already stands on it when the rank beyond
  falls becomes a queen at once.
- No castling once the back rank is going.

Both players get the same number of moves before each fall.

**How it plays.** Two sets of quick games between computer players (at most 1 new timeline each). Of 40 games, 39 ended
within 60 turns a side with the mode and 32 without, half of them by about turn 18 instead of 32. Of 240 more, those that reached
turn 11 were won 88 times by White and 102 by Black, and 71 to 67 without the mode. Black may have a slight edge; that
isn't settled.

## Approaches

1. **Whole rings, at two fixed turns** (picked). Two numbers to remember, the board stays square, and "the last
   rank" is always clear.
2. **A few squares every turn, corners first.** Gentler, but nobody could say from memory which square goes when,
   and the last rank would differ by file.
3. **Random squares.** Would need the relay's roll, and couldn't be foreseen.

## With the other modes

- **Possession:** a piece that takes a pawn on the last rank would be a pawn with nowhere to go, so it becomes a
  queen, like any pawn there.
- **Looking Glass:** nothing special.
- **Quantum:** if one half falls, the other becomes whole, without a roll. If both fall, both are gone.
- **Inferno:** a piece comes back only on a square that will still be there on its owner's next turn, and a pawn not on the
  first or last rank there is.

## Checkmate

What a new board looks like depends only on the board before it and its time, which is the law in
[the research](../../research/2026-12-26-checkmate-with-new-modes.md), so the searches need no change. This is the
first mode that touches pieces that didn't move, so **every new board now goes through one function** that finishes
it, also the ones made up to see what happens if a player passes. The comparison with the slow search runs with
The Crumbling too, on boards around both falls.

## Opponents

- The computer counts a piece on a square that will soon go for less, and likes its king on lasting ground.
- AI opponents get the rule in their prompt, and `#` for missing squares.

## Online and saved games

As with Possession and Looking Glass: the key is `crumbling`, the relay has to be deployed before the release, and
both players need the new version. Saves need nothing else, since which squares are gone follows from the turn.

## What it looks like

- A missing square is a hole: the dark behind the board shows through.
- Squares about to go are cracked on the two turns before.
- A tile in the menu, in clay (#A8674F), and clay squares on the wallpaper.
- **Level 6, Paradoxical:** the notes answer questions nobody has asked yet, and are dated tomorrow. The title
  has a faint second self, slightly out of step.

## Tests

- Both falls, kings, promotion, castling, sliding, travel to a whole board in the past.
- With each other mode, the Inferno's return square, saves, the relay.
- The slow search, the quick check against the full one, and that falls really happen in those games.
