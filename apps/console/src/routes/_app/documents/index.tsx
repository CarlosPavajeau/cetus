import { useSuspenseInfiniteQuery } from "@tanstack/react-query";
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router";
import { type } from "arktype";
import {
  DownloadIcon,
  FileSpreadsheetIcon,
  FileTextIcon,
  PlusIcon,
  SearchIcon,
} from "lucide-react";
import { useState } from "react";

import { EnvironmentBadge } from "~/components/EnvironmentBadge";
import { PageHeader } from "~/components/PageHeader";
import { Button, buttonVariants } from "~/components/ui/button";
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from "~/components/ui/empty";
import { InputGroup, InputGroupAddon, InputGroupInput } from "~/components/ui/input-group";
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "~/components/ui/select";
import { Spinner } from "~/components/ui/spinner";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "~/components/ui/table";
import { batchQuery } from "~/features/batches/queries";
import { DocumentStatusBadge } from "~/features/documents/DocumentStatusBadge";
import { IssueDateFilter } from "~/features/documents/IssueDateFilter";
import {
  documentStatusName,
  documentTypeLabel,
  formatDay,
  formatMoney,
} from "~/features/documents/labels";
import { documentsQuery } from "~/features/documents/queries";
import { type DocumentFilters, documentFilters } from "~/features/documents/server";
import { environmentLabel } from "~/features/environment/EnvironmentSelect";
import { activeEnvironmentQuery, useActiveEnvironment } from "~/features/environment/queries";
import {
  type DocumentSummary,
  documentStatuses,
  documentTypes,
  type Environment,
} from "~/lib/api/types";
import { cn } from "~/lib/utils";

/** The environment comes from the console's selector, not the URL. */
type SearchFilters = Omit<DocumentFilters, "environment">;

export const Route = createFileRoute("/_app/documents/")({
  // Unknown or malformed params are dropped instead of failing the page.
  validateSearch: (search: Record<string, unknown>): SearchFilters => {
    const filters: Record<string, unknown> = {};
    for (const [key, value] of Object.entries(search)) {
      // The router parses "?q=123" as a number.
      const raw = typeof value === "number" ? String(value) : value;
      if (
        key !== "environment" &&
        raw !== "" &&
        !(documentFilters({ [key]: raw }) instanceof type.errors)
      ) {
        filters[key] = raw;
      }
    }
    return filters;
  },
  loaderDeps: ({ search }) => search,
  loader: async ({ context: { queryClient }, deps }) => {
    const environment = await queryClient.query({ ...activeEnvironmentQuery, staleTime: "static" });
    const [batch] = await Promise.all([
      deps.batchId
        ? queryClient.query({ ...batchQuery(deps.batchId), staleTime: "static" })
        : undefined,
      queryClient.infiniteQuery({
        ...documentsQuery(withEnvironment(deps, environment)),
        staleTime: "static",
      }),
    ]);
    return batch ? { environment: batch.environment } : {};
  },
  component: Documents,
});

/** An issuer or a batch has a single environment, so its documents are listed whatever the selector says. */
function withEnvironment(filters: SearchFilters, environment: Environment): DocumentFilters {
  return filters.issuerId || filters.batchId ? filters : { ...filters, environment };
}

type Option = { label: string; value: string };

const typeItems: Option[] = [
  { label: "Todos los tipos", value: "ALL" },
  ...documentTypes.map((value) => ({ label: documentTypeLabel[value], value })),
];

function statusItems(environment: Environment): Option[] {
  return [
    { label: "Todos los estados", value: "ALL" },
    ...documentStatuses.map((value) => ({ label: documentStatusName(value, environment), value })),
  ];
}

function FilterSelect({
  items,
  value,
  label,
  onChange,
}: {
  items: Option[];
  value: string | undefined;
  label: string;
  onChange: (value: string | undefined) => void;
}) {
  return (
    <Select
      items={items}
      value={value ?? "ALL"}
      onValueChange={(next) => onChange(next === "ALL" || next === null ? undefined : next)}
    >
      <SelectTrigger aria-label={label} className="min-w-40">
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        <SelectGroup>
          {items.map((item) => (
            <SelectItem key={item.value} value={item.value}>
              {item.label}
            </SelectItem>
          ))}
        </SelectGroup>
      </SelectContent>
    </Select>
  );
}

/** Applies the text on Enter, and clears the filter as soon as the box is emptied. */
function SearchBox({
  applied,
  onSearch,
}: {
  applied: string | undefined;
  onSearch: (q: string | undefined) => void;
}) {
  const [text, setText] = useState(applied ?? "");
  return (
    <search>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          onSearch(text.trim() || undefined);
        }}
      >
        <InputGroup className="md:w-64">
          <InputGroupAddon>
            <SearchIcon />
          </InputGroupAddon>
          <InputGroupInput
            type="search"
            value={text}
            onChange={(event) => {
              setText(event.target.value);
              if (!event.target.value && applied) {
                onSearch(undefined);
              }
            }}
            maxLength={100}
            placeholder="Número, cliente o referencia…"
            aria-label="Buscar documentos"
          />
        </InputGroup>
      </form>
    </search>
  );
}

function Documents() {
  const filters = Route.useSearch();
  const active = useActiveEnvironment();
  const environment = Route.useLoaderData().environment ?? active;
  const navigate = useNavigate({ from: Route.fullPath });
  // Each filter set is its own query, so the pages appended with "Ver más" never mix across filters.
  const { data, hasNextPage, fetchNextPage, isFetchingNextPage } = useSuspenseInfiniteQuery(
    documentsQuery(withEnvironment(filters, active)),
  );
  const documents = data.pages.flatMap((page) => page.items);
  const filtered = Object.values(filters).some((value) => value !== undefined);

  function update(changes: Partial<SearchFilters>) {
    void navigate({ search: (previous) => ({ ...previous, ...changes }), replace: true });
  }

  return (
    <>
      <PageHeader
        title="Documentos"
        lead="Facturas y notas de la cuenta, con su estado ante la DIAN y su entrega al cliente."
        action={
          <div className="flex flex-wrap gap-2">
            <Link to="/documents/exports" className={cn(buttonVariants({ variant: "outline" }))}>
              <DownloadIcon data-icon="inline-start" />
              Exportar
            </Link>
            <Link to="/documents/batches" className={cn(buttonVariants({ variant: "outline" }))}>
              <FileSpreadsheetIcon data-icon="inline-start" />
              Lotes desde Excel
            </Link>
            <Link to="/documents/new" className={cn(buttonVariants())}>
              <PlusIcon data-icon="inline-start" />
              Emitir factura
            </Link>
          </div>
        }
      />

      <section className="flex flex-col gap-4" aria-label="Tus documentos">
        <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
          <p className="text-xs text-muted-foreground">
            {filters.batchId
              ? "Documentos de un lote"
              : filters.issuerId
                ? "Documentos de un emisor"
                : `Documentos en ${environmentLabel[environment].toLowerCase()}`}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            <FilterSelect
              items={typeItems}
              value={filters.type}
              label="Tipo de documento"
              onChange={(value) => update({ type: documentTypes.find((each) => each === value) })}
            />
            <FilterSelect
              items={statusItems(environment)}
              value={filters.status}
              label="Estado"
              onChange={(value) =>
                update({ status: documentStatuses.find((each) => each === value) })
              }
            />
            <IssueDateFilter from={filters.from} to={filters.to} onChange={update} />
            {/* Keyed by the applied text, so going back in history resets the box. */}
            <SearchBox key={filters.q ?? ""} applied={filters.q} onSearch={(q) => update({ q })} />
          </div>
        </div>

        {filters.batchId && (
          <p className="text-2xs text-muted-foreground">
            Solo los documentos de un lote.{" "}
            <button
              type="button"
              className="underline underline-offset-4 hover:text-foreground"
              onClick={() => update({ batchId: undefined })}
            >
              Ver todos
            </button>
          </p>
        )}

        {filters.issuerId && (
          <p className="text-2xs text-muted-foreground">
            Solo los documentos de un emisor.{" "}
            <button
              type="button"
              className="underline underline-offset-4 hover:text-foreground"
              onClick={() => update({ issuerId: undefined })}
            >
              Ver los de todos
            </button>
          </p>
        )}

        {documents.length === 0 && !filtered ? (
          <Empty>
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <FileTextIcon />
              </EmptyMedia>
              <EmptyTitle>Aún no hay documentos</EmptyTitle>
              <EmptyDescription>
                Las facturas y notas que emitas desde aquí o con la API aparecerán con su estado
                ante la DIAN.
              </EmptyDescription>
            </EmptyHeader>
          </Empty>
        ) : (
          <div className="overflow-hidden rounded-lg border">
            <Table>
              <TableHeader className="bg-muted/50 [&_th]:h-11">
                <TableRow>
                  <TableHead className="px-5">Documento</TableHead>
                  <TableHead>Cliente</TableHead>
                  <TableHead>Emisión</TableHead>
                  <TableHead className="text-right">Total</TableHead>
                  <TableHead>Estado</TableHead>
                  <TableHead className="pr-5">Ambiente</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {documents.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={6} className="h-24 text-center text-muted-foreground">
                      Ningún documento coincide con los filtros.
                    </TableCell>
                  </TableRow>
                ) : (
                  documents.map((document) => <DocumentRow key={document.id} document={document} />)
                )}
              </TableBody>
            </Table>
          </div>
        )}

        {hasNextPage && (
          <div className="flex justify-center">
            <Button variant="outline" onClick={() => fetchNextPage()} disabled={isFetchingNextPage}>
              {isFetchingNextPage && <Spinner data-icon="inline-start" />}
              {isFetchingNextPage ? "Cargando…" : "Ver más"}
            </Button>
          </div>
        )}

        <p className="text-2xs text-muted-foreground">Más recientes primero</p>
      </section>
    </>
  );
}

function DocumentRow({ document }: { document: DocumentSummary }) {
  return (
    <TableRow>
      <TableCell className="px-5 py-4">
        <div className="flex flex-col gap-0.75">
          <Link
            to="/documents/$documentId"
            params={{ documentId: document.id }}
            className="w-fit font-medium tabular-nums hover:underline hover:underline-offset-4"
          >
            {document.number}
          </Link>
          <span className="text-2xs text-muted-foreground">
            {documentTypeLabel[document.documentType]} · {document.issuerName}
          </span>
        </div>
      </TableCell>
      <TableCell>
        <div className="flex flex-col gap-0.5">
          <span className="text-xs">{document.customerName}</span>
          <span className="text-2xs text-muted-foreground tabular-nums">
            {document.customerIdentification}
          </span>
        </div>
      </TableCell>
      <TableCell className="text-xs">{formatDay(document.issueDate)}</TableCell>
      <TableCell className="text-right text-xs tabular-nums">
        {formatMoney(document.payable, document.currency)}
      </TableCell>
      <TableCell>
        <DocumentStatusBadge status={document.status} environment={document.environment} />
      </TableCell>
      <TableCell className="pr-5">
        <EnvironmentBadge environment={document.environment} />
      </TableCell>
    </TableRow>
  );
}
