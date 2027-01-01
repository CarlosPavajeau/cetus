import type { BadgeStatus } from "~/components/ui/badge";
import type { Issuer, IssuerDetail, TestSetProgress } from "~/lib/api/types";

export const statusLabel: Record<Issuer["status"], string> = {
  ONBOARDING: "Configuración pendiente",
  TESTING: "En habilitación",
  ENABLED: "Habilitado",
};

const statusBadge: Record<Issuer["status"], BadgeStatus> = {
  ONBOARDING: "warning",
  TESTING: "info",
  ENABLED: "success",
};

/**
 * How to show an issuer's status. A test issuer stays TESTING after the DIAN accepts its test set
 * (it never becomes ENABLED: the next step is its production issuer), so that acceptance gets its own label.
 */
export function issuerStatus({
  status,
  habilitationComplete,
}: Pick<Issuer, "status" | "habilitationComplete">): { label: string; badge: BadgeStatus } {
  if (status === "TESTING" && habilitationComplete) {
    return { label: "Habilitación completa", badge: "success" };
  }
  return { label: statusLabel[status], badge: statusBadge[status] };
}

export const personTypeLabel: Record<IssuerDetail["personType"], string> = {
  LEGAL_ENTITY: "Persona jurídica",
  NATURAL_PERSON: "Persona natural",
};

export const documentTypeLabel: Record<
  TestSetProgress["documents"][number]["documentType"],
  string
> = {
  INVOICE: "Facturas",
  CREDIT_NOTE: "Notas crédito",
  DEBIT_NOTE: "Notas débito",
  POS_TICKET: "Tiquetes POS",
  POS_ADJUSTMENT_NOTE: "Notas de ajuste POS",
};

/** The name the issuer goes by: its trade name, or its legal name when it has none. */
export function issuerName(issuer: Pick<Issuer, "legalName" | "tradeName">) {
  return issuer.tradeName ?? issuer.legalName;
}

/** The issuer's NIT with its check digit, as the RUT shows it. */
export function issuerNit(issuer: Pick<Issuer, "nit" | "checkDigit">) {
  return `NIT ${issuer.nit}-${issuer.checkDigit}`;
}
