package com.cantte.cetus.worker.nativeimage;

import com.cantte.cetus.aws.LocalStackSecrets;
import com.cantte.cetus.domain.dian.NitCheckDigit;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.IdentificationType;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PaymentInfo;
import com.cantte.cetus.domain.model.PersonType;
import com.cantte.cetus.signing.KeyMaterial;
import com.cantte.cetus.signing.Pkcs12Loader;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Rows the API would have written for an issuer and an accepted request, inserted with plain JDBC: the native
 * worker only reads them, and everything it opens was sealed by the JVM's cipher.
 */
final class Fixtures {

    static final Path SIGNER = Path.of("../dian-mock/src/test/resources/test-signer.p12")
            .toAbsolutePath()
            .normalize();
    static final String SIGNER_PASSWORD = "cetus-test";
    /** The fixed key the DIAN mock gives every habilitación range (apps/dian-mock Soap). */
    private static final String TECHNICAL_KEY = "fc8eac422eba16e22ffd8c6f94b3f40a6e38162c";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Address ADDRESS =
            new Address("11001", "Bogotá, D.C.", "11", "Bogotá, D.C.", "110111", "Calle 1 # 2-3", "CO", "Colombia");
    private static final Party CUSTOMER = new Party(
            PersonType.NATURAL_PERSON,
            IdentificationType.CITIZEN_ID,
            "1020304050",
            null,
            "Cliente nativo",
            null,
            List.of("R-99-PN"),
            "ZZ",
            "No aplica",
            null,
            null,
            null);
    private static final PaymentInfo PAYMENT = new PaymentInfo("1", "10", null);

    record Issuer(UUID accountId, UUID issuerId, UUID rangeId, String environment, String prefix) {}

    private final LocalStackSecrets secrets;

    Fixtures(LocalStackSecrets secrets) {
        this.secrets = secrets;
    }

    /** A TEST issuer with its own software, PIN, technical key and certificate, as after onboarding. */
    Issuer testIssuer() throws SQLException {
        Issuer issuer = issuer("TEST", "TESTING", "SETP", secrets.sealText(TECHNICAL_KEY));
        KeyMaterial keys = signer();
        UUID certificateId = UUID.randomUUID();
        String s3Key = "certificates/" + issuer.issuerId() + "/" + certificateId + ".p12.sealed";
        secrets.putSealed(s3Key, signerBytes());
        try (Connection db = connect()) {
            update(
                    db,
                    """
                    insert into billing.issuer_software_credentials (id, issuer_id, software_id, pin_sealed)
                    values (?, ?, ?, ?)""",
                    UUID.randomUUID(),
                    issuer.issuerId(),
                    UUID.randomUUID().toString(),
                    secrets.sealText("12345"));
            update(
                    db,
                    """
                    insert into billing.signing_certificates (id, issuer_id, s3_key, password_sealed, subject_dn,
                        issuer_dn, serial_number, fingerprint_sha256, valid_from, valid_to)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    certificateId,
                    issuer.issuerId(),
                    s3Key,
                    secrets.sealText(SIGNER_PASSWORD),
                    keys.certificate().getSubjectX500Principal().getName(),
                    keys.certificate().getIssuerX500Principal().getName(),
                    keys.certificate().getSerialNumber().toString(),
                    fingerprint(keys),
                    Timestamp.from(keys.certificate().getNotBefore().toInstant()),
                    Timestamp.from(keys.certificate().getNotAfter().toInstant()));
        }
        return issuer;
    }

    /** A SANDBOX issuer: the worker signs with Cetus' sandbox credentials, so it has none of its own. */
    Issuer sandboxIssuer() throws SQLException {
        return issuer("SANDBOX", "ENABLED", "SIM", null);
    }

    void webhookEndpoint(Issuer issuer, String url, String secret, String eventType) throws SQLException {
        try (Connection db = connect()) {
            update(
                    db,
                    """
                    insert into billing.webhook_endpoints (id, account_id, environment, url, event_types, secret_sealed)
                    values (?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(),
                    issuer.accountId(),
                    issuer.environment(),
                    url,
                    db.createArrayOf("text", new String[] {eventType}),
                    secrets.sealText(secret));
        }
    }

    /** One line of 100.000 with 19 % IVA, its PROCESS_DOCUMENT job enqueued as the API does. */
    UUID invoice(Issuer issuer) throws SQLException {
        UUID documentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        ZoneId bogota = ZoneId.of("America/Bogota");
        try (Connection db = connect()) {
            db.setAutoCommit(false);
            update(
                    db,
                    """
                    insert into billing.documents (id, account_id, issuer_id, environment, document_type,
                        numbering_range_id, prefix, number, issue_date, issue_time, customer, payment,
                        line_extension_amount, tax_exclusive_amount, tax_inclusive_amount, payable_amount,
                        request_payload)
                    values (?, ?, ?, ?, 'INVOICE', ?, ?, 1, ?, ?, ?::jsonb, ?::jsonb, 100000, 100000, 119000, 119000,
                        '{}'::jsonb)""",
                    documentId,
                    issuer.accountId(),
                    issuer.issuerId(),
                    issuer.environment(),
                    issuer.rangeId(),
                    issuer.prefix(),
                    LocalDate.now(bogota),
                    LocalTime.now(bogota).withNano(0),
                    json(CUSTOMER),
                    json(PAYMENT));
            update(db, """
                    insert into billing.document_lines (id, document_id, line_number, item_code, description, quantity,
                        unit_code, unit_price, line_extension_amount)
                    values (?, ?, 1, 'SERV-1', 'Servicio de consultoría', 1, '94', 100000, 100000)""", lineId, documentId);
            update(db, """
                    insert into billing.document_taxes (id, document_id, line_id, tax_type, taxable_amount, percent,
                        tax_amount)
                    values (?, ?, ?, 'IVA', 100000, 19, 19000), (?, ?, null, 'IVA', 100000, 19, 19000)""", UUID.randomUUID(), documentId, lineId, UUID.randomUUID(), documentId);
            update(
                    db,
                    "insert into billing.jobs (id, job_type, reference_id) values (?, 'PROCESS_DOCUMENT', ?)",
                    UUID.randomUUID(),
                    documentId);
            db.commit();
        }
        return documentId;
    }

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(NativeStack.jdbcUrl(), "cetus_billing", "cetus");
    }

    private Issuer issuer(String environment, String status, String prefix, byte[] technicalKeySealed)
            throws SQLException {
        UUID accountId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        UUID rangeId = UUID.randomUUID();
        String nit = String.valueOf(ThreadLocalRandom.current().nextInt(900_000_000, 999_999_999));
        LocalDate today = LocalDate.now(ZoneId.of("America/Bogota"));
        try (Connection db = connect()) {
            update(
                    db,
                    "insert into billing.accounts (id, organization_id, name) values (?, ?, 'Cuenta nativa')",
                    accountId,
                    UUID.randomUUID().toString());
            update(db, """
                    insert into billing.issuers (id, account_id, environment, nit, check_digit, legal_name,
                        person_type, tax_level_codes, address, email, operation_mode, status)
                    values (?, ?, ?, ?, ?, 'Emisor Nativo SAS', 'LEGAL_ENTITY', 'O-13', ?::jsonb,
                        'facturas@emisores.test', 'OWN_SOFTWARE', ?)""", issuerId, accountId, environment, nit, NitCheckDigit.compute(nit), json(ADDRESS), status);
            update(db, """
                    insert into billing.numbering_ranges (id, issuer_id, document_type, resolution_number,
                        resolution_date, prefix, range_from, range_to, next_number, valid_from, valid_to,
                        technical_key_sealed)
                    values (?, ?, 'INVOICE', '18760000001', ?, ?, 1, 5000000, 2, ?, ?, ?)""", rangeId, issuerId, today, prefix, today, today.plusYears(1), technicalKeySealed);
        }
        return new Issuer(accountId, issuerId, rangeId, environment, prefix);
    }

    private static void update(Connection db, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] signerBytes() {
        try {
            return Files.readAllBytes(SIGNER);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + SIGNER, e);
        }
    }

    private static KeyMaterial signer() {
        return Pkcs12Loader.load(signerBytes(), SIGNER_PASSWORD.toCharArray());
    }

    private static String fingerprint(KeyMaterial keys) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(keys.certificate().getEncoded()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
