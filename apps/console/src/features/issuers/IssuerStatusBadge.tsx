import { StatusBadge } from "~/components/ui/badge";
import type { Issuer } from "~/lib/api/types";

import { issuerStatus } from "./labels";

export function IssuerStatusBadge({
  issuer,
}: {
  issuer: Pick<Issuer, "status" | "habilitationComplete">;
}) {
  const { label, badge } = issuerStatus(issuer);
  return <StatusBadge status={badge}>{label}</StatusBadge>;
}
