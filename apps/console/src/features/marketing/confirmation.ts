import { createServerFn } from "@tanstack/react-start";
import { type } from "arktype";

import { CetusApiError, publicApi } from "~/lib/api/client";
import type { components } from "~/lib/api/schema";

export type LeadConfirmation = components["schemas"]["LeadConfirmationView"];

const token = type(/^[A-Za-z0-9_-]{43}$/);

/** What the link confirms, or null when it cannot be used anymore. No session: the token is the credential. */
export const getLeadConfirmation = createServerFn({ method: "GET" })
  .validator(type({ token: "string" }))
  .handler(async ({ data }): Promise<LeadConfirmation | null> => {
    if (!token.allows(data.token)) {
      return null;
    }
    try {
      return await publicApi.get("/console/public/lead-confirmations/{token}", {
        params: { path: { token: data.token } },
      });
    } catch (error) {
      if (error instanceof CetusApiError && (error.status === 404 || error.status === 400)) {
        return null;
      }
      throw error;
    }
  });

export const confirmLead = createServerFn({ method: "POST" })
  .validator(type({ token }))
  .handler(async ({ data }) => {
    try {
      return await publicApi.post("/console/public/lead-confirmations/{token}", {
        params: { path: { token: data.token } },
      });
    } catch (error) {
      if (error instanceof CetusApiError && error.status === 404) {
        throw new Error("Este enlace ya no es válido: venció o ya se usó.", { cause: error });
      }
      throw error;
    }
  });
