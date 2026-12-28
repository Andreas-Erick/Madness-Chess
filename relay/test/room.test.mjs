// The relay as the players' apps meet it: the real Worker and Durable Object, run locally.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { after, before, test } from "node:test";
import { unstable_startWorker } from "wrangler";

/** What the app calls the key it joins with. */
const { field } = JSON.parse(readFileSync(new URL("./vectors.json", import.meta.url), "utf8")).keys;

let worker;
let base;
before(async () => {
  worker = await unstable_startWorker({ config: "wrangler.toml", dev: { persist: false, logLevel: "none", server: { port: 0 }, inspector: false, watch: false } });
  await worker.ready;
  base = await worker.url;
});
after(() => worker?.dispose());

let calls = 0;

/** A request from an address of its own, as the relay takes only so many a minute from one. */
const call = async (path, body) => {
  const headers = { "CF-Connecting-IP": `10.1.0.${++calls}` };
  return (await fetch(new URL(path, base), body ? { method: "POST", body: JSON.stringify(body), headers } : { headers })).json();
};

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
  return { next, unread: () => inbox, send: (index, event) => socket.send(JSON.stringify({ type: "event", index, event })), close: () => socket.close() };
}

/** Asks for the free seat, from an address of its own, as the relay takes only so many joins a minute from one. */
async function join(code, body, address) {
  const response = await fetch(new URL(`/api/rooms/${code}/join`, base), { method: "POST", body: JSON.stringify(body), headers: { "CF-Connecting-IP": address } });
  return { status: response.status, body: await response.json() };
}

const create = (rules) => call("/api/rooms", { variant: "STANDARD", limit: 4, side: "WHITE", name: "Ada", ...rules });

async function game(rules) {
  const host = await create(rules);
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

for (const rule of ["possession", "looking_glass", "crumbling", "treachery", "paradox", "amnesia"]) test(`everyone in a ${rule} game is told of it, and its events have no rolls`, { timeout: 30_000 }, async () => {
  const { host, invitation, guest, white, black } = await game({ [rule]: true });
  for (const seen of [host, invitation, guest, await white.next("hello"), await black.next("hello")]) assert.equal(seen[rule], true);
  white.send(0, "turn 0");
  assert.deepEqual(await black.next("event"), { type: "event", index: 0, side: "WHITE", event: "turn 0" });
  for (const player of [white, black]) player.close();
});

test("a game without the rule has no rolls", { timeout: 30_000 }, async () => {
  const { invitation, white, black } = await game({});
  assert.equal(invitation.quantum, false);
  assert.equal(invitation.possession, false);
  assert.equal(invitation.looking_glass, false);
  assert.equal(invitation.crumbling, false);
  assert.equal(invitation.treachery, false);
  assert.equal(invitation.paradox, false);
  assert.equal(invitation.amnesia, false);
  await white.next("hello");
  await black.next("hello");
  white.send(0, "turn 0");
  assert.deepEqual(await black.next("event"), { type: "event", index: 0, side: "WHITE", event: "turn 0" });
  for (const player of [white, black]) player.close();
});

test("a join with the same key gets the same seat again, and nobody else does", { timeout: 30_000 }, async () => {
  const { code, token } = await create({ possession: true });
  const white = await connect(code, token);
  const key = crypto.randomUUID();
  const first = await join(code, { name: "Bo", [field]: key }, "10.0.0.1");
  assert.equal(first.status, 200);
  assert.deepEqual(first.body, { code, token: first.body.token, side: "BLACK", variant: "STANDARD", limit: 4, inferno: false, quantum: false, possession: true, looking_glass: false, crumbling: false, treachery: false, paradox: false, amnesia: false });
  assert.equal((await white.next("joined")).name, "Bo");

  // The answer was lost, so the friend's app asks again. The game stays as it is, whatever name it gives.
  assert.deepEqual(await join(code, { name: "Someone", [field]: key }, "10.0.0.1"), first);
  for (const other of [{ key: crypto.randomUUID() }, { key: key.toUpperCase() }, { key: [key] }, {}, { key: null }]) {
    assert.equal((await join(code, { name: "Cy", ...other }, "10.0.0.1")).status, 409, JSON.stringify(other));
  }

  const invitation = await call(`/api/rooms/${code}`);
  assert.equal(invitation.full, true);
  const black = await connect(code, first.body.token);
  const hello = await black.next("hello");
  assert.deepEqual(hello.names, { WHITE: "Ada", BLACK: "Bo" });
  // The key takes the seat, so it's for the relay alone.
  for (const seen of [invitation, first.body, hello, await white.next("hello")]) assert.ok(!JSON.stringify(seen).includes(key));

  // Everything the host was sent comes in order: had the seat been announced again, it would be before this.
  black.send(0, "turn 0");
  await white.next("event");
  assert.deepEqual(white.unread().filter((message) => message.type === "joined"), []);
  for (const player of [white, black]) player.close();
});

test("a join without a proper key takes the seat once, as before there were keys", { timeout: 30_000 }, async () => {
  for (const [i, body] of [{}, { key: "tooshort" }, { key: "x".repeat(65) }, { key: "not a proper key!" }].entries()) {
    const { code } = await create({});
    assert.equal((await join(code, { name: "Bo", ...body }, `10.0.1.${i}`)).status, 200);
    assert.equal((await join(code, { name: "Bo", ...body }, `10.0.1.${i}`)).status, 409);
  }
});

test("of joins at the same moment one gets the seat, and all with its key", { timeout: 30_000 }, async () => {
  const { code } = await create({});
  const keys = [1, 2, 3].map(() => crypto.randomUUID());
  const joins = await Promise.all([...keys, ...keys].map((key, i) => join(code, { name: `P${i}`, key }, "10.0.2.1")));
  const seated = joins.filter(({ status }) => status === 200);
  assert.deepEqual(joins.map(({ status }) => status).sort(), [200, 200, 409, 409, 409, 409]);
  assert.equal(new Set(seated.map(({ body }) => body.token)).size, 1);
});
