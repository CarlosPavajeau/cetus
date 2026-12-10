import { createServerFn } from "@tanstack/react-start";
import { getCookie, getRequestHeader } from "@tanstack/react-start/server";
import { type } from "arktype";

import { takeResetLinkCheck } from "~/lib/auth/reset-link-limit";
import { auth } from "~/lib/auth/server";
import { env } from "~/lib/env";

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

/**
 * Whether a password reset link can still be used. POST: the token is a credential and stays out of URLs. Past
 * the IP's limit (lib/auth/reset-link-limit.ts) the answer is "throttled", without asking the database: the link
 * may still be good.
 */
export const isResetTokenValid = createServerFn({ method: "POST" })
  .validator(type({ token: "0 < string <= 128" }))
  .handler(async ({ data }): Promise<"valid" | "invalid" | "throttled"> => {
    if (!takeResetLinkCheck(getRequestHeader("cf-connecting-ip"))) {
      return "throttled";
    }
    const context = await auth.$context;
    const verification = await context.internalAdapter.findVerificationValue(
      `reset-password:${data.token}`,
    );
    return verification && verification.expiresAt > new Date() ? "valid" : "invalid";
  });
