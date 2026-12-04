package com.cantte.cetus.worker.nativeimage;

import com.cantte.cetus.webhooks.WebhookSignature;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** An integrator's endpoint on loopback: it keeps every delivery and answers 204. */
final class WebhookReceiver implements AutoCloseable {

    record Delivery(String id, String timestamp, String signature, String body) {}

    private final BlockingQueue<Delivery> deliveries = new LinkedBlockingQueue<>();
    private final HttpServer server;

    WebhookReceiver() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the webhook receiver", e);
        }
        server.createContext("/hooks", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                var headers = exchange.getRequestHeaders();
                deliveries.add(new Delivery(
                        headers.getFirst(WebhookSignature.ID_HEADER),
                        headers.getFirst(WebhookSignature.TIMESTAMP_HEADER),
                        headers.getFirst(WebhookSignature.SIGNATURE_HEADER),
                        new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/hooks";
    }

    /** The next delivery whose body mentions {@code text}, skipping the others. */
    Delivery next(String text, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            long left = deadline - System.nanoTime();
            Delivery delivery = deliveries.poll(Math.max(left, 0), TimeUnit.NANOSECONDS);
            if (delivery == null) {
                throw new AssertionError("No webhook mentioning " + text + " within " + timeout);
            }
            if (delivery.body().contains(text)) {
                return delivery;
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
