import { describe, expect, it } from "vite-plus/test";

import { isExpired } from "~/features/exports/labels";

describe("isExpired", () => {
  const now = new Date("2026-12-11T12:00:00Z");

  it("reads a ready export past its expiry as expired", () => {
    expect(isExpired({ status: "READY", expiresAt: "2026-12-11T11:59:59Z" }, now)).toBe(true);
  });

  it("keeps a ready export downloadable until its expiry", () => {
    expect(isExpired({ status: "READY", expiresAt: "2026-12-18T12:00:00Z" }, now)).toBe(false);
  });

  it("never reads a pending or failed export as expired", () => {
    expect(isExpired({ status: "PENDING", expiresAt: null }, now)).toBe(false);
    expect(isExpired({ status: "FAILED", expiresAt: null }, now)).toBe(false);
  });
});
