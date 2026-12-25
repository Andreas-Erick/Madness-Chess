# Launcher icon and logos

The icon, "The Mad Queen": a queen's crown whose points are being swept round by the red spiral in
its middle. It's a crown, a jester's cap and a hypnotised eye in one, after *scacchi alla rabiosa*,
"chess of the maddened queen", as Italians called the game when the queen got her modern move. The
crown has five points, for the game's dimensions.

`build.mjs` draws it and writes:

* the adaptive icon's three vector drawables in `app/src/main/res/drawable/`
  (`ic_launcher_background.xml`, `ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml`,
  for themed icons, with the spiral cut out);
* the logos in `docs/brand/`: `icon.svg`, a simpler `icon-16.svg` for 16 pixels, the README's title
  for dark and light themes (`logo-dark.svg`, `logo-light.svg`) and the card GitHub shows when the
  repository is shared (`social-preview.svg`).

`render.mjs` turns those into PNG files with headless Chrome, in the app's Anybody and Archivo
typefaces: `icon-512.png` (store icon and avatar), `logo-dark.png` and `logo-light.png` (used by the
README) and `social-preview.png` (upload it under the repository's Settings > General > Social
preview). It also makes the PC app's icon, with rounded corners: `desktop/icon.ico`, and the same
pictures for its window in `desktop/src/main/resources/icon/`.

The crown is drawn on a 1024 grid and scaled to 0.067 into the 108-unit viewport, so that its farthest
point stays within the 66-unit circle every launcher mask shows. Nothing needs installing but Node and
Chrome:

```
node docs/icon/build.mjs
node docs/icon/render.mjs
```
