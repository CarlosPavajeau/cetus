import { createServerFn } from "@tanstack/react-start";
import { type } from "arktype";

import { CetusApiError, api } from "~/lib/api/client";
import type { ExportPage, ExportView } from "~/lib/api/types";

const isoDate = /^\d{4}-\d{2}-\d{2}$/;

export const exportRequest = type({
  environment: "'SANDBOX' | 'TEST' | 'LIVE'",
  from: isoDate,
  to: isoDate,
  "issuerId?": "string.uuid | undefined",
  "type?":
    "'INVOICE' | 'CREDIT_NOTE' | 'DEBIT_NOTE' | 'POS_TICKET' | 'POS_ADJUSTMENT_NOTE' | undefined",
  "status?":
    "'RECEIVED' | 'PROCESSING' | 'SUBMITTED' | 'ACCEPTED' | 'REJECTED' | 'FAILED' | undefined",
  includeFiles: "boolean",
});

export type ExportRequest = typeof exportRequest.infer;

export type RequestExportResult = { ok: true; export: ExportView } | { ok: false; message: string };

const requestMessages: Record<string, string> = {
  export_in_progress:
    "Ya hay una exportación en curso. Espera a que termine para pedir otra; te avisamos por correo.",
  nothing_to_export: "Ningún documento coincide con el periodo y los filtros elegidos.",
  period_too_long: "El periodo puede abarcar un año como máximo.",
  invalid_period: "El periodo debe empezar antes de terminar.",
  not_found: "El emisor ya no existe en este ambiente.",
};

export const listExports = createServerFn({ method: "GET" })
  .validator(
    type({ environment: "'SANDBOX' | 'TEST' | 'LIVE'", "before?": "string.uuid | undefined" }),
  )
  .handler(({ data }): Promise<ExportPage> =>
    api.get("/console/document-exports", { params: { query: { ...data, limit: 20 } } }),
  );

export const requestExport = createServerFn({ method: "POST" })
  .validator(exportRequest)
  .handler(async ({ data }): Promise<RequestExportResult> => {
    try {
      const created = await api.post("/console/document-exports", { body: data });
      return { ok: true, export: created };
    } catch (error) {
      if (error instanceof CetusApiError && error.status >= 400 && error.status < 500) {
        const message =
          error.code === "export_too_large"
            ? tooLarge(error.message, data.includeFiles)
            : requestMessages[error.code];
        return {
          ok: false,
          message:
            message ?? "No pudimos pedir la exportación. Inténtalo de nuevo en unos minutos.",
        };
      }
      throw error;
    }
  });

/** "4 documents match; …" → how many matched and how to fit under the limit. */
function tooLarge(detail: string, includeFiles: boolean) {
  const matched = /^(\d+) documents match/.exec(detail)?.[1];
  const count = matched
    ? `${Number(matched).toLocaleString("es-CO")} documentos`
    : "Demasiados documentos";
  return includeFiles
    ? `${count} coinciden: son demasiados para descargar con su XML y PDF. Acorta el periodo, filtra por emisor o pide solo el CSV.`
    : `${count} coinciden: son demasiados para una exportación. Acorta el periodo o filtra por emisor.`;
}

export type ExportFileUrl = { url: string } | { url: null; message: string };

export const getExportFileUrl = createServerFn({ method: "GET" })
  .validator(type({ id: "string.uuid", file: "'csv' | 'zip'" }))
  .handler(async ({ data }): Promise<ExportFileUrl> => {
    try {
      const file = await api.get("/console/document-exports/{id}/files/{file}", {
        params: { path: data },
      });
      return { url: file.url };
    } catch (error) {
      if (error instanceof CetusApiError && error.status === 404) {
        return {
          url: null,
          message: "Este archivo ya no está disponible: pide la exportación de nuevo.",
        };
      }
      throw error;
    }
  });
