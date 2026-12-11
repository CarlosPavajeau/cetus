import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { endOfMonth, format, startOfMonth, subMonths } from "date-fns";
import { DownloadIcon } from "lucide-react";
import { useId, useState } from "react";

import { Alert, AlertDescription } from "~/components/ui/alert";
import { Button } from "~/components/ui/button";
import { Checkbox } from "~/components/ui/checkbox";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "~/components/ui/dialog";
import { Field, FieldDescription, FieldError, FieldLabel } from "~/components/ui/field";
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "~/components/ui/select";
import { Spinner } from "~/components/ui/spinner";
import { auditLogKey } from "~/features/audit-log/queries";
import { IssueDateFilter } from "~/features/documents/IssueDateFilter";
import { documentStatusName, documentTypeLabel } from "~/features/documents/labels";
import { environmentLabel } from "~/features/environment/EnvironmentSelect";
import { issuersQuery } from "~/features/issuers/queries";
import { documentStatuses, documentTypes, type Environment } from "~/lib/api/types";

import { exportsKey } from "./queries";
import { requestExport } from "./server";

type Option = { label: string; value: string };

const all = "ALL";

function lastMonth() {
  const month = subMonths(new Date(), 1);
  return {
    from: format(startOfMonth(month), "yyyy-MM-dd"),
    to: format(endOfMonth(month), "yyyy-MM-dd"),
  };
}

function OptionSelect({
  id,
  items,
  value,
  onChange,
  disabled,
}: {
  id: string;
  items: Option[];
  value: string;
  onChange: (value: string) => void;
  disabled: boolean;
}) {
  return (
    <Select
      items={items}
      value={value}
      onValueChange={(next) => onChange(next ?? all)}
      disabled={disabled}
    >
      <SelectTrigger id={id} className="w-full">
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

/**
 * Asks for the documents of a period as files. The worker builds them in the background and emails the person
 * when they are ready; the list on the page shows the progress meanwhile.
 */
export function RequestExport({ environment }: { environment: Environment }) {
  const [open, setOpen] = useState(false);
  const [period, setPeriod] = useState<{ from?: string; to?: string }>(lastMonth);
  const [issuerId, setIssuerId] = useState(all);
  const [type, setType] = useState(all);
  const [status, setStatus] = useState(all);
  const [includeFiles, setIncludeFiles] = useState(false);
  const [periodError, setPeriodError] = useState<string | null>(null);
  const ids = { issuer: useId(), type: useId(), status: useId(), files: useId() };
  const queryClient = useQueryClient();
  const issuers = useQuery({ ...issuersQuery, enabled: open });
  const request = useMutation({
    mutationFn: requestExport,
    onSuccess: async (result) => {
      if (!result.ok) {
        return;
      }
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: exportsKey }),
        queryClient.invalidateQueries({ queryKey: auditLogKey }),
      ]);
      setOpen(false);
    },
  });
  const failure =
    request.data && !request.data.ok
      ? request.data.message
      : request.error
        ? "No pudimos comunicarnos con Cetus. Revisa tu conexión e inténtalo de nuevo."
        : null;
  const issuerItems: Option[] = [
    { label: "Todos los emisores", value: all },
    ...(issuers.data ?? [])
      .filter((issuer) => issuer.environment === environment)
      .map((issuer) => ({ label: issuer.legalName, value: issuer.id })),
  ];
  const typeItems: Option[] = [
    { label: "Todos los tipos", value: all },
    ...documentTypes.map((value) => ({ label: documentTypeLabel[value], value })),
  ];
  const statusItems: Option[] = [
    { label: "Todos los estados", value: all },
    ...documentStatuses.map((value) => ({ label: documentStatusName(value, environment), value })),
  ];

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (next) {
          setPeriodError(null);
          request.reset();
        }
      }}
    >
      <DialogTrigger render={<Button />}>
        <DownloadIcon data-icon="inline-start" />
        Nueva exportación
      </DialogTrigger>
      <DialogContent>
        <form
          className="contents"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            if (!period.from || !period.to) {
              setPeriodError("Elige el día en que empieza y el día en que termina el periodo.");
              return;
            }
            setPeriodError(null);
            request.mutate({
              data: {
                environment,
                from: period.from,
                to: period.to,
                issuerId: issuerId === all ? undefined : issuerId,
                type: documentTypes.find((each) => each === type),
                status: documentStatuses.find((each) => each === status),
                includeFiles,
              },
            });
          }}
        >
          <DialogHeader>
            <DialogTitle>Exportar documentos</DialogTitle>
            <DialogDescription>
              Los documentos de {environmentLabel[environment].toLowerCase()} emitidos en el
              periodo, en un CSV que abre Excel. Te avisamos por correo cuando esté listo.
            </DialogDescription>
          </DialogHeader>
          <Field data-invalid={periodError !== null}>
            <FieldLabel>Periodo</FieldLabel>
            <IssueDateFilter from={period.from} to={period.to} onChange={setPeriod} />
            <FieldDescription>Por fecha de emisión; hasta un año.</FieldDescription>
            {periodError && <FieldError>{periodError}</FieldError>}
          </Field>
          <Field>
            <FieldLabel htmlFor={ids.issuer}>Emisor</FieldLabel>
            <OptionSelect
              id={ids.issuer}
              items={issuerItems}
              value={issuerId}
              onChange={setIssuerId}
              disabled={request.isPending}
            />
          </Field>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field>
              <FieldLabel htmlFor={ids.type}>Tipo</FieldLabel>
              <OptionSelect
                id={ids.type}
                items={typeItems}
                value={type}
                onChange={setType}
                disabled={request.isPending}
              />
            </Field>
            <Field>
              <FieldLabel htmlFor={ids.status}>Estado</FieldLabel>
              <OptionSelect
                id={ids.status}
                items={statusItems}
                value={status}
                onChange={setStatus}
                disabled={request.isPending}
              />
            </Field>
          </div>
          <Field orientation="horizontal">
            <Checkbox
              id={ids.files}
              checked={includeFiles}
              onCheckedChange={(checked) => setIncludeFiles(checked)}
              disabled={request.isPending}
            />
            <div className="flex flex-col gap-0.5">
              <FieldLabel htmlFor={ids.files} className="font-normal">
                Incluir el XML y el PDF de cada documento
              </FieldLabel>
              <FieldDescription>
                Un ZIP con el AttachedDocument y el PDF de los documentos aceptados, hasta 5.000
                documentos.
              </FieldDescription>
            </div>
          </Field>
          {failure && (
            <Alert variant="destructive">
              <AlertDescription>{failure}</AlertDescription>
            </Alert>
          )}
          <DialogFooter>
            <DialogClose render={<Button variant="outline" type="button" />}>Cancelar</DialogClose>
            <Button type="submit" disabled={request.isPending}>
              {request.isPending && <Spinner data-icon="inline-start" />}
              Exportar
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
