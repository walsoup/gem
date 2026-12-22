// Runs the real handler and quota object inside Cloudflare's runtime, with a made-up root and model.
import { handle } from "../../src/handler.js";
import { readChain, requireGenuine } from "../../src/attest.js";
export { Quota } from "../../src/index.js";

export default {
  async fetch(request, env) {
    // Real phones' chains, checked against Google's real roots.
    if (new URL(request.url).pathname === "/device") {
      const { chain, now } = await request.json();
      try {
        const info = readChain(chain.map((c) => Buffer.from(c, "base64")), {}, now);
        return Response.json({ locked: info.locked, packages: info.packages });
      } catch (e) {
        return Response.json({ error: e.message });
      }
    }
    const send = async (url) => String(url).includes("attestation/status")
      ? fetch(url) : new Response("data: [DONE]\n\n");
    return handle(request, env, env.QUOTA.getByName("all"), send, [env.TEST_ROOT]);
  },
};
