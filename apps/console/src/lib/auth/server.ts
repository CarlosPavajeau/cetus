import "@tanstack/react-start/server-only";
import { drizzleAdapter } from "@better-auth/drizzle-adapter/relations-v2";
import { type } from "arktype";
import { betterAuth } from "better-auth";
import { APIError, createAuthMiddleware, getSessionFromCtx } from "better-auth/api";
import { admin, captcha, jwt, organization, twoFactor } from "better-auth/plugins";
import { tanstackStartCookies } from "better-auth/tanstack-start";
import { and, eq } from "drizzle-orm";

import { passwordChangedMessage } from "~/emails/PasswordChangedEmail";
import { passwordResetMessage } from "~/emails/PasswordResetEmail";
import { twoFactorChangedMessage } from "~/emails/TwoFactorChangedEmail";
import { verificationMessage } from "~/emails/VerificationEmail";
import { consentOrigin, recordConsents } from "~/features/legal/consents";
import { legalAcceptance, legalAcceptanceHeader } from "~/features/legal/documents";

import { db } from "../db";
import { emailSender } from "../email";
import { env } from "../env";
import { backupCodeCount } from "./backup-code-count";
import { cancelTotpEnrollment } from "./cancel-totp-enrollment";
import {
  ac,
  impersonationSeconds,
  invitationSeconds,
  organizationAc,
  organizationRoles,
  platformRole,
  roleList,
  roles,
} from "./permissions";
import { takeEmailQuota } from "./quota";
import { replaceTotp } from "./replace-totp";
import { resetLinkThrottled, takeResetLinkCheck } from "./reset-link-limit";
import * as schema from "./schema";

const backupCodeTotal = 10;

/** What an anonymous visitor can call at scale: guessing passwords, creating accounts, flooding mailboxes. */
const captchaEndpoints = ["/sign-in/email", "/sign-up/email", "/request-password-reset"];

const sessionFields = type({
  "activeOrganizationId?": "string | null",
  "impersonatedBy?": "string | null",
});

// definePayload types the plugins' fields (admin, two-factor, organization) as any.
const tokenSubject = type({
  user: { "role?": "string | null", "twoFactorEnabled?": "boolean | null" },
  session: sessionFields,
});

const adminReads = new Set([
  "/admin/list-users",
  "/admin/get-user",
  "/admin/list-user-sessions",
  "/admin/has-permission",
]);

/** While impersonating, the person's credentials, sessions and memberships stay theirs to change. */
const forbiddenWhileImpersonating = new Set([
  "/change-password",
  "/change-email",
  "/set-password",
  "/update-user",
  "/delete-user",
  "/revoke-session",
  "/revoke-sessions",
  "/revoke-other-sessions",
  "/two-factor/enable",
  "/two-factor/disable",
  "/two-factor/generate-backup-codes",
  "/two-factor/replace-totp/start",
  "/two-factor/replace-totp/confirm",
  "/two-factor/replace-totp/cancel",
  "/two-factor/cancel-enrollment",
  "/organization/update",
  "/organization/delete",
  "/organization/leave",
  "/organization/invite-member",
  "/organization/cancel-invitation",
  "/organization/remove-member",
  "/organization/update-member-role",
]);

/**
 * Better Auth owns users, organizations and memberships (schema "auth").
 * The JWT plugin mints short-lived RS256 tokens that the Java API validates through /.well-known/jwks.json.
 * Platform staff (admin plugin roles) must have 2FA: without it their token carries no `groups` and
 * the admin endpoints of Better Auth refuse them.
 */
export const auth = betterAuth({
  appName: "Cetus",
  baseURL: env.BETTER_AUTH_URL,
  secret: env.BETTER_AUTH_SECRET,
  database: drizzleAdapter(db, { provider: "pg", schema }),
  advanced: {
    ipAddress: {
      // Same source as the audit log (lib/api/client.ts): Cloudflare sets it on every request it proxies.
      ipAddressHeaders: ["cf-connecting-ip"],
    },
  },
  rateLimit: {
    // Explicit rather than Better Auth's default, which is the same. Off outside production: local and e2e requests
    // carry no CF-Connecting-IP, so they would all share one bucket per path.
    enabled: process.env.NODE_ENV === "production",
    // In the auth schema (rate_limit), so every replica counts the same instead of each one in its memory.
    storage: "database",
    customRules: {
      "/request-password-reset": { window: 10 * 60, max: 3 },
      "/send-verification-email": { window: 10 * 60, max: 3 },
      "/two-factor/replace-totp/confirm": { window: 10 * 60, max: 10 },
    },
  },
  emailAndPassword: {
    enabled: true,
    minPasswordLength: 10,
    resetPasswordTokenExpiresIn: 60 * 60,
    revokeSessionsOnPasswordReset: true,
    sendResetPassword: async ({ user, url }) => {
      // Not awaited: a registered address must not answer later than an unknown one, nor one past its quota.
      void (async () => {
        if (!(await takeEmailQuota("password-reset", user.email))) {
          return;
        }
        await emailSender.send(passwordResetMessage({ to: user.email, name: user.name, url }));
      })().catch((error: unknown) => console.error("Could not send a password reset email", error));
    },
    // The password already changed: nothing after it may turn the reset into an error.
    onPasswordReset: async ({ user }) => {
      // The link reached this address, which proves it is the person's.
      if (!user.emailVerified) {
        await db
          .update(schema.user)
          .set({ emailVerified: true })
          .where(eq(schema.user.id, user.id))
          .catch((error: unknown) => console.error("Could not confirm an address on reset", error));
      }
      await emailSender
        .send(passwordChangedMessage({ to: user.email, name: user.name, changedAt: new Date() }))
        .catch((error: unknown) => console.error("Could not send a password changed email", error));
    },
  },
  // Only accepting an invitation asks for a verified address (requireEmailVerificationOnInvitation), so
  // whoever holds an invitation's link cannot sign up with its address and join. The link proves the
  // address and nothing else: it signs nobody in, so it never skips a second factor.
  emailVerification: {
    // Past the address's quota the person sees the same success and no email goes out.
    sendVerificationEmail: async ({ user, url }) => {
      if (await takeEmailQuota("verification", user.email)) {
        await emailSender.send(verificationMessage({ to: user.email, name: user.name, url }));
      }
    },
    sendOnSignUp: false,
    autoSignInAfterVerification: false,
    expiresIn: 24 * 60 * 60,
  },
  databaseHooks: {
    user: {
      create: {
        // Only sign-up creates users, and its hook below already checked that the person accepted. If the
        // record fails, the console asks them to accept again instead of failing a sign-up already done.
        after: async (user, ctx) => {
          if (ctx?.path !== "/sign-up/email") {
            return;
          }
          await recordConsents(user.id, consentOrigin(ctx.request?.headers ?? new Headers())).catch(
            (error: unknown) => console.error("Could not record the consents of a sign-up", error),
          );
        },
      },
    },
    session: {
      create: {
        // Someone with several organizations and no usable last one picks it in /organizations.
        before: async (session) => ({
          data: { ...session, activeOrganizationId: await initialOrganizationId(session.userId) },
        }),
      },
      update: {
        // Only changes of organization: refreshing an older session elsewhere must not overwrite the choice.
        before: async (data, ctx) => {
          const { activeOrganizationId } = sessionFields.assert(data);
          const current = ctx?.context.session;
          if (
            !activeOrganizationId ||
            !current ||
            sessionFields.assert(current.session).impersonatedBy
          ) {
            return;
          }
          await db
            .update(schema.user)
            .set({ lastActiveOrganizationId: activeOrganizationId })
            .where(eq(schema.user.id, current.user.id))
            .catch((error: unknown) =>
              console.error("Could not remember the last active organization", error),
            );
        },
      },
    },
  },
  hooks: {
    before: createAuthMiddleware(async (ctx) => {
      // Also covers calls to the endpoint that skip the console's form.
      if (ctx.path === "/sign-up/email") {
        if (ctx.headers?.get(legalAcceptanceHeader) !== legalAcceptance) {
          throw new APIError("BAD_REQUEST", {
            code: "LEGAL_ACCEPTANCE_REQUIRED",
            message: "Acepta los términos de servicio y la política de datos para crear la cuenta.",
          });
        }
        return;
      }
      // The email link checks its token before redirecting; Better Auth's limiter buckets it per token.
      if (ctx.path.startsWith("/reset-password/")) {
        if (!takeResetLinkCheck(ctx.request?.headers.get("cf-connecting-ip"))) {
          throw ctx.redirect(`/reset-password?error=${resetLinkThrottled}`);
        }
        return;
      }
      // Only for the signed-in person's own address (Better Auth refuses any other): anonymously it would
      // email any unverified account's address, at the pace of whoever rotates IPs.
      if (ctx.path === "/send-verification-email") {
        if (!(await getSessionFromCtx(ctx))) {
          throw new APIError("UNAUTHORIZED", {
            code: "SIGN_IN_REQUIRED",
            message: "Inicia sesión para pedir el correo de confirmación.",
          });
        }
        return;
      }
      if (forbiddenWhileImpersonating.has(ctx.path)) {
        const session = await getSessionFromCtx(ctx);
        if (session?.session.impersonatedBy) {
          throw new APIError("FORBIDDEN", {
            code: "IMPERSONATION_FORBIDDEN",
            message: "Esta acción no está disponible mientras ves la consola como otra persona.",
          });
        }
        return;
      }
      if (!ctx.path.startsWith("/admin/")) {
        return;
      }
      // Changes go through the console's server functions, which also record them in the audit log;
      // only reads answer over HTTP. Server-side `auth.api` calls carry no request.
      if (ctx.request && !adminReads.has(ctx.path)) {
        throw new APIError("FORBIDDEN", {
          code: "USE_THE_ADMINISTRATION",
          message: "Esta acción solo se hace desde la administración de la consola.",
        });
      }
      // The impersonated person's session ends the impersonation: it is not staff, and has no 2FA.
      if (ctx.path === "/admin/stop-impersonating") {
        return;
      }
      const session = await getSessionFromCtx(ctx);
      if (session && !session.user.twoFactorEnabled) {
        throw new APIError("FORBIDDEN", {
          code: "TWO_FACTOR_REQUIRED",
          message: "Activa la verificación en dos pasos para usar la administración.",
        });
      }
    }),
  },
  plugins: [
    captcha({
      provider: "cloudflare-turnstile",
      secretKey: env.TURNSTILE_SECRET_KEY,
      endpoints: captchaEndpoints,
    }),
    organization({
      ac: organizationAc,
      roles: organizationRoles,
      invitationExpiresIn: invitationSeconds,
      requireEmailVerificationOnInvitation: true,
      organizationHooks: {
        afterRemoveMember: async ({ member, organization: removedFrom }) => {
          // Imported here: the module calls the API, whose client signs its requests with this one.
          const { forgetBatchSender } = await import("~/features/members/batchSenders");
          await forgetBatchSender(removedFrom.id, member.userId).catch((error: unknown) =>
            console.error("Could not stop the batch emails of a removed member", error),
          );
          const { forgetExportRequester } = await import("~/features/members/exportRequesters");
          await forgetExportRequester(removedFrom.id, member.userId).catch((error: unknown) =>
            console.error("Could not stop the export emails of a removed member", error),
          );
        },
      },
    }),
    admin({
      ac,
      roles,
      defaultRole: "user",
      // Staff cannot be impersonated (nor banned by the plugin's own admin check).
      adminRoles: ["admin", "support"],
      impersonationSessionDuration: impersonationSeconds,
      bannedUserMessage:
        "Tu acceso a Cetus está bloqueado. Si crees que es un error, escríbenos a soporte.",
    }),
    twoFactor({ issuer: "Cetus", backupCodeOptions: { amount: backupCodeTotal } }),
    backupCodeCount({ total: backupCodeTotal }),
    cancelTotpEnrollment(),
    replaceTotp({
      issuer: "Cetus",
      onReplaced: (user) => {
        void emailSender
          .send(twoFactorChangedMessage({ to: user.email, name: user.name, changedAt: new Date() }))
          .catch((error: unknown) =>
            console.error("Could not send a two-factor changed email", error),
          );
      },
    }),
    jwt({
      jwks: {
        keyPairConfig: { alg: "RS256", modulusLength: 2048 },
      },
      jwt: {
        issuer: env.BETTER_AUTH_URL,
        audience: "cetus-api",
        expirationTime: "5m",
        definePayload: async ({ user, session }) => {
          const subject = tokenSubject.assert({ user, session });
          const role = platformRole(subject.user.role);
          const org = subject.session.activeOrganizationId ?? null;
          return {
            email: user.email,
            org,
            // The member's roles in the active organization (owner, admin, biller, member): the API limits some
            // changes to some of them. Read on every token, so a role change applies within one request.
            orgRoles: org ? await memberRoles(user.id, org) : [],
            // SmallRye JWT reads `groups` as the caller's roles. Only staff with 2FA get them.
            groups: role && subject.user.twoFactorEnabled ? [role] : [],
            impersonatedBy: subject.session.impersonatedBy ?? null,
          };
        },
      },
    }),
    // Must be last: lets server functions set auth cookies.
    tanstackStartCookies(),
  ],
});

export type Session = typeof auth.$Infer.Session;

/**
 * Where a new session starts: the organization the person last worked in, if they still belong to it, or
 * their only one.
 */
async function initialOrganizationId(userId: string): Promise<string | null> {
  const [memberships, [person]] = await Promise.all([
    db
      .select({ organizationId: schema.member.organizationId })
      .from(schema.member)
      .where(eq(schema.member.userId, userId)),
    db
      .select({ lastActiveOrganizationId: schema.user.lastActiveOrganizationId })
      .from(schema.user)
      .where(eq(schema.user.id, userId)),
  ]);
  const last = person?.lastActiveOrganizationId;
  if (last && memberships.some((membership) => membership.organizationId === last)) {
    return last;
  }
  return memberships.length === 1 ? (memberships[0]?.organizationId ?? null) : null;
}

/** The member's roles in the organization (owner, admin, member), or none outside it. */
export async function memberRoles(userId: string, organizationId: string): Promise<string[]> {
  const [membership] = await db
    .select({ role: schema.member.role })
    .from(schema.member)
    .where(and(eq(schema.member.userId, userId), eq(schema.member.organizationId, organizationId)));
  return roleList(membership?.role);
}
