package com.cantte.cetus.api.batches;

import static com.cantte.cetus.api.batches.ConsoleBatchResourceTest.item;
import static com.cantte.cetus.api.batches.ConsoleBatchResourceTest.line;
import static com.cantte.cetus.api.batches.ConsoleBatchResourceTest.newCustomer;
import static com.cantte.cetus.api.support.ConsoleFixtures.bootstrap;
import static com.cantte.cetus.api.support.ConsoleFixtures.createIssuer;
import static com.cantte.cetus.api.support.ConsoleFixtures.onboard;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class InvoiceBatchResourceTest {

    @Test
    void aBatchSentWithAnApiKeyIsReceivedForTheOnlyIssuerAndCanBeFollowed() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API SAS");
        String issuerId = onboard(user).issuerId();
        String apiKey = apiKey(user, "TEST");
        String key = UUID.randomUUID().toString();
        Map<String, Object> request = batch(
                null,
                item("API-1", newCustomer("900999999", null), List.of(line(1, 1000))),
                item("API-2", newCustomer("900999999", null), List.of(line(2, 500))));

        String id = send(apiKey, key, request)
                .then()
                .statusCode(202)
                .body("status", equalTo("RECEIVED"))
                .body("items", equalTo(2))
                .extract()
                .path("id");
        send(apiKey, key, request).then().statusCode(202).body("id", equalTo(id));

        DocumentBatchEntity stored =
                QuarkusTransaction.requiringNew().call(() -> DocumentBatchEntity.findById(UUID.fromString(id)));
        assertThat(stored.source).isEqualTo(DocumentBatchEntity.Source.API);
        assertThat(stored.issuerId.toString()).isEqualTo(issuerId);
        assertThat(stored.createdByEmail).isNull();

        JsonPath view = authorized(apiKey)
                .get("/v1/invoice-batches/" + id)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        assertThat(view.getString("id")).isEqualTo(id);
        assertThat(view.getString("issuerId")).isEqualTo(issuerId);
        assertThat(view.getString("status")).isEqualTo("RECEIVED");
        assertThat(view.getInt("items")).isEqualTo(2);
        assertThat(view.getLong("counts.notCreated")).isEqualTo(2);
        assertThat(view.getString("stopReason")).isNull();

        authorized(apiKey)
                .get("/v1/invoice-batches/" + id + "/documents")
                .then()
                .statusCode(200)
                .body("items.size()", equalTo(0))
                .body("nextCursor", equalTo(null));
    }

    @Test
    void aBatchWithErrorsAnswersAllOfThemByIndex() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Errores SAS");
        onboard(user);
        String apiKey = apiKey(user, "TEST");

        JsonPath problem = send(
                        apiKey,
                        UUID.randomUUID().toString(),
                        batch(
                                null,
                                item("E-1", newCustomer("900999999", "9"), List.of(line(1, 100))),
                                item("E-2", newCustomer("900999999", null), List.of(line(null, 100)))))
                .then()
                .statusCode(422)
                .body("code", equalTo("invalid_batch"))
                .extract()
                .jsonPath();

        assertThat(problem.getList("errors.index", Integer.class)).containsExactly(0, 1);
        assertThat(problem.getList("errors.reference", String.class)).containsExactly("E-1", "E-2");
    }

    @Test
    void aRefusedBatchLeavesNothingAndItsKeyCanBeSentAgainFixed() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Mixto SAS");
        onboard(user);
        String apiKey = apiKey(user, "TEST");
        UUID accountId = UUID.fromString(user.request().get("/console/account").path("id"));
        String key = UUID.randomUUID().toString();
        Map<String, Object> valid = item("M-1", newCustomer("900999999", null), List.of(line(1, 100)));

        send(apiKey, key, batch(null, valid, item("M-2", newCustomer("900999999", null), List.of(line(null, 100)))))
                .then()
                .statusCode(422)
                .body("errors.index", equalTo(List.of(1)));

        assertThat(QuarkusTransaction.requiringNew().call(() -> DocumentBatchEntity.count("accountId", accountId)))
                .isZero();
        assertThat(QuarkusTransaction.requiringNew().call(() -> DocumentEntity.count("accountId", accountId)))
                .isZero();

        send(apiKey, key, batch(null, valid, item("M-2", newCustomer("900999999", null), List.of(line(1, 100)))))
                .then()
                .statusCode(202)
                .body("items", equalTo(2));
    }

    @Test
    void withSeveralIssuersTheBatchNamesOne() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Emisores SAS");
        onboard(user);
        onboard(user, "900654321");
        String apiKey = apiKey(user, "TEST");

        send(
                        apiKey,
                        UUID.randomUUID().toString(),
                        batch(null, item("I-1", newCustomer("900999999", null), List.of(line(1, 100)))))
                .then()
                .statusCode(422)
                .body("code", equalTo("issuer_required"));
    }

    @Test
    void anIssuerOfAnotherEnvironmentIsNotFound() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Ambiente SAS");
        onboard(user);
        String liveIssuer = createIssuer(user, "900777666", "LIVE");
        String apiKey = apiKey(user, "TEST");

        send(
                        apiKey,
                        UUID.randomUUID().toString(),
                        batch(liveIssuer, item("X-1", newCustomer("900999999", null), List.of(line(1, 100)))))
                .then()
                .statusCode(422)
                .body("code", equalTo("issuer_not_found"));
    }

    @Test
    void aBatchIsOnlyVisibleWithAKeyOfItsEnvironment() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Visible SAS");
        onboard(user);
        String testKey = apiKey(user, "TEST");
        String sandboxKey = apiKey(user, "SANDBOX");
        String id = send(
                        testKey,
                        UUID.randomUUID().toString(),
                        batch(null, item("V-1", newCustomer("900999999", null), List.of(line(1, 100)))))
                .then()
                .statusCode(202)
                .extract()
                .path("id");

        authorized(sandboxKey).get("/v1/invoice-batches/" + id).then().statusCode(404);
        authorized(sandboxKey)
                .get("/v1/invoice-batches/" + id + "/documents")
                .then()
                .statusCode(404);
    }

    @Test
    void aBatchWithoutIdempotencyKeyIsRefused() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Lote API Llave SAS");
        onboard(user);
        String apiKey = apiKey(user, "TEST");

        authorized(apiKey)
                .body(batch(null, item("K-1", newCustomer("900999999", null), List.of(line(1, 100)))))
                .post("/v1/invoice-batches")
                .then()
                .statusCode(400);
    }

    static String apiKey(ConsoleUser user, String environment) {
        return user.request()
                .body(Map.of("name", "ERP " + environment, "environment", environment))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }

    static RequestSpecification authorized(String apiKey) {
        return given().header("Authorization", "Bearer " + apiKey).contentType(ContentType.JSON);
    }

    static Response send(String apiKey, String idempotencyKey, Map<String, Object> request) {
        return authorized(apiKey)
                .header("Idempotency-Key", idempotencyKey)
                .body(request)
                .post("/v1/invoice-batches");
    }

    @SafeVarargs
    static Map<String, Object> batch(String issuerId, Map<String, Object>... items) {
        Map<String, Object> request = new HashMap<>();
        if (issuerId != null) {
            request.put("issuerId", issuerId);
        }
        request.put("items", List.of(items));
        return request;
    }
}
