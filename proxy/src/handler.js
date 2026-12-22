// The included assistant: checks the request came from the real app, counts it against that phone,
// then forwards it with the owner's key. The app can't choose the model or the answer length, and
// never sees the key.
import { Rejected, boundChallenge, challengeIsOurs, deviceOf, newChallenge, newToken, readChain, requireGenuine, revocations } from "./attest.js";

// A 90 second recording is about 3.9 million characters of base64; everything typed is far smaller.
const MAX_BODY = 4_100_000;
const MAX_TEXT = 64_000;
const MAX_AUDIO = 4_000_000;
const MAX_MESSAGES = 16;
const ROLES = new Set(["system", "user", "assistant"]);

const fail = (status, message) => Response.json({ error: { message } }, { status });

const number = (value, fallback) => {
  const n = Number(value);
  return Number.isFinite(n) && n >= 0 && value !== "" ? n : fallback;
};

/** The messages with nothing in them that we didn't ask for, or null. Only the newest may carry a recording. */
function clean(messages) {
  if (!Array.isArray(messages) || !messages.length || messages.length > MAX_MESSAGES) return null;
  let text = 0;
  const out = messages.map((m, i) => {
    if (!m || !ROLES.has(m.role)) return null;
    if (typeof m.content === "string") {
      text += m.content.length;
      return { role: m.role, content: m.content };
    }
    if (i !== messages.length - 1 || m.role !== "user" || !Array.isArray(m.content) || m.content.length !== 2) return null;
    const [words, sound] = m.content;
    const data = sound?.input_audio?.data;
    if (words?.type !== "text" || typeof words.text !== "string" || sound?.type !== "input_audio" || typeof data !== "string" || !data || data.length > MAX_AUDIO) return null;
    text += words.text.length;
    return { role: m.role, content: [{ type: "text", text: words.text }, { type: "input_audio", input_audio: { data, format: "wav" } }] };
  });
  return out.every(Boolean) && text <= MAX_TEXT ? out : null;
}

const signersOf = (env) => (env.APP_CERT_SHA256 ?? "").toLowerCase().replaceAll(":", "").split(",").map((s) => s.trim()).filter(Boolean);

/** The body, or null when it's too long to be ours. */
async function bodyOf(request) {
  if (number(request.headers.get("Content-Length"), 0) > MAX_BODY) return null;
  const bytes = Buffer.from(await request.arrayBuffer());
  return bytes.length > MAX_BODY ? null : bytes;
}

function parse(bytes) {
  try { return JSON.parse(bytes.toString()) ?? {}; } catch { return {}; }
}

/**
 * @param quota `take(day, limits)` counts one question against every `[key, limit]` pair, or returns
 *   the first key that's full without counting; `refund(day, keys)` gives it back.
 */
export async function handle(request, env, quota, send = fetch, roots = undefined) {
  if (!env.UPSTREAM_URL || !env.UPSTREAM_KEY || !env.MODEL || !env.APP_PACKAGE || !signersOf(env).length) {
    return fail(503, "The assistant service isn't set up yet.");
  }
  const route = `${request.method} ${new URL(request.url).pathname}`;
  if (route === "GET /v1/attest") return Response.json({ challenge: newChallenge(env.UPSTREAM_KEY) }, { headers: { "Cache-Control": "no-store" } });
  if (route === "POST /v1/attest") return attest(request, env, send, roots);
  if (route === "POST /v1/chat/completions") return ask(request, env, quota, send);
  return fail(404, "Not found.");
}

async function attest(request, env, send, roots) {
  const bytes = await bodyOf(request);
  if (!bytes) return fail(413, "That request is too long.");
  const { challenge, device, chain } = parse(bytes);
  const shaped = typeof challenge === "string" && /^[0-9a-f]{64}$/.test(device) &&
    Array.isArray(chain) && chain.length <= 8 && chain.every((c) => typeof c === "string");
  if (!shaped) return fail(400, "That request couldn't be read.");
  if (!challengeIsOurs(env.UPSTREAM_KEY, challenge)) return fail(400, "That took too long. Try again.");

  let revoked;
  try {
    revoked = await revocations(send);
  } catch (e) {
    console.log("attest", e.message);
    return fail(503, "The assistant service can't check phones right now. Try again later.");
  }
  try {
    const info = readChain(chain.map((c) => Buffer.from(c, "base64")), revoked, Date.now(), roots);
    requireGenuine(info, { appPackage: env.APP_PACKAGE, signers: signersOf(env), challenge: boundChallenge(challenge, device) });
    return Response.json({ token: newToken(env.UPSTREAM_KEY, info.key, device) });
  } catch (e) {
    if (!(e instanceof Rejected)) throw e;
    console.log("attest rejected:", e.message);
    return fail(403, "The included assistant only works in the official app on a phone with a locked, unmodified system. You can add your own key in Settings.");
  }
}

async function ask(request, env, quota, send) {
  const bytes = await bodyOf(request);
  if (!bytes) return fail(413, "That message is too long.");
  const device = deviceOf(env.UPSTREAM_KEY, request.headers.get("X-Attest-Token"), request.headers.get("X-Attest-Signature"), bytes);
  // 401 tells the app to attest again.
  if (!device) return fail(401, "This phone couldn't be verified. Try again.");

  const messages = clean(parse(bytes).messages);
  if (!messages) return fail(400, "That request couldn't be read.");

  const day = new Date().toISOString().slice(0, 10);
  const own = `device:${device}`;
  const limits = [[own, number(env.DEVICE_DAILY, 15)], ["all", number(env.GLOBAL_DAILY, 1000)]];
  const full = await quota.take(day, limits);
  if (full) {
    return fail(429, full === own
      ? "That's all the included messages for today. They reset at midnight UTC, or add your own key in Settings."
      : "The included assistant is at its limit for today. Try tomorrow, or add your own key in Settings.");
  }
  const refund = () => quota.refund(day, limits.map(([key]) => key));

  let upstream;
  try {
    upstream = await send(`${env.UPSTREAM_URL.replace(/\/+$/, "")}/chat/completions`, {
      method: "POST",
      headers: { Authorization: `Bearer ${env.UPSTREAM_KEY}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        model: env.MODEL,
        stream: true,
        [env.TOKEN_PARAM || "max_tokens"]: number(env.MAX_TOKENS, 1000),
        ...(env.REASONING_EFFORT && { reasoning_effort: env.REASONING_EFFORT }),
        messages,
      }),
    });
  } catch {
    await refund();
    return fail(502, "The assistant service couldn't be reached. Try again.");
  }
  if (!upstream.ok) {
    await refund();
    // The provider's own error can name the key or account, so it stays in the logs.
    console.log("upstream", upstream.status, (await upstream.text()).slice(0, 500));
    return fail(502, "The assistant service isn't answering right now. Try again later.");
  }
  return new Response(upstream.body, {
    headers: { "Content-Type": "text/event-stream", "Cache-Control": "no-store" },
  });
}
