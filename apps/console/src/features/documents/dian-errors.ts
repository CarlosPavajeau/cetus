import type { DocumentDetail, FixHint, FixIn } from "~/lib/api/types";
import { docsUrl } from "~/lib/docs";

/**
 * The DIAN answers each failed validation rule as text: "Regla: FAJ43b, Notificación: Nombre informado…".
 * A rejection ("Rechazo") stops the document; a notification ("Notificación") does not, but points at data
 * worth fixing. The API splits those texts into `dian.rules`, with a fix hint for the most frequent rules.
 */
export type DianErrorKind = "REJECTION" | "NOTIFICATION";

export type DianError = {
  rule: string | null;
  kind: DianErrorKind | null;
  /** The DIAN's own message, or the whole text when it does not follow the usual format. */
  message: string;
  hint: FixHint | null;
};

const pattern = /^Regla:\s*[^,]+?\s*,\s*(Rechazo|Notificaci[oó]n)\s*:/i;

/**
 * The DIAN's rules, then the texts outside the rule format, which only `dian.errors` carries. A response from an
 * API older than `dian.rules` (while a deploy rolls out) shows every text as is, without hints.
 */
export function dianErrors(
  dian: Omit<DocumentDetail["dian"], "rules"> & { rules?: DocumentDetail["dian"]["rules"] },
): DianError[] {
  if (!dian.rules) {
    return dian.errors.map((text) => ({
      rule: null,
      kind: null,
      message: text.trim(),
      hint: null,
    }));
  }
  return [
    ...dian.rules.map((rule) => ({
      rule: rule.code,
      kind: rule.kind,
      message: rule.message,
      hint: rule.fixHint,
    })),
    ...dian.errors
      .filter((text) => !pattern.test(text.trim()))
      .map((text) => ({ rule: null, kind: null, message: text.trim(), hint: null })),
  ];
}

/**
 * The rule's entry in the error catalog of the documentation site. Only rules with a hint have one; any other
 * rule points at the catalog's section on the DIAN's rules.
 */
export function dianRuleDocsUrl(hint: FixHint | null): string {
  return hint?.docsUrl ?? `${docsUrl}/errores#reglas-de-la-dian`;
}

const fixIns: readonly FixIn[] = ["ISSUER", "NUMBERING", "CUSTOMER"];

/** Where to fix the hint's data; the spec types a nullable enum member as any string, so it is narrowed here. */
export function hintFixIn(hint: FixHint | null): FixIn | null {
  return fixIns.find((fixIn) => fixIn === hint?.fixIn) ?? null;
}
