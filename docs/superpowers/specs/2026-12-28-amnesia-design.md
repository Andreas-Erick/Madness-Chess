# Amnesia: design

**Why.** The last of the six new modes: you only see what your pieces can reach.

**Goals.** No screen, text or spoken description gives away what the player can't see. The rules and the search stay as they are. Brings level 9
of the notebook look.

**Non-goals.** Another ending than checkmate. Remembering what was seen before. Keeping the position from a changed app online. A computer that
sees as little as the player.

## Agreed with the user

- You're told your king is in danger, but not from where.

## My calls, open to change

- **Seen** are your own pieces everywhere, and every square a piece of yours on a timeline's latest board could move to. On past boards that means
  only the squares you could travel to now: the rest is forgotten.
- **It's settled as the turn begins.** A board made during the turn shows what was seen on the board it was made from. Otherwise
  Undo would let a player look around for nothing.
- **A threat** marks the king, with an arrow only if its attacker is seen. A threat to the other side's king is only told if that king is seen.
- A refused turn still says that your king could be captured. That tells you something, but the rules can't do without it.
- The move list says "Forgotten" for the other side's moves. An AI's remark isn't shown.
- With Quantum, a player who tries to take a half that isn't there isn't told where it is.
- With Treachery, a piece of yours that wavers is marked even if you can't see what attacks it.
- When the game is over, everything is shown.
- **Pass and play:** the board is replaced by a screen that says whom to pass the device to. Also after Undo and when a game is continued.

## How it's built

- `Sight` in `Amnesia.kt` answers `sees(pos)` and gives a `board` without what's hidden. `GameSession.sight` is null when everything is shown.
- The game's screens ask it for boards, highlights, arrows, threats, news, the move list and what's read out. The engine's rules never do.
- The relay only passes the setting on. Both devices hold the whole position, as it doesn't know the rules (ADR 0003).

## Checked

- In random games in every variant with the other modes: every move is to a square that's seen, no other piece of the other side's is shown, and the game
  is the same as without Amnesia.
- Trying a move shows nothing new; the cover between turns; pictures in light and dark.
- Not in the mixes compared with brute force, as it changes no rules.
