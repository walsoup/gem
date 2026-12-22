// A pretend secure chip: signs attestation chains the way a phone does, under a root made up here.
import { createHash, generateKeyPairSync, sign } from "node:crypto";

const length = (n) => n < 128 ? Buffer.from([n]) : n < 256 ? Buffer.from([0x81, n]) : Buffer.from([0x82, n >> 8, n & 255]);
const tlv = (tag, ...parts) => { const body = Buffer.concat(parts); return Buffer.concat([Buffer.from([].concat(tag)), length(body.length), body]); };
const seq = (...p) => tlv(0x30, ...p);
const set = (...p) => tlv(0x31, ...p);
const int = (n) => tlv(0x02, Buffer.from([n]));
const en = (n) => tlv(0x0a, Buffer.from([n]));
const oct = (b) => tlv(0x04, Buffer.from(b));
const oid = (hex) => tlv(0x06, Buffer.from(hex, "hex"));
const high = (tag, ...p) => tlv(tag < 31 ? 0xa0 | tag : [0xbf, 0x80 | (tag >> 7), tag & 127], ...p);
const ecdsa = seq(oid("2a8648ce3d040302"));
const name = (attrs) => seq(...attrs.map(([o, v]) => set(seq(oid(o), tlv(0x0c, Buffer.from(v))))));
const date = (d) => tlv(0x18, Buffer.from(d.toISOString().replace(/[-:T]|\.\d+/g, "")));

const pair = () => generateKeyPairSync("ec", { namedCurve: "P-256" });
const SERIAL = "550405", CN = "550403", O = "55040a";

function certificate({ subject, key, issuer, by, number, extension, until }) {
  const tbs = seq(
    high(0, int(2)), int(number), ecdsa, name(issuer), seq(date(new Date(0)), date(until)), name(subject),
    key.export({ type: "spki", format: "der" }),
    ...(extension ? [high(3, seq(seq(oid("2b06010401d679020111"), oct(extension))))] : []),
  );
  return seq(tbs, ecdsa, tlv(0x03, Buffer.from([0]), sign("sha256", tbs, by)));
}

const rootPair = pair();
export const root = rootPair.publicKey.export({ type: "spki", format: "der" }).toString("base64");
export const signer = "ab".repeat(32);

export const sha256 = (text) => createHash("sha256").update(text).digest();

/** @returns the chain, and `sign(body)` with the attested key. Every option is a way to be wrong. */
export function phone(challenge, {
  level = 1, origin = 0, purposes = [2], locked = true, boot = 0, app = "com.walsoup.gemwallet", cert = signer,
  remote = false, until = new Date("2090-01-01"), extra = false,
} = {}) {
  const description = seq(
    int(4), en(level), int(4), en(level), oct(challenge), oct(""),
    seq(high(709, oct(seq(set(seq(oct(app), int(2))), set(oct(Buffer.from(cert, "hex"))))))),
    seq(high(1, set(...purposes.map(int))), high(702, int(origin)),
      high(704, seq(oct(Buffer.alloc(32)), tlv(0x01, Buffer.from([locked ? 0xff : 0])), en(boot), oct(Buffer.alloc(32))))),
  );
  const names = remote ? [[[SERIAL, "root"]], [[O, "Google LLC"], [CN, "Droid CA2"]], [[O, "Google LLC"], [CN, "Droid CA3"]], [[O, "TEE"]]]
    : [[[SERIAL, "root"]], [[SERIAL, "maker"]], [[SERIAL, "batch"]]];
  const chain = [certificate({ subject: names[0], key: rootPair.publicKey, issuer: names[0], by: rootPair.privateKey, number: 1, until: new Date("2090-01-01") })];
  let parent = rootPair.privateKey;
  for (let i = 1; i < names.length; i++) {
    const next = pair();
    chain.unshift(certificate({ subject: names[i], key: next.publicKey, issuer: names[i - 1], by: parent, number: i + 1, until }));
    parent = next.privateKey;
  }
  let leaf = pair();
  const subject = [[CN, "Android Keystore Key"]];
  chain.unshift(certificate({ subject, key: leaf.publicKey, issuer: names.at(-1), by: parent, number: 1, extension: description, until }));
  if (extra) {
    const invented = pair();
    chain.unshift(certificate({ subject, key: invented.publicKey, issuer: subject, by: leaf.privateKey, number: 1, extension: description, until }));
    leaf = invented;
  }
  return {
    chain: chain.map((c) => c.toString("base64")),
    sign: (body) => sign("sha256", Buffer.concat([Buffer.from("gemwallet ask v1\n"), Buffer.from(body)]), leaf.privateKey).toString("base64"),
  };
}
