import { createServerFn } from "@tanstack/react-start";
import { type } from "arktype";

import { splitNit } from "~/features/issuance/schema";
import { api } from "~/lib/api/client";

import { certificateSchema, issuerSchema, numberingSchema, softwareSchema } from "./schema";
import type { IssuerValues } from "./schema";
import { call, rangeBody, softwareBody } from "./server-helpers";

/** The form values as the API expects them. Cetus only operates in Colombia. */
function issuerBody(values: IssuerValues) {
  return {
    legalName: values.legalName.trim(),
    tradeName: values.tradeName?.trim() || undefined,
    personType: values.personType,
    taxLevelCodes: values.taxLevelCodes,
    responsibleForIva: values.responsibleForIva,
    address: {
      line: values.line.trim(),
      postalCode: values.postalCode,
      departmentCode: values.departmentCode,
      departmentName: values.departmentName,
      municipalityCode: values.municipalityCode,
      cityName: values.cityName,
      countryCode: "CO",
      countryName: "Colombia",
    },
    email: values.email.trim(),
    phone: values.phone.trim() || undefined,
  };
}

/**
 * Creates the issuer in habilitación (TEST). The console never creates one directly in production:
 * that issuer comes from promoting this one once its test set is accepted.
 */
export const createIssuer = createServerFn({ method: "POST" })
  .validator(type({ issuer: issuerSchema }))
  .handler(({ data }) => {
    const parts = splitNit(data.issuer.nit);
    if (!parts) {
      throw new Error("El NIT no tiene un formato válido.");
    }
    return call(() =>
      api.post("/console/issuers", {
        body: { ...issuerBody(data.issuer), environment: "TEST", nit: parts.nit },
      }),
    );
  });

export const updateIssuer = createServerFn({ method: "POST" })
  .validator(type({ id: "string.uuid", issuer: issuerSchema }))
  .handler(({ data }) =>
    call(() =>
      api.put("/console/issuers/{id}", {
        params: { path: { id: data.id } },
        body: issuerBody(data.issuer),
      }),
    ),
  );

export const setSoftware = createServerFn({ method: "POST" })
  .validator(type({ id: "string.uuid", software: softwareSchema }))
  .handler(({ data }) =>
    call(() =>
      api.put("/console/issuers/{id}/software", {
        params: { path: { id: data.id } },
        body: softwareBody(data.software),
      }),
    ),
  );

export const setCertificate = createServerFn({ method: "POST" })
  .validator(type({ id: "string.uuid", certificate: certificateSchema }))
  .handler(({ data }) =>
    call(() =>
      api.put("/console/issuers/{id}/certificate", {
        params: { path: { id: data.id } },
        body: {
          pkcs12Base64: data.certificate.pkcs12Base64,
          password: data.certificate.password,
        },
      }),
    ),
  );

export const addNumberingRange = createServerFn({ method: "POST" })
  .validator(type({ id: "string.uuid", range: numberingSchema }))
  .handler(({ data: { id, range } }) =>
    call(() =>
      api.post("/console/issuers/{id}/numbering-ranges", {
        params: { path: { id } },
        body: rangeBody(range),
      }),
    ),
  );

/** The invoice ranges the DIAN authorized for the issuer's software, as last asked. */
export const getDianRanges = createServerFn({ method: "GET" })
  .validator(type({ id: "string.uuid" }))
  .handler(({ data }) =>
    call(() => api.get("/console/issuers/{id}/dian-ranges", { params: { path: { id: data.id } } })),
  );

/** Asks the worker which invoice ranges the DIAN authorized; the answer comes from getDianRanges. */
export const lookupDianRanges = createServerFn({ method: "POST" })
  .validator(type({ id: "string.uuid" }))
  .handler(({ data }) =>
    call(() =>
      api.post("/console/issuers/{id}/dian-ranges", { params: { path: { id: data.id } } }),
    ),
  );
