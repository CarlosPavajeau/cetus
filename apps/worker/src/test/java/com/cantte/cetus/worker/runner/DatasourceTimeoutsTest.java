package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;

import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

/** Pooled connections stop waiting on a silent database instead of holding their slot forever. */
@QuarkusTest
class DatasourceTimeoutsTest {

    @Inject
    AgroalDataSource dataSource;

    @Test
    void pooledConnectionsGiveUpOnASilentSocketAfterSixtySeconds() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getNetworkTimeout()).isEqualTo(60_000);
        }
    }
}
