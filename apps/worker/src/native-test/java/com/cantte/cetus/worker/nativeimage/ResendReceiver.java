package com.cantte.cetus.worker.nativeimage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Resend's POST /emails on loopback: keeps every email the worker's Resend SDK sends and answers with an id. */
final class ResendReceiver implements AutoCloseable {

    static final String API_KEY = "re_native_test_only";
    static final String FROM = "Facturas Cetus <facturas@cetus.test>";
    static final String TEST_RECIPIENT = "buzon-pruebas@cetus.test";

    record Email(String authorization, JsonNode body) {}

    private static final ObjectMapper JSON = new ObjectMapper();

    private final BlockingQueue<Email> emails = new LinkedBlockingQueue<>();
    private final HttpServer server;

    ResendReceiver() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the Resend receiver", e);
        }
        server.createContext("/emails", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                emails.add(new Email(
                        exchange.getRequestHeaders().getFirst("Authorization"), JSON.readTree(in.readAllBytes())));
            }
            byte[] reply = JSON.writeValueAsString(new Sent("email-" + UUID.randomUUID()))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
    }

    private record Sent(String id) {}

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The next email whose subject mentions {@code text}, skipping the others. */
    Email next(String text, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            long left = deadline - System.nanoTime();
            Email email = emails.poll(Math.max(left, 0), TimeUnit.NANOSECONDS);
            if (email == null) {
                throw new AssertionError("No email mentioning " + text + " within " + timeout);
            }
            if (email.body().path("subject").asText().contains(text)) {
                return email;
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
