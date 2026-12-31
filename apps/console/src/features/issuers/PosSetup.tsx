import { Entry, Section } from "~/components/DetailSection";
import type { IssuerDetail } from "~/lib/api/types";

import { AddPosRange } from "./AddPosRange";
import { PosSoftwareDialog } from "./PosSoftwareDialog";
import { TestSetProgress } from "./TestSetProgress";

/**
 * What an issuer needs to issue POS tickets: the software the DIAN registers for them, apart from the
 * invoicing one, and a range of their own. The certificate is the issuer's.
 */
export function PosSetup({ issuer, manage }: { issuer: IssuerDetail; manage: boolean }) {
  const hasRange = issuer.ranges.some(
    (range) => range.documentType === "POS_TICKET" && range.status === "ACTIVE",
  );
  const missing = [
    !issuer.posSoftware && "el software POS",
    !hasRange && "un rango de tiquetes",
  ].filter((piece) => piece !== false);

  return (
    <Section
      id="pos"
      title="Tiquetes POS"
      action={
        manage && (
          <div className="flex flex-wrap justify-end gap-2">
            <PosSoftwareDialog issuer={issuer} />
            <AddPosRange issuerId={issuer.id} />
          </div>
        )
      }
    >
      <p className="text-2xs text-muted-foreground">
        {missing.length > 0
          ? `Para emitir tiquetes POS falta ${missing.join(" y ")}. La DIAN los registra aparte de los de facturación; el certificado de firma es el mismo.`
          : "Listo para emitir tiquetes POS con POST /v1/pos-tickets."}
      </p>
      {issuer.posSoftware && (
        <dl className="grid gap-x-10 gap-y-3.25 sm:grid-cols-2">
          <Entry label="Software ID POS">{issuer.posSoftware.softwareId}</Entry>
          {issuer.environment === "TEST" && (
            <Entry label="Set de pruebas POS">{issuer.posSoftware.testSetId ?? "—"}</Entry>
          )}
        </dl>
      )}
      {issuer.posTestSet && <TestSetProgress testSet={issuer.posTestSet} purpose="POS" />}
    </Section>
  );
}
