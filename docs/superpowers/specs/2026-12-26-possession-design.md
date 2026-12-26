# Possession, and a checkmate check without a gap: design

Date: 2026-12-26. Status: approved in conversation.

**Why.** Six new modes are coming: Possession, Looking Glass, The Crumbling, Treachery, the Grandfather
Paradox and Amnesia, built in that order and each with a design of its own. Every one leans on the
checkmate check, which [the research](../../research/2026-12-26-checkmate-with-new-modes.md) found can
declare a mate that isn't one. So this first step fixes the check, then adds the simplest mode.

**Goals.** No false mate or stalemate. Possession works in every kind of game except puzzles, in every
variant, and together with the Inferno and Quantum. Adding the next mode touches few places.

**Non-goals.** The other five modes. Possession in puzzles, including the Inferno's trials. The notebook
look for levels 4 and up, which gets mockups and a design of its own before the next release.

**Anti-goals.** Turning "undecided" into a mate. A result that differs between two devices.

## Part 1: the checkmate check

Today the search tries at most one extra move away from the present boards, so it misses a turn that
needs two. A turn can never have more moves than the player had playable boards at its start, since a
move uses one up and only adds boards the opponent plays next. That gives a limit that misses nothing.

### Approaches

1. **Allow two extra moves everywhere.** A one-line change, but it only moves the gap to three.
2. **Search with one, and search again without the gap before ending the game** (picked). Ordinary turns
   stay as fast as now; only a position that looks lost pays for the second search.
3. **Always search without the gap.** Simplest to explain, but slows every turn for a rare case.

### How it behaves

- "No legal turn" is only ever answered by a search that allows as many extra moves as there are playable
  boards. If the time or budget runs out in the second search, the answer is undecided and the game goes on.
- A player at the timeline limit is unaffected: extra moves can't help there, and that search is exact.
- Puzzles and the computer's search for mates use the same check.
- **Risk:** a real mate that's found today could become undecided, because proving it takes longer. Measure
  this on finished computer games and on every built-in puzzle, before and after. No built-in puzzle may
  stop working. If games are affected, bring the numbers back before going on.

### Tests

- The position from the research that needs two extra moves, kept for good.
- A slow search with no shortcuts, compared with the real one on small random positions, for each
  combination of Possession and timeline limits. The thorough search and the timeline-limit search are
  also called directly, since the quick one hides their mistakes. Both kinds of answer must come up often.

## Part 2: Possession

### Rules

- **A piece that captures becomes the type it took**, and stays on its own side. A pawn that takes a queen
  is a queen; a queen that takes a pawn is a pawn. It lasts until that piece captures again.
- **Royal pieces never change**: the king, or the royal queen in that variant.
- **Capturing beats promoting.** A pawn that captures on the last rank becomes what it took. One that gets
  there without capturing promotes to a queen as usual.
- **En passant** counts as a capture: a pawn that takes a brawn this way becomes a brawn.
- A changed piece counts as having moved: a new pawn can't step two squares, and a new rook can't castle.
- Captures on other boards and in the past work the same way. The board in the past isn't changed.

No pawn can end up stuck on a first or last rank, because no pawn ever stands there to be taken.

### With the other modes

- **Inferno:** the taken piece goes there as what it was when it was taken, with that type's trials.
- **Quantum:** the capturer only changes if the capture really happens. If its target wasn't there, it lands
  unchanged, except that a pawn on the last rank promotes to a queen as usual. If the capturer wasn't there, it vanishes and its twin becomes whole, unchanged. Until the
  turn ends it's shown unchanged.

### Checkmate

Nothing new is needed: only the mover's own piece changes, on a board the opponent plays next, so the
change can't affect whether the mover's own turn is legal.

### Opponents

- The computer already counts the pieces on the board. Its guess at the best capture must also count what
  the capturer gains or loses, or it will happily turn queens into pawns.
- AI opponents get the rule in their prompt.

### Online and saved games

- Both devices reach the same position from the moves alone. The relay needs to know the new setting, so it
  must be deployed again, and both players need the new version. If the relay is too old, creating the game
  says so, as with Quantum.
- Saved games record the mode. Old saves load as before.

### What it looks like

- A **Possession** switch under Quantum in the menu, with a muted teal as its colour in the menu, the
  backdrop and the small squares. (Not green: that already marks the last move on the boards.)
- The move log shows the change: `Qd1xd7=P`. With Quantum, only if the capture is certain.
- A section in the rules, and in the README.
- Madness now reaches 4. Level 4 is called **Possessed**. Until the notebook look is designed, it uses level
  3's title and winds the whirlpool one step further.

## Calls made here

- **Modes become a set.** The Inferno and Quantum are separate on/off values passed through many places.
  With eight modes that invites mistakes, so a game holds a set of modes, and madness is 1 plus its size.
  Saves and the relay keep their format.
- **One place that finishes boards**, which the research recommends, waits for The Crumbling, the first mode
  that needs it.
- Two parts, two sets of commits: the check is fixed and measured before Possession begins.

## Left to the builder

Names in the code, the wording of rules and prompts, and the exact teal in light and dark.
