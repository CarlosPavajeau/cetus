import type { BadgeStatus } from "~/components/ui/badge";
import type { ExportStatus, ExportView } from "~/lib/api/types";

export const exportStatusLabel: Record<ExportStatus, string> = {
  PENDING: "Generando",
  READY: "Lista",
  FAILED: "Fallida",
};

export const exportBadgeStatus: Record<ExportStatus, BadgeStatus> = {
  PENDING: "pending",
  READY: "success",
  FAILED: "error",
};

/** A ready export whose files were deleted reads as expired, even before the list refreshes. */
export function isExpired(item: Pick<ExportView, "status" | "expiresAt">, now = new Date()) {
  return item.status === "READY" && item.expiresAt !== null && new Date(item.expiresAt) <= now;
}
