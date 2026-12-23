// Draws the Madness Chess mark, "The Mad Queen", and writes the launcher icon and the logos.
//
//   node docs/icon/build.mjs     then     node docs/icon/render.mjs
//
// The mark is drawn on a 1024 grid: five crown points swept round a disc, a spiral on the disc, and
// the foot of the piece beneath.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

export const INK = "#2A2633";
export const PAPER = "#E4E1EA";
export const WHITE = "#F3F1F6";
export const FLAME = "#D9583C";
export const VIOLET = "#7A5CD0";

const round = (n) => +n.toFixed(2);
const polar = (cx, cy, r, degrees) => {
  const a = (degrees * Math.PI) / 180;
  return `${round(cx + r * Math.cos(a))} ${round(cy + r * Math.sin(a))}`;
};

const CX = 512;
const CY = 572;
const DISC = 262; // radius of the disc, where the valleys between the points lie
const TIP = 392; // how far out the points reach
const BALL = 48;
const CURL = 16; // degrees each point is swept round
const POINTS = [-162, -126, -90, -54, -18];
const EDGE = 22;
const FOOT = { x: 262, y: 882, width: 500, height: 68, radius: 10 };
const STEP = 100; // the spiral's arm and the gap beside it, together

function crownPath() {
  const middle = (DISC + TIP) / 2;
  let d = "";
  POINTS.forEach((a, i) => {
    const left = i ? (POINTS[i - 1] + a) / 2 : a - EDGE;
    const right = i < POINTS.length - 1 ? (a + POINTS[i + 1]) / 2 : a + EDGE;
    if (!i) d += `M${polar(CX, CY, DISC, left)}`;
    d += `Q${polar(CX, CY, middle, (left + a) / 2 + CURL * 0.12)} ${polar(CX, CY, TIP, a + CURL)}`;
    d += `Q${polar(CX, CY, middle, (right + a) / 2 + CURL * 0.12)} ${polar(CX, CY, DISC, right)}`;
  });
  return `${d}A${DISC} ${DISC} 0 1 1 ${polar(CX, CY, DISC, POINTS[0] - EDGE)}Z`;
}

const circlePath = (cx, cy, r) => `M${round(cx - r)} ${round(cy)}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0Z`;

const ballsPath = () =>
  POINTS.map((a) => {
    const [x, y] = polar(CX, CY, TIP + BALL / 2, a + CURL * 1.12).split(" ").map(Number);
    return circlePath(x, y, BALL);
  }).join("");

const footPath = () => {
  const { x, y, width: w, height: h, radius: r } = FOOT;
  return `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${2 * r - w}a${r} ${r} 0 0 1 ${-r} ${-r}v${2 * r - h}a${r} ${r} 0 0 1 ${r} ${-r}Z`;
};

/** Half circles, each a step wider than the last, so the arm keeps its width all the way out. */
function spiralPath(halves = 4) {
  let x = CX;
  let side = 1;
  let d = `M${x} ${CY}`;
  for (let i = 1; i <= halves; i++) {
    const r = (STEP * i) / 2;
    x += side * 2 * r;
    side = -side;
    d += `A${r} ${r} 0 0 1 ${x} ${CY}`;
  }
  return d;
}

export const PATHS = { crown: crownPath(), balls: ballsPath(), foot: footPath(), spiral: spiralPath() };

/** The mark in [fg], with its spiral in [eye]. */
export const mark = (fg, eye = FLAME) =>
  `<path d="${PATHS.crown}" fill="${fg}" stroke="${fg}" stroke-width="24" stroke-linejoin="round"/>` +
  `<path d="${PATHS.balls}${PATHS.foot}" fill="${fg}"/>` +
  `<path d="${PATHS.spiral}" fill="none" stroke="${eye}" stroke-width="50" stroke-linecap="round"/>`;

/** The mark's own middle, halfway between the top ball and the foot. */
const MIDDLE = 528;
/** [body], drawn on the 1024 grid, scaled about the mark's middle onto (x, y). */
export const placed = (body, x, y, scale) =>
  `<g transform="translate(${round(x - CX * scale)} ${round(y - MIDDLE * scale)}) scale(${scale})">${body}</g>`;

export const svg = (w, h, body, size = "") => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${w} ${h}"${size}>${body}</svg>`;

/** Scale into the 108-unit adaptive icon, so the farthest point stays in the 66-unit circle. */
export const ANDROID_SCALE = 0.067;

const WORDMARK = [140, 110, 78, 58, 78, 110, 140]; // the letters' widths: MADNESS nears a fold and opens again
/** MADNESS over CHESS, each letter with its own width, starting at (x, y) and [size] high. */
export function wordmark(x, y, size, ink, second = ink) {
  const letter = (c, width) => `<tspan style="font-stretch:${width}%">${c}</tspan>`;
  return (
    `<text x="${x}" y="${y}" fill="${ink}" font-family="Anybody, Arial Black, sans-serif" font-weight="900" font-size="${size}">${[..."MADNESS"].map((c, i) => letter(c, WORDMARK[i])).join("")}</text>` +
    `<text x="${x}" y="${round(y + size * 0.62)}" fill="${second}" font-family="Anybody, Arial Black, sans-serif" font-weight="900" font-size="${round(size * 0.44)}" letter-spacing="${round(size * 0.2)}" style="font-stretch:150%">CHESS</text>`
  );
}

/** A chessboard with a whirlpool in it at (cx, cy), [turn] radians strong and [reach] wide, as paths by colour. */
export function warpedBoard({ width, height, cell, cx, cy, reach, turn, colour = () => INK }) {
  const warp = (u, v) => {
    const x = u + 0.15 * cell * Math.sin((v / cell) * 0.8);
    const y = v + 0.15 * cell * Math.sin((u / cell) * 0.66);
    const dx = x - cx;
    const dy = y - cy;
    const near = Math.max(0, 1 - (dx * dx + dy * dy) / (reach * reach)) ** 2;
    const c = Math.cos(turn * near);
    const s = Math.sin(turn * near);
    const k = 1 - 0.4 * near;
    return `${(cx + (dx * c - dy * s) * k).toFixed(1)} ${(cy + (dx * s + dy * c) * k).toFixed(1)}`;
  };
  const paths = new Map();
  for (let j = -1; j * cell < height + cell; j++) {
    for (let i = -1; i * cell < width + cell; i++) {
      if (((i + j) & 1) === 0) continue;
      const points = [];
      for (let q = 0; q < 24; q++) {
        const t = (q % 6) / 6;
        const [a, b] = [[i + t, j], [i + 1, j + t], [i + 1 - t, j + 1], [i, j + 1 - t]][Math.floor(q / 6)];
        points.push(warp(a * cell, b * cell));
      }
      const key = colour(i, j);
      paths.set(key, `${paths.get(key) ?? ""}M${points.join("L")}Z`);
    }
  }
  return [...paths].map(([fill, d]) => `<path d="${d}" fill="${fill}"/>`).join("");
}
const strays = (i, j) => ((i * 7 + j * 3) % 11 === 0 ? VIOLET : (i * 3 + j * 5) % 9 === 0 ? FLAME : "#C4BED1");

/** The mark for 16 pixels: three points instead of five, and an eye instead of the spiral. */
export const MICRO = svg(16, 16,
  `<rect width="16" height="16" rx="3" fill="${INK}"/><path d="M2 3L5 6L8 2L11 6L14 3L13 9A5 5 0 0 1 3 9Z" fill="${WHITE}"/><rect x="4" y="14" width="8" height="1" fill="${WHITE}"/><path d="M8 10.5V9A1.5 1.5 0 1 0 9.5 10.5" fill="none" stroke="${FLAME}" stroke-width="1"/>`);

export const ICON = svg(1024, 1024, `<rect width="1024" height="1024" fill="${INK}"/>${placed(mark(WHITE), 512, 512, 0.84)}`);
export const lockup = (ink) =>
  svg(560, 128, `${placed(mark(ink), 64, 64, 0.138)}${wordmark(140, 72, 68, ink)}`, ' width="560" height="128"');
export const SOCIAL = svg(1280, 640,
  `<rect width="1280" height="640" fill="${PAPER}"/><svg x="760" y="0" width="520" height="640" viewBox="0 0 520 640">${warpedBoard({ width: 520, height: 640, cell: 72.5, cx: 260, cy: 320, reach: 330, turn: 3.4, colour: strays })}</svg>` +
  `${placed(mark(INK), 176, 196, 0.2)}${wordmark(84, 414, 118, INK)}<text x="88" y="552" fill="${INK}" font-family="Archivo, sans-serif" font-weight="500" font-size="27">Time travel, parallel worlds and one mad queen.</text>`,
  ' width="1280" height="640"');

const vector = (body) =>
  `<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by docs/icon/build.mjs -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n${body}</vector>\n`;
const FULL = "M0,0h108v108h-108z";
const group = (body) =>
  `    <group\n        android:scaleX="${ANDROID_SCALE}"\n        android:scaleY="${ANDROID_SCALE}"\n        android:translateX="${round(54 - CX * ANDROID_SCALE)}"\n        android:translateY="${round(54 - MIDDLE * ANDROID_SCALE)}">\n${body}    </group>\n`;
const path = (attributes) => `        <path\n${Object.entries(attributes).map(([k, v]) => `            android:${k}="${v}"`).join("\n")} />\n`;

/** The spiral as a filled outline, to cut it out of the one-colour icon, whose tint leaves no second colour. */
function spiralOutline(halfWidth) {
  const inner = [];
  const outer = [];
  let x = CX;
  let side = 1;
  for (let i = 1; i <= 4; i++) {
    const r = (STEP * i) / 2;
    const centre = x + side * r;
    for (let q = i === 1 ? 0 : 1; q <= 24; q++) {
      const a = (side > 0 ? Math.PI : 0) + (Math.PI * q) / 24;
      const at = (radius) => `${round(centre + radius * Math.cos(a))} ${round(CY + radius * Math.sin(a))}`;
      outer.push(at(r + halfWidth));
      inner.push(at(r - halfWidth));
    }
    x += side * 2 * r;
    side = -side;
  }
  return `M${outer.join("L")}L${inner.reverse().join("L")}Z`;
}

export const ANDROID = {
  "ic_launcher_background.xml": vector(`    <path\n        android:fillColor="${INK}"\n        android:pathData="${FULL}" />\n`),
  "ic_launcher_foreground.xml": vector(group(
    path({ fillColor: WHITE, strokeColor: WHITE, strokeWidth: 24, strokeLineJoin: "round", pathData: PATHS.crown }) +
    path({ fillColor: WHITE, pathData: PATHS.balls + PATHS.foot }) +
    path({ strokeColor: FLAME, strokeWidth: 50, strokeLineCap: "round", pathData: PATHS.spiral }))),
  "ic_launcher_monochrome.xml": vector(group(
    path({ fillColor: "#FFFFFF", fillType: "evenOdd", pathData: PATHS.crown + spiralOutline(25) }) +
    path({ fillColor: "#FFFFFF", pathData: PATHS.balls + PATHS.foot }))),
};
export const monochrome = (fg) => `<path d="${PATHS.crown}${spiralOutline(25)}" fill="${fg}" fill-rule="evenodd"/><path d="${PATHS.balls}${PATHS.foot}" fill="${fg}"/>`;

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const root = join(dirname(fileURLToPath(import.meta.url)), "../..");
  const write = (file, text) => {
    mkdirSync(dirname(join(root, file)), { recursive: true });
    writeFileSync(join(root, file), text);
    console.log("wrote", file);
  };
  for (const [name, xml] of Object.entries(ANDROID)) write(`app/src/main/res/drawable/${name}`, xml);
  write("docs/brand/icon.svg", ICON);
  write("docs/brand/icon-16.svg", MICRO);
  write("docs/brand/logo-light.svg", lockup(INK));
  write("docs/brand/logo-dark.svg", lockup(WHITE));
  write("docs/brand/social-preview.svg", SOCIAL);
}
