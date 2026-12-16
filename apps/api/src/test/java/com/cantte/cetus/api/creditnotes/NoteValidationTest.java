package com.cantte.cetus.api.creditnotes;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.api.support.IssuedDocuments;
import com.cantte.cetus.api.support.IssuedDocuments.Issuer;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** {@code POST /v1/credit-notes/validate} and {@code POST /v1/debit-notes/validate}. */
@QuarkusTest
class NoteValidationTest {

    @Test
    void aCancellationWithoutLinesIsCheckedAgainstTheWholeInvoiceWithoutIssuingIt() {
        Issuer issuer = issuer("Anula valida SAS");
        UUID invoiceId = acceptedInvoice(issuer);

        JsonPath result = validate(issuer, "credit-notes", note(invoiceId, "CANCELLATION", null));

        assertThat(result.getBoolean("valid")).isTrue();
        assertThat(result.getString("issuerId")).isEqualTo(issuer.id());
        assertThat(result.getDouble("totals.payable")).isEqualTo(119000.0);
        assertThat(result.getList("findings")).isEmpty();
        assertThat(documents(issuer)).as("only the invoice is stored").isEqualTo(1);
    }

    @Test
    void aCreditNoteOverTheInvoiceBalanceIsAFinding() {
        Issuer issuer = issuer("Saldo valida SAS");
        UUID invoiceId = acceptedInvoice(issuer);

        JsonPath result =
                validate(issuer, "credit-notes", note(invoiceId, "PARTIAL_RETURN", List.of(line(200000, "94"))));

        assertThat(result.getBoolean("valid")).isFalse();
        assertThat(result.getList("findings.code")).containsExactly("credit_note_exceeds_balance");
        assertThat(result.getString("findings[0].field")).isEqualTo("lines");
        assertThat(result.getDouble("totals.payable")).isEqualTo(238000.0);
    }

    @Test
    void anInvoiceNotAcceptedAndMissingLinesAreBothReported() {
        Issuer issuer = issuer("Sin aceptar valida SAS");
        UUID invoiceId = IssuedDocuments.invoice(issuer);

        JsonPath result = validate(issuer, "credit-notes", note(invoiceId, "PARTIAL_RETURN", null));

        assertThat(result.getBoolean("valid")).isFalse();
        assertThat(result.getList("findings.code"))
                .containsExactly("invoice_not_accepted", "credit_note_lines_required");
        assertThat(result.getList("findings.field")).containsExactly("invoiceId", "lines");
        assertThat((Object) result.get("totals")).isNull();
    }

    @Test
    void anUnknownInvoiceIsAFindingAndTheLinesAreStillChecked() {
        Issuer issuer = issuer("Sin factura valida SAS");

        JsonPath result =
                validate(issuer, "credit-notes", note(UUID.randomUUID(), "PARTIAL_RETURN", List.of(line(0, "94"))));

        assertThat((Object) result.get("issuerId")).isNull();
        assertThat(result.getList("findings.code")).containsExactly("not_found", "line_price_invalid");
        assertThat(result.getList("findings.dianRule")).containsExactly(null, "FAW01");
    }

    @Test
    void aDebitNoteReportsEveryProblemOfItsLines() {
        Issuer issuer = issuer("Debito valida SAS");
        UUID invoiceId = acceptedInvoice(issuer);

        JsonPath valid = validate(issuer, "debit-notes", note(invoiceId, "INTEREST", List.of(line(5000, "94"))));
        assertThat(valid.getBoolean("valid")).isTrue();
        assertThat(valid.getDouble("totals.payable")).isEqualTo(5950.0);

        JsonPath invalid = validate(issuer, "debit-notes", note(invoiceId, "INTEREST", List.of(line(0, "ZZZ"))));
        assertThat(invalid.getBoolean("valid")).isFalse();
        assertThat(invalid.getList("findings.code")).containsExactly("line_price_invalid", "line_unit_invalid");
        assertThat(invalid.getList("findings.field")).containsExactly("lines[0].unitPrice", "lines[0].unitCode");
        assertThat(documents(issuer)).as("only the invoice is stored").isEqualTo(1);
    }

    @Test
    void aFullSandboxQuotaIsAFindingForInvoicesAndNotes() {
        Issuer issuer = sandboxIssuer("Cupo valida SAS");
        UUID invoiceId = acceptedInvoice(issuer);
        IssuedDocuments.invoice(issuer);

        // The test profile allows three documents a day: the last one still fits.
        JsonPath fits = validate(issuer, "credit-notes", note(invoiceId, "CANCELLATION", null));
        assertThat(fits.getBoolean("valid")).isTrue();

        IssuedDocuments.invoice(issuer);

        List<JsonPath> full = List.of(
                validate(issuer, "credit-notes", note(invoiceId, "CANCELLATION", null)),
                validate(issuer, "debit-notes", note(invoiceId, "INTEREST", List.of(line(5000, "94")))),
                validate(issuer, "invoices", IssuedDocuments.invoiceBody(issuer)));
        for (JsonPath result : full) {
            assertThat(result.getBoolean("valid")).isFalse();
            assertThat(result.getList("findings.findAll { it.severity == 'ERROR' }.code"))
                    .containsExactly("sandbox_daily_limit");
            assertThat(result.getString("findings[0].message"))
                    .isEqualTo("This account already issued its 3 sandbox documents of the day");
        }
    }

    private static JsonPath validate(Issuer issuer, String resource, Map<String, Object> note) {
        return IssuedDocuments.api(issuer.apiKey())
                .body(note)
                .post("/v1/" + resource + "/validate")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
    }

    /** A TEST issuer with credit and debit note ranges. */
    private static Issuer issuer(String name) {
        ConsoleUser user = ConsoleUser.newOrganization();
        Issuer issuer = IssuedDocuments.issuer(user, name);
        ConsoleFixtures.addCreditNoteRange(user, issuer.id());
        ConsoleFixtures.addDebitNoteRange(user, issuer.id());
        return issuer;
    }

    /** The SANDBOX issuer every account starts with, which has its ranges. */
    private static Issuer sandboxIssuer(String name) {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, name);
        String id = user.request()
                .get("/console/issuers")
                .then()
                .statusCode(200)
                .extract()
                .path("[0].id");
        String key = user.request()
                .body(Map.of("name", "ERP", "environment", "SANDBOX"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
        return new Issuer(id, key);
    }

    private static UUID acceptedInvoice(Issuer issuer) {
        UUID id = IssuedDocuments.invoice(issuer);
        IssuedDocuments.accept(id);
        return id;
    }

    private static long documents(Issuer issuer) {
        return QuarkusTransaction.requiringNew()
                .call(() -> DocumentEntity.count("issuerId", UUID.fromString(issuer.id())));
    }

    private static Map<String, Object> note(UUID invoiceId, String concept, List<Map<String, Object>> lines) {
        Map<String, Object> note = new HashMap<>(
                Map.of("invoiceId", invoiceId.toString(), "concept", concept, "description", "Corrección"));
        if (lines != null) {
            note.put("lines", lines);
        }
        return note;
    }

    private static Map<String, Object> line(int unitPrice, String unitCode) {
        return Map.of(
                "itemCode",
                "SERV-1",
                "description",
                "Servicio",
                "quantity",
                1,
                "unitCode",
                unitCode,
                "unitPrice",
                unitPrice,
                "taxes",
                List.of(Map.of("type", "IVA", "percent", 19)));
    }
}
