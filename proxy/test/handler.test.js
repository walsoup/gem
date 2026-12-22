import assert from "node:assert/strict";
import { test } from "node:test";
import { handle } from "../src/handler.js";
import { newChallenge, newToken } from "../src/attest.js";
import { phone, root, sha256, signer } from "./fake-phone.js";

const env = {
  UPSTREAM_URL: "https://llm.example/v1/", UPSTREAM_KEY: "secret", MODEL: "m", DEVICE_DAILY: "2",
  APP_PACKAGE: "com.walsoup.gemwallet", APP_CERT_SHA256: signer.toUpperCase().match(/../g).join(":"),
};
const device = "d".repeat(64);
const hi = { messages: [{ role: "user", content: "hi" }] };

function counter() {
  const used = new Map();
  return {
    used,
    async take(_day, limits) {
      const full = limits.find(([key, limit]) => (used.get(key) ?? 0) >= limit);
      if (full) return full[0];
      for (const [key] of limits) used.set(key, (used.get(key) ?? 0) + 1);
      return null;
    },
    async refund(_day, keys) {
      for (const key of keys) used.set(key, used.get(key) - 1);
    },
  };
}

const answers = async (url) => String(url).includes("attestation/status")
  ? Response.json({ entries: { ff: { status: "REVOKED" } } }) : new Response("data: [DONE]\n\n");

const get = () => handle(new Request("https://proxy.example/v1/attest"), env, counter(), answers, [root]);
const post = (path, body, headers = {}) => new Request(`https://proxy.example${path}`, { method: "POST", headers, body });

/** Attests the way the app does. */
async function enrol(options = {}, id = device) {
  const { challenge } = await (await get()).json();
  const made = phone(sha256(`${challenge}\n${id}`), options);
  const response = await handle(post("/v1/attest", JSON.stringify({ challenge, device: id, chain: made.chain })), env, counter(), answers, [root]);
  return { status: response.status, ...(await response.json()), sign: made.sign };
}

const ask = ({ token, sign }, body = hi) => {
  const text = JSON.stringify(body);
  return post("/v1/chat/completions", text, { "X-Attest-Token": token, "X-Attest-Signature": sign(text) });
};

test("the real app gets a token and an answer, with the owner's key and model", async () => {
  const app = await enrol();
  assert.equal(app.status, 200);
  let sent;
  const response = await handle(ask(app, { ...hi, model: "expensive", max_tokens: 99999 }), env, counter(), async (url, init) => {
    sent = { url, ...init };
    return new Response("data: [DONE]\n\n");
  });
  assert.equal(response.status, 200);
  assert.equal(sent.url, "https://llm.example/v1/chat/completions");
  assert.equal(sent.headers.Authorization, "Bearer secret");
  assert.deepEqual(JSON.parse(sent.body), { model: "m", stream: true, max_tokens: 1000, ...hi });
});

test("a set reasoning effort is sent, whatever the app asks for", async () => {
  let sent;
  await handle(ask(await enrol(), { ...hi, reasoning_effort: "max" }), { ...env, REASONING_EFFORT: "minimal" }, counter(), async (_url, init) => {
    sent = JSON.parse(init.body);
    return new Response("data: [DONE]\n\n");
  });
  assert.equal(sent.reasoning_effort, "minimal");
});

test("remotely provisioned phones pass until their certificates run out", async () => {
  assert.equal((await enrol({ remote: true })).status, 200);
  assert.equal((await enrol({ remote: true, until: new Date("2020-01-01") })).status, 403);
  assert.equal((await enrol({ until: new Date("2020-01-01") })).status, 200, "factory keys are trusted past their date");
});

for (const [what, options] of Object.entries({
  "a repackaged app": { cert: "cd".repeat(32) },
  "another app": { app: "com.evil" },
  "an unlocked bootloader": { locked: false },
  "a modified system": { boot: 2 },
  "a self-signed system": { boot: 1 },
  "a software key or emulator": { level: 0 },
  "an imported key": { origin: 2 },
  "a key that can certify others": { purposes: [2, 7] },
  "a chain extended with an invented certificate": { extra: true },
})) test(`refuses ${what}`, async () => assert.equal((await enrol(options)).status, 403));

test("refuses a chain made for another device id, or an old or made-up challenge", async () => {
  const { challenge } = await (await get()).json();
  const send = (c, id, chain) => handle(post("/v1/attest", JSON.stringify({ challenge: c, device: id, chain })), env, counter(), answers, [root]);
  const { chain } = phone(sha256(`${challenge}\n${device}`));
  assert.equal((await send(challenge, "e".repeat(64), chain)).status, 403);
  const old = newChallenge("secret", Date.now() - 11 * 60_000);
  assert.equal((await send(old, device, phone(sha256(`${old}\n${device}`)).chain)).status, 400);
  assert.equal((await send(`${Date.now()}.x`, device, chain)).status, 400);
});

test("a root that isn't Google's is refused", async () => {
  const { challenge } = await (await get()).json();
  const { chain } = phone(sha256(`${challenge}\n${device}`));
  assert.equal((await handle(post("/v1/attest", JSON.stringify({ challenge, device, chain })), env, counter(), answers)).status, 403);
});

test("questions need the token and a signature over exactly this body", async () => {
  const app = await enrol();
  const other = await enrol({}, "e".repeat(64));
  const quota = counter();
  const status = async (request) => (await handle(request, env, quota, answers)).status;
  assert.equal(await status(post("/v1/chat/completions", JSON.stringify(hi))), 401);
  assert.equal(await status(ask({ token: app.token, sign: other.sign })), 401);
  assert.equal(await status(post("/v1/chat/completions", "{}", { "X-Attest-Token": app.token, "X-Attest-Signature": app.sign(JSON.stringify(hi)) })), 401);
  const [claims, sum] = app.token.split(".");
  const altered = Buffer.from(JSON.stringify({ ...JSON.parse(Buffer.from(claims, "base64url")), device: "f".repeat(64) })).toString("base64url");
  assert.equal(await status(ask({ token: `${altered}.${sum}`, sign: app.sign })), 401);
  const expired = newToken("secret", JSON.parse(Buffer.from(claims, "base64url")).key, device, Date.now() - 8 * 86_400_000);
  assert.equal(await status(ask({ token: expired, sign: app.sign })), 401);
  assert.equal(quota.used.size, 0);
  assert.equal(await status(ask(app)), 200);
});

test("attesting again, as after a reinstall, doesn't reset the daily limit", async () => {
  const quota = counter();
  assert.equal((await handle(ask(await enrol()), env, quota, answers)).status, 200);
  assert.equal((await handle(ask(await enrol()), env, quota, answers)).status, 200);
  const third = await handle(ask(await enrol()), env, quota, answers);
  assert.equal(third.status, 429);
  assert.match((await third.json()).error.message, /included messages/);
});

test("a failed upstream call costs nothing and doesn't leak its error", async () => {
  const quota = counter();
  const response = await handle(ask(await enrol()), env, quota, async () => new Response("bad key sk-123", { status: 401 }));
  assert.equal(response.status, 502);
  assert.doesNotMatch(await response.text(), /sk-123/);
  assert.deepEqual([...quota.used.values()], [0, 0]);
});

test("malformed requests are refused before counting, and an unset signing key closes the service", async () => {
  const app = await enrol();
  const quota = counter();
  assert.equal((await handle(ask(app, { messages: [] }), env, quota)).status, 400);
  assert.equal((await handle(ask(app, { messages: [{ role: "tool", content: "a" }] }), env, quota)).status, 400);
  assert.equal((await handle(ask(app, { messages: [{ role: "user", content: "a".repeat(70_000) }] }), env, quota)).status, 400);
  assert.equal((await handle(ask(app, { messages: [{ role: "user", content: "a".repeat(4_200_000) }] }), env, quota)).status, 413);
  assert.equal((await handle(ask(app), { ...env, APP_CERT_SHA256: "" }, quota)).status, 503);
  assert.equal(quota.used.size, 0);
});

test("a recording is passed on, only as the newest message and only as audio", async () => {
  const app = await enrol();
  const voice = (data) => ({ role: "user", content: [{ type: "text", text: "listen" }, { type: "input_audio", input_audio: { data, format: "wav" } }] });
  let sent;
  const send = async (_url, init) => {
    sent = JSON.parse(init.body);
    return new Response("data: [DONE]\n\n");
  };
  assert.equal((await handle(ask(app, { messages: [voice("A".repeat(3_900_000))] }), env, counter(), send)).status, 200);
  assert.deepEqual(sent.messages[0].content[1].input_audio.format, "wav");
  assert.equal((await handle(ask(app, { messages: [voice("AAAA"), ...hi.messages] }), env, counter(), send)).status, 400);
  const image = { role: "user", content: [{ type: "text", text: "x" }, { type: "image_url", image_url: { url: "https://x" } }] };
  assert.equal((await handle(ask(app, { messages: [image] }), env, counter(), send)).status, 400);
});
