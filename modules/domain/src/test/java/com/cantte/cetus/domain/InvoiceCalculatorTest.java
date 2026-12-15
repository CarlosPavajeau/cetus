package com.cantte.cetus.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.dian.NitCheckDigit;
import com.cantte.cetus.domain.model.LineInput;
import com.cantte.cetus.domain.model.TaxType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceCalculatorTest {

    private final InvoiceCalculator calculator = new InvoiceCalculator();

    @Test
    void computesTotalsWithMixedTaxes() {
        var lines = List.of(
                new LineInput(
                        "A1",
                        "Consultoría",
                        new BigDecimal("2"),
                        "94",
                        new BigDecimal("100000"),
                        List.of(new LineInput.LineTax(TaxType.IVA, new BigDecimal("19")))),
                new LineInput("B1", "Libro", new BigDecimal("1"), "94", new BigDecimal("50000"), List.of()));

        var result = calculator.calculate(lines);

        assertThat(result.totals().lineExtensionAmount()).isEqualByComparingTo("250000.00");
        assertThat(result.totals().taxExclusiveAmount()).isEqualByComparingTo("200000.00");
        assertThat(result.taxAmount(TaxType.IVA)).isEqualByComparingTo("38000.00");
        assertThat(result.totals().payableAmount()).isEqualByComparingTo("288000.00");
    }

    @Test
    void rejectsEmptyDocuments() {
        assertThatThrownBy(() -> calculator.calculate(List.of())).isInstanceOf(DomainException.class);
    }

    @Test
    void rejectsTotalsTheDatabaseCannotStore() {
        var lines = List.of(new LineInput(
                "A1",
                "Consultoría",
                new BigDecimal("99999999999999"),
                "94",
                new BigDecimal("99999999999999"),
                List.of()));

        assertThatThrownBy(() -> calculator.calculate(lines))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).code())
                .isEqualTo("amount_too_large");
    }

    @Test
    void aLineNeedsAPriceAboveZero() {
        assertThat(code(line("94", "0", tax(TaxType.IVA, "19")))).isEqualTo("line_price_invalid");
    }

    @Test
    void aLineNeedsAUnitFromTheDianList() {
        assertThat(code(line("ZZZ", "1000", tax(TaxType.IVA, "19")))).isEqualTo("line_unit_invalid");
        assertThat(calculator
                        .calculate(List.of(line("KGM", "1000", tax(TaxType.IVA, "19"))))
                        .lines())
                .hasSize(1);
    }

    @Test
    void ivaAndIncTakeOnlyTheRatesTheDianAdmits() {
        assertThat(code(line("94", "1000", tax(TaxType.IVA, "7")))).isEqualTo("line_tax_invalid");
        assertThat(code(line("94", "1000", tax(TaxType.INC, "3")))).isEqualTo("line_tax_invalid");
        assertThat(calculator
                        .calculate(List.of(
                                line("94", "1000", tax(TaxType.IVA, "19.00")),
                                line("94", "1000", tax(TaxType.INC, "8")),
                                line("94", "1000", tax(TaxType.ICA, "0.966"))))
                        .lines())
                .as("ICA has no list")
                .hasSize(3);
    }

    @Test
    void linesCopiedFromAnAcceptedDocumentSkipTheDianLists() {
        // An invoice the DIAN accepted with a notification (FAX14) can still be cancelled with its own lines.
        LineInput accepted = line("94", "1000", tax(TaxType.IVA, "7"));

        assertThat(calculator.recalculate(List.of(accepted)).taxAmount(TaxType.IVA))
                .isEqualByComparingTo("70.00");
        assertThatThrownBy(() -> calculator.recalculate(List.of(line("94", "0", tax(TaxType.IVA, "19")))))
                .as("the other checks still apply")
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).code())
                .isEqualTo("line_price_invalid");
    }

    /** The code the calculator refuses the line with; null when it takes it. */
    private String code(LineInput line) {
        try {
            calculator.calculate(List.of(line));
            return null;
        } catch (DomainException e) {
            return e.code();
        }
    }

    private static LineInput line(String unit, String price, LineInput.LineTax tax) {
        return new LineInput("A1", "Consultoría", BigDecimal.ONE, unit, new BigDecimal(price), List.of(tax));
    }

    private static LineInput.LineTax tax(TaxType type, String percent) {
        return new LineInput.LineTax(type, new BigDecimal(percent));
    }

    @Test
    void computesNitCheckDigit() {
        // DIAN's own NIT: 800197268-4
        assertThat(NitCheckDigit.compute("800197268")).isEqualTo("4");
    }

    @Test
    void everyProblemOfALineIsFoundWhileCalculatingStopsAtTheFirst() {
        LineInput line = new LineInput(
                "A1",
                "Consultoría",
                BigDecimal.ONE,
                "ZZZ",
                BigDecimal.ZERO,
                List.of(new LineInput.LineTax(TaxType.IVA, new BigDecimal("7"))));

        assertThat(InvoiceCalculator.lineProblems(line, 1))
                .extracting(DomainException::code)
                .containsExactly("line_price_invalid", "line_unit_invalid", "line_tax_invalid");
        assertThatThrownBy(() -> new InvoiceCalculator().calculate(List.of(line)))
                .isInstanceOfSatisfying(
                        DomainException.class, e -> assertThat(e.code()).isEqualTo("line_price_invalid"));
    }
}
