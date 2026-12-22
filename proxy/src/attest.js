// Android key attestation: proof, signed by the phone's secure hardware, that a key belongs to our
// app, unmodified, on a phone with a locked bootloader. The chain rules follow Google's verifier,
// https://github.com/android/keyattestation
import { X509Certificate, createHash, createHmac, createPublicKey, timingSafeEqual, verify } from "node:crypto";

// https://android.googleapis.com/attestation/root, minus the post-quantum root, which never signs
// chains for the EC keys the app asks for. Compared by key: the RSA root has been reissued often.
const ROOT_KEYS = [
  "MIICIjANBgkqhkiG9w0BAQEFAAOCAg8AMIICCgKCAgEAr7bHgiuxpwHsK7Qui8xUFmOr75gvMsd/dTEDDJdSSxtf6An7xyqpRR90PL2abxM1dEqlXnf2tqw1Ne4Xwl5jlRfdnJLmN0pTy/4lj4/7tv0Sk3iiKkypnEUtR6WfMgH0QZfKHM1+di+y9TFRtv6y//0rb+T+W8a9nsNL/ggjnar86461qO0rOs2cXjp3kOG1FEJ5MVmFmBGtnrKpa73XpXyTqRxB/M0n1n/W9nGqC4FSYa04T6N5RIZGBN2z2MT5IKGbFlbC8UrW0DxW7AYImQQcHtGl/m00QLVWutHQoVJYnFPlXTcHYvASLu+RhhsbDmxMgJJ0mcDpvsC4PjvB+TxywElgS70vE0XmLD+OJtvsBslHZvPBKCOdT0MS+tgSOIfga+z1Z1g7+DVagf7quvmag8jfPioyKvxnK/EgsTUVi2ghzq8wm27ud/mIM7AY2qEORR8Go3TVB4HzWQgpZrt3i5MIlCaY504LzSRiigHCzAPlHws+W0rB5N+er5/2pJKnfBSDiCiFAVtCLOZ7gLiMm0jhO2B6tUXHI/+MRPjy02i59lINMRRev56GKtcd9qO/0kUJWdZTdA2XoS82ixPvZtXQpUpuL12ab+9EaDK8Z4RHJYYfCT3Q5vNAXaiWQ+8PTWm2QgBR/bkwSWc+NpUFgNPN9PvQi8WEg5UmAGMCAwEAAQ==",
  "MHYwEAYHKoZIzj0CAQYFK4EEACIDYgAEI9ojcU7fPlsFCjxy6IRqzgeOoK0b+YsV9FPQywiyw8EQRTkJ9u3qwfnI4DGoSLlBqClTXJfgfCcZvs60FikNMHnu4fkRzObfgDkU2KNXezT9/RQ+XvNslxPHrHCowhGr",
];

const ATTESTATION_OID = Buffer.from("2b06010401d679020111", "hex");
const PURPOSE = 1, ORIGIN = 702, ROOT_OF_TRUST = 704, APPLICATION_ID = 709;
const STATUS_URL = "https://android.googleapis.com/attestation/status";

const CHALLENGE_MS = 10 * 60_000;
const TOKEN_MS = 7 * 24 * 60 * 60_000;

/** The chain is genuine or it isn't; the phone only ever hears "no", the reason goes to the logs. */
export class Rejected extends Error {}
const reject = (why) => { throw new Rejected(why); };

// ---------- just enough DER ----------

function read(bytes, at = 0) {
  const start = at;
  const need = (n) => { if (at + n > bytes.length) reject("truncated DER"); };
  need(2);
  const first = bytes[at++];
  let tag = first & 0x1f;
  if (tag === 0x1f) {
    tag = 0;
    let b;
    do { need(1); b = bytes[at++]; tag = tag * 128 + (b & 0x7f); } while (b & 0x80 && tag < 1e6);
  }
  need(1);
  let length = bytes[at++];
  if (length & 0x80) {
    const n = length & 0x7f;
    if (n === 0 || n > 4) reject("bad DER length");
    need(n);
    length = 0;
    for (let i = 0; i < n; i++) length = length * 256 + bytes[at++];
  }
  need(length);
  return { cls: first >> 6, tag, body: bytes.subarray(at, at + length), start, end: at + length };
}

function children(node) {
  const out = [];
  for (let at = 0; at < node.body.length;) { const child = read(node.body, at); out.push(child); at = child.end; }
  return out;
}

const integer = (node) => node.body.reduce((n, b) => n * 256 + b, 0);

// ---------- certificates ----------

/** The attestation extension's contents, or null when the certificate has none. */
function extension(cert) {
  const tbs = children(read(cert.raw))[0];
  const holder = children(tbs).find((n) => n.cls === 2 && n.tag === 3);
  if (!holder) return null;
  const found = children(children(holder)[0]).map(children).filter((parts) => ATTESTATION_OID.equals(parts[0].body));
  if (found.length > 1) reject("two attestation extensions");
  return found.length ? found[0].at(-1).body : null;
}

function describe(bytes) {
  const f = children(read(bytes));
  if (f.length < 8) reject("short key description");
  const list = (node) => new Map(children(node).map((n) => [n.tag, read(n.body)]));
  const software = list(f[6]);
  const hardware = list(f[7]);

  const trust = hardware.get(ROOT_OF_TRUST);
  const [, locked, state] = trust ? children(trust) : [];
  const app = software.get(APPLICATION_ID);
  const [packages, digests] = app ? children(read(app.body)) : [];
  return {
    attestationLevel: integer(f[1]),
    keyLevel: integer(f[3]),
    challenge: f[4].body,
    purposes: hardware.has(PURPOSE) ? children(hardware.get(PURPOSE)).map(integer) : [],
    origin: hardware.has(ORIGIN) ? integer(hardware.get(ORIGIN)) : null,
    locked: locked ? locked.body[0] === 0xff : false,
    bootState: state ? integer(state) : null,
    packages: packages ? children(packages).map((p) => Buffer.from(children(p)[0].body).toString()) : [],
    signers: digests ? children(digests).map((d) => Buffer.from(d.body).toString("hex")) : [],
  };
}

const spki = (key) => key.export({ type: "spki", format: "der" }).toString("base64");
const serial = (cert) => cert.serialNumber.toLowerCase().replace(/^0+/, "");

/**
 * Checks the chain up to Google's root and returns what the secure hardware said about the key.
 * @param chain DER certificates, leaf first, as `KeyStore.getCertificateChain` returns them
 * @param revoked the `entries` of Google's status list
 */
export function readChain(chain, revoked, now = Date.now(), roots = ROOT_KEYS) {
  try {
    const certs = chain.map((der) => new X509Certificate(der));
    if (certs.length < 4) reject("no hardware attestation");
    const root = certs.at(-1);
    if (!roots.includes(spki(root.publicKey))) reject("unknown root");

    // Keys put in at the factory outlive their certificates; remotely provisioned ones must not.
    const issuer = certs.at(-2).subject;
    const remote = /(^|\n)CN=Droid CA2($|\n)/.test(issuer) && /(^|\n)O=Google LLC($|\n)/.test(issuer);
    if (!remote && !/(^|\n)serialNumber=/.test(issuer)) reject("unknown provisioning");
    // A fixed length stops an attested key from signing one more, invented, certificate.
    if (certs.length !== (remote ? 5 : 4)) reject("wrong chain length");

    certs.forEach((cert, i) => {
      const parent = certs[i + 1] ?? cert;
      if (cert.issuer !== parent.subject) reject("names don't chain");
      if (!cert.verify(parent.publicKey)) reject("bad signature");
      if (Object.hasOwn(revoked, serial(cert))) reject("revoked certificate");
      if (i > 0 && extension(cert)) reject("attestation above the leaf");
      // The phone writes the leaf's dates, so they mean nothing.
      if (i > 0 && remote && (now < Date.parse(cert.validFrom) || now > Date.parse(cert.validTo))) reject("expired certificate");
    });

    const statement = extension(certs[0]);
    if (!statement) reject("no attestation");
    return { ...describe(statement), key: spki(certs[0].publicKey), keyType: certs[0].publicKey.asymmetricKeyType };
  } catch (e) {
    if (e instanceof Rejected) throw e;
    throw new Rejected(`unreadable chain: ${e.message}`);
  }
}

/** Our app, signed with our key, on a phone whose system hasn't been tampered with. */
export function requireGenuine(info, { appPackage, signers, challenge }) {
  if (info.attestationLevel < 1 || info.keyLevel < 1) reject("software key");
  if (info.keyType !== "ec" || info.origin !== 0 || info.purposes.length !== 1 || info.purposes[0] !== 2) reject("not a signing key made in hardware");
  if (!info.locked || info.bootState !== 0) reject("unlocked or modified system");
  if (info.packages.length !== 1 || info.packages[0] !== appPackage) reject(`another app: ${info.packages}`);
  if (!info.signers.length || !info.signers.every((s) => signers.includes(s))) reject(`another signing key: ${info.signers}`);
  if (!Buffer.from(info.challenge).equals(challenge)) reject("wrong challenge");
}

let statusCache = { until: 0, entries: null };

/** Google's list of leaked and withdrawn attestation keys. Throws when it can't be had. */
export async function revocations(send, now = Date.now()) {
  if (now < statusCache.until) return statusCache.entries;
  const response = await send(STATUS_URL, { cf: { cacheEverything: true, cacheTtl: 3600 } });
  if (!response.ok) throw new Error(`status list: ${response.status}`);
  const { entries } = await response.json();
  if (!entries) throw new Error("status list: no entries");
  statusCache = { until: now + 3_600_000, entries };
  return entries;
}

// ---------- challenges and tokens ----------

const mac = (secret, purpose, text) => createHmac("sha256", secret).update(`gemwallet ${purpose} v1\n${text}`).digest("base64url");

function matches(a, b) {
  const x = Buffer.from(a), y = Buffer.from(b);
  return x.length === y.length && timingSafeEqual(x, y);
}

export function newChallenge(secret, now = Date.now()) {
  return `${now}.${mac(secret, "challenge", String(now))}`;
}

export function challengeIsOurs(secret, challenge, now = Date.now()) {
  const [at, sum = ""] = String(challenge).split(".");
  return /^\d{13}$/.test(at) && matches(sum, mac(secret, "challenge", at)) && now - at >= 0 && now - at < CHALLENGE_MS;
}

/** What the app puts in the key. Covering the device id lets the hardware vouch for that too. */
export const boundChallenge = (challenge, device) => createHash("sha256").update(`${challenge}\n${device}`).digest();

/** Names the attested key and device, so requests need no lookup. Useless without the key itself. */
export function newToken(secret, key, device, now = Date.now()) {
  const claims = Buffer.from(JSON.stringify({ key, device, until: now + TOKEN_MS })).toString("base64url");
  return `${claims}.${mac(secret, "token", claims)}`;
}

/** The device a request came from, or null when the token or signature doesn't hold up. */
export function deviceOf(secret, token, signature, body, now = Date.now()) {
  try {
    const [claims, sum = ""] = String(token).split(".");
    if (!matches(sum, mac(secret, "token", claims))) return null;
    const { key, device, until } = JSON.parse(Buffer.from(claims, "base64url"));
    if (now > until) return null;
    const publicKey = createPublicKey({ key: Buffer.from(key, "base64"), format: "der", type: "spki" });
    const signed = Buffer.concat([Buffer.from("gemwallet ask v1\n"), body]);
    return verify("sha256", signed, publicKey, Buffer.from(String(signature), "base64")) ? device : null;
  } catch {
    return null;
  }
}
