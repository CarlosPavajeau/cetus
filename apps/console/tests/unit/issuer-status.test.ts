import { describe, expect, it } from "vite-plus/test";

import { issuerStatus } from "~/features/issuers/labels";

describe("issuerStatus", () => {
  it("says habilitación is complete once the DIAN accepted the test set", () => {
    expect(issuerStatus({ status: "TESTING", habilitationComplete: true })).toEqual({
      label: "Habilitación completa",
      badge: "success",
    });
  });

  it("keeps the status label while the test set is pending", () => {
    expect(issuerStatus({ status: "TESTING", habilitationComplete: false })).toEqual({
      label: "En habilitación",
      badge: "info",
    });
    expect(issuerStatus({ status: "ONBOARDING", habilitationComplete: false })).toEqual({
      label: "Configuración pendiente",
      badge: "warning",
    });
    expect(issuerStatus({ status: "ENABLED", habilitationComplete: false })).toEqual({
      label: "Habilitado",
      badge: "success",
    });
  });
});
