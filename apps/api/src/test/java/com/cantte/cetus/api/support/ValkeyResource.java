package com.cantte.cetus.api.support;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;

/** A Valkey container for the tests of the shared rate limits; the rest of the suite runs without one. */
public class ValkeyResource implements QuarkusTestResourceLifecycleManager {

    private GenericContainer<?> valkey;

    @Override
    public Map<String, String> start() {
        valkey = new GenericContainer<>("valkey/valkey:8.1-alpine")
                .withCommand("valkey-server", "--requirepass", "test-only-password")
                .withExposedPorts(6379);
        valkey.start();
        return Map.of(
                "quarkus.redis.hosts",
                "redis://default:test-only-password@%s:%d".formatted(valkey.getHost(), valkey.getMappedPort(6379)));
    }

    @Override
    public void stop() {
        if (valkey != null) {
            valkey.stop();
        }
    }
}
