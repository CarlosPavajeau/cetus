import { useMutation } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { CheckCircle2Icon } from "lucide-react";

import { AuthLayout } from "~/components/AuthLayout";
import { Alert, AlertDescription, AlertTitle } from "~/components/ui/alert";
import { Button } from "~/components/ui/button";
import { Spinner } from "~/components/ui/spinner";
import { confirmLead, getLeadConfirmation } from "~/features/marketing/confirmation";
import { integrationNames } from "~/features/marketing/Integrations";

/**
 * Where someone who asked to be told about an integration confirms their address, from the link Cetus emailed.
 * No account needed: the link is the credential. Opening it changes nothing, so a mail scanner that follows
 * links cannot confirm it.
 */
export const Route = createFileRoute("/avisame/$token")({
  loader: ({ params }) => getLeadConfirmation({ data: { token: params.token } }),
  head: () => ({
    meta: [
      { name: "referrer", content: "no-referrer" },
      { name: "robots", content: "noindex" },
    ],
  }),
  component: LeadConfirmation,
});

function LeadConfirmation() {
  const confirmation = Route.useLoaderData();
  const { token } = Route.useParams();
  const confirm = useMutation({ mutationFn: confirmLead });

  if (!confirmation) {
    return (
      <AuthLayout title="Enlace no válido" lead="Este enlace de confirmación ya no sirve.">
        <Alert>
          <AlertDescription>
            Venció o ya se usó. Si aún quieres que te avisemos, vuelve a dejar tu correo en la
            página de Cetus.
          </AlertDescription>
        </Alert>
      </AuthLayout>
    );
  }

  const name = integrationNames[confirmation.integration];
  if (confirm.isSuccess) {
    return (
      <AuthLayout
        title="Correo confirmado"
        lead={`Te avisaremos cuando la integración con ${name} esté lista.`}
      >
        <Alert>
          <CheckCircle2Icon />
          <AlertTitle>Listo</AlertTitle>
          <AlertDescription>Ya puedes cerrar esta página.</AlertDescription>
        </Alert>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout
      title="Confirma tu correo"
      lead={`Confirma que quieres que te avisemos cuando la integración con ${name} esté lista.`}
    >
      <div className="flex flex-col gap-4">
        {confirm.error && (
          <Alert variant="destructive">
            <AlertDescription>
              {confirm.error instanceof Error
                ? confirm.error.message
                : "No pudimos confirmarlo. Inténtalo de nuevo."}
            </AlertDescription>
          </Alert>
        )}
        <Button
          size="xl"
          disabled={confirm.isPending}
          onClick={() => confirm.mutate({ data: { token } })}
        >
          {confirm.isPending && <Spinner data-icon="inline-start" />}
          Confirmar
        </Button>
        <p className="text-2xs text-muted-foreground">
          Si no fuiste tú, cierra esta página: no te escribiremos.
        </p>
      </div>
    </AuthLayout>
  );
}
