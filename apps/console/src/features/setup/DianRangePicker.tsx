import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CheckIcon, RefreshCwIcon } from "lucide-react";
import { useEffect, useState } from "react";

import { Alert, AlertDescription } from "~/components/ui/alert";
import { Button } from "~/components/ui/button";
import { Spinner } from "~/components/ui/spinner";
import { dayFormat } from "~/features/audit-log/labels";
import type { DianRange, DianRangeLookup } from "~/lib/api/types";
import { cn } from "~/lib/utils";

import type { NumberingValues } from "./schema";
import { getDianRanges, lookupDianRanges } from "./server";

/** How long the step keeps asking for the DIAN's answer before showing it never came. */
const answerWaitMs = 2 * 60_000;
/** The API's IssuerOnboardingService.VERIFICATION_STALE: before it, asking again returns the same request. */
const askAgainAfterMs = 10 * 60_000;
const pollMs = 2_000;

/** A range the DIAN has, as the form's values. The technical key stays empty: saving brings the DIAN's. */
export function dianRangeValues(range: DianRange): NumberingValues {
  return {
    resolutionNumber: range.resolutionNumber ?? "",
    resolutionDate: range.resolutionDate ?? "",
    prefix: range.prefix,
    from: range.from == null ? "" : String(range.from),
    to: range.to == null ? "" : String(range.to),
    validFrom: range.validFrom ?? "",
    validTo: range.validTo ?? "",
    technicalKey: "",
  };
}

/** How long a PENDING lookup has waited; null for any other status. */
function waited(lookup: DianRangeLookup | undefined, now = Date.now()) {
  if (lookup?.status !== "PENDING" || lookup.requestedAt == null) {
    return null;
  }
  return now - new Date(lookup.requestedAt).getTime();
}

function waiting(lookup: DianRangeLookup | undefined, now = Date.now()) {
  const elapsed = waited(lookup, now);
  return elapsed !== null && elapsed < answerWaitMs;
}

/**
 * Renders again when the PENDING lookup crosses the next deadline (stop waiting, then ask again): once polling
 * stops, an unchanged answer would not render the component again by itself.
 */
function useDeadlines(lookup: DianRangeLookup | undefined) {
  const [, setTick] = useState(0);
  const elapsed = waited(lookup);
  const next =
    elapsed === null
      ? undefined
      : [answerWaitMs, askAgainAfterMs].find((deadline) => deadline > elapsed);
  const delay = elapsed === null || next === undefined ? null : next - elapsed;
  useEffect(() => {
    if (delay === null) {
      return () => {};
    }
    const timer = setTimeout(() => setTick((tick) => tick + 1), delay);
    return () => clearTimeout(timer);
  }, [delay]);
}

/** Today in Bogotá, as YYYY-MM-DD, to tell the resolutions already over. */
function today() {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "America/Bogota" }).format(new Date());
}

/**
 * Asks the DIAN which invoice resolutions it authorized for the issuer's software (GetNumberingRange) and fills
 * the form with the one picked, so nothing is typed from the portal. Production only: habilitación uses the
 * shared test range.
 */
export function DianRangePicker({
  issuerId,
  onPick,
}: {
  issuerId: string;
  onPick: (values: NumberingValues) => void;
}) {
  const queryClient = useQueryClient();
  const queryKey = ["issuers", issuerId, "dian-ranges"];
  const lookup = useQuery({
    queryKey,
    queryFn: () => getDianRanges({ data: { id: issuerId } }),
    refetchInterval: (query) => (waiting(query.state.data) ? pollMs : false),
  });
  const ask = useMutation({
    mutationFn: lookupDianRanges,
    onSuccess: (answer) => queryClient.setQueryData(queryKey, answer),
  });
  const [picked, setPicked] = useState<number | null>(null);

  const answer = lookup.data;
  useDeadlines(answer);
  const elapsed = waited(answer);
  const asking = ask.isPending || waiting(answer);
  const unanswered = elapsed !== null && !asking;
  // The API returns the same request until it is old enough to be asked again.
  const canAsk = !asking && (elapsed === null || elapsed >= askAgainAfterMs);
  const error = ask.error?.message ?? (answer?.status === "ERROR" ? answer.error : null);
  const day = today();

  return (
    <div className="flex flex-col gap-4 rounded-lg border p-4">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-col gap-1">
          <p className="text-sm font-medium">Trae la resolución desde la DIAN</p>
          <p className="text-sm text-muted-foreground">
            Consultamos las resoluciones de facturación autorizadas para tu software y llenamos el
            formulario con la que elijas.
          </p>
        </div>
        <Button
          type="button"
          variant="outline"
          disabled={!canAsk}
          onClick={() => {
            setPicked(null);
            ask.mutate({ data: { id: issuerId } });
          }}
        >
          {asking ? <Spinner /> : <RefreshCwIcon />}
          {asking ? "Consultando" : answer?.status ? "Consultar de nuevo" : "Consultar a la DIAN"}
        </Button>
      </div>
      {error && (
        <Alert variant="destructive">
          <AlertDescription>{error}</AlertDescription>
        </Alert>
      )}
      {unanswered && (
        <p className="text-sm text-muted-foreground">
          {canAsk
            ? "La DIAN no respondió. Puedes consultarla de nuevo o escribir la resolución."
            : "La DIAN no ha respondido. Podrás consultarla de nuevo en unos minutos; mientras tanto, puedes escribir la resolución."}
        </p>
      )}
      {answer?.status === "ANSWERED" && answer.ranges.length === 0 && (
        <p className="text-sm text-muted-foreground">
          La DIAN no tiene resoluciones de facturación para este software. Revisa que la resolución
          esté asociada al software en el portal de la DIAN, o escríbela abajo.
        </p>
      )}
      {answer?.status === "ANSWERED" && answer.ranges.length > 0 && (
        <ul className="flex flex-col gap-2">
          {answer.ranges.map((range, index) => {
            const over = range.validTo != null && range.validTo < day;
            const unavailable = range.registered || over;
            return (
              <li key={`${range.prefix}-${range.from}-${range.to}`}>
                <button
                  type="button"
                  disabled={unavailable}
                  aria-pressed={picked === index}
                  onClick={() => {
                    setPicked(index);
                    onPick(dianRangeValues(range));
                  }}
                  className={cn(
                    "flex w-full items-center justify-between gap-4 rounded-md border px-3 py-2 text-left text-sm transition-colors",
                    "hover:bg-muted disabled:cursor-not-allowed disabled:opacity-60 disabled:hover:bg-transparent",
                    picked === index && "border-primary bg-muted",
                  )}
                >
                  <span className="flex flex-col gap-0.5">
                    <span className="font-medium tabular-nums">
                      {range.prefix || "Sin prefijo"} · {range.from ?? "—"} a {range.to ?? "—"}
                    </span>
                    <span className="text-xs text-muted-foreground">
                      Resolución {range.resolutionNumber ?? "—"} · vigente hasta{" "}
                      {isoDay(range.validTo)}
                    </span>
                  </span>
                  <span className="shrink-0 text-xs text-muted-foreground">
                    {range.registered ? (
                      "Ya registrada"
                    ) : over ? (
                      "Vencida"
                    ) : picked === index ? (
                      <CheckIcon className="size-4 text-primary" aria-label="Elegida" />
                    ) : (
                      "Usar"
                    )}
                  </span>
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

/** A YYYY-MM-DD as the setup shows dates. Noon UTC is the same day in Bogotá. */
function isoDay(value: string | null | undefined) {
  return value ? dayFormat.format(new Date(`${value}T12:00:00Z`)) : "—";
}
