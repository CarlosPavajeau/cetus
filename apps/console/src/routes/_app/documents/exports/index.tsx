import { useMutation, useSuspenseInfiniteQuery } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { DownloadIcon, FileArchiveIcon } from "lucide-react";
import { useEffect, useState } from "react";

import { PageHeader } from "~/components/PageHeader";
import { StatusBadge } from "~/components/ui/badge";
import { Button } from "~/components/ui/button";
import {
  Empty,
  EmptyContent,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from "~/components/ui/empty";
import { Spinner } from "~/components/ui/spinner";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "~/components/ui/table";
import { documentStatusName, documentTypeLabel, formatDay } from "~/features/documents/labels";
import { environmentLabel } from "~/features/environment/EnvironmentSelect";
import { activeEnvironmentQuery, useActiveEnvironment } from "~/features/environment/queries";
import { exportBadgeStatus, exportStatusLabel, isExpired } from "~/features/exports/labels";
import { exportsQuery } from "~/features/exports/queries";
import { RequestExport } from "~/features/exports/RequestExport";
import { getExportFileUrl } from "~/features/exports/server";
import type { ExportView } from "~/lib/api/types";

export const Route = createFileRoute("/_app/documents/exports/")({
  loader: async ({ context: { queryClient } }) => {
    const environment = await queryClient.query({ ...activeEnvironmentQuery, staleTime: "static" });
    await queryClient.infiniteQuery({ ...exportsQuery(environment), staleTime: "static" });
    return { crumb: "Exportaciones" };
  },
  component: Exports,
});

// Bogotá, not the runtime's zone: the server and the browser render the same time.
const dateTime = new Intl.DateTimeFormat("es-CO", {
  dateStyle: "medium",
  timeStyle: "short",
  timeZone: "America/Bogota",
});

function Exports() {
  const environment = useActiveEnvironment();
  const { data, hasNextPage, fetchNextPage, isFetchingNextPage } = useSuspenseInfiniteQuery(
    exportsQuery(environment),
  );
  const exports = data.pages.flatMap((page) => page.items);

  return (
    <>
      <PageHeader
        title="Exportaciones"
        lead={`Tus documentos de ${environmentLabel[environment].toLowerCase()} en archivos, para tu contador o tu ERP. Se pueden descargar durante 7 días.`}
        action={<RequestExport key={environment} environment={environment} />}
      />
      {exports.length === 0 ? (
        <Empty>
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <FileArchiveIcon />
            </EmptyMedia>
            <EmptyTitle>Aún no hay exportaciones</EmptyTitle>
            <EmptyDescription>
              Exporta los documentos de un periodo en un CSV, con su XML y su PDF si los necesitas.
            </EmptyDescription>
          </EmptyHeader>
          <EmptyContent>
            <RequestExport key={environment} environment={environment} />
          </EmptyContent>
        </Empty>
      ) : (
        <section className="flex flex-col gap-4" aria-label="Tus exportaciones">
          <div className="overflow-hidden rounded-lg border">
            <Table>
              <TableHeader className="bg-muted/50 [&_th]:h-11">
                <TableRow>
                  <TableHead className="px-5">Periodo</TableHead>
                  <TableHead>Pedida</TableHead>
                  <TableHead>Estado</TableHead>
                  <TableHead className="pr-5 text-right">Archivos</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {exports.map((item) => (
                  <ExportRow key={item.id} item={item} />
                ))}
              </TableBody>
            </Table>
          </div>
          {hasNextPage && (
            <div className="flex justify-center">
              <Button
                variant="outline"
                onClick={() => fetchNextPage()}
                disabled={isFetchingNextPage}
              >
                {isFetchingNextPage && <Spinner data-icon="inline-start" />}
                {isFetchingNextPage ? "Cargando…" : "Ver más"}
              </Button>
            </div>
          )}
        </section>
      )}
    </>
  );
}

/** "Facturas · Aceptado · Acme SAS": the filters the export was asked with, if any. */
/** Whether a ready export expired, turning true when its deadline passes while the page stays open. */
function useExpired(item: ExportView) {
  const [, setNow] = useState(0);
  const expired = isExpired(item);
  useEffect(() => {
    if (expired || item.status !== "READY" || item.expiresAt === null) {
      return undefined;
    }
    // setTimeout takes at most ~24.8 days; an export lives far less.
    const timer = setTimeout(
      () => setNow(Date.now()),
      new Date(item.expiresAt).getTime() - Date.now() + 1000,
    );
    return () => clearTimeout(timer);
  }, [expired, item.status, item.expiresAt]);
  return expired;
}

function filtersOf(item: ExportView) {
  return [
    item.type ? documentTypeLabel[item.type] : null,
    item.documentStatus ? documentStatusName(item.documentStatus, item.environment) : null,
    item.issuerName,
  ]
    .filter(Boolean)
    .join(" · ");
}

function ExportRow({ item }: { item: ExportView }) {
  const expired = useExpired(item);
  const filters = filtersOf(item);
  return (
    <TableRow>
      <TableCell className="px-5 py-4">
        <div className="flex flex-col gap-0.75">
          <span className="font-medium tabular-nums">
            {formatDay(item.from)} – {formatDay(item.to)}
          </span>
          <span className="text-2xs text-muted-foreground">
            {[
              filters || "Todos los documentos",
              item.documents === null
                ? null
                : `${item.documents.toLocaleString("es-CO")} documentos`,
            ]
              .filter(Boolean)
              .join(" · ")}
          </span>
        </div>
      </TableCell>
      <TableCell className="tabular-nums">{dateTime.format(new Date(item.createdAt))}</TableCell>
      <TableCell>
        {expired ? (
          <StatusBadge status="idle">Vencida</StatusBadge>
        ) : (
          <StatusBadge status={exportBadgeStatus[item.status]}>
            {exportStatusLabel[item.status]}
          </StatusBadge>
        )}
      </TableCell>
      <TableCell className="pr-5">
        {item.status === "READY" && !expired ? (
          <ExportDownloads item={item} />
        ) : (
          <p className="text-right text-2xs text-muted-foreground">
            {item.status === "PENDING"
              ? "Te avisamos por correo"
              : item.status === "FAILED"
                ? "Pídela de nuevo"
                : "Ya no se puede descargar"}
          </p>
        )}
      </TableCell>
    </TableRow>
  );
}

/** Each click asks for a fresh presigned URL, which lives a few minutes. */
function ExportDownloads({ item }: { item: ExportView }) {
  const download = useMutation({
    mutationFn: (file: "csv" | "zip") => getExportFileUrl({ data: { id: item.id, file } }),
    onSuccess: (result) => {
      if (result.url) {
        window.location.assign(result.url);
      }
    },
  });
  const message =
    download.data && download.data.url === null
      ? download.data.message
      : download.isError
        ? "No se pudo obtener el archivo. Intenta de nuevo."
        : null;
  return (
    <div className="flex flex-col items-end gap-1.5">
      <div className="flex gap-2">
        <Button
          variant="outline"
          size="sm"
          disabled={download.isPending}
          onClick={() => download.mutate("csv")}
        >
          {download.isPending && download.variables === "csv" ? (
            <Spinner data-icon="inline-start" />
          ) : (
            <DownloadIcon data-icon="inline-start" />
          )}
          CSV
        </Button>
        {item.includeFiles && (
          <Button
            variant="outline"
            size="sm"
            disabled={download.isPending}
            onClick={() => download.mutate("zip")}
          >
            {download.isPending && download.variables === "zip" ? (
              <Spinner data-icon="inline-start" />
            ) : (
              <FileArchiveIcon data-icon="inline-start" />
            )}
            XML y PDF
          </Button>
        )}
      </div>
      {item.expiresAt && (
        <span className="text-2xs text-muted-foreground">
          Hasta el {dateTime.format(new Date(item.expiresAt))}
        </span>
      )}
      {message && (
        <p role="alert" className="text-2xs text-destructive">
          {message}
        </p>
      )}
    </div>
  );
}
