package com.cantte.cetus.dianmock;

import com.cantte.cetus.dian.simulated.SimulatedDian;
import com.cantte.cetus.signing.Pkcs12Loader;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;

/** The DIAN mock in the test's JVM, on a free port, accepting every document as the bench's default scenario. */
public final class LocalDianMock {

    private LocalDianMock() {}

    public static HttpServer start() {
        Clock clock = Clock.systemUTC();
        MockDian dian = new MockDian(
                Scenario.parse("accept"),
                false,
                Duration.ofSeconds(90),
                1,
                new SimulatedDian(Pkcs12Loader.load(signer(), "cetus-test".toCharArray()), clock),
                clock);
        return DianMockServer.start(0, dian);
    }

    private static byte[] signer() {
        try (InputStream in = LocalDianMock.class.getResourceAsStream("/signer/test-signer.p12")) {
            if (in == null) {
                throw new IllegalStateException("The DIAN mock's jar has no signer/test-signer.p12");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the DIAN mock's signer", e);
        }
    }
}
