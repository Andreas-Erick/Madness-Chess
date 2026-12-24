// Renders the logos in docs/brand/ to PNG files with headless Chrome, in the app's typefaces (an SVG
// shown as an image can't load a font, so the README uses these PNGs).
//
// Usage: node docs/icon/render.mjs [CHROME]
import { execFileSync } from "node:child_process";
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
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

const temp = mkdtempSync(join(tmpdir(), "madness-brand-"));
try {
  for (const [source, output, width, height, scale, transparent] of jobs) {
    const svg = readFileSync(join(brand, source), "utf8")
      .replace("<svg ", `<svg style="display:block;width:${width}px;height:${height}px" `);
    const page = join(temp, "page.html");
    writeFileSync(page, `<!doctype html><meta charset="utf-8"><style>
      @font-face { font-family: Anybody; src: url("${font("anybody.ttf")}"); font-weight: 100 900; font-stretch: 50% 150%; }
      @font-face { font-family: Archivo; src: url("${font("archivo.ttf")}"); font-weight: 100 900; font-stretch: 62% 125%; }
      html, body { margin: 0; overflow: hidden; background: transparent; }</style>${svg}`);
    execFileSync(chrome, [
      "--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files",
      `--user-data-dir=${join(temp, "chrome")}`, `--window-size=${width},${height}`, `--force-device-scale-factor=${scale}`,
      ...(transparent ? ["--default-background-color=00000000"] : []),
      "--virtual-time-budget=3000", `--screenshot=${join(brand, output)}`, pathToFileURL(page).href,
    ], { stdio: "ignore" });
    console.log("wrote", output);
  }
} finally {
  rmSync(temp, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
}
