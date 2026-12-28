# Notebook look, levels 1 to 4: plan

**Goal:** the menu and the game's header look madder with each mode, as pages of a scientist's notebook.
**Spec:** [the design](../specs/2026-12-27-notebook-look-design.md). Carried out inline, on the branch `notebook-look`.

All paths are in `shared/src/commonMain/kotlin/com/andreaserick/multiversechess/ui/` unless said otherwise.

## Constraints

- No yellow. Rules, buttons, warnings and boards stay plain and true. Nothing moves on its own.
- No new dependencies. Existing tests keep their assertions.

## Tasks

- [x] **1. The card.** `MenuScreen.kt`: `ModeTiles(modes, onChange)` in place of the rows of switches, with the
  explanation under it; White and Black side by side. Test in `ScreensTest`: pressing a tile explains it,
  pressing another explains that one, and the menu draws with every mode on.
- [x] **2. The header.** `GameScreen.kt`: the level's name as the title, the variant after the kind of game.
  `RulesDialog.kt`: `RulesDialog(onDismiss, onShowTipsAgain, game: GameMode?)` starts with "This game". Test: the
  header has no mode's name, and How to play has each mode's summary.
- [x] **3. The ruled board.** `Wallpaper.kt`: straight at madness 0, bending in up to 1. Test in `WallpaperTest`.
- [x] **4. The title.** `Madness.kt`: a lettering for level 4 and the red tracing; `tagline(level)`.
- [x] **5. The notes.** New `Notebook.kt`: `DrawScope.notes(level, room, ...)`, drawn by `Wallpaper`, which is told
  where the card is. Test: nothing is drawn outside the room, at every level and for many sizes.
- [x] **6. The typefaces.** Files in `shared/src/commonFonts/font`, `gameFont` on Android, licences in
  `app/src/main/assets/licenses`, and the lists in `README.md` and `desktop/licenses/README.txt`.
- [x] **7. Words and checks.** `README.md`, `GLOSSARY.md`; `./gradlew verify`; look at the pictures.

## Review focus

- A very small phone, where there's hardly any room for notes: none are cut off or lie under the card.
- Text at twice its size: tiles and buttons read in full.
- Switching modes quickly: the notes end up as those of the final level.
- An online game with long names: the header still shows the level.
- A resumed game with a variant and all modes: How to play names them all.
