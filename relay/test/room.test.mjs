// The relay as the players' apps meet it: the real Worker and Durable Object, run locally.
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { unstable_startWorker } from "wrangler";

let worker;
let base;
before(async () => {
  worker = await unstable_startWorker({ config: "wrangler.toml", dev: { persist: false, logLevel: "none", server: { port: 0 }, inspector: false, watch: false } });
  await worker.ready;
  base = await worker.url;
});
after(() => worker?.dispose());

const call = async (path, body) => (await fetch(new URL(path, base), body && { method: "POST", body: JSON.stringify(body) })).json();

/** Connects a player; [next] resolves with their next message of a type. */
async function connect(code, token) {
  const url = new URL(`/api/rooms/${code}/socket`, base);
  url.protocol = "ws:";
  const socket = new WebSocket(url, { headers: { Authorization: `Bearer ${token}` } });
  const inbox = [];
  const waiting = [];
  socket.onmessage = ({ data }) => {
    inbox.push(JSON.parse(data));
    for (const check of [...waiting]) check();
  };
  const next = (type) =>
    new Promise((resolve) => {
      const check = () => {
        const i = inbox.findIndex((message) => message.type === type);
        if (i < 0) return;
        waiting.splice(waiting.indexOf(check), 1);
        resolve(inbox.splice(i, 1)[0]);
      };
      waiting.push(check);
      check();
    });
  return { next, send: (index, event) => socket.send(JSON.stringify({ type: "event", index, event })), close: () => socket.close() };
}

async function game(rules) {
  const host = await call("/api/rooms", { variant: "STANDARD", limit: 4, side: "WHITE", name: "Ada", ...rules });
  const invitation = await call(`/api/rooms/${host.code}`);
  const guest = await call(`/api/rooms/${host.code}/join`, { name: "Bo" });
  return { host, invitation, guest, white: await connect(host.code, host.token), black: await connect(host.code, guest.token) };
}

test("both players of a quantum game get the same roll for each event, and again when they reconnect", { timeout: 30_000 }, async () => {
  const { host, invitation, guest, white, black } = await game({ quantum: true });
  for (const seen of [host, invitation, guest, await white.next("hello"), await black.next("hello")]) assert.equal(seen.quantum, true);

  const rolls = [];
  for (const [index, player] of [white, black, white].entries()) {
    player.send(index, `turn ${index}`);
    const [a, b] = [await white.next("event"), await black.next("event")];
    assert.deepEqual(a, b);
    assert.match(a.roll, /^[0-9a-f]{16}$/);
    rolls.push(a.roll);
  }
  assert.equal(new Set(rolls).size, 3);

  // An event for an index already taken is dropped, so nobody can ask for another roll.
  white.send(0, "turn again");
  const again = await connect(host.code, guest.token);
  assert.deepEqual((await again.next("hello")).events.map((e) => e.roll), rolls);
  for (const player of [white, black, again]) player.close();
});

test("everyone in a possession game is told of it, and its events have no rolls", { timeout: 30_000 }, async () => {
  const { host, invitation, guest, white, black } = await game({ possession: true });
  for (const seen of [host, invitation, guest, await white.next("hello"), await black.next("hello")]) assert.equal(seen.possession, true);
  white.send(0, "turn 0");
  assert.deepEqual(await black.next("event"), { type: "event", index: 0, side: "WHITE", event: "turn 0" });
  for (const player of [white, black]) player.close();
});

test("a game without the rule has no rolls", { timeout: 30_000 }, async () => {
  const { invitation, white, black } = await game({});
  assert.equal(invitation.quantum, false);
  assert.equal(invitation.possession, false);
  await white.next("hello");
  await black.next("hello");
  white.send(0, "turn 0");
  assert.deepEqual(await black.next("event"), { type: "event", index: 0, side: "WHITE", event: "turn 0" });
  for (const player of [white, black]) player.close();
});
