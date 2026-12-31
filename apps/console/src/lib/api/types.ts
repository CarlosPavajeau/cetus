// Aliases over the types generated from the API's OpenAPI spec (`pnpm api:types`). Do not write contract types here.
import type { components } from "./schema";

type Schemas = components["schemas"];

export type Environment = Schemas["Environment"];

/** The environments that talk to the DIAN: the setup assistant only prepares issuers for these. */
export type DianEnvironment = Exclude<Environment, "SANDBOX">;

export type Account = Schemas["AccountView"];

export type AccountStatus = Schemas["AccountStatus"];

export type ApiKey = Schemas["ApiKeyView"];

export type ApiKeyDetail = Schemas["ApiKeyDetail"];

export type ApiKeyRequest = Schemas["ApiKeyRequestEntry"];

export type CreatedApiKey = Schemas["CreatedApiKey"];

export type Issuer = Schemas["IssuerView"];

export type IssuerDetail = Schemas["IssuerDetailView"];

export type IssuerGap = Schemas["IssuerGap"];

export type NumberingRange = Schemas["NumberingRangeView"];
export type DianRangeLookup = Schemas["DianRangeLookupView"];
export type DianRange = Schemas["DianRangeView"];

export type SoftwarePurpose = Schemas["SoftwarePurpose"];

export type TestSetProgress = Schemas["TestSetProgressView"];

export type DocumentType = Schemas["DocumentType"];

export type DocumentStatus = Schemas["DocumentStatus"];

export type DocumentSummary = Schemas["DocumentSummary"];

export type DocumentPage = Schemas["DocumentPage"];

export type DocumentDetail = Schemas["DocumentDetail"];

export type DocumentEvent = Schemas["DocumentEvent"];

export type FixHint = Schemas["FixHint"];

export type FixIn = Schemas["FixIn"];

export type Delivery = Schemas["DeliveryView"];

export type InvoiceRequest = Schemas["InvoiceRequest"];

export type InvoiceLine = Schemas["Line"];

export type LineTax = Schemas["LineTax"];

export type IdentificationType = Schemas["IdentificationType"];

export type PersonType = Schemas["PersonType"];

export type CreditNoteConcept = Schemas["CreditNoteConcept"];

export type DebitNoteConcept = Schemas["DebitNoteConcept"];

export type DocumentPreview = Schemas["DocumentPreview"];

export type IssuedDocument = Schemas["IssuedDocument"];

export type Customer = Schemas["CustomerView"];

export type CustomerPage = Schemas["CustomerPage"];

export type Product = Schemas["ProductView"];

export type ProductPage = Schemas["ProductPage"];

export type ProductRequest = Schemas["ProductRequest"];

export type DocumentFile = "xml" | "pdf" | "attached-document";

/** Runtime list for the environment filters. Must list every value of the API enum. */
export const environments = ["SANDBOX", "TEST", "LIVE"] as const satisfies readonly Environment[];

/** Runtime lists for the document filters and their validators. Must list every value of the API enums. */
export const documentTypes = [
  "INVOICE",
  "CREDIT_NOTE",
  "DEBIT_NOTE",
  "POS_TICKET",
  "POS_ADJUSTMENT_NOTE",
] as const satisfies readonly DocumentType[];

export const documentStatuses = [
  "RECEIVED",
  "PROCESSING",
  "SUBMITTED",
  "ACCEPTED",
  "REJECTED",
  "FAILED",
] as const satisfies readonly DocumentStatus[];

export type WebhookEndpoint = Schemas["WebhookEndpointView"];

export type CreatedWebhookEndpoint = Schemas["CreatedWebhookEndpoint"];

export type WebhookDelivery = Schemas["WebhookDeliveryView"];

export type WebhookDeliveryPage = Schemas["WebhookDeliveryPage"];

export type AuditAction = Schemas["AuditAction"];

export type AuditEntry = Schemas["AuditEntry"];

export type AuditPage = Schemas["AuditPage"];

export type AdminAccountSummary = Schemas["AccountSummaryView"];

export type AdminAccountPage = Schemas["AccountPage"];

export type AdminAccountDetail = Schemas["AccountDetailView"];

export type AdminAuditEntry = Schemas["AdminAuditEntry"];

export type AdminAuditPage = Schemas["AdminAuditPage"];

export type PeriodUsage = Schemas["PeriodUsageView"];

export type Usage = Schemas["UsageView"];

export type AccountCredits = Schemas["AccountCreditsView"];

export type AccountCourtesy = Schemas["AccountCourtesyView"];

export type CreditLot = AccountCredits["lots"][number];

export type CreditMovement = AccountCredits["movements"][number];

export type PlanOffer = Schemas["PlanOfferView"];

export type PlanKind = PlanOffer["kind"];

export type PlanVersion = Schemas["PlanVersionView"];

export type BillingProfile = Schemas["BillingProfileView"];

export type Order = Schemas["OrderView"];

export type OrderStatus = Order["status"];

export type OrderInvoice = Schemas["OrderInvoiceView"];

export type Subscription = Schemas["SubscriptionView"];

export type SubscriptionStatus = Subscription["status"];

export type PaymentMethod = Schemas["PaymentMethodView"];
export type DocumentPaymentMethod = Schemas["PaymentMethod"];

export type CardSetup = Schemas["CardSetupView"];

export type OrderCharge = Schemas["OrderChargeView"];

export type OrderReversal = Schemas["OrderReversalView"];

export type AdminOrder = Schemas["AdminOrderView"];

export type AdminReversal = Schemas["ReversalView"];

export type Reconciliation = Schemas["ReconciliationView"];

export type ReconciliationOrder = Schemas["OrderLineView"];

export type ReconciliationIssue = ReconciliationOrder["issues"][number];

export type CertificateUploadLink = Schemas["UploadLinkView"];

export type SupportTicket = Schemas["SupportTicketView"];

export type SupportTicketPage = Schemas["SupportTicketPage"];

export type SupportTicketPriority = Schemas["SupportTicketPriority"];

export type SupportTicketStatus = Schemas["SupportTicketStatus"];

export type SupportAttachment = Schemas["AttachmentView"];

export type AdminSupportTicketSummary = Schemas["AdminTicketSummaryView"];

export type AdminSupportTicketPage = Schemas["AdminTicketPage"];

export type AdminSupportTicketDetail = Schemas["AdminTicketDetailView"];

export type AdminFeedback = Schemas["FeedbackView"];

export type AdminFeedbackPage = Schemas["FeedbackPage"];

/** Runtime list of audit actions for the filter and its validator. Must list every value of the API enum. */
export const auditActions = [
  "ACCOUNT_CREATED",
  "API_KEY_CREATED",
  "API_KEY_REVOKED",
  "ISSUER_CREATED",
  "ISSUER_UPDATED",
  "SOFTWARE_CREDENTIALS_SET",
  "CERTIFICATE_UPLOADED",
  "NUMBERING_RANGE_ADDED",
  "TECHNICAL_KEY_REQUESTED_FROM_DIAN",
  "ISSUER_STATUS_CHANGED",
  "ISSUER_PROMOTED",
  "WEBHOOK_ENDPOINT_CREATED",
  "WEBHOOK_ENDPOINT_DISABLED",
  "WEBHOOK_ENDPOINT_ENABLED",
  "WEBHOOK_DELIVERY_RETRIED",
  "INVOICE_ISSUED",
  "DOCUMENT_BATCH_RECEIVED",
  "DOCUMENT_EXPORT_REQUESTED",
  "CREDIT_NOTE_ISSUED",
  "DEBIT_NOTE_ISSUED",
  "DOCUMENT_RESENT",
  "ACCOUNT_SUSPENDED",
  "ACCOUNT_REACTIVATED",
  "ACCOUNT_PLAN_CHANGED",
  "USER_BANNED",
  "USER_UNBANNED",
  "IMPERSONATION_STARTED",
  "IMPERSONATION_ENDED",
  "CERTIFICATE_UPLOAD_LINK_CREATED",
  "CONTACT_CHANGE_REQUESTED",
  "CONTACT_CHANGE_CANCELED",
  "CONTACT_VERIFIED",
  "SUPPORT_TICKET_CREATED",
  "SUPPORT_TICKET_STATUS_CHANGED",
  "PLAN_CREATED",
  "PLAN_VERSION_ADDED",
  "BILLING_PROFILE_UPDATED",
  "BILLING_ORDER_CREATED",
  "BILLING_ORDER_PAID",
  "CREDITS_GRANTED",
  "CREDITS_ADJUSTED",
  "DOCUMENT_CREDIT_RELEASED",
  "DOCUMENT_LATE_VERDICT",
  "SUBSCRIPTION_STARTED",
  "SUBSCRIPTION_OVERAGE_LIMIT_CHANGED",
  "SUBSCRIPTION_PLAN_SCHEDULED",
  "SUBSCRIPTION_CANCEL_SCHEDULED",
  "SUBSCRIPTION_CANCEL_UNDONE",
  "SUBSCRIPTION_CANCELED",
  "PAYMENT_METHOD_SAVED",
  "PAYMENT_METHOD_REMOVED",
  "BILLING_ORDER_CHARGE_REQUESTED",
  "BILLING_ORDER_REFUND_REQUESTED",
  "BILLING_ORDER_REFUND_RESOLVED",
  "BILLING_ORDER_REFUNDED",
  "BILLING_ORDER_CHARGEBACK",
  "BILLING_ORDER_DEBT_WAIVED",
  "STATUS_INCIDENT_OPENED",
  "STATUS_INCIDENT_UPDATED",
  "STATUS_INCIDENT_RESOLVED",
  "INBOUND_EVENT_REQUEUED",
] as const satisfies readonly AuditAction[];

/** Actions on a person, the plan catalog, the status page or provider events rather than an account: only the administration's log has them. */
export const userAuditActions = [
  "USER_BANNED",
  "USER_UNBANNED",
  "PLAN_CREATED",
  "STATUS_INCIDENT_OPENED",
  "STATUS_INCIDENT_UPDATED",
  "STATUS_INCIDENT_RESOLVED",
  "INBOUND_EVENT_REQUEUED",
] as const satisfies readonly AuditAction[];

// Fails to compile when the API adds an action that is missing above.
type MissingAuditActions = Exclude<AuditAction, (typeof auditActions)[number]>;
const _allAuditActionsListed: MissingAuditActions extends never ? true : MissingAuditActions = true;
void _allAuditActionsListed;

type MissingEnvironments = Exclude<Environment, (typeof environments)[number]>;
const _allEnvironmentsListed: MissingEnvironments extends never ? true : MissingEnvironments = true;
void _allEnvironmentsListed;

type MissingDocumentTypes = Exclude<DocumentType, (typeof documentTypes)[number]>;
const _allDocumentTypesListed: MissingDocumentTypes extends never ? true : MissingDocumentTypes =
  true;
void _allDocumentTypesListed;

type MissingDocumentStatuses = Exclude<DocumentStatus, (typeof documentStatuses)[number]>;
const _allDocumentStatusesListed: MissingDocumentStatuses extends never
  ? true
  : MissingDocumentStatuses = true;
void _allDocumentStatusesListed;

export type ContactCategory = Schemas["Category"];

export type Contact = Schemas["ContactView"];

export type ContactVerification = Schemas["VerificationView"];

export type Metrics = Schemas["MetricsView"];

export type StatusCounts = Schemas["StatusCountsView"];

export type MetricsRule = Schemas["RuleView"];

export type DianRuleKind = MetricsRule["kind"];

export type IssuerMetrics = Schemas["IssuerMetricsView"];

export type IssuerAlerts = Schemas["AlertsView"];

export type CertificateAlert = Schemas["CertificateAlertView"];

export type RangeAlert = Schemas["RangeAlertView"];

export type PlatformStatus = Schemas["PlatformStatusView"];

export type StatusComponent = Schemas["StatusComponent"];

export type ComponentStatus = Schemas["ComponentStatus"];

export type Incident = Schemas["IncidentView"];

export type IncidentImpact = Schemas["IncidentImpact"];

export type IncidentRequest = Schemas["IncidentRequest"];

export type InboundEvent = Schemas["InboundEventView"];

export type LandingFigures = Schemas["LandingView"];

export type ObligationCap = Schemas["ObligationCapView"];

export type ObligationAnswer = Schemas["Answer"];

export type LeadIntegration = Schemas["Integration"];

export type BatchRequest = Schemas["BatchRequest"];

/** A batch item as the console sends it: its lines carry decimal text (see {@link BatchLine}). */
export type BatchItem = Omit<Schemas["BatchItem"], "lines"> & { lines: BatchLine[] };

export type BatchCustomer = Schemas["BatchCustomer"];

/**
 * A batch line whose quantity and unit price are decimal text ("12345678901.123456"): the API reads a JSON string
 * into its `BigDecimal` as exactly as a number, and a JavaScript number would round what a spreadsheet holds.
 */
export type BatchLine = Omit<Schemas["BatchLine"], "quantity" | "unitPrice"> & {
  quantity: string;
  unitPrice?: string;
};

export type BatchError = Schemas["BatchError"];

export type BatchProblem = Schemas["BatchProblem"];

export type BatchCreated = Schemas["BatchCreated"];

export type BatchView = Schemas["BatchView"];

export type BatchStatus = Schemas["BatchStatus"];

export type ExportView = Schemas["ExportView"];

export type ExportPage = Schemas["ExportPage"];

export type ExportStatus = Schemas["ExportStatus"];

export type BatchPage = Schemas["BatchPage"];

export type BatchDocument = Schemas["BatchDocument"];

export type BatchDocumentPage = Schemas["BatchDocumentPage"];

export type SameFileResult = Schemas["SameFileResult"];

export type BatchCounts = Schemas["BatchCounts"];
