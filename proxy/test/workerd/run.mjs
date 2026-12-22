// npm run test:workerd
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { unstable_startWorker } from "wrangler";
import { phone, root, sha256, signer } from "../fake-phone.js";

const text = (value) => ({ type: "plain_text", value });
const worker = await unstable_startWorker({
  config: fileURLToPath(new URL("../../wrangler.jsonc", import.meta.url)),
  entrypoint: fileURLToPath(new URL("worker.js", import.meta.url)),
  bindings: {
    UPSTREAM_KEY: text("secret"), MODEL: text("m"), APP_CERT_SHA256: text(signer),
    DEVICE_DAILY: text("2"), TEST_ROOT: text(root),
  },
  dev: { persist: false, server: { port: 0 } },
});
try {
  const call = (path, init) => worker.fetch(`http://proxy${path}`, init);

  for (const [name, day, locked] of [["locked-sony", "2026-12-22", true], ["locked-pixel9-rkp", "2025-09-26", true], ["unlocked-pixel3", "2026-12-22", false]]) {
    const chain = readFileSync(new URL(`../devices/${name}.pem`, import.meta.url), "utf8")
      .match(/-----BEGIN[^]+?-----END CERTIFICATE-----/g).map((p) => p.replace(/-----[^-]+-----|\s/g, ""));
    const got = await (await call("/device", { method: "POST", body: JSON.stringify({ chain, now: Date.parse(day) }) })).json();
    assert.equal(got.locked, locked, `${name}: ${JSON.stringify(got)}`);
    console.log("ok", name, JSON.stringify(got));
  }

  const device = "d".repeat(64);
  const { challenge } = await (await call("/v1/attest")).json();
  const app = phone(sha256(`${challenge}\n${device}`));
  const attested = await call("/v1/attest", { method: "POST", body: JSON.stringify({ challenge, device, chain: app.chain }) });
  assert.equal(attested.status, 200, await attested.clone().text());
  const { token } = await attested.json();
  console.log("ok attest");

  const body = JSON.stringify({ messages: [{ role: "user", content: "hi" }] });
  const ask = () => call("/v1/chat/completions", { method: "POST", body, headers: { "X-Attest-Token": token, "X-Attest-Signature": app.sign(body) } });
  const statuses = [];
  for (let i = 0; i < 3; i++) statuses.push((await ask()).status);
  assert.deepEqual(statuses, [200, 200, 429]);
  console.log("ok signed questions and daily limit", statuses.join(" "));
} finally {
  await worker.dispose();
}
