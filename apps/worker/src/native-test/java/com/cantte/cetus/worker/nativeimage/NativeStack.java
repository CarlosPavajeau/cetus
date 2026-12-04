package com.cantte.cetus.worker.nativeimage;

import com.cantte.cetus.dianmock.LocalDianMock;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Postgres and LocalStack as in development (infra/postgres, infra/localstack), the DIAN mock, Resend and an
 * integrator's webhook endpoint, for the native binary, which runs with the prod profile: no Dev Services, no test fakes, real
 * KMS, S3 and SOAP calls. The worker never migrates, so the schema is created here, as the API does at startup.
 */
public class NativeStack implements QuarkusTestResourceLifecycleManager {

    private static final Path INFRA = Path.of("../../infra").toAbsolutePath().normalize();

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("cetus")
            .withFileSystemBind(
                    INFRA.resolve("postgres").toString(), "/docker-entrypoint-initdb.d", BindMode.READ_ONLY);

    static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
                    DockerImageName.parse("localstack/localstack:3"))
            .withServices("kms", "s3")
            .withFileSystemBind(
                    INFRA.resolve("localstack").toString(), "/etc/localstack/init/ready.d", BindMode.READ_ONLY)
            .waitingFor(Wait.forLogMessage(".*LocalStack ready: alias/cetus.*", 1)
                    .withStartupTimeout(Duration.ofMinutes(2)));

    static WebhookReceiver webhooks;
    static ResendReceiver resend;
    private static HttpServer dian;

    @Override
    public Map<String, String> start() {
        POSTGRES.start();
        LOCALSTACK.start();
        Flyway.configure()
                .dataSource(jdbcUrl(), "cetus_billing", "cetus")
                .schemas("billing")
                .load()
                .migrate();
        dian = LocalDianMock.start();
        webhooks = new WebhookReceiver();
        resend = new ResendReceiver();
        return Map.ofEntries(
                // Production listens on "::", which the test launcher cannot read back as a URL.
                Map.entry("%prod.quarkus.http.host", "0.0.0.0"),
                Map.entry("CETUS_DB_URL", jdbcUrl()),
                Map.entry("cetus.aws.endpoint-override", localStackUrl()),
                Map.entry("aws.accessKeyId", "test"),
                Map.entry("aws.secretAccessKey", "test"),
                Map.entry(
                        "CETUS_DIAN_TEST_URL",
                        "http://localhost:" + dian.getAddress().getPort() + "/WcfDianCustomerServices.svc"),
                Map.entry("cetus.webhooks.allow-private-targets", "true"),
                Map.entry("cetus.email.resend.base-url", resend.url()),
                Map.entry("cetus.email.resend.api-key", ResendReceiver.API_KEY),
                Map.entry("cetus.email.from", ResendReceiver.FROM),
                Map.entry("cetus.email.test-recipient", ResendReceiver.TEST_RECIPIENT),
                Map.entry("cetus.sandbox.certificate.seed-file", Fixtures.SIGNER.toString()),
                Map.entry("cetus.sandbox.certificate.seed-password", Fixtures.SIGNER_PASSWORD),
                // Object Lock would keep every object LocalStack stores for five years.
                Map.entry("CETUS_STORAGE_RETENTION_DAYS", "1"),
                Map.entry("CETUS_JOBS_POLL_INTERVAL", "1s"),
                Map.entry("quarkus.otel.sdk.disabled", "true"));
    }

    @Override
    public void stop() {
        if (webhooks != null) {
            webhooks.close();
        }
        if (resend != null) {
            resend.close();
        }
        if (dian != null) {
            dian.stop(0);
        }
        LOCALSTACK.stop();
        POSTGRES.stop();
    }

    static String jdbcUrl() {
        return POSTGRES.getJdbcUrl();
    }

    static String localStackUrl() {
        return LOCALSTACK.getEndpoint().toString();
    }
}
