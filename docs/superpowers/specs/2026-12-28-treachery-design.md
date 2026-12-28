# Treachery: design

**Why.** The fourth of the six new modes. A piece you neglect goes over to the other side.

**Goals.** Every piece about to turn can be seen before it does. Its player always has a move to save it. The search for a legal
turn stays reliable. Brings level 7 of the notebook look.

**Non-goals.** Attacks and defences from other boards. A warning about pieces the other player could make waver.

## Agreed with the user

- Each board is judged by itself. Kings never turn.

## My calls, open to change

- A piece turns only as **its own side** plays its board, and only if it wavered before the move too. So a piece that
  just came under attack always gets a move. The other rule, where any hanging piece turns on any move, would take pieces nobody could save.
- "Attacked" and "defended" are what they are on an ordinary board. A pinned piece attacks and defends, and halves do both.
- All are judged at once, before any turns. So a piece defended only by one that turns stays for now.
- Halves never turn, as the two of a pair must be on the same side.
- A pawn that turns on its new side's last rank becomes a queen. Only The Crumbling makes that possible.
- A piece that turned counts as having moved.

## How it's built

- `NewBoards.kt`: `finished(before, made, t)` is the one place where a mode changes a board as it's made. It now also gets the board that was
  played, and lets pieces fall before it judges the rest.
- `Treachery.kt`: `waverers`, `betrayed`, and `betrayedBy` for the move list.
- With Quantum, each result of a measurement is finished by itself. The search tries every split before it says there's no legal turn, so a split that saves a piece is found.
- A turn passed also turns pieces. So a piece about to turn on its own king is check, and is shown with an arrow from that piece.

## Checked

- By hand-written positions, and against brute force: random games and positions built to need extra moves, alone and mixed with the other modes.
- The quick check for check against the full one, and that no board that exists changes.
- Two devices and a save in the middle of a turn, in every mix of modes.
