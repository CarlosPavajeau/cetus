package com.cantte.cetus.api.auth;

import static com.cantte.cetus.api.support.ConsoleFixtures.bootstrap;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import com.cantte.cetus.api.support.ConsoleUser;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.build.Jwt;
import io.smallrye.jwt.build.JwtClaimsBuilder;
import jakarta.json.Json;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The console's "org" claim is trusted only from a token the console signed for the API, still valid. */
@QuarkusTest
class ConsoleTokenTest {

    @Test
    void aTokenTheConsoleDidNotSignForTheApiIsRefused() throws NoSuchAlgorithmException {
        ConsoleUser victim = ConsoleUser.newOrganization();
        String accountId = bootstrap(victim, "Victima SAS");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        PrivateKey keyForeign = generator.generateKeyPair().getPrivate();

        List<String> forged = List.of(
                claims(victim, "https://console.test", "cetus-api").sign(keyForeign),
                claims(victim, "https://attacker.test", "cetus-api").sign(),
                claims(victim, "https://console.test", null).sign(),
                claims(victim, "https://console.test", "otra-api").sign(),
                claims(victim, "https://console.test", "cetus-api")
                        .issuedAt(Instant.now().minusSeconds(7200))
                        .expiresAt(Instant.now().minusSeconds(3600))
                        .sign(),
                unsigned(victim));

        for (String token : forged) {
            given().auth()
                    .oauth2(token)
                    .get("/console/account")
                    .then()
                    .statusCode(401)
                    .body(not(containsString(accountId)));
        }
        victim.request().get("/console/account").then().statusCode(200).body("id", equalTo(accountId));
    }

    @Test
    void aValidTokenOfAnOrganizationWithoutAnAccountGetsNoData() {
        ConsoleUser stranger = ConsoleUser.newOrganization();

        stranger.request().get("/console/issuers").then().statusCode(422).body("code", equalTo("account_not_found"));
    }

    private static JwtClaimsBuilder claims(ConsoleUser user, String issuer, String audience) {
        JwtClaimsBuilder claims = Jwt.issuer(issuer)
                .subject(user.userId())
                .claim("email", user.email())
                .claim("org", user.organizationId())
                .claim("orgRoles", List.of("owner"));
        return audience == null ? claims : claims.audience(audience);
    }

    /** A token with {@code alg: none}: the console's claims and no signature. */
    private static String unsigned(ConsoleUser user) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        long now = Instant.now().getEpochSecond();
        String header = Json.createObjectBuilder()
                .add("alg", "none")
                .add("typ", "JWT")
                .build()
                .toString();
        String payload = Json.createObjectBuilder()
                .add("iss", "https://console.test")
                .add("aud", "cetus-api")
                .add("sub", user.userId())
                .add("email", user.email())
                .add("org", user.organizationId())
                .add("orgRoles", Json.createArrayBuilder().add("owner"))
                .add("iat", now)
                .add("exp", now + 300)
                .add("jti", UUID.randomUUID().toString())
                .build()
                .toString();
        return encoder.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".";
    }
}
