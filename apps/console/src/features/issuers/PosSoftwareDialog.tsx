import { arktypeResolver } from "@hookform/resolvers/arktype";
import { useState } from "react";
import { useForm } from "react-hook-form";

import { SecretField, TextField } from "~/features/setup/fields";
import { type SoftwareValues, softwareSchema } from "~/features/setup/schema";
import type { IssuerDetail } from "~/lib/api/types";

import { setPosSoftware } from "./server";
import { SetupDialog } from "./SetupDialog";
import { useIssuerMutation } from "./useIssuerMutation";

/** IDs copied from the portal often bring spaces or a line break along. */
const trimmed = (value: string) => value.trim();

function defaults({ posSoftware }: IssuerDetail): SoftwareValues {
  return {
    softwareId: posSoftware?.softwareId ?? "",
    pin: "",
    testSetId: posSoftware?.testSetId ?? "",
  };
}

/** Saves or replaces the software the issuer registered at the DIAN for POS tickets. */
export function PosSoftwareDialog({ issuer }: { issuer: IssuerDetail }) {
  const [open, setOpen] = useState(false);
  const configured = issuer.posSoftware !== null;
  const save = useIssuerMutation(setPosSoftware);
  const form = useForm({
    resolver: arktypeResolver(softwareSchema),
    defaultValues: defaults(issuer),
  });
  const { isSubmitting, errors } = form.formState;

  const onSave = form.handleSubmit(async (software) => {
    // The API never returns the PIN, so replacing the software takes it again.
    if (!software.pin) {
      form.setError("pin", { message: "Escribe el PIN del software." });
      return;
    }
    try {
      await save.mutateAsync({ data: { id: issuer.id, software } });
      setOpen(false);
    } catch (error) {
      form.setError("root", {
        message: error instanceof Error ? error.message : "No pudimos guardar el software.",
      });
    }
  });

  return (
    <SetupDialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (next) {
          form.reset(defaults(issuer));
        }
      }}
      trigger={configured ? "Cambiar software POS" : "Configurar software POS"}
      title="Software POS"
      lead="Es el software que registras ante la DIAN para el documento equivalente POS. Tiene su propio ID y PIN, distintos de los de facturación."
      submit="Guardar software"
      submitting={isSubmitting}
      error={errors.root?.message}
      onSubmit={onSave}
    >
      <TextField
        control={form.control}
        name="softwareId"
        label="Software ID"
        spellCheck={false}
        autoComplete="off"
        placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
        normalize={trimmed}
      />
      <SecretField
        control={form.control}
        name="pin"
        label="PIN del software"
        hint="Los 5 números que definiste al registrar el software en la DIAN."
      />
      {/* Production has no test set. */}
      {issuer.environment === "TEST" && (
        <TextField
          control={form.control}
          name="testSetId"
          label="TestSetId / ID del set de pruebas"
          spellCheck={false}
          autoComplete="off"
          placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
          normalize={trimmed}
          hint="El del set de pruebas POS. Déjalo vacío solo si ya lo terminaste."
        />
      )}
    </SetupDialog>
  );
}
