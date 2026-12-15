package com.cantte.cetus.domain.calc;

import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.dian.DianCodeLists;
import com.cantte.cetus.domain.model.LineInput;
import com.cantte.cetus.domain.model.TaxType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Computes line amounts, tax totals and the legal monetary totals.
 *
 * <p>Rules: every line amount and line tax is rounded to two decimals (HALF_UP) and totals are
 * the sum of the rounded values. Review these rules against the tolerance rules of the current
 * technical annex before going to production.
 */
public final class InvoiceCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** The largest amount the database stores (NUMERIC(20,2)). The payable amount is the largest total. */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999.99");

    public CalculationResult calculate(List<LineInput> inputs) {
        return calculate(inputs, true);
    }

    /**
     * Lines copied from a document the DIAN already accepted, such as a cancellation's: the DIAN's unit and rate
     * lists are not checked, since a rate it only notified about (FAX14) must not block the reversal.
     */
    public CalculationResult recalculate(List<LineInput> inputs) {
        return calculate(inputs, false);
    }

    private CalculationResult calculate(List<LineInput> inputs, boolean dianLists) {
        if (inputs == null || inputs.isEmpty()) {
            throw new DomainException("lines_required", "The document must have at least one line");
        }

        List<CalculatedLine> lines = new ArrayList<>();
        BigDecimal lineExtensionTotal = BigDecimal.ZERO;
        BigDecimal taxableTotal = BigDecimal.ZERO;
        Map<TaxType, Map<BigDecimal, TaxAmount>> grouped = new EnumMap<>(TaxType.class);

        for (int i = 0; i < inputs.size(); i++) {
            LineInput input = inputs.get(i);
            int lineNumber = i + 1;
            validate(input, lineNumber, dianLists);

            BigDecimal lineExtension = Amounts.round(input.quantity().multiply(input.unitPrice()));
            List<TaxAmount> lineTaxes = new ArrayList<>();
            for (LineInput.LineTax tax : input.taxes()) {
                BigDecimal amount =
                        Amounts.round(lineExtension.multiply(tax.percent()).divide(HUNDRED));
                TaxAmount lineTax = new TaxAmount(tax.type(), percent(tax.percent()), lineExtension, amount);
                lineTaxes.add(lineTax);
                grouped.computeIfAbsent(tax.type(), t -> new TreeMap<>())
                        .merge(lineTax.percent(), lineTax, InvoiceCalculator::sum);
            }

            lineExtensionTotal = lineExtensionTotal.add(lineExtension);
            if (!lineTaxes.isEmpty()) {
                taxableTotal = taxableTotal.add(lineExtension);
            }
            lines.add(new CalculatedLine(
                    lineNumber,
                    input.itemCode(),
                    input.description(),
                    input.quantity(),
                    input.unitCode(),
                    input.unitPrice(),
                    lineExtension,
                    List.copyOf(lineTaxes)));
        }

        List<TaxTotal> taxTotals = grouped.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(TaxType::dianCode)))
                .map(entry -> {
                    List<TaxAmount> subtotals = List.copyOf(entry.getValue().values());
                    BigDecimal amount =
                            subtotals.stream().map(TaxAmount::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
                    return new TaxTotal(entry.getKey(), Amounts.round(amount), subtotals);
                })
                .toList();

        BigDecimal taxes = taxTotals.stream().map(TaxTotal::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal zero = Amounts.round(BigDecimal.ZERO);
        BigDecimal taxInclusive = Amounts.round(lineExtensionTotal.add(taxes));

        MonetaryTotals totals = new MonetaryTotals(
                Amounts.round(lineExtensionTotal),
                Amounts.round(taxableTotal),
                taxInclusive,
                zero,
                zero,
                zero,
                taxInclusive);

        if (totals.payableAmount().compareTo(MAX_AMOUNT) > 0) {
            throw new DomainException(
                    "amount_too_large", "The document total cannot exceed " + MAX_AMOUNT.toPlainString());
        }
        return new CalculationResult(List.copyOf(lines), taxTotals, totals);
    }

    /**
     * Every check {@link #calculate} runs on the line numbered {@code lineNumber}, DIAN lists included, each on its
     * own: a caller finds every problem of the line instead of the first. Empty for a valid line.
     */
    public static List<DomainException> lineProblems(LineInput input, int lineNumber) {
        return problems(input, lineNumber, true);
    }

    private static void validate(LineInput input, int lineNumber, boolean dianLists) {
        List<DomainException> problems = problems(input, lineNumber, dianLists);
        if (!problems.isEmpty()) {
            throw problems.getFirst();
        }
    }

    private static List<DomainException> problems(LineInput input, int lineNumber, boolean dianLists) {
        List<DomainException> problems = new ArrayList<>();
        if (input.description() == null || input.description().isBlank()) {
            problems.add(
                    new DomainException("line_description_required", "Line " + lineNumber + " needs a description"));
        }
        if (input.quantity() == null || input.quantity().signum() <= 0) {
            problems.add(new DomainException(
                    "line_quantity_invalid", "Line " + lineNumber + " quantity must be greater than zero"));
        }
        // The DIAN rejects a line worth zero without a reference price (FAW01), which Cetus does not send.
        if (input.unitPrice() == null || input.unitPrice().signum() <= 0) {
            problems.add(new DomainException(
                    "line_price_invalid", "Line " + lineNumber + " unit price must be greater than zero"));
        }
        if (dianLists && !DianCodeLists.isUnit(input.unitCode())) {
            problems.add(new DomainException(
                    "line_unit_invalid",
                    "Line " + lineNumber + " unit " + input.unitCode() + " is not in the DIAN's list (table 13.3.6)"));
        }
        boolean invalidTax = input.taxes().stream()
                .anyMatch(tax -> tax.type() == null
                        || tax.percent() == null
                        || tax.percent().signum() < 0
                        || tax.percent().compareTo(HUNDRED) > 0
                        || (dianLists && !DianCodeLists.isRate(tax.type(), tax.percent())));
        if (invalidTax) {
            problems.add(new DomainException(
                    "line_tax_invalid",
                    "Line " + lineNumber + " has an invalid tax: IVA takes 0, 5, 16 or 19 %; INC 2, 4, 8 or 16 %"));
        }
        return problems;
    }

    private static BigDecimal percent(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static TaxAmount sum(TaxAmount a, TaxAmount b) {
        return new TaxAmount(
                a.type(),
                a.percent(),
                a.taxableAmount().add(b.taxableAmount()),
                a.amount().add(b.amount()));
    }
}
