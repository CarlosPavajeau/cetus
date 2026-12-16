package com.cantte.cetus.api.isolation;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.isolation.CrossAccountMatrix.Call;
import com.cantte.cetus.api.isolation.CrossAccountMatrix.Caller;
import com.cantte.cetus.api.isolation.CrossAccountMatrix.Entry;
import com.cantte.cetus.api.isolation.CrossAccountMatrix.Expect;
import com.cantte.cetus.api.support.TwoAccounts;
import com.cantte.cetus.api.support.TwoAccounts.Tenant;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Account A calls every operation of {@link CrossAccountMatrix} with B's IDs and neither reaches nor changes them. */
@QuarkusTest
class CrossAccountIsolationTest {

    @Test
    void anAccountNeverReachesAnotherAccountsResources() {
        TwoAccounts accounts = TwoAccounts.create();
        Tenant a = accounts.a();
        Tenant b = accounts.b();
        List<String> failures = new ArrayList<>();

        for (Entry entry : CrossAccountMatrix.all()) {
            Map<String, String> before = AccountFootprint.of(b.accountId());
            Response crossed = send(entry, a, entry.call().apply(a, b));
            failures.addAll(crossFailures(entry, crossed, b));
            Map<String, String> after = AccountFootprint.of(b.accountId());
            if (!after.equals(before)) {
                failures.add(entry.label() + ": wrote B's rows in " + changed(before, after));
            }

            if (!entry.filterOnly().isEmpty()) {
                continue;
            }
            Response own = send(entry, a, entry.call().apply(a, a));
            if (!reaches(entry.expect(), own)) {
                failures.add(entry.label() + ": the same call on A's own resources answered " + own.statusCode() + " "
                        + own.asString() + "; the entry does not reach the resource it names");
            }
        }

        assertThat(failures).isEmpty();
    }

    private static List<String> crossFailures(Entry entry, Response response, Tenant b) {
        List<String> failures = new ArrayList<>();
        Expect expect = entry.expect();
        String body = response.asString();
        if (response.statusCode() != expect.status()
                || (expect.code() != null && !expect.code().equals(code(response)))) {
            failures.add("%s: expected %d %s, got %d %s"
                    .formatted(
                            entry.label(),
                            expect.status(),
                            Objects.toString(expect.code(), ""),
                            response.statusCode(),
                            body));
            return failures;
        }
        expect.body().forEach((path, value) -> {
            Object actual = response.jsonPath().get(path);
            if (!value.equals(actual)) {
                failures.add("%s: expected %s = %s, got %s".formatted(entry.label(), path, value, actual));
            }
        });
        String shown = body.replaceAll("\"instance\"\\s*:\\s*\"[^\"]*\"", "");
        b.marks().stream()
                .filter(shown::contains)
                .forEach(mark -> failures.add(entry.label() + ": the response shows B's " + mark));
        return failures;
    }

    /** The call on the caller's own resources answers differently than the crossed one: it reached something. */
    private static boolean reaches(Expect crossed, Response own) {
        int status = own.statusCode();
        if (status >= 500 || status == 400 || status == 401 || status == 403) {
            return false;
        }
        if (crossed.status() >= 300) {
            return status != crossed.status() || !Objects.equals(code(own), crossed.code());
        }
        return status < 300
                && crossed.body().entrySet().stream()
                        .anyMatch(each -> !each.getValue().equals(own.jsonPath().get(each.getKey())));
    }

    /**
     * The call, sent again after the wait a {@code rate_limited} answer asks for: the matrix calls faster than an API
     * key's burst allows, and the limit is not what it checks.
     */
    private static Response send(Entry entry, Tenant caller, Call call) {
        Response response = sendOnce(entry, caller, call);
        for (int attempt = 0; attempt < 3 && "rate_limited".equals(code(response)); attempt++) {
            try {
                Thread.sleep(Long.parseLong(response.header("Retry-After")) * 1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            response = sendOnce(entry, caller, call);
        }
        return response;
    }

    private static Response sendOnce(Entry entry, Tenant caller, Call call) {
        RequestSpecification request = entry.caller() == Caller.API_KEY
                ? given().header("Authorization", "Bearer " + caller.apiKey()).contentType(ContentType.JSON)
                : caller.user().request().queryParam("environment", "TEST");
        request.header("Idempotency-Key", UUID.randomUUID().toString());
        call.query().forEach(request::queryParam);
        if (call.body() != null) {
            request.body(call.body());
        }
        return request.request(entry.method(), call.path());
    }

    private static String code(Response response) {
        if (!response.contentType().contains("json")) {
            return null;
        }
        JsonPath json = response.jsonPath();
        return json.get("$") instanceof Map<?, ?> ? json.getString("code") : null;
    }

    private static List<String> changed(Map<String, String> before, Map<String, String> after) {
        return after.keySet().stream()
                .filter(table -> !Objects.equals(before.get(table), after.get(table)))
                .toList();
    }
}
