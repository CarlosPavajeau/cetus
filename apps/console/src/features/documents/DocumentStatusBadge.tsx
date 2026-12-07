import { useState } from "react";

import { type BadgeStatus, StatusBadge } from "~/components/ui/badge";
import type { DocumentStatus, Environment } from "~/lib/api/types";

import { documentStatusName } from "./labels";

const badgeStatus: Record<DocumentStatus, BadgeStatus> = {
  RECEIVED: "idle",
  PROCESSING: "pending",
  SUBMITTED: "pending",
  ACCEPTED: "success",
  REJECTED: "error",
  FAILED: "warning",
};

export function DocumentStatusBadge({
  status,
  environment,
  animateChanges = false,
}: {
  status: DocumentStatus;
  environment: Environment;
  /** Marks a status that arrives while the page is open, such as the DIAN's answer to a refresh. */
  animateChanges?: boolean;
}) {
  // The first render stays still; only a status that changes while the page is open animates in.
  const [firstStatus] = useState(status);
  const changed = animateChanges && status !== firstStatus;
  return (
    <StatusBadge key={changed ? status : undefined} status={badgeStatus[status]} entering={changed}>
      {documentStatusName(status, environment)}
    </StatusBadge>
  );
}
