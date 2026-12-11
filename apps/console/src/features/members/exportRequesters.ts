import "@tanstack/react-start/server-only";
import { getRequestHeaders } from "@tanstack/react-start/server";

import { api } from "~/lib/api/client";
import { auth } from "~/lib/auth/server";

/**
 * Someone left the organization: the document exports they asked for stop emailing them. Like
 * {@link forgetBatchSender}, only the session's active organization is acted on.
 */
export async function forgetExportRequester(organizationId: string, userId: string) {
  const session = await auth.api.getSession({ headers: getRequestHeaders() });
  if (session?.session.activeOrganizationId !== organizationId) {
    console.error(
      `Could not stop the export emails of user ${userId}: organization ${organizationId} is not the active one`,
    );
    return;
  }
  await api.delete("/console/document-exports/requesters/{userId}", {
    params: { path: { userId } },
  });
}
