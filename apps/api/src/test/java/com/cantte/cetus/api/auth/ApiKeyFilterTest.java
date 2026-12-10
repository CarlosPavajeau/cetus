package com.cantte.cetus.api.auth;

import static com.cantte.cetus.api.support.ConsoleFixtures.bootstrap;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;

import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.persistence.entity.AccountEntity;
import com.cantte.cetus.persistence.entity.ApiKeyEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ApiKeyFilterTest {

    @Inject
    AccessCache access;

    @Test
    void unknownKeysAreUnauthorized() {
        given().header("Authorization", "Bearer cetus_test_unknown")
                .get("/v1/invoices/" + UUID.randomUUID())
                .then()
                .statusCode(401)
                .contentType("application/problem+json")
                .body("type", equalTo("https://cetus-docs.cantte.com/errores#unauthorized"))
                .body("title", equalTo("Unauthorized"))
                .body("status", equalTo(401))
                .body("instance", startsWith("/v1/invoices/"))
                .body("code", equalTo("unauthorized"));
    }

    @Test
    void withoutTheEdgeSecretRefusedKeysAreNotLimitedByAddress() {
        // Behind Railway's proxy every caller shares one address, so limiting it would block everyone.
        for (int i = 0; i < 30; i++) {
            given().header("Authorization", "Bearer cetus_test_unknown" + i)
                    .header(EdgeGuard.CLIENT_IP_HEADER, "203.0.113.50")
                    .get("/v1/invoices/" + UUID.randomUUID())
                    .then()
                    .statusCode(401);
        }
    }

    @Test
    void revokedKeysAreUnauthorized() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Revoked SAS");
        var created = user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        String secret = created.getString("secret");
        call(secret).statusCode(404);

        user.request()
                .delete("/console/api-keys/" + created.getString("key.id"))
                .then()
                .statusCode(204);

        call(secret).statusCode(401).body("code", equalTo("unauthorized"));
        // Remembered as a miss now, and still refused.
        call(secret).statusCode(401).body("code", equalTo("unauthorized"));
        // A key created right after is not held back by the misses.
        call(testKey(user)).statusCode(404);
    }

    @Test
    void usingAKeyRecordsWhenItWasLastUsed() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Used SAS");
        var created = user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        UUID keyId = UUID.fromString(created.getString("key.id"));

        call(created.getString("secret")).statusCode(404);

        assertThat(QuarkusTransaction.requiringNew().call(() -> ApiKeyEntity.<ApiKeyEntity>findById(keyId).lastUsedAt))
                .isNotNull();
    }

    @Test
    void suspendedAccountsCannotUseTheirKeys() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Suspended SAS");
        String apiKey = testKey(user);
        call(apiKey).statusCode(404);

        setStatus(user, AccountEntity.Status.SUSPENDED);
        call(apiKey).statusCode(403).body("code", equalTo("account_suspended"));

        setStatus(user, AccountEntity.Status.ACTIVE);
        call(apiKey).statusCode(404);
    }

    @Test
    void aKeyOutOfFormatIsRefusedWithoutLookingItUp() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Format SAS");
        UUID keyId = testKeyId(user);
        // Control: a stored hash authenticates the well-formed key it belongs to.
        String wellFormed = "cetus_test_" + "a".repeat(40);
        storeHash(keyId, wellFormed);
        call(wellFormed).statusCode(404);

        for (String malformed : new String[] {
            "cetus_test_short",
            "cetus_test_" + "a".repeat(39) + "-",
            "cetus_test_" + "a".repeat(41),
            "cetus_prod_" + "a".repeat(40),
            "cetus_TEST_" + "a".repeat(40)
        }) {
            storeHash(keyId, malformed);
            call(malformed).statusCode(401).body("detail", equalTo("Invalid or revoked API key"));
        }
    }

    @Test
    void anUnknownKeyIsAnsweredFromTheCacheWhenSentAgain() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Misses SAS");
        UUID keyId = testKeyId(user);
        String probed =
                "cetus_live_" + UUID.randomUUID().toString().replace("-", "").substring(0, 32) + "a".repeat(8);
        call(probed).statusCode(401);

        // Were it looked up again, it would now be found.
        storeHash(keyId, probed);

        call(probed).statusCode(401).body("code", equalTo("unauthorized"));
    }

    @Test
    void anAccountThatNoLongerExistsHasNoAccess() {
        assertThat(access.account(UUID.randomUUID())).isEmpty();
    }

    /** The API key filter guards /v1 by path: no spelling of an existing route reaches it without a key. */
    @Test
    void noSpellingOfTheApiPathSkipsTheKey() {
        String id = UUID.randomUUID().toString();
        for (String path : new String[] {
            "//v1/invoices", "/v1//invoices", "/v1/./invoices", "/x/../v1/invoices", "/%761/invoices", "/v1/invoices/"
        }) {
            int get = given().urlEncodingEnabled(false)
                    .get(path.replaceFirst("/?$", "/" + id))
                    .then()
                    .extract()
                    .statusCode();
            int post = given().urlEncodingEnabled(false)
                    .contentType("application/json")
                    .body("{}")
                    .post(path)
                    .then()
                    .extract()
                    .statusCode();
            assertThat(get).as("GET " + path).isIn(401, 404);
            assertThat(post).as("POST " + path).isIn(401, 404);
        }
    }

    private static ValidatableResponse call(String apiKey) {
        return given().header("Authorization", "Bearer " + apiKey)
                .get("/v1/invoices/" + UUID.randomUUID())
                .then();
    }

    private static String testKey(ConsoleUser user) {
        return user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }

    private static UUID testKeyId(ConsoleUser user) {
        return UUID.fromString(user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("key.id"));
    }

    private static void storeHash(UUID keyId, String secret) {
        QuarkusTransaction.requiringNew()
                .run(() -> ApiKeyEntity.update("keyHash = ?1 where id = ?2", ApiKeys.hash(secret), keyId));
    }

    private void setStatus(ConsoleUser user, AccountEntity.Status status) {
        QuarkusTransaction.requiringNew().run(() -> {
            AccountEntity account =
                    AccountEntity.findByOrganization(user.organizationId()).orElseThrow();
            account.status = status;
            access.changed(account);
        });
    }
}
