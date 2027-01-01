import { arktypeResolver } from "@hookform/resolvers/arktype";
import { PlusIcon } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";

import { DateField, TextField } from "~/features/setup/fields";
import { type PosRangeValues, posRangeSchema } from "~/features/setup/schema";

import { addPosRange } from "./server";
import { SetupDialog } from "./SetupDialog";
import { useIssuerMutation } from "./useIssuerMutation";

const empty: PosRangeValues = {
  resolutionNumber: "",
  resolutionDate: "",
  prefix: "",
  from: "",
  to: "",
  validFrom: "",
  validTo: "",
};

/** Adds the range POS tickets are numbered from, under the resolution the DIAN authorized for them. */
export function AddPosRange({ issuerId }: { issuerId: string }) {
  const [open, setOpen] = useState(false);
  const add = useIssuerMutation(addPosRange);
  const form = useForm({ resolver: arktypeResolver(posRangeSchema), defaultValues: empty });
  const { control } = form;
  const { isSubmitting, errors } = form.formState;

  const onAdd = form.handleSubmit(async (range) => {
    try {
      await add.mutateAsync({ data: { id: issuerId, range } });
      setOpen(false);
    } catch (error) {
      form.setError("root", {
        message: error instanceof Error ? error.message : "No pudimos agregar el rango.",
      });
    }
  });

  return (
    <SetupDialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (next) {
          form.reset(empty);
        }
      }}
      trigger={
        <>
          <PlusIcon data-icon="inline-start" />
          Rango POS
        </>
      }
      title="Nuevo rango de tiquetes POS"
      lead="Copia los datos de la numeración que la DIAN autorizó para el documento equivalente POS. No sirve la de facturación."
      submit="Agregar rango"
      submitting={isSubmitting}
      error={errors.root?.message}
      onSubmit={onAdd}
    >
      <TextField
        control={control}
        name="resolutionNumber"
        label="Número de resolución"
        inputMode="numeric"
      />
      <div className="grid grid-cols-2 gap-4">
        <DateField control={control} name="resolutionDate" label="Fecha de la resolución" />
        <TextField control={control} name="prefix" label="Prefijo" maxLength={4} />
        <TextField control={control} name="from" label="Desde" inputMode="numeric" />
        <TextField control={control} name="to" label="Hasta" inputMode="numeric" />
        <DateField control={control} name="validFrom" label="Vigente desde" />
        <DateField control={control} name="validTo" label="Vigente hasta" />
      </div>
    </SetupDialog>
  );
}
