import { describe, expect, it } from "vite-plus/test";

import { dianErrors, dianRuleDocsUrl, hintFixIn } from "~/features/documents/dian-errors";
import type { DocumentDetail, FixHint } from "~/lib/api/types";

const hint: FixHint = {
  cause: "El cliente no tiene correo electrónico.",
  action: "Agrégalo al cliente.",
  field: "customer.email",
  fixIn: "CUSTOMER",
  docsUrl: "https://cetus-docs.cantte.com/errores#cak55",
};

function dian(errors: string[], rules: DocumentDetail["dian"]["rules"]): DocumentDetail["dian"] {
  return { statusCode: "99", statusMessage: null, errors, rules, validatedAt: null };
}

describe("dianErrors", () => {
  it("takes the rules and their hints from the server", () => {
    const errors = dianErrors(
      dian(
        ["Regla: CAK55, Notificación: Correo electrónico no informado"],
        [
          {
            code: "CAK55",
            kind: "NOTIFICATION",
            message: "Correo electrónico no informado",
            fixHint: hint,
          },
        ],
      ),
    );

    expect(errors).toEqual([
      {
        rule: "CAK55",
        kind: "NOTIFICATION",
        message: "Correo electrónico no informado",
        hint,
      },
    ]);
  });

  it("keeps a rule without a hint", () => {
    const errors = dianErrors(
      dian(
        ["Regla: ZZZ99, Rechazo: Algo distinto."],
        [{ code: "ZZZ99", kind: "REJECTION", message: "Algo distinto.", fixHint: null }],
      ),
    );

    expect(errors).toEqual([
      { rule: "ZZZ99", kind: "REJECTION", message: "Algo distinto.", hint: null },
    ]);
  });

  it("returns text in another format as is, after the rules", () => {
    const errors = dianErrors(
      dian(
        [
          "  Error inesperado del servicio ",
          "Regla: 90, Rechazo: Documento procesado anteriormente.",
        ],
        [
          {
            code: "90",
            kind: "REJECTION",
            message: "Documento procesado anteriormente.",
            fixHint: null,
          },
        ],
      ),
    );

    expect(errors.map((error) => error.rule)).toEqual(["90", null]);
    expect(errors[1]).toEqual({
      rule: null,
      kind: null,
      message: "Error inesperado del servicio",
      hint: null,
    });
  });
});

describe("dianErrors without dian.rules", () => {
  it("shows every text as is when the API does not send rules yet", () => {
    const { rules: _, ...older } = dian(["Regla: FAK26, Rechazo: Responsabilidad no valida."], []);

    expect(dianErrors(older)).toEqual([
      {
        rule: null,
        kind: null,
        message: "Regla: FAK26, Rechazo: Responsabilidad no valida.",
        hint: null,
      },
    ]);
  });
});

describe("dianRuleDocsUrl", () => {
  it("links to the hint's entry", () => {
    expect(dianRuleDocsUrl(hint)).toBe("https://cetus-docs.cantte.com/errores#cak55");
  });

  it("links a rule without a hint to the catalog's section on the DIAN's rules", () => {
    expect(dianRuleDocsUrl(null)).toBe("https://cetus-docs.cantte.com/errores#reglas-de-la-dian");
  });
});

describe("hintFixIn", () => {
  it("keeps a known place and drops anything else", () => {
    expect(hintFixIn(hint)).toBe("CUSTOMER");
    expect(hintFixIn({ ...hint, fixIn: "ELSEWHERE" })).toBeNull();
    expect(hintFixIn({ ...hint, fixIn: null })).toBeNull();
    expect(hintFixIn(null)).toBeNull();
  });
});
