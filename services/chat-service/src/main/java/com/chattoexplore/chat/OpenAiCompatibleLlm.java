package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.Llm;
import com.chattoexplore.chat.AgentApi.LlmUnavailable;
import com.chattoexplore.chat.AgentApi.Message;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * POST {LLM_BASE_URL}/chat/completions with java.net.http (ADR 0005, no vendor SDK). Base URL and key are read from
 * secret-registry-service on every call, so a new URL (e.g. after the server moves) applies without restart.
 */
public final class OpenAiCompatibleLlm implements Llm {

    public static final String BASE_URL_KEY = "LLM_BASE_URL";
    public static final String API_KEY_KEY = "LLM_API_KEY";

    private static final Logger LOG = Logger.getLogger(OpenAiCompatibleLlm.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_ERROR_CHARS = 200;

    private final RegistryClient registry;
    private final String model;
    private final double temperature;
    private final int maxTokens;
    private final String reasoningEffort;
    private final Duration timeout;
    private final HttpClient http;

    public OpenAiCompatibleLlm(RegistryClient registry, String model, double temperature, int maxTokens, String reasoningEffort,
                               Duration timeout) {
        this.registry = registry;
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.reasoningEffort = reasoningEffort;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public String complete(List<Message> messages) throws LlmUnavailable {
        String baseUrl;
        String apiKey;
        try {
            baseUrl = registry.require(BASE_URL_KEY);
            apiKey = registry.require(API_KEY_KEY);
        } catch (RegistryClient.Unavailable e) {
            LOG.severe(e.getMessage());
            throw new LlmUnavailable(e.getMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", messages.stream().map(m -> Map.of("role", m.role(), "content", m.content())).toList());
        body.put("temperature", temperature);
        body.put("max_tokens", maxTokens);
        // thinking models (e.g. qwen3.5 on Ollama) otherwise spend max_tokens on reasoning and return empty content
        body.put("reasoning_effort", reasoningEffort);
        body.put("stop", List.of("\nObservation:"));
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)))
                    .build();
        } catch (IOException | IllegalArgumentException e) {
            throw new LlmUnavailable("cannot build the LLM request for " + BASE_URL_KEY + ": " + e.getClass().getSimpleName());
        }
        if (LOG.isLoggable(Level.FINE)) {
            LOG.fine("LLM request with " + messages.size() + " messages");
        }
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new LlmUnavailable("LLM timed out after " + timeout.toSeconds() + " s");
        } catch (IOException e) {
            throw new LlmUnavailable("LLM unreachable: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmUnavailable("interrupted");
        }
        if (response.statusCode() != 200) {
            throw new LlmUnavailable("LLM returned HTTP " + response.statusCode() + serverError(response.body()));
        }
        try {
            JsonNode choice = JSON.readTree(response.body()).path("choices").path(0);
            JsonNode content = choice.path("message").path("content");
            if (!content.isTextual()) {
                throw new LlmUnavailable("LLM reply has no choices[0].message.content");
            }
            if (content.asText().isBlank()) {
                throw new LlmUnavailable("LLM reply has empty content (finish_reason=" + choice.path("finish_reason").asText() + ")");
            }
            return content.asText();
        } catch (IOException e) {
            throw new LlmUnavailable("LLM reply is not JSON");
        }
    }

    /** The server's own error text (OpenAI shape {"error":{"message":…}}), e.g. "model … not found"; never the request. */
    private static String serverError(String body) {
        try {
            JsonNode error = JSON.readTree(body).path("error");
            String text = error.isTextual() ? error.asText() : error.path("message").asText();
            if (text.isBlank()) {
                return "";
            }
            return ": " + (text.length() > MAX_ERROR_CHARS ? text.substring(0, MAX_ERROR_CHARS) + "…" : text);
        } catch (IOException e) {
            return "";
        }
    }
}
