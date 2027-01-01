import { arktypeResolver } from "@hookform/resolvers/arktype";
import { PlusIcon } from "lucide-react";
import { useState } from "react";
import { Controller, useForm } from "react-hook-form";

import { Field, FieldDescription, FieldError, FieldLabel } from "~/components/ui/field";
import { Input } from "~/components/ui/input";
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "~/components/ui/select";

import { type NoteRangeValues, noteRangeSchema } from "./noteRangeSchema";
import { addNoteRange } from "./server";
import { SetupDialog } from "./SetupDialog";
import { useIssuerMutation } from "./useIssuerMutation";

type NoteType = NoteRangeValues["documentType"];

const typeItems: { label: string; value: NoteType }[] = [
  { label: "Nota crédito", value: "CREDIT_NOTE" },
  { label: "Nota débito", value: "DEBIT_NOTE" },
];

const defaultPrefix: Record<NoteType, string> = {
  CREDIT_NOTE: "NC",
  DEBIT_NOTE: "ND",
  POS_ADJUSTMENT_NOTE: "NAP",
};

function defaults(documentType: NoteType): NoteRangeValues {
  return { documentType, prefix: defaultPrefix[documentType], from: "1", to: "99999999" };
}

/**
 * Adds the range notes are numbered from: credit or debit notes, or with `pos` the adjustment notes of
 * POS tickets. Notes need no DIAN resolution: only a prefix of their own and consecutive numbers.
 * Invoice ranges stay in the assistant.
 */
export function AddNoteRange({ issuerId, pos = false }: { issuerId: string; pos?: boolean }) {
  const initialType = pos ? "POS_ADJUSTMENT_NOTE" : "CREDIT_NOTE";
  const [open, setOpen] = useState(false);
  const add = useIssuerMutation(addNoteRange);
  const form = useForm({
    resolver: arktypeResolver(noteRangeSchema),
    defaultValues: defaults(initialType),
  });
  const { isSubmitting, errors } = form.formState;

  const onAdd = form.handleSubmit(async (values) => {
    try {
      await add.mutateAsync({ data: { id: issuerId, range: values } });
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
          form.reset(defaults(initialType));
        }
      }}
      trigger={
        <>
          <PlusIcon data-icon="inline-start" />
          {pos ? "Rango de ajustes POS" : "Rango de notas"}
        </>
      }
      title={pos ? "Nuevo rango de notas de ajuste POS" : "Nuevo rango de notas"}
      lead={`Las notas ${pos ? "de ajuste" : "crédito y débito"} no necesitan resolución de la DIAN: solo un prefijo propio y su consecutivo.`}
      submit="Agregar rango"
      submitting={isSubmitting}
      error={errors.root?.message}
      onSubmit={onAdd}
    >
      {!pos && (
        <Controller
          name="documentType"
          control={form.control}
          render={({ field }) => (
            <Field>
              <FieldLabel htmlFor="note-range-type">Tipo de documento</FieldLabel>
              <Select
                items={typeItems}
                name={field.name}
                value={field.value}
                onValueChange={(value) => {
                  const next = typeItems.find((item) => item.value === value)?.value;
                  if (!next) {
                    return;
                  }
                  field.onChange(next);
                  // Keep the suggested prefix in step with the type unless the person changed it.
                  if (!form.getFieldState("prefix").isDirty) {
                    form.setValue("prefix", defaultPrefix[next]);
                  }
                }}
              >
                <SelectTrigger id="note-range-type" className="w-full" onBlur={field.onBlur}>
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    {typeItems.map((item) => (
                      <SelectItem key={item.value} value={item.value}>
                        {item.label}
                      </SelectItem>
                    ))}
                  </SelectGroup>
                </SelectContent>
              </Select>
            </Field>
          )}
        />
      )}
      <Controller
        name="prefix"
        control={form.control}
        render={({ field, fieldState }) => (
          <Field data-invalid={fieldState.invalid}>
            <FieldLabel htmlFor="note-range-prefix">Prefijo</FieldLabel>
            <Input
              {...field}
              id="note-range-prefix"
              maxLength={4}
              className="uppercase"
              aria-invalid={fieldState.invalid}
            />
            <FieldDescription>
              {pos ? "Distinto del de los tiquetes" : "Distinto del de las facturas"}, para que los
              números no se confundan.
            </FieldDescription>
            <FieldError errors={[fieldState.error]} />
          </Field>
        )}
      />
      <div className="grid grid-cols-2 gap-4">
        <Controller
          name="from"
          control={form.control}
          render={({ field, fieldState }) => (
            <Field data-invalid={fieldState.invalid}>
              <FieldLabel htmlFor="note-range-from">Desde</FieldLabel>
              <Input
                {...field}
                id="note-range-from"
                inputMode="numeric"
                aria-invalid={fieldState.invalid}
              />
              <FieldError errors={[fieldState.error]} />
            </Field>
          )}
        />
        <Controller
          name="to"
          control={form.control}
          render={({ field, fieldState }) => (
            <Field data-invalid={fieldState.invalid}>
              <FieldLabel htmlFor="note-range-to">Hasta</FieldLabel>
              <Input
                {...field}
                id="note-range-to"
                inputMode="numeric"
                aria-invalid={fieldState.invalid}
              />
              <FieldError errors={[fieldState.error]} />
            </Field>
          )}
        />
      </div>
    </SetupDialog>
  );
}
