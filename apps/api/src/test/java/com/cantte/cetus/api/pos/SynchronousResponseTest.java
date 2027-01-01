package com.cantte.cetus.api.pos;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.domain.dian.Hashing;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.ApiKeyEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@code ?wait} on the creation of POS documents: the answer carries the DIAN's verdict if it comes in time. */
@QuarkusTest
class SynchronousResponseTest {

    @Inject
    MeterRegistry meters;

    private final ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();
    private String key;

    @BeforeEach
    void open() {
        key = sandboxKey();
    }

    @AfterEach
    void close() {
        clients.close();
    }

    @ParameterizedTest
    @EnumSource(
            value = DocumentStatus.class,
            names = {"ACCEPTED", "REJECTED", "FAILED"})
    void aResultInTimeIsTheAnswer(DocumentStatus result) throws Exception {
        CompletableFuture<Response> answer = send("pos-tickets?wait=30", "venta-1", ticket("venta-1"));
        UUID id = created("venta-1");
        Thread.sleep(300);
        assertThat(answer).isNotDone();

        long finished = System.nanoTime();
        finish(id, result);

        answer.get()
                .then()
                .statusCode(200)
                .header("X-Request-Id", notNullValue())
                .body("id", equalTo(id.toString()))
                .body("status", equalTo(result.name()))
                .body("cude", equalTo(cude(id)))
                .body("qrUrl", endsWith("documentkey=" + cude(id)));
        // Far from the 30 s: the result itself ends the wait.
        assertThat(Duration.ofNanos(System.nanoTime() - finished)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void withoutAResultInTimeTheDocumentGoesOnInTheBackground() throws Exception {
        long start = System.nanoTime();
        send("pos-tickets?wait=1", "venta-1", ticket("venta-1"))
                .get()
                .then()
                .statusCode(202)
                .body("status", equalTo("RECEIVED"))
                .body("cude", nullValue());
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofSeconds(1));
    }

    @Test
    void withoutWaitTheAnswerDoesNotWait() throws Exception {
        long start = System.nanoTime();
        send("pos-tickets", "venta-1", ticket("venta-1")).get().then().statusCode(202);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void aRetryWaitsForTheResultOfTheFirstRequest() throws Exception {
        send("pos-tickets", "venta-1", ticket("venta-1")).get().then().statusCode(202);
        UUID id = created("venta-1");

        CompletableFuture<Response> retry = send("pos-tickets?wait=30", "venta-1", ticket("venta-1"));
        Thread.sleep(300);
        assertThat(retry).isNotDone();
        finish(id, DocumentStatus.ACCEPTED);
        retry.get()
                .then()
                .statusCode(200)
                .header("Idempotent-Replayed", "true")
                .body("id", equalTo(id.toString()))
                .body("status", equalTo("ACCEPTED"));

        // Once there is a result a retry has nothing to wait for; without wait, the stored answer comes back.
        send("pos-tickets?wait=30", "venta-1", ticket("venta-1"))
                .get()
                .then()
                .statusCode(200)
                .header("Idempotent-Replayed", "true")
                .body("status", equalTo("ACCEPTED"));
        send("pos-tickets", "venta-1", ticket("venta-1"))
                .get()
                .then()
                .statusCode(202)
                .body("status", equalTo("RECEIVED"));
    }

    @Test
    void anAdjustmentNoteWaitsToo() throws Exception {
        send("pos-tickets", "venta-1", ticket("venta-1")).get().then().statusCode(202);
        UUID ticket = created("venta-1");
        finish(ticket, DocumentStatus.ACCEPTED);

        CompletableFuture<Response> answer = send(
                "pos-adjustment-notes?wait=30",
                "nota-1",
                Map.of(
                        "posTicketId",
                        ticket.toString(),
                        "concept",
                        "CANCELLATION",
                        "description",
                        "Devolución",
                        "externalReference",
                        "nota-1"));
        UUID note = created("nota-1");
        finish(note, DocumentStatus.ACCEPTED);

        answer.get()
                .then()
                .statusCode(200)
                .body("id", equalTo(note.toString()))
                .body("status", equalTo("ACCEPTED"))
                .body("posTicket.id", equalTo(ticket.toString()));
    }

    @Test
    void aRefusedRequestDoesNotWait() throws Exception {
        long start = System.nanoTime();
        send("pos-tickets?wait=30", "venta-1", Map.of()).get().then().statusCode(400);
        send("pos-tickets", "venta-1", ticket("venta-1")).get().then().statusCode(202);
        send("pos-tickets?wait=30", "venta-1", ticket("otra"))
                .get()
                .then()
                .statusCode(422)
                .body("code", equalTo("idempotency_mismatch"));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "31", "-1", "1.5", "abc", "%20"})
    void theWaitIsFromOneToThirtySeconds(String wait) throws Exception {
        for (String path : List.of("pos-tickets", "pos-adjustment-notes")) {
            send(path + "?wait=" + wait, "venta-1", ticket("venta-1"))
                    .get()
                    .then()
                    .statusCode(400)
                    .body("errors.field", hasItem("wait"));
        }
    }

    @Test
    void manyCashiersWaitAtOnceWithoutHoldingTheApi() throws Exception {
        // More than the 10 connections of the pool: a wait that held one would stop the API.
        List<CompletableFuture<Response>> answers = IntStream.range(0, 5)
                .mapToObj(i -> sandboxKey())
                .flatMap(other -> IntStream.range(0, 3)
                        .mapToObj(i -> send(other, "pos-tickets?wait=3", "v-" + i, ticket("v-" + i))))
                .toList();
        CompletableFuture<Response> first = send("pos-tickets?wait=30", "venta-1", ticket("venta-1"));
        finish(created("venta-1"), DocumentStatus.ACCEPTED);

        first.get().then().statusCode(200);
        for (CompletableFuture<Response> answer : answers) {
            answer.get().then().statusCode(202);
        }
    }

    @Test
    void waitsAreMeasuredApartFromTheCreation() throws Exception {
        long creations = count("cetus.documents.creation.duration");
        long waits = count("cetus.documents.wait.duration");

        send("pos-tickets?wait=1", "venta-1", ticket("venta-1")).get().then().statusCode(202);
        assertThat(count("cetus.documents.creation.duration")).isEqualTo(creations);
        assertThat(count("cetus.documents.wait.duration")).isEqualTo(waits + 1);

        send("pos-tickets", "venta-2", ticket("venta-2")).get().then().statusCode(202);
        assertThat(count("cetus.documents.creation.duration")).isEqualTo(creations + 1);
        assertThat(count("cetus.documents.wait.duration")).isEqualTo(waits + 1);

        // An empty value is no wait.
        send("pos-tickets?wait=", "venta-3", ticket("venta-3")).get().then().statusCode(202);
        assertThat(count("cetus.documents.creation.duration")).isEqualTo(creations + 2);
        assertThat(count("cetus.documents.wait.duration")).isEqualTo(waits + 1);
    }

    private long count(String timer) {
        return meters.find(timer).timers().stream().mapToLong(Timer::count).sum();
    }

    private CompletableFuture<Response> send(String path, String idempotencyKey, Object body) {
        return send(key, path, idempotencyKey, body);
    }

    private CompletableFuture<Response> send(String apiKey, String path, String idempotencyKey, Object body) {
        return CompletableFuture.supplyAsync(
                () -> given().urlEncodingEnabled(false)
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(ContentType.JSON)
                        .body(body)
                        .post("/v1/" + path),
                clients);
    }

    /** The document of a request that has not answered yet. */
    private UUID created(String reference) throws InterruptedException {
        UUID accountId = accountId();
        for (int i = 0; i < 100; i++) {
            DocumentEntity doc = QuarkusTransaction.requiringNew()
                    .call(() -> DocumentEntity.<DocumentEntity>find(
                                    "accountId = ?1 and externalReference = ?2", accountId, reference)
                            .firstResult());
            if (doc != null) {
                return doc.id;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("No document for " + reference);
    }

    private UUID accountId() {
        return QuarkusTransaction.requiringNew()
                .call(() -> ApiKeyEntity.findActiveByHash(Hashing.sha256Hex(key.getBytes(StandardCharsets.UTF_8)))
                        .orElseThrow()
                        .accountId);
    }

    /** What the worker writes with the DIAN's verdict or when it gives up. */
    private static void finish(UUID id, DocumentStatus result) {
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update("status = ?1, cufe = ?2 where id = ?3", result, cude(id), id));
    }

    private static String cude(UUID id) {
        return Hashing.sha384Hex(id.toString());
    }

    private static Map<String, Object> ticket(String reference) {
        return Map.of(
                "externalReference",
                reference,
                "register",
                Map.of("plate", "CAJA-1", "location", "Centro", "cashier", "Ana", "saleCode", "V-1"),
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(Map.of("itemCode", "SKU-1", "description", "Café", "quantity", 1, "unitPrice", 1000)));
    }

    private static String sandboxKey() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Espera POS SAS");
        return user.request()
                .body(Map.of("name", "POS", "environment", "SANDBOX"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }
}
