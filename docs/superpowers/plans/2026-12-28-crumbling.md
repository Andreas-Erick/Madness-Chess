# The Crumbling: plan

**Goal:** a mode where boards lose their outer squares as turns go by, and level 6 of the look.
**Spec:** [the design](../specs/2026-12-28-crumbling-design.md). Carried out inline, on the branch `crumbling`, which
starts from `looking-glass`.

## Constraints

- Every new board is finished in one place, `GameState.finished`. The checkmate search isn't changed.
- Existing tests keep their assertions; those that count modes count one more.
- The relay is changed but not deployed. No yellow, no new dependencies.

## Tasks

- [ ] **1. The ground.** `Crumbling.kt`: which squares are there at a time. `Mode.CRUMBLING`.
- [ ] **2. The rule.** `GameState.finished` for moves, passes and measurements; `MoveGen`; the check while halves
  are open; the Inferno's return square. New `CrumblingTest`.
- [ ] **3. Checkmate.** The comparisons with the slow search, around both falls.
- [ ] **4. Opponents and words.** `ComputerPlayer`, `AiText`, `Notation`.
- [ ] **5. The relay** and its tests.
- [ ] **6. The screens.** Holes and cracks, tile, colour, wallpaper, rules, legend, and level 6.
- [ ] **7. Words and checks.** `README.md`, `GLOSSARY.md`; `./gradlew verify`; look at the pictures.
