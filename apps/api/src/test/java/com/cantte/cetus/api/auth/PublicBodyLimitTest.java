package com.cantte.cetus.api.auth;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PublicBodyLimitTest {

    private static final String ABOVE_LIMIT = "x".repeat(1_100_000);

    @Test
    void aPublicBodyAboveTheLimitIsRefusedBeforeItsKeyIsChecked() {
        given().contentType("application/json")
                .body(ABOVE_LIMIT)
                .post("/v1/invoices")
                .then()
                .statusCode(413)
                .contentType("application/problem+json")
                .body("status", equalTo(413))
                .body("code", equalTo("request_too_large"))
                .header("X-Request-Id", notNullValue());
    }

    @Test
    void aWebhookAboveTheLimitIsRefusedBeforeItsSignatureIsChecked() {
        given().contentType("application/json")
                .body(ABOVE_LIMIT)
                .post("/internal/webhooks/wompi")
                .then()
                .statusCode(413)
                .body("code", equalTo("request_too_large"));
    }

    @Test
    void batchesKeepTheirOwnLimit() {
        // Past this filter, the missing key stops it.
        given().contentType("application/json")
                .body("x".repeat(2_000_000))
                .post("/v1/invoice-batches")
                .then()
                .statusCode(401);
    }

    @Test
    void theConsoleKeepsTheServerLimit() {
        assertThat(PublicBodyLimit.isExempt("/console/support-attachments")).isTrue();
        assertThat(PublicBodyLimit.isExempt("/admin/plans")).isTrue();
        assertThat(PublicBodyLimit.isExempt("//v1/invoice-batches/")).isTrue();
        assertThat(PublicBodyLimit.isExempt("/v1/invoices")).isFalse();
        assertThat(PublicBodyLimit.isExempt("/internal/email-events")).isFalse();
        assertThat(PublicBodyLimit.isExempt("/v1/invoice-batches/x")).isFalse();
    }
}
