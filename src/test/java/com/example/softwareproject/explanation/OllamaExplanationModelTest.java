package com.example.softwareproject.explanation;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Ollama client against a stand-in server: the JDK's own HttpServer, so
 * no dependency and no Ollama installation is needed to run it.
 */
class OllamaExplanationModelTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("The generated text is unwrapped from Ollama's envelope, and the request asks for JSON")
    void generates() throws Exception {
        AtomicReference<String> request = new AtomicReference<>();
        start(200, "{\"model\":\"qwen2.5:7b\",\"response\":\"{\\\"explanations\\\":[]}\",\"done\":true}",
                0, request);

        String text = model(Duration.ofSeconds(5)).generate("the prompt");

        assertEquals("{\"explanations\":[]}", text);
        assertTrue(request.get().contains("\"model\":\"qwen2.5:7b\""), request.get());
        assertTrue(request.get().contains("\"stream\":false"), request.get());
        assertTrue(request.get().contains("\"format\":\"json\""), request.get());
        assertTrue(request.get().contains("the prompt"), request.get());
        // Fixed sampling, so a measured validation rate can be reproduced.
        assertTrue(request.get().contains("\"temperature\":0"), request.get());
        assertTrue(request.get().contains("\"seed\":42"), request.get());
    }

    @Test
    @DisplayName("Nothing listening is unavailable")
    void unreachable() {
        OllamaExplanationModel model = new OllamaExplanationModel(
                "http://localhost:1", "qwen2.5:7b", 42, Duration.ofSeconds(1), Duration.ofSeconds(1));
        assertThrows(ModelUnavailableException.class, () -> model.generate("p"));
    }

    @Test
    @DisplayName("An answer slower than the read timeout is unavailable")
    void slow() throws Exception {
        start(200, "{\"response\":\"late\"}", 1_000, new AtomicReference<>());
        assertThrows(ModelUnavailableException.class, () -> model(Duration.ofMillis(200)).generate("p"));
    }

    @Test
    @DisplayName("An error status is unavailable")
    void serverError() throws Exception {
        start(500, "{\"error\":\"model not found\"}", 0, new AtomicReference<>());
        assertThrows(ModelUnavailableException.class, () -> model(Duration.ofSeconds(5)).generate("p"));
    }

    private OllamaExplanationModel model(Duration readTimeout) {
        return new OllamaExplanationModel("http://localhost:" + server.getAddress().getPort(),
                "qwen2.5:7b", 42, Duration.ofSeconds(1), readTimeout);
    }

    private void start(int status, String body, long delayMs, AtomicReference<String> request) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/generate", exchange -> {
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            } catch (IOException closedByClient) {
                // The client gave up first, which is the point of the slow case.
            }
        });
        server.start();
    }
}
