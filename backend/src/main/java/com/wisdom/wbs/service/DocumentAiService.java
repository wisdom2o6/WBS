package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.DocumentAiRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/** Server-only Gemini adapter. No document writes and no logging of prompts/keys. */
@Service
public class DocumentAiService {
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();
    private final String apiKey;
    private final String model;
    private final Semaphore slots = new Semaphore(4);
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public DocumentAiService(ObjectMapper mapper,
            @Value("${wbs.ai.gemini.api-key:}") String apiKey,
            @Value("${wbs.ai.gemini.model:}") String model) {
        this.mapper = mapper;
        this.apiKey = apiKey.strip();
        this.model = model.strip();
    }

    public String generate(String username, DocumentAiRequest request) {
        String task = DocumentAiPrompt.validateAndBuild(request);
        try {
            // A JSON-encoded data payload separates the source from the task.
            String data = mapper.writeValueAsString(Map.of(
                    "task", task,
                    "writingInstruction", "write".equals(request.action()) && request.instruction() != null ? request.instruction() : "",
                    "sourceText", request.text() == null ? "" : request.text()));
            return callGemini(username, DocumentAiPrompt.SYSTEM, data, 4096, Duration.ofSeconds(60));
        } catch (IOException e) {
            throw new Failure(HttpStatus.BAD_GATEWAY, "Could not prepare the AI request.");
        }
    }

    /** Shared server-only Gemini call reusing API key, model, concurrency slot, rate limit and error handling. */
    public String callGemini(String username, String systemInstruction, String userData, int maxOutputTokens, Duration timeout) {
        if (apiKey.isEmpty() || !model.matches("[A-Za-z0-9._-]+")) {
            throw new Failure(HttpStatus.SERVICE_UNAVAILABLE, "AI is not configured on this server.");
        }
        if (!slots.tryAcquire()) {
            throw new Failure(HttpStatus.TOO_MANY_REQUESTS, "AI is busy. Try again shortly.");
        }
        try {
            limit(username);
            String payload = mapper.writeValueAsString(Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", systemInstruction))),
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userData)))),
                    "generationConfig", Map.of("maxOutputTokens", maxOutputTokens)));
            HttpRequest httpRequest = HttpRequest.newBuilder(
                            URI.create("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            System.err.println("Gemini HTTP status: " + response.statusCode());
            if (response.statusCode() == 429) {
                throw new Failure(HttpStatus.TOO_MANY_REQUESTS, "AI provider quota reached. Try again later.");
            }
            if (response.statusCode() == 401 || response.statusCode() == 403 || response.statusCode() == 404) {
                throw new Failure(HttpStatus.SERVICE_UNAVAILABLE, "The AI provider key or model needs administrator configuration.");
            }
            if (response.statusCode() / 100 != 2) {
                throw new Failure(HttpStatus.BAD_GATEWAY, "AI provider is temporarily unavailable.");
            }
            JsonNode candidate = mapper.readTree(response.body()).path("candidates").path(0);
            String finish = candidate.path("finishReason").asText();
            if ("MAX_TOKENS".equals(finish)) {
                throw new Failure(HttpStatus.UNPROCESSABLE_ENTITY, "The result was too long. Use a shorter passage.");
            }
            if (!"STOP".equals(finish)) {
                throw new Failure(HttpStatus.UNPROCESSABLE_ENTITY, "AI could not complete this request. Try a different passage.");
            }
            StringBuilder result = new StringBuilder();
            for (JsonNode part : candidate.path("content").path("parts")) {
                if (!part.path("thought").asBoolean(false) && part.path("text").isTextual()) {
                    result.append(part.path("text").asText());
                }
            }
            String output = result.toString().strip();
            if (output.isBlank() || output.length() > 30_000) {
                throw new Failure(HttpStatus.UNPROCESSABLE_ENTITY, "AI returned no usable text. Try again with a shorter passage.");
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure(HttpStatus.SERVICE_UNAVAILABLE, "AI request interrupted. Try again.");
        } catch (java.net.http.HttpTimeoutException e) {
            throw new Failure(HttpStatus.GATEWAY_TIMEOUT, "AI took too long. Try again.");
        } catch (IOException e) {
            throw new Failure(HttpStatus.BAD_GATEWAY, "Could not reach the AI provider.");
        } finally {
            slots.release();
        }
    }

    private synchronized void limit(String username) {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(entry -> now - entry.getValue().start() >= 60_000);
        Window current = windows.get(username);
        if (current != null && current.count() >= 8) {
            throw new Failure(HttpStatus.TOO_MANY_REQUESTS, "Too many AI requests. Wait up to one minute.");
        }
        windows.put(username, current == null ? new Window(now, 1) : new Window(current.start(), current.count() + 1));
    }

    private record Window(long start, int count) {}

    public static class Failure extends RuntimeException {
        private final HttpStatus status;
        public Failure(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }
        public HttpStatus status() { return status; }
    }
}
