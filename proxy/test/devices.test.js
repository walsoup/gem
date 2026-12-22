// Chains from real phones, from the test data of github.com/android/keyattestation (Apache 2.0).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { Rejected, readChain, requireGenuine } from "../src/attest.js";

const chain = (name) => readFileSync(new URL(`devices/${name}.pem`, import.meta.url), "utf8").match(/-----BEGIN[^]+?-----END CERTIFICATE-----/g);
const at = (day) => Date.parse(day);

test("a locked Sony with factory keys, past its certificates' dates", () => {
  const info = readChain(chain("locked-sony"), {}, at("2026-12-22"));
  const challenge = Buffer.from("Pq/k1d0AkN5aQrQytCSBr1zimWNlayWExZpJLeFtAMk=", "base64");
  const signers = [Buffer.from("8P1sW0EPJcslw7UzRsiXL64w+O50Ed+RBICtay1g24M=", "base64").toString("hex")];
  requireGenuine(info, { appPackage: "com.android.vending", signers, challenge });
  assert.throws(() => requireGenuine(info, { appPackage: "com.walsoup.gemwallet", signers, challenge }), /another app/);
  assert.throws(() => requireGenuine(info, { appPackage: "com.android.vending", signers: ["00"], challenge }), /another signing key/);
});

test("Pixels with remotely provisioned keys, under the old root and the 2026 one", () => {
  for (const [name, day] of [["locked-pixel9-rkp", "2025-09-26"], ["locked-pixel9a-2026root", "2026-02-24"]]) {
    const info = readChain(chain(name), {}, at(day));
    assert.deepEqual([info.locked, info.bootState, info.attestationLevel, info.origin, info.packages], [true, 0, 1, 0, ["com.google.android.attestation"]]);
    assert.throws(() => readChain(chain(name), {}, at("2026-12-22")), /expired/);
  }
});

test("unlocked Pixels have valid chains and are still refused", () => {
  for (const name of ["unlocked-pixel2", "unlocked-pixel3"]) {
    const info = readChain(chain(name), {}, at("2026-12-22"));
    assert.throws(() => requireGenuine({ ...info, purposes: [2] }, {}), /unlocked/);
  }
});

test("a revoked, reordered, shortened or altered chain is refused", () => {
  const sony = chain("locked-sony");
  const revoked = { "3882667606589968575": { status: "REVOKED" } };
  assert.throws(() => readChain(sony, revoked), /revoked/);
  assert.throws(() => readChain([sony[1], sony[0], sony[2], sony[3]], {}), Rejected);
  assert.throws(() => readChain(sony.slice(0, 3), {}), Rejected);
  const der = Buffer.from(sony[0].replace(/-----[^-]+-----|\s/g, ""), "base64");
  der[der.length - 200] ^= 1;
  assert.throws(() => readChain([der, ...sony.slice(1)], {}), Rejected);
});
