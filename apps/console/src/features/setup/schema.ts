import { type Traversal, type } from "arktype";

import { nitCheckDigit } from "~/features/issuance/nitCheckDigit";
import { splitNit } from "~/features/issuance/schema";

import { taxLevelCodes } from "./taxLevels";

// One schema per step of the assistant, shared by its form and the server function that receives it.

const required = (message: string) => type("string > 0").configure({ message });

const isoDate = type(/^\d{4}-\d{2}-\d{2}$/).configure({ message: "Selecciona una fecha." });

export const issuerSchema = type({
  "+": "delete",
  legalName: required("Escribe el nombre o la razón social del RUT."),
  "tradeName?": "string | null",
  // With or without its verification digit, as the RUT shows it: "900123456-7".
  nit: type(/^\d{5,15}(-\d)?$/).configure({
    message:
      "Escribe el NIT con 5 a 15 números; el dígito de verificación va opcional tras un guion.",
  }),
  personType: "'NATURAL_PERSON' | 'LEGAL_ENTITY'",
  taxLevelCodes: type
    .enumerated(...taxLevelCodes)
    .array()
    .atLeastLength(1)
    .configure({ message: "Elige al menos una responsabilidad, como aparece en tu RUT." }),
  responsibleForIva: "boolean",
  line: required("Escribe la dirección."),
  postalCode: type(/^\d{6}$/).configure({ message: "El código postal tiene 6 números." }),
  departmentCode: required("Selecciona el departamento."),
  departmentName: "string",
  municipalityCode: required("Selecciona el municipio."),
  cityName: "string",
  email: type("string.email").configure({ message: "Escribe un correo válido." }),
  phone: type(/^[0-9+() -]{0,20}$/).configure({ message: "Escribe solo números." }),
}).narrow((issuer, ctx) => {
  const parts = splitNit(issuer.nit);
  const expected = parts && nitCheckDigit(parts.nit);
  if (parts?.checkDigit != null && parts.checkDigit !== expected) {
    return ctx.reject({
      path: ["nit"],
      message: `El dígito de verificación de ese NIT es ${expected}. Revisa el NIT en el RUT.`,
    });
  }
  return true;
});

export type IssuerValues = typeof issuerSchema.infer;

export const softwareSchema = type({
  "+": "delete",
  softwareId: type("string.uuid").configure({
    message: "Pega el Software ID completo, como aparece en el portal de la DIAN.",
  }),
  // Empty when the software is already configured and the PIN is kept.
  pin: type(/^(\d{5})?$/).configure({
    message: "El PIN tiene 5 números, como lo definiste en la DIAN.",
  }),
  // Only habilitación has a test set, and only until it is accepted: empty once it is done.
  testSetId: type("string.uuid | ''").configure({
    message: "Pega el TestSetId completo, como aparece en el portal de la DIAN.",
  }),
});

export type SoftwareValues = typeof softwareSchema.infer;

export const certificateSchema = type({
  "+": "delete",
  fileName: "string",
  pkcs12Base64: required("Selecciona tu archivo .p12."),
  password: required("Escribe la contraseña del certificado."),
});

export type CertificateValues = typeof certificateSchema.infer;

const rangeNumber = type(/^\d{1,15}$/).configure({ message: "Escribe solo números." });

const resolutionFields = {
  resolutionNumber: type(/^\d{1,20}$/).configure({
    message: "Escribe el número de la resolución.",
  }),
  resolutionDate: isoDate,
  prefix: type(/^[A-Za-z0-9]{0,4}$/).configure({
    message: "El prefijo tiene hasta 4 letras o números.",
  }),
  from: rangeNumber,
  to: rangeNumber,
  validFrom: isoDate,
  validTo: isoDate,
} as const;

type RangeLimits = { from: string; to: string; validFrom: string; validTo: string };

function limitsInOrder(range: RangeLimits, ctx: Traversal) {
  if (Number(range.from) > Number(range.to)) {
    return ctx.reject({ path: ["to"], message: "Debe ser mayor o igual al número inicial." });
  }
  // ISO dates compare correctly as text.
  if (range.validFrom > range.validTo) {
    return ctx.reject({ path: ["validTo"], message: "Debe ser posterior a la fecha inicial." });
  }
  return true;
}

export const numberingSchema = type({
  "+": "delete",
  ...resolutionFields,
  // Empty in production: the DIAN portal does not show it, so Cetus takes it from GetNumberingRange.
  technicalKey: "string",
}).narrow(limitsInOrder);

/** A range for POS tickets: under a resolution like an invoice's, but their CUDE takes no technical key. */
export const posRangeSchema = type({ "+": "delete", ...resolutionFields }).narrow(limitsInOrder);

export type PosRangeValues = typeof posRangeSchema.infer;

export type NumberingValues = typeof numberingSchema.infer;

/** Habilitación's test range is not in GetNumberingRange, so its key has to be copied. */
export const habilitacionNumberingSchema = numberingSchema.and({
  technicalKey: required("Pega la clave técnica del set de pruebas."),
});
