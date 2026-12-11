package com.cantte.cetus.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.cache.RateLimiter;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

/** Without CETUS_VALKEY_URL the API starts, and each replica counts in its own memory. */
@QuarkusTest
class SharedRateLimiterWithoutValkeyTest {

    @Inject
    RateLimiter injected;

    @Test
    void theLimitsCountInMemory() {
        assertThat(injected).isInstanceOf(SharedRateLimiter.class);
        assertThat(((SharedRateLimiter) injected).shared()).isFalse();
    }
}
