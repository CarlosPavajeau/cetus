import { type } from "arktype";
import { describe, expect, it } from "vite-plus/test";

import { posRangeSchema, softwareSchema } from "~/features/setup/schema";

const software = (pin: string) => ({ softwareId: crypto.randomUUID(), pin, testSetId: "" });

describe("softwareSchema", () => {
  it("takes the five digits the DIAN portal asks for", () => {
    expect(softwareSchema(software("12345"))).not.toBeInstanceOf(type.errors);
  });

  it("takes an empty PIN, which keeps the saved one", () => {
    expect(softwareSchema(software(""))).not.toBeInstanceOf(type.errors);
  });

  it.each(["1234", "123456", "12a45"])("refuses %s as a PIN", (pin) => {
    const result = softwareSchema(software(pin));
    expect(result).toBeInstanceOf(type.errors);
    expect(result instanceof type.errors && result.summary).toContain("El PIN tiene 5 números");
  });
});

describe("posRangeSchema", () => {
  const range = {
    resolutionNumber: "18760000001",
    resolutionDate: "2026-01-01",
    prefix: "EPOS",
    from: "1",
    to: "5000",
    validFrom: "2026-01-01",
    validTo: "2027-12-31",
  };

  it("takes a resolution without a technical key", () => {
    expect(posRangeSchema(range)).toEqual(range);
  });

  it.each([
    [{ resolutionNumber: "" }, "Escribe el número de la resolución."],
    [{ resolutionDate: "" }, "Selecciona una fecha."],
    [{ validTo: "" }, "Selecciona una fecha."],
    [{ from: "5001" }, "Debe ser mayor o igual al número inicial."],
    [{ validFrom: "2028-01-01" }, "Debe ser posterior a la fecha inicial."],
  ])("refuses %j", (change, message) => {
    const result = posRangeSchema({ ...range, ...change });
    expect(result instanceof type.errors && result.summary).toContain(message);
  });
});
