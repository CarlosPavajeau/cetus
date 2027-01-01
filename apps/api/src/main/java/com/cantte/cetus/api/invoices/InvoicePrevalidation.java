package com.cantte.cetus.api.invoices;

import com.cantte.cetus.api.documents.DocumentDrafts;
import com.cantte.cetus.api.documents.InvoiceCorrectionRequest;
import com.cantte.cetus.api.invoices.DocumentValidation.Finding;
import com.cantte.cetus.api.invoices.DocumentValidation.Severity;
import com.cantte.cetus.credits.CreditLedger;
import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.calc.MonetaryTotals;
import com.cantte.cetus.domain.dian.DianCodeLists;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.LineInput;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Runs the checks {@link InvoiceService#create} runs, each on its own so every problem is found and not only the
 * first, without taking a number, reserving a credit or storing anything. No UBL is built: the rules are the local
 * ones Cetus applies, named with the DIAN rule each one avoids.
 */
@ApplicationScoped
public class InvoicePrevalidation {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Inject
    DocumentDrafts drafts;

    @Inject
    CreditLedger credits;

    @Transactional(Transactional.TxType.MANDATORY)
    public DocumentValidation validate(UUID accountId, Environment environment, InvoiceRequest request) {
        List<Finding> findings = new ArrayList<>();

        IssuerEntity issuer = null;
        try {
            issuer = InvoiceService.resolveIssuer(accountId, environment, request.issuerId());
        } catch (DomainException e) {
            findings.add(error(e, "issuerId", null));
        }
        if (issuer != null) {
            readiness(accountId, environment, issuer, DocumentType.INVOICE, findings);
        }

        check(findings, "currency", "FAD15a", () -> InvoiceService.currency(request.currency()));
        customer(request.customer(), findings);
        check(findings, "payment.dueDate", null, () -> InvoiceService.checkDueDate(request.payment()));
        check(findings, "payment.meansCode", "FAN03", () -> InvoiceService.checkMeans(request.payment()));
        CalculationResult calculation = calculate(InvoiceService.toLines(request.lines()), findings);

        return DocumentValidation.of(issuer == null ? null : issuer.id, totals(calculation), findings);
    }

    /**
     * The invoice a note corrects, as {@link DocumentDrafts#lockCorrectedInvoice} finds it but without the lock;
     * null when the account has no such invoice in the environment. One the DIAN has not accepted is a finding and is
     * still returned, so the rest of the note can be checked against it.
     */
    public static DocumentEntity correctedInvoice(
            UUID accountId,
            Environment environment,
            InvoiceCorrectionRequest request,
            String verb,
            List<Finding> findings) {
        DocumentEntity invoice = DocumentEntity.findForAccount(accountId, request.invoiceId(), environment)
                .filter(doc -> doc.documentType == DocumentType.INVOICE)
                .orElse(null);
        if (invoice == null) {
            findings.add(Finding.of("not_found", Severity.ERROR, "Invoice not found", "invoiceId", null));
        } else if (invoice.status != DocumentStatus.ACCEPTED) {
            findings.add(Finding.of(
                    "invoice_not_accepted",
                    Severity.ERROR,
                    "Only invoices accepted by the DIAN can be " + verb + "; this one is " + invoice.status,
                    "invoiceId",
                    null));
        }
        return invoice;
    }

    /**
     * What {@link DocumentDrafts#ensureReady}, the range lock, the sandbox quota and the credit reservation would
     * refuse for a document of the type. Only invoices wait for a technical key, and credit notes are never refused for credits.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void readiness(
            UUID accountId, Environment environment, IssuerEntity issuer, DocumentType type, List<Finding> findings) {
        check(findings, null, null, () -> drafts.ensureReady(issuer, environment, type.softwarePurpose()));

        LocalDate today = LocalDate.now(DianTime.ZONE);
        List<NumberingRangeEntity> ranges = NumberingRangeEntity.listUsable(issuer.id, type, today);
        if (ranges.isEmpty()) {
            findings.add(Finding.of(
                    "no_active_numbering_range",
                    Severity.ERROR,
                    "The issuer has no active numbering range for " + label(type),
                    null,
                    null));
        } else if (type == DocumentType.INVOICE
                && environment == Environment.LIVE
                && ranges.getFirst().technicalKeySealed == null) {
            findings.add(Finding.of(
                    "technical_key_pending",
                    Severity.ERROR,
                    "The numbering range is waiting for its technical key from the DIAN; try again in a few minutes",
                    null,
                    null));
        }

        if (environment == Environment.SANDBOX) {
            drafts.sandboxRefusalNow(accountId)
                    .ifPresent(refusal -> findings.add(Finding.of(
                            DocumentDrafts.SandboxDailyLimit.CODE, Severity.ERROR, refusal.getMessage(), null, null)));
        }
        if (environment == Environment.LIVE && !type.credits()) {
            credits.refusalNow(accountId, OffsetDateTime.now())
                    .ifPresent(refusal -> findings.add(
                            Finding.of(refusal.reason.code, Severity.ERROR, refusal.getMessage(), null, null)));
        }
    }

    private static void customer(InvoiceRequest.Customer customer, List<Finding> findings) {
        if (check(
                findings, "customer.identificationNumber", null, () -> InvoiceService.checkIdentification(customer))) {
            check(findings, "customer.checkDigit", null, () -> InvoiceService.checkDigit(customer));
        }
        Address address = customer.address() == null ? null : customer.address().toAddress();
        if (address != null) {
            boolean known = DianCodeLists.isMunicipality(address.municipalityCode());
            check(
                    findings,
                    known ? "customer.address.departmentCode" : "customer.address.municipalityCode",
                    known ? "CDG01" : "FAK09",
                    () -> InvoiceService.checkAddress(address));
        }
        if (customer.email() == null || customer.email().isBlank()) {
            findings.add(Finding.of(
                    "CAK55",
                    Severity.WARNING,
                    "The customer has no email: the DIAN notifies it and Cetus cannot deliver the document",
                    "customer.email",
                    "CAK55"));
        }
    }

    /** Records every problem of the lines; their calculation when all of them are valid, null otherwise. */
    public static CalculationResult calculate(List<LineInput> lines, List<Finding> findings) {
        int before = findings.size();
        for (int i = 0; i < lines.size(); i++) {
            LineInput line = lines.get(i);
            int index = i;
            InvoiceCalculator.lineProblems(line, i + 1).forEach(e -> findings.add(lineFinding(e, line, index)));
        }
        if (findings.size() > before) {
            return null;
        }
        try {
            return new InvoiceCalculator().calculate(lines);
        } catch (DomainException e) {
            findings.add(error(e, null, null));
            return null;
        }
    }

    /** The totals of the calculation, null without one. */
    public static InvoiceResponse.Totals totals(CalculationResult calculation) {
        if (calculation == null) {
            return null;
        }
        MonetaryTotals totals = calculation.totals();
        return new InvoiceResponse.Totals(
                totals.lineExtensionAmount(),
                totals.taxExclusiveAmount(),
                totals.taxInclusiveAmount(),
                totals.payableAmount());
    }

    private static String label(DocumentType type) {
        return switch (type) {
            case INVOICE -> "invoices";
            case CREDIT_NOTE -> "credit notes";
            case DEBIT_NOTE -> "debit notes";
            case POS_TICKET -> "POS tickets";
            case POS_ADJUSTMENT_NOTE -> "POS adjustment notes";
        };
    }

    private static Finding lineFinding(DomainException e, LineInput line, int index) {
        String prefix = "lines[" + index + "].";
        return switch (e.code()) {
            case "line_description_required" -> error(e, prefix + "description", null);
            case "line_quantity_invalid" -> error(e, prefix + "quantity", null);
            case "line_price_invalid" -> error(e, prefix + "unitPrice", "FAW01");
            case "line_unit_invalid" -> error(e, prefix + "unitCode", "FAV05");
            case "line_tax_invalid" -> error(e, prefix + "taxes", outOfList(line) ? "FAX14" : null);
            default -> error(e, prefix.substring(0, prefix.length() - 1), null);
        };
    }

    /** A tax with a valid percentage the DIAN's list of rates does not admit (FAX14). */
    private static boolean outOfList(LineInput line) {
        return line.taxes().stream()
                .anyMatch(tax -> tax.type() != null
                        && tax.percent() != null
                        && tax.percent().signum() >= 0
                        && tax.percent().compareTo(HUNDRED) <= 0
                        && !DianCodeLists.isRate(tax.type(), tax.percent()));
    }

    /** Runs the check; when it refuses, records the refusal and returns false. */
    public static boolean check(List<Finding> findings, String field, String dianRule, Runnable step) {
        try {
            step.run();
            return true;
        } catch (DomainException e) {
            findings.add(error(e, field, dianRule));
            return false;
        }
    }

    public static Finding error(DomainException e, String field, String dianRule) {
        return Finding.of(e.code(), Severity.ERROR, e.getMessage(), field, dianRule);
    }
}
