package com.cantte.cetus.api.auth;

import static com.cantte.cetus.api.support.ConsoleFixtures.bootstrap;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;

import com.cantte.cetus.api.support.ConsoleUser;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** With the edge secret set: the public domain needs it, and refused keys are counted per CF-Connecting-IP. */
@QuarkusTest
@TestProfile(EdgeGuardTest.WithSecret.class)
class EdgeGuardTest {

    private static final String SECRET = "edge-secret-for-tests-only-0123456789";
    /** The next value while rotating: both are admitted. */
    private static final String NEXT_SECRET = "next-edge-secret-for-tests-only-98765";

    private static final String PUBLIC = "cetus-api.cantte.com";

    public static class WithSecret implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "cetus.edge.secret", SECRET + ", " + NEXT_SECRET,
                    "cetus.rate-limit.unauthorized.burst", "3",
                    "cetus.rate-limit.unauthorized.per-minute", "0.6");
        }
    }

    @Test
    void thePublicDomainWithoutTheSecretIsForbidden() {
        forbidden(given().header("Host", PUBLIC).get("/status"));
        forbidden(given().header("Host", PUBLIC).get("/public/plans"));
        forbidden(given().header("Host", PUBLIC).get("/v1/invoices/" + UUID.randomUUID()));
        forbidden(given().header("Host", PUBLIC).post("/internal/email-events"));
        forbidden(given().header("Host", PUBLIC)
                .header(EdgeGuard.SECRET_HEADER, SECRET + "x")
                .get("/status"));
        forbidden(given().header("Host", PUBLIC)
                .header(EdgeGuard.SECRET_HEADER, SECRET.substring(1))
                .get("/status"));
    }

    @Test
    void theSecretLetsThePublicDomainThrough() {
        throughEdge("203.0.113.1").get("/status").then().statusCode(200);
        throughEdge("203.0.113.1").get("/public/plans").then().statusCode(200);
        throughEdge("203.0.113.1").post("/internal/email-events").then().statusCode(not(403));
        // Private paths stay hidden from the public domain, secret or not.
        throughEdge("203.0.113.1").get("/q/health/ready").then().statusCode(404);
    }

    @Test
    void privateHostsNeedNoSecret() {
        given().header("Host", "api.railway.internal:8080")
                .get("/status")
                .then()
                .statusCode(200);
        given().header("Host", "healthcheck.railway.app")
                .get("/q/health/ready")
                .then()
                .statusCode(200);
    }

    @Test
    void anAddressWithTooManyRefusedKeysIsLimitedBeforeItsKeyIsLookedUp() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Edge Limited SAS");
        String valid = testKey(user);
        String address = "198.51.100.7";

        call(address, "cetus_test_" + "a".repeat(40)).statusCode(401);
        call(address, "cetus_test_" + "b".repeat(40)).statusCode(401);
        call(address, null).statusCode(401).body("code", equalTo("unauthorized"));
        call(address, "cetus_test_" + "c".repeat(40))
                .statusCode(429)
                .header("Retry-After", Integer::parseInt, both(greaterThan(90)).and(lessThanOrEqualTo(100)))
                .contentType("application/problem+json")
                .body("code", equalTo("rate_limited"));
        // Blocked: a key this replica does not know yet waits, with no lookup.
        call(address, valid).statusCode(429).body("code", equalTo("rate_limited"));

        // Another address is not affected, nor is a valid key's own limit taken from an address.
        call("198.51.100.8", "cetus_test_" + "a".repeat(40)).statusCode(401);
        call("198.51.100.8", valid).statusCode(404);
        call("198.51.100.9", valid).statusCode(404);

        // Once known as valid it costs no query, so the blocked address gets it through: another client behind the
        // same address (a NAT) is not locked out by the one sending bad keys.
        call(address, valid).statusCode(404);
        call(address, "cetus_test_" + "f".repeat(40)).statusCode(429);
    }

    @Test
    void theNextSecretIsAdmittedTooWhileRotating() {
        given().header("Host", PUBLIC)
                .header(EdgeGuard.SECRET_HEADER, NEXT_SECRET)
                .get("/status")
                .then()
                .statusCode(200);
    }

    @Test
    void refusalsAreCountedByReason() {
        SimpleMeterRegistry counted = new SimpleMeterRegistry();
        EdgeGuard guard = new EdgeGuard(Optional.of(List.of(SECRET)), null, counted);
        guard.refused("missing");
        guard.refused("missing");
        guard.refused("mismatch");
        assertThat(counted.counter("cetus.edge.rejections", "outcome", "missing")
                        .count())
                .isEqualTo(2);
        assertThat(counted.counter("cetus.edge.rejections", "outcome", "mismatch")
                        .count())
                .isEqualTo(1);
    }

    @Test
    void addressesOfOneIpv6NetworkShareTheirLimit() {
        call("2001:db8:1:2::a", "cetus_test_" + "d".repeat(40)).statusCode(401);
        call("2001:db8:1:2::b", "cetus_test_" + "d".repeat(40)).statusCode(401);
        call("2001:db8:1:2:ffff::1", "cetus_test_" + "d".repeat(40)).statusCode(401);
        call("2001:db8:1:2::c", "cetus_test_" + "d".repeat(40)).statusCode(429);
        call("2001:db8:1:3::a", "cetus_test_" + "d".repeat(40)).statusCode(401);
        assertThat(UnauthorizedLimiter.bucketOf("203.0.113.5")).isEqualTo("203.0.113.5");
        assertThat(UnauthorizedLimiter.bucketOf("2001:db8:0:0:0:0:0:1")).isEqualTo("2001:db8:0:0::/64");
    }

    @Test
    void aClientAddressSentToAPrivateHostIsIgnored() {
        // Not through Cloudflare, so CF-Connecting-IP is anyone's: the connection's address counts instead.
        for (int i = 0; i < 3; i++) {
            given().header("Host", "api.railway.internal")
                    .header(EdgeGuard.CLIENT_IP_HEADER, "192.0.2." + i)
                    .header("Authorization", "Bearer cetus_test_" + "e".repeat(40))
                    .get("/v1/invoices/" + UUID.randomUUID())
                    .then()
                    .statusCode(401);
        }
        given().header("Host", "api.railway.internal")
                .header(EdgeGuard.CLIENT_IP_HEADER, "192.0.2.99")
                .header("Authorization", "Bearer cetus_test_" + "e".repeat(40))
                .get("/v1/invoices/" + UUID.randomUUID())
                .then()
                .statusCode(429);
    }

    @Test
    void aShortSecretStopsTheStart() {
        assertThatThrownBy(() -> new EdgeGuard(
                        Optional.of(List.of(SECRET, "a".repeat(EdgeGuard.MIN_SECRET_LENGTH - 1))), null, null))
                .isInstanceOf(IllegalStateException.class);
    }

    private static void forbidden(io.restassured.response.Response response) {
        response.then()
                .statusCode(403)
                .contentType("application/problem+json")
                .body("status", equalTo(403))
                .body("code", equalTo("forbidden"));
    }

    private static RequestSpecification throughEdge(String address) {
        return given().header("Host", PUBLIC)
                .header(EdgeGuard.SECRET_HEADER, SECRET)
                .header(EdgeGuard.CLIENT_IP_HEADER, address);
    }

    private static ValidatableResponse call(String address, String apiKey) {
        RequestSpecification request = throughEdge(address);
        if (apiKey != null) {
            request = request.header("Authorization", "Bearer " + apiKey);
        }
        return request.get("/v1/invoices/" + UUID.randomUUID()).then();
    }

    private static String testKey(ConsoleUser user) {
        return user.request()
                .body(Map.of("name", "ERP " + UUID.randomUUID(), "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }
}
