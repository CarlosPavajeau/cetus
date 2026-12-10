import { WindowLimiter } from "../ip-limiter";

/**
 * Checking a reset link reads the database, outside Better Auth's own limiter, which buckets by the full path and
 * so by token. The email link's redirect and the reset page's check share this bucket: 10 a minute per IP.
 */
const resetLinkChecks = new WindowLimiter(10, 60_000);

/** Counts one check from the IP (Cloudflare's CF-Connecting-IP) and says whether it may reach the database. */
export function takeResetLinkCheck(ip: string | null | undefined): boolean {
  return resetLinkChecks.take(ip ?? "unknown");
}

/** The `error` the reset page gets when the link's redirect was over the limit. */
export const resetLinkThrottled = "THROTTLED";
