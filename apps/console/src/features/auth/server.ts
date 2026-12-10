import { createServerFn } from "@tanstack/react-start";
import { getCookie, getRequestHeader } from "@tanstack/react-start/server";
import { type } from "arktype";

import { auth } from "~/lib/auth/server";
import { env } from "~/lib/env";
import { WindowLimiter } from "~/lib/ip-limiter";

/** Public: the widget shows it to every visitor. */
export const getCaptchaSiteKey = createServerFn({ method: "GET" }).handler(
  () => env.TURNSTILE_SITE_KEY,
);

/**
 * Whether a sign-in is waiting for its second factor. Better Auth keeps it in an httpOnly cookie that lives
 * as long as the pending verification, so the browser cannot see it.
 */
export const hasPendingTwoFactor = createServerFn({ method: "GET" }).handler(async () => {
  const context = await auth.$context;
  return Boolean(getCookie(context.createAuthCookie("two_factor").name));
});

/** Outside Better Auth's own limiter, and each check reads the database: 10 a minute per IP. */
const resetTokenChecks = new WindowLimiter(10, 60_000);

/**
 * Whether a password reset link can still be used. POST: the token is a credential and stays out of URLs. Past
 * the IP's limit every link reads as dead, without asking the database.
 */
export const isResetTokenValid = createServerFn({ method: "POST" })
  .validator(type({ token: "0 < string <= 128" }))
  .handler(async ({ data }) => {
    if (!resetTokenChecks.take(getRequestHeader("cf-connecting-ip") ?? "unknown")) {
      return false;
    }
    const context = await auth.$context;
    const verification = await context.internalAdapter.findVerificationValue(
      `reset-password:${data.token}`,
    );
    return Boolean(verification && verification.expiresAt > new Date());
  });
