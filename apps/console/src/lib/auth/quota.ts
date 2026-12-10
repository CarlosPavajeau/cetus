import "@tanstack/react-start/server-only";
import { createHash } from "node:crypto";

import { sql } from "drizzle-orm";

import { db } from "../db";

/**
 * How many emails of a kind one address may receive per window, whoever asks and from wherever: Better Auth limits
 * by IP, so without this many IPs could flood one inbox with reset or verification links.
 */
export const emailQuotas = {
  "password-reset": { max: 3, windowSeconds: 60 * 60 },
  verification: { max: 3, windowSeconds: 60 * 60 },
} as const;

export type EmailQuotaKind = keyof typeof emailQuotas;

/** Counters left alone this long are deleted now and then, so the table stays small. */
const staleSeconds = 24 * 60 * 60;

/**
 * Counts one more email of the kind to the address and says whether it may go. Atomic, in the database, so
 * concurrent requests and replicas share the count. The key is a hash: the table keeps no addresses.
 */
export async function takeEmailQuota(kind: EmailQuotaKind, address: string): Promise<boolean> {
  const { max, windowSeconds } = emailQuotas[kind];
  const key = `${kind}:${createHash("sha256").update(address.trim().toLowerCase()).digest("hex")}`;
  const expired = sql`auth.email_quota.window_start <= now() - make_interval(secs => ${windowSeconds})`;
  const result = await db.execute<{ count: number }>(sql`
    insert into auth.email_quota (key, window_start, count) values (${key}, now(), 1)
    on conflict (key) do update set
      window_start = case when ${expired} then now() else auth.email_quota.window_start end,
      count = case when ${expired} then 1 else auth.email_quota.count + 1 end
    returning count`);
  if (Math.random() < 0.01) {
    void db
      .execute(
        sql`delete from auth.email_quota where window_start < now() - make_interval(secs => ${staleSeconds})`,
      )
      .catch((error: unknown) => console.error("Could not delete stale email quotas", error));
  }
  return (result.rows[0]?.count ?? Number.POSITIVE_INFINITY) <= max;
}
