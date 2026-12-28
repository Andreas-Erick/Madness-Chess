// Pure protocol validation, code generation and HTML rendering for the Madness Chess relay.
// Kept free of Cloudflare runtime imports so automated Node tests can exercise every boundary directly.

export const CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
export const CODE_LENGTH = 10;
export const MAX_NAME_LENGTH = 20;
export const MAX_EVENT_LENGTH = 8_000;
export const MAX_EVENTS = 5_000;
export const MAX_HTTP_BODY_BYTES = 4_096;

/** Maximum byte value < 256 that is an exact multiple of CODE_ALPHABET.length (31 * 8 = 248). */
const UNBIASED_CEILING = Math.floor(256 / CODE_ALPHABET.length) * CODE_ALPHABET.length;

/** Generates a 10-character game code with zero modulo bias. */
export function randomCode() {
  const chars = [];
  const buf = new Uint8Array(CODE_LENGTH * 2);
  while (chars.length < CODE_LENGTH) {
    crypto.getRandomValues(buf);
    for (let i = 0; i < buf.length && chars.length < CODE_LENGTH; i++) {
      if (buf[i] < UNBIASED_CEILING) {
        chars.push(CODE_ALPHABET[buf[i] % CODE_ALPHABET.length]);
      }
    }
  }
  return chars.join("");
}

export function validCode(code) {
  return typeof code === "string" && code.length === CODE_LENGTH && [...code].every((c) => CODE_ALPHABET.includes(c));
}

export function validSettings(body) {
  if (!body || typeof body !== "object" || Array.isArray(body)) return null;
  const { variant, limit, side } = body;
  if (typeof variant !== "string" || !/^[A-Z_]{1,32}$/.test(variant)) return null;
  if (limit !== null && !(Number.isInteger(limit) && limit >= 1 && limit <= 99)) return null;
  if (side !== "WHITE" && side !== "BLACK") return null;
  const name = validName(body.name);
  if (!name) return null;
  // The Inferno rule (taken pieces can be won back); games from before it was offered are without.
  const inferno = body.inferno === true;
  // The Quantum rule (pieces split into halves, and the relay rolls for which is real); likewise.
  const quantum = body.quantum === true;
  // The Possession rule (a capturing piece becomes what it took); likewise.
  const possession = body.possession === true;
  // The Looking Glass rule (a piece that lands on another board is swapped for its reflection); likewise.
  const looking_glass = body.looking_glass === true;
  // The Crumbling rule (boards lose their outer squares as turns go by); likewise.
  const crumbling = body.crumbling === true;
  // The Treachery rule (a piece left attacked and undefended changes sides); likewise.
  const treachery = body.treachery === true;
  // The Paradox rule (a piece taken in the past fades from the present); likewise.
  const paradox = body.paradox === true;
  // The Amnesia rule (a player sees only what their pieces reach; the apps hide the rest); likewise.
  const amnesia = body.amnesia === true;
  return { variant, limit, side, name, inferno, quantum, possession, looking_glass, crumbling, treachery, paradox, amnesia };
}

/** What a game is played by, for its players and whoever is invited; rules from after a game was made are off in it. */
export function rules(meta) {
  return {
    variant: meta.variant, limit: meta.limit,
    inferno: meta.inferno === true, quantum: meta.quantum === true, possession: meta.possession === true, looking_glass: meta.looking_glass === true,
    crumbling: meta.crumbling === true, treachery: meta.treachery === true, paradox: meta.paradox === true, amnesia: meta.amnesia === true,
  };
}

/**
 * A random 64-bit number as 16 hexadecimal digits, which decides what a turn's measurements find
 * in a game with the Quantum rule. Made once the turn is in, so no player can know or choose it.
 */
export function randomRoll() {
  return [...crypto.getRandomValues(new Uint8Array(8))].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** [name] trimmed, if it's 1 to 20 characters with no control or formatting characters (save ZWJ inside emojis); otherwise null. */
export function validName(name) {
  if (typeof name !== "string") return null;
  const trimmed = name.trim();
  const length = [...trimmed].length;
  if (
    length < 1 ||
    length > MAX_NAME_LENGTH ||
    trimmed.startsWith("\u200D") ||
    trimmed.endsWith("\u200D") ||
    trimmed.includes("\u200D\u200D") ||
    /[\p{Cc}\p{Zl}\p{Zp}]/u.test(trimmed) ||
    /[\p{Cf}]/u.test(trimmed.replaceAll("\u200D", ""))
  ) {
    return null;
  }
  return trimmed;
}

/** [key], which a seat is taken with, if it's 16 to 64 letters, digits or hyphens; otherwise null, as if there were none. */
export function validKey(key) {
  return typeof key === "string" && /^[A-Za-z0-9-]{16,64}$/.test(key) ? key : null;
}

/** Validates an incoming client WebSocket event payload; returns {index, event} or null. */
export function validEventMessage(data) {
  if (typeof data !== "string" || data.length > MAX_EVENT_LENGTH + 200) return null;
  let message;
  try {
    message = JSON.parse(data);
  } catch {
    return null;
  }
  if (!message || typeof message !== "object" || Array.isArray(message)) return null;
  if (message.type !== "event") return null;
  const { index, event } = message;
  if (!Number.isInteger(index) || index < 0) return null;
  if (typeof event !== "string" || event.length === 0 || event.length > MAX_EVENT_LENGTH) return null;
  return { index, event };
}

export function escapeHtml(text) {
  return String(text).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

export function opposite(side) {
  return side === "WHITE" ? "BLACK" : "WHITE";
}

export function eventKey(index) {
  return "e:" + String(index).padStart(6, "0");
}

/** Reads and parses a bounded JSON body; returns {tooLarge: true} when exceeding MAX_HTTP_BODY_BYTES. */
export async function readBoundedJson(request) {
  const declared = Number(request.headers.get("content-length") || 0);
  if (declared > MAX_HTTP_BODY_BYTES) return { tooLarge: true, body: null };
  let text;
  try {
    text = await request.text();
  } catch {
    return { tooLarge: false, body: null };
  }
  if (text.length > MAX_HTTP_BODY_BYTES) return { tooLarge: true, body: null };
  try {
    return { tooLarge: false, body: JSON.parse(text) };
  } catch {
    return { tooLarge: false, body: null };
  }
}

/**
 * The page a shared link shows when it doesn't open the app directly: the app isn't installed, or
 * the link was opened inside another app's browser.
 */
export function invitationPage(url, code, invitation, env) {
  const downloadUrl = /^https:\/\//i.test(String(env.DOWNLOAD_URL || "")) ? String(env.DOWNLOAD_URL) : "https://github.com";
  const fallback = encodeURIComponent(downloadUrl);
  const scheme = url.protocol === "http:" ? "http" : "https";
  const pkg = String(env.APP_PACKAGE || "").replace(/[^A-Za-z0-9._]/g, "");
  const intent = `intent://${url.host}/join/${code}#Intent;scheme=${scheme};package=${pkg};S.browser_fallback_url=${fallback};end`;
  const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Madness Chess invitation</title>
<style>
  :root { color-scheme: light; }
  body { margin: 0; min-height: 100vh; min-height: 100dvh; display: grid; place-items: center; color: #2e2a38;
         background: conic-gradient(#d7d2e0 25%, #e4e1ea 0 50%, #d7d2e0 0 75%, #e4e1ea 0) 50% 0 / 104px 104px;
         font: 17px/1.5 system-ui, sans-serif; overflow-x: clip; }
  main { box-sizing: border-box; width: min(360px, 100% - 32px); margin: 32px 0; padding: 32px 20px; text-align: center;
         background: #f3f1f6; border-radius: 6px; box-shadow: 0 8px 24px #2e2a3826; }
  h1 { font: 900 38px/1 "Arial Black", system-ui, sans-serif; letter-spacing: -0.02em; margin: 0; }
  .sub { font-weight: 900; letter-spacing: 0.45em; margin: 6px 0 24px 0.45em; }
  .code { font: 600 30px/1 ui-monospace, monospace; font-variant-numeric: tabular-nums; letter-spacing: 0.15em; margin: 8px 0 24px; }
  a.button { display: block; padding: 13px 20px; border: 1.5px solid #4b455a; border-radius: 4px; text-decoration: none;
             font-weight: 600; margin: 10px 0; background: #4b455a; color: #f6f4f9; }
  a.secondary { background: #f3f1f6; color: #2e2a38; }
  p.small { font-size: 14px; color: #5c5769; }
</style>
</head>
<body>
<main>
  <h1>MADNESS</h1>
  <p class="sub">CHESS</p>
  <p>${
    !invitation
      ? "There's no game with this code. It may have expired: ask for a new invitation."
      : invitation.full
        ? "This game already has two players."
        : `${escapeHtml(invitation.hostName)} invites you to a game of chess with time travel.`
  }</p>
  <div class="code">${escapeHtml(code.slice(0, 5))}-${escapeHtml(code.slice(5))}</div>
  <a class="button" href="${escapeHtml(intent)}">Open in the app</a>
  <a class="button secondary" href="${escapeHtml(downloadUrl)}" rel="noopener noreferrer">Download the app</a>
  <p class="small">Or open Madness Chess, choose <b>Join a friend</b> and enter the code.</p>
</main>
</body>
</html>`;
  return new Response(html, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "x-content-type-options": "nosniff",
      "x-frame-options": "DENY",
      // Do not leak the secret invitation code in the Referer header when opening Download.
      "referrer-policy": "no-referrer",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
    },
  });
}
