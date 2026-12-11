package com.cantte.cetus.jobs;

public final class JobTypes {

    /** Build, sign and send a document to the DIAN. reference_id = document id. */
    public static final String PROCESS_DOCUMENT = "PROCESS_DOCUMENT";
    /**
     * Like {@link #PROCESS_DOCUMENT}, for a document of a batch: its own concurrency limit keeps a batch from taking
     * every send to the DIAN. reference_id = document id.
     */
    public static final String PROCESS_BATCH_DOCUMENT = "PROCESS_BATCH_DOCUMENT";
    /** Create the documents of a received batch, a block at a time. reference_id = document batch id. */
    public static final String EXPAND_BATCH = "EXPAND_BATCH";
    /** Poll GetStatusZip for an asynchronous test set upload. reference_id = document id. */
    public static final String CHECK_TEST_SET_STATUS = "CHECK_TEST_SET_STATUS";
    /** Build the AttachedDocument and the PDF, and email them to the customer. reference_id = document id. */
    public static final String DELIVER_DOCUMENT = "DELIVER_DOCUMENT";
    /** Email an accepted document again, as asked from the console. reference_id = document delivery id. */
    public static final String RESEND_DOCUMENT = "RESEND_DOCUMENT";
    /** POST a webhook event to one endpoint. reference_id = webhook delivery id. */
    public static final String DELIVER_WEBHOOK = "DELIVER_WEBHOOK";
    /** Compare an invoice range with GetNumberingRange. reference_id = numbering range id. */
    public static final String VERIFY_NUMBERING_RANGE = "VERIFY_NUMBERING_RANGE";
    /** Ask the DIAN which invoice ranges a production issuer has, to pick one at setup. reference_id = issuer id. */
    public static final String LOOKUP_DIAN_RANGES = "LOOKUP_DIAN_RANGES";
    /** Build the files of a document export and email the person who asked for it. reference_id = export id. */
    public static final String BUILD_DOCUMENT_EXPORT = "BUILD_DOCUMENT_EXPORT";
    /** Email a notice to the account's contacts. reference_id = notification_log id. */
    public static final String SEND_NOTIFICATION = "SEND_NOTIFICATION";
    /** Email a support ticket to the Cetus support mailbox and its receipt to the person. reference_id = ticket id. */
    public static final String SEND_SUPPORT_TICKET = "SEND_SUPPORT_TICKET";
    /** Email an opinion shared from the console to the Cetus support mailbox. reference_id = feedback id. */
    public static final String SEND_FEEDBACK = "SEND_FEEDBACK";
    /**
     * Tell the Cetus team about an email left on a public page, answer the person when the form promises it, and
     * subscribe them to the integration they asked about. reference_id = lead id.
     */
    public static final String SEND_LEAD = "SEND_LEAD";

    /** Act on an event received from a provider (Wompi, Resend). reference_id = inbound webhook event id. */
    public static final String PROCESS_WEBHOOK_EVENT = "PROCESS_WEBHOOK_EVENT";
    /** Ask Wompi for the payments of an order whose event may never come. reference_id = billing order id. */
    public static final String CHECK_PAYMENT = "CHECK_PAYMENT";
    /** Charge an order to the account's saved card. reference_id = payment charge id. */
    public static final String CHARGE_ORDER = "CHARGE_ORDER";
    /** Issue Cetus' own invoice for a paid order. reference_id = billing order id. */
    public static final String ISSUE_BILLING_INVOICE = "ISSUE_BILLING_INVOICE";
    /** Ask Wompi to refund an order's payment. reference_id = payment reversal id. */
    public static final String REFUND_ORDER = "REFUND_ORDER";
    /** Approve a reversal registered by a person and apply it. reference_id = payment reversal id. */
    public static final String APPLY_REVERSAL = "APPLY_REVERSAL";
    /** Issue the credit note of an approved reversal over Cetus' own invoice. reference_id = payment reversal id. */
    public static final String ISSUE_BILLING_CREDIT_NOTE = "ISSUE_BILLING_CREDIT_NOTE";

    private JobTypes() {}
}
