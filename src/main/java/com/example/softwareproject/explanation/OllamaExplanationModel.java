package com.example.softwareproject.explanation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * The model, served by a local Ollama (section 11.3).
 *
 * Supplies text and decides nothing. Every way of not getting text --
 * nothing listening, too slow, an error status, an envelope without a
 * response -- is the one exception the workflow treats as TIMEOUT, so the
 * fallback does not depend on which of them happened.
 *
 * The JDK's HttpClient rather than Spring's: this class needs a timeout and a
 * POST, and stays constructible without a context for its test.
 */
public class OllamaExplanationModel implements ExplanationModel {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI endpoint;
    private final String model;
    private final int seed;
    private final Duration readTimeout;
    private final HttpClient client;

    public OllamaExplanationModel(String baseUrl, String model, int seed,
                                  Duration connectTimeout, Duration readTimeout) {
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/api/generate");
        this.model = model;
        this.seed = seed;
        this.readTimeout = readTimeout;
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    }

    @Override
    public String name() {
        return model;
    }

    @Override
    public String generate(String prompt) throws ModelUnavailableException {
        // Temperature 0 and a fixed seed: the attempt metrics are a measured
        // result, and a reproducible model makes them reproducible too.
        String body = JSON.writeValueAsString(Map.of(
                "model", model, "prompt", prompt, "stream", false, "format", "json",
                "options", Map.of("temperature", 0, "seed", seed)));
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(readTimeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new ModelUnavailableException("Ollama answered " + response.statusCode(), null);
            }
            JsonNode envelope = JSON.readTree(response.body());
            if (!envelope.path("response").isString()) {
                throw new ModelUnavailableException("Ollama's answer has no response field", null);
            }
            return envelope.get("response").asString();
        } catch (IOException | RuntimeException e) {
            throw new ModelUnavailableException("Ollama at " + endpoint + " is unavailable: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelUnavailableException("interrupted waiting for Ollama", e);
        }
    }
}
