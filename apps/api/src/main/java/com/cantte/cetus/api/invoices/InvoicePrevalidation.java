package com.cantte.cetus.api.invoices;

import com.cantte.cetus.api.documents.DocumentDrafts;
import com.cantte.cetus.api.invoices.InvoiceValidation.Finding;
import com.cantte.cetus.api.invoices.InvoiceValidation.Severity;
import com.cantte.cetus.credits.CreditLedger;
import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.calc.MonetaryTotals;
import com.cantte.cetus.domain.dian.DianCodeLists;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.LineInput;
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
    public InvoiceValidation validate(UUID accountId, Environment environment, InvoiceRequest request) {
        List<Finding> findings = new ArrayList<>();

        IssuerEntity issuer = null;
        try {
            issuer = InvoiceService.resolveIssuer(accountId, environment, request.issuerId());
        } catch (DomainException e) {
            findings.add(error(e, "issuerId", null));
        }
        if (issuer != null) {
            readiness(accountId, environment, issuer, findings);
        }

        check(findings, "currency", "FAD15a", () -> InvoiceService.currency(request.currency()));
        customer(request.customer(), findings);
        check(findings, "payment.dueDate", null, () -> InvoiceService.checkDueDate(request.payment()));
        check(findings, "payment.meansCode", "FAN03", () -> InvoiceService.checkMeans(request.payment()));
        InvoiceResponse.Totals totals = lines(request.lines(), findings);

        return InvoiceValidation.of(issuer == null ? null : issuer.id, totals, findings);
    }

    /** What {@link DocumentDrafts#ensureReady}, the range lock and the credit reservation would refuse. */
    private void readiness(UUID accountId, Environment environment, IssuerEntity issuer, List<Finding> findings) {
        check(findings, null, null, () -> drafts.ensureReady(issuer, environment));

        LocalDate today = LocalDate.now(DianTime.ZONE);
        List<NumberingRangeEntity> ranges = NumberingRangeEntity.listUsable(issuer.id, DocumentType.INVOICE, today);
        if (ranges.isEmpty()) {
            findings.add(Finding.of(
                    "no_active_numbering_range",
                    Severity.ERROR,
                    "The issuer has no active numbering range for invoices",
                    null,
                    null));
        } else if (environment == Environment.LIVE && ranges.getFirst().technicalKeySealed == null) {
            findings.add(Finding.of(
                    "technical_key_pending",
                    Severity.ERROR,
                    "The numbering range is waiting for its technical key from the DIAN; try again in a few minutes",
                    null,
                    null));
        }

        if (environment == Environment.LIVE) {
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

    /** Every invalid line, and the totals when all of them are valid. */
    private static InvoiceResponse.Totals lines(List<InvoiceRequest.Line> requested, List<Finding> findings) {
        List<LineInput> lines = InvoiceService.toLines(requested);
        int before = findings.size();
        for (int i = 0; i < lines.size(); i++) {
            LineInput line = lines.get(i);
            int index = i;
            try {
                InvoiceCalculator.validateLine(line, i + 1);
            } catch (DomainException e) {
                findings.add(lineFinding(e, line, index));
            }
        }
        if (findings.size() > before) {
            return null;
        }
        try {
            CalculationResult calculation = new InvoiceCalculator().calculate(lines);
            MonetaryTotals totals = calculation.totals();
            return new InvoiceResponse.Totals(
                    totals.lineExtensionAmount(),
                    totals.taxExclusiveAmount(),
                    totals.taxInclusiveAmount(),
                    totals.payableAmount());
        } catch (DomainException e) {
            findings.add(error(e, null, null));
            return null;
        }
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
    private static boolean check(List<Finding> findings, String field, String dianRule, Runnable step) {
        try {
            step.run();
            return true;
        } catch (DomainException e) {
            findings.add(error(e, field, dianRule));
            return false;
        }
    }

    private static Finding error(DomainException e, String field, String dianRule) {
        return Finding.of(e.code(), Severity.ERROR, e.getMessage(), field, dianRule);
    }
}
