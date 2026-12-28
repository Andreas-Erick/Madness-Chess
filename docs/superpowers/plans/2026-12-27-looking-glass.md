# Looking Glass: plan

**Goal:** a mode where a piece that lands on another board is swapped for its reflection, and level 5 of the look.
**Spec:** [the design](../specs/2026-12-27-looking-glass-design.md). Carried out inline, on the branch `looking-glass`,
which starts from `notebook-look`.

## Constraints

- What a piece becomes is decided in one place, `GameState.typeAfter`. The checkmate search isn't changed.
- Existing tests keep their assertions; those that count modes count one more.
- The relay is changed but not deployed. No yellow, no new dependencies.

## Tasks

- [x] **1. The rule.** `Model.kt`: `PieceType.reflection`. `Mode.LOOKING_GLASS`, with the key `looking_glass`.
  `GameState.typeAfter(mover, taken, promotion, crosses)`. `Quantum.measure`: a twin that never crossed isn't swapped.
  New `LookingGlassTest`.
- [x] **2. The log and written moves.** `Notation`, `MoveText`: `=U` and `=D`, and nothing while it's in doubt.
- [x] **3. Opponents.** `ComputerPlayer.captureWorth` counts the swap; `AiText` tells the rule.
- [x] **4. Checkmate.** The comparisons with the slow search run with Looking Glass, alone and with other modes.
- [x] **5. The relay.** `protocol.js`, `index.js`, their tests and `relay/README.md`.
- [x] **6. The screens.** Tile, colour, wallpaper, rules, the invitation's hint, and level 5: name, lettering, notes.
- [x] **7. Words and checks.** `README.md`, `GLOSSARY.md`; `./gradlew verify`; the relay's tests; look at the pictures.

## Review focus

- A half that crosses and wasn't there: its twin stays what it was.
- A rook that takes a rook on another board with Possession: it stays a rook.
- A dragon that becomes a rook can't castle.
- An app or a relay that doesn't know the mode: the player is told, and no game starts without the rule.
- Four tiles on a small phone and with large text.
