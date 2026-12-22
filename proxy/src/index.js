import { DurableObject } from "cloudflare:workers";
import { handle } from "./handler.js";

/** One object holds every counter, so two requests can't both take the last question. */
export class Quota extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec("CREATE TABLE IF NOT EXISTS used (day TEXT, key TEXT, n INTEGER, PRIMARY KEY (day, key))");
  }

  take(day, limits) {
    this.sql.exec("DELETE FROM used WHERE day < ?", day);
    for (const [key, limit] of limits) {
      const row = this.sql.exec("SELECT n FROM used WHERE day = ? AND key = ?", day, key).toArray()[0];
      if ((row?.n ?? 0) >= limit) return key;
    }
    for (const [key] of limits) {
      this.sql.exec("INSERT INTO used VALUES (?, ?, 1) ON CONFLICT (day, key) DO UPDATE SET n = n + 1", day, key);
    }
    return null;
  }

  refund(day, keys) {
    for (const key of keys) this.sql.exec("UPDATE used SET n = n - 1 WHERE day = ? AND key = ? AND n > 0", day, key);
  }
}

export default {
  fetch(request, env) {
    return handle(request, env, env.QUOTA.getByName("all"));
  },
};
