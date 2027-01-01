import type { WebhookDelivery, WebhookEndpoint } from "~/lib/api/types";

export const endpointStatusLabel: Record<WebhookEndpoint["status"], string> = {
  ACTIVE: "Activo",
  DISABLED: "Desactivado",
};

export const deliveryStatusLabel: Record<WebhookDelivery["status"], string> = {
  PENDING: "Pendiente",
  SUCCEEDED: "Entregado",
  FAILED: "Fallido",
  CANCELED: "Cancelado",
};

const eventTypeLabels: Record<string, string> = {
  "invoice.accepted": "Factura aceptada",
  "invoice.rejected": "Factura rechazada",
  "invoice.failed": "Factura fallida",
  "credit_note.accepted": "Nota crédito aceptada",
  "credit_note.rejected": "Nota crédito rechazada",
  "credit_note.failed": "Nota crédito fallida",
  "debit_note.accepted": "Nota débito aceptada",
  "debit_note.rejected": "Nota débito rechazada",
  "debit_note.failed": "Nota débito fallida",
  "pos_ticket.accepted": "Tiquete POS aceptado",
  "pos_ticket.rejected": "Tiquete POS rechazado",
  "pos_ticket.failed": "Tiquete POS fallido",
  "pos_adjustment_note.accepted": "Nota de ajuste POS aceptada",
  "pos_adjustment_note.rejected": "Nota de ajuste POS rechazada",
  "pos_adjustment_note.failed": "Nota de ajuste POS fallida",
  "document.delivered": "Documento entregado al cliente",
  "document.delivery_failed": "Entrega al cliente fallida",
  "batch.completed": "Lote terminado",
};

export function eventTypeLabel(type: string) {
  return eventTypeLabels[type] ?? type;
}

/** "Todos los eventos", or the subscribed ones. */
export function eventTypesSummary(eventTypes: string[]) {
  const [first] = eventTypes;
  if (first === undefined) {
    return "Todos los eventos";
  }
  return eventTypes.length === 1 ? eventTypeLabel(first) : `${eventTypes.length} eventos`;
}
