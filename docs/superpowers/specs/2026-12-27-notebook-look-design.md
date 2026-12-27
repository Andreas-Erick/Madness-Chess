# The notebook look, levels 1 to 4: design

Date: 2026-12-27. Status: the direction was approved from mockups; the details below are decided by Claude, as
asked, and are open to change.

**Why.** Each mode adds a level of madness, and the look should get madder with it: a genius scientist who
slowly loses his mind, slightly unsettling. Six modes will come on top of today's three, so the menu and the
game's header also have to hold more modes than they can now.

**Goals.** Levels 1 to 4 look like pages of the same notebook, each less sane than the one before. A new mode
brings its level by adding its notes, its lettering and its colour.

**Non-goals.** Levels 5 to 9, which come with their modes. Notes on the floor of a game.

**Anti-goals.** Rules, buttons, warnings or boards that are hard to read or untrue. Blood, jump scares,
flashing, or anything that moves on its own. Yellow.

## Approaches

1. **Levels 1 to 4 now, one more with each mode** (picked). Ships soon, and nothing is drawn for a level nobody
   can reach.
2. **All nine now.** The descent is drawn in one go, but five levels can't be seen, and may need redoing.
3. **The modes first.** One change to the look, five projects from now.

Notes are drawn as text with a handwriting typeface rather than as pictures: sharp at any size, small, and in
the colours of light and dark.

## The levels

| Level | Title | Behind the menu |
|---|---|---|
| 1 Strange | Straight | A perfectly ruled board, and one neat formula, which is true: a knight's move in four dimensions |
| 2 Unhinged | Nearing a fold | The board bends. Too many notes, all true, one underlined twice |
| 3 Raving mad | Letters loose | The whirlpool. The formulas wind into it and don't end |
| 4 Possessed | Looser, and traced over in red by another hand | That hand answers the notes and corrects them |

- The line under the title changes at level 4: "and a queen who isn't herself."
- The handwriting stays careful throughout. It's the content that stops making sense.
- Notes keep to the space between the title and the card (beside the card on a wide screen). One that doesn't
  fit isn't drawn, so none is ever cut off. A question and its answer come together or not at all.
- They follow the size of the screen, not the system's text size, and screen readers skip them: they say
  nothing a player needs.
- They fade in and out as modes are switched, at once with reduced motion, and then hold still.

## The menu's card

- Modes are tiles, two in a row, or one below the other with large text. Each has a tick box in its colour.
- One text under the tiles explains the last one tapped, and before that, how to add one. It has the same
  height whichever it is, so nothing jumps, and screen readers read it out as it changes.
- Play as White and Play as Black stand side by side, or one below the other with large text.

## The header of a game

- The title is the level's name, with the squares and the kind of game under it, so modes are never cut off.
- A variant other than Standard follows the kind of game.
- How to play starts with **This game**: its level, its variant and what each of its modes does.
- Puzzles keep their header.

## Typefaces

Cedarville Cursive for the scientist and Reenie Beanie for the other hand, both under the SIL Open Font
License. Their licences go where the others are.

## Tests

- Every level has notes, a lettering and a name.
- No note is drawn outside the space it's given, for many sizes of it, including none.
- The ruled board of level 1 is straight.
- The tiles switch modes and explain the last one tapped. The header never lists modes; How to play does.
- Pictures of the menu at every level, in light and dark, on a phone, a small phone and a PC, looked at.
