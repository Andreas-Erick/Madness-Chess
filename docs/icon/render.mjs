// Renders the logos in docs/brand/ to PNG files, and the PC app's icon, with headless Chrome, in the app's typefaces (an SVG
// shown as an image can't load a font, so the README uses these PNGs).
//
// Usage: node docs/icon/render.mjs [CHROME]
import { execFileSync } from "node:child_process";
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const root = fileURLToPath(new URL("../../", import.meta.url));
const brand = join(root, "docs/brand");
const font = (file) => pathToFileURL(join(root, "shared/src/commonFonts/font", file)).href;
const chrome = process.argv[2] ?? [
  "C:/Program Files/Google/Chrome/Application/chrome.exe",
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
  "/usr/bin/google-chrome",
  "/usr/bin/chromium",
].find(existsSync);
if (!chrome) throw new Error("Chrome not found; pass its path as the first argument.");

// source, output, width, height, scale, transparent
const jobs = [
  ["icon.svg", "icon-512.png", 512, 512, 1, false],
  ["logo-dark.svg", "logo-dark.png", 560, 128, 2, true],
  ["logo-light.svg", "logo-light.png", 560, 128, 2, true],
  ["social-preview.svg", "social-preview.png", 1280, 640, 1, false],
];

// The PC app's icon, with rounded corners like others on Windows: one file for the program, and the
// same pictures for its window.
const desktop = join(root, "desktop");
const iconSizes = [16, 24, 32, 48, 64, 128, 256];
const iconFile = (size) => join(desktop, `src/main/resources/icon/${size}.png`);
for (const size of iconSizes) jobs.push([size < 32 ? "icon-16.svg" : "icon.svg", iconFile(size), size, size, 1, true, "18%"]);

/** An .ico file of PNG pictures. */
function ico(pictures) {
  const header = Buffer.alloc(6 + 16 * pictures.length);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(pictures.length, 4);
  let offset = header.length;
  pictures.forEach(([size, png], i) => {
    const entry = 6 + 16 * i;
    header.writeUInt8(size % 256, entry); // 256 is written as 0
    header.writeUInt8(size % 256, entry + 1);
    header.writeUInt16LE(1, entry + 4);
    header.writeUInt16LE(32, entry + 6);
    header.writeUInt32LE(png.length, entry + 8);
    header.writeUInt32LE(offset, entry + 12);
    offset += png.length;
  });
  return Buffer.concat([header, ...pictures.map(([, png]) => png)]);
}

const temp = mkdtempSync(join(tmpdir(), "madness-brand-"));
try {
  for (const [source, output, width, height, scale, transparent, corners = "0"] of jobs) {
    const svg = readFileSync(join(brand, source), "utf8")
      .replace("<svg ", `<svg style="display:block;width:${width}px;height:${height}px;border-radius:${corners}" `);
    const page = join(temp, "page.html");
    writeFileSync(page, `<!doctype html><meta charset="utf-8"><style>
      @font-face { font-family: Anybody; src: url("${font("anybody.ttf")}"); font-weight: 100 900; font-stretch: 50% 150%; }
      @font-face { font-family: Archivo; src: url("${font("archivo.ttf")}"); font-weight: 100 900; font-stretch: 62% 125%; }
      html, body { margin: 0; overflow: hidden; background: transparent; }</style>${svg}`);
    execFileSync(chrome, [
      "--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files",
      `--user-data-dir=${join(temp, "chrome")}`, `--window-size=${width},${height}`, `--force-device-scale-factor=${scale}`,
      ...(transparent ? ["--default-background-color=00000000"] : []),
      "--virtual-time-budget=3000", `--screenshot=${resolve(brand, output)}`, pathToFileURL(page).href,
    ], { stdio: "ignore" });
    console.log("wrote", output);
  }
  writeFileSync(join(desktop, "icon.ico"), ico(iconSizes.map((size) => [size, readFileSync(iconFile(size))])));
} finally {
  rmSync(temp, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
}
