package com.cantte.cetus.api.isolation;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.quarkus.test.junit.QuarkusTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Every operation of /v1 and /console that takes an ID, in its path, its query or its body, is in
 * {@link CrossAccountMatrix} or exempt with a reason.
 */
@QuarkusTest
class MatrixCoverageTest {

    private static final Pattern TENANT_PATHS = Pattern.compile("^/(v1|console)/.*");
    private static final Pattern ID_NAME = Pattern.compile("id|.*Ids?");
    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

    @Test
    void everyOperationWithAnIdIsInTheMatrix() {
        Map<String, Object> spec = given().queryParam("format", "json")
                .get("/q/openapi")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getMap("$");
        Set<String> withIds = operationsWithIds(spec);
        Set<String> covered = new TreeSet<>(CrossAccountMatrix.EXEMPT.keySet());
        CrossAccountMatrix.all().forEach(entry -> covered.add(entry.operation()));

        Set<String> missing = new TreeSet<>(withIds);
        missing.removeAll(covered);
        Set<String> stale = new TreeSet<>(covered);
        stale.removeAll(withIds);
        assertThat(missing)
                .as("operations with an ID missing from CrossAccountMatrix: add an entry, or an EXEMPT reason")
                .isEmpty();
        assertThat(stale)
                .as("entries of CrossAccountMatrix for operations the API no longer has, or that take no ID")
                .isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static Set<String> operationsWithIds(Map<String, Object> spec) {
        Set<String> operations = new TreeSet<>();
        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        paths.forEach((path, item) -> {
            if (!TENANT_PATHS.matcher(path).matches()) {
                return;
            }
            Map<String, Object> pathItem = (Map<String, Object>) item;
            pathItem.forEach((method, value) -> {
                if (!METHODS.contains(method)) {
                    return;
                }
                Map<String, Object> operation = (Map<String, Object>) value;
                List<Object> parameters = new ArrayList<>();
                parameters.addAll((List<Object>) pathItem.getOrDefault("parameters", List.of()));
                parameters.addAll((List<Object>) operation.getOrDefault("parameters", List.of()));
                if (takesAnId(spec, parameters, operation)) {
                    operations.add(method.toUpperCase() + " " + path);
                }
            });
        });
        return operations;
    }

    @SuppressWarnings("unchecked")
    private static boolean takesAnId(Map<String, Object> spec, List<Object> parameters, Map<String, Object> operation) {
        for (Object each : parameters) {
            Map<String, Object> parameter = resolve(spec, (Map<String, Object>) each);
            String in = (String) parameter.get("in");
            String name = (String) parameter.get("name");
            if (in.equals("path")
                    || (in.equals("query") && ID_NAME.matcher(name).matches())) {
                return true;
            }
        }
        Map<String, Object> body = (Map<String, Object>) operation.get("requestBody");
        if (body == null) {
            return false;
        }
        Map<String, Object> content = (Map<String, Object>) resolve(spec, body).get("content");
        for (Object media : content.values()) {
            Map<String, Object> schema = (Map<String, Object>) ((Map<String, Object>) media).get("schema");
            if (schema != null && hasIdField(spec, schema, new HashSet<>())) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static boolean hasIdField(Map<String, Object> spec, Map<String, Object> raw, Set<String> seen) {
        Object ref = raw.get("$ref");
        if (ref != null && !seen.add((String) ref)) {
            return false;
        }
        Map<String, Object> schema = resolve(spec, raw);
        Map<String, Object> properties = (Map<String, Object>) schema.getOrDefault("properties", Map.of());
        for (Map.Entry<String, Object> property : properties.entrySet()) {
            if (ID_NAME.matcher(property.getKey()).matches()
                    || hasIdField(spec, (Map<String, Object>) property.getValue(), seen)) {
                return true;
            }
        }
        List<Object> nested = new ArrayList<>();
        if (schema.get("items") != null) {
            nested.add(schema.get("items"));
        }
        for (String composition : List.of("allOf", "anyOf", "oneOf")) {
            nested.addAll((List<Object>) schema.getOrDefault(composition, List.of()));
        }
        return nested.stream().anyMatch(each -> hasIdField(spec, (Map<String, Object>) each, seen));
    }

    /** The object a {@code $ref} such as {@code #/components/schemas/Name} points at, or the object itself. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> resolve(Map<String, Object> spec, Map<String, Object> object) {
        Object ref = object.get("$ref");
        if (ref == null) {
            return object;
        }
        Object target = spec;
        for (String part : ((String) ref).substring(2).split("/")) {
            target = ((Map<String, Object>) target).get(part);
        }
        return resolve(spec, (Map<String, Object>) target);
    }
}
