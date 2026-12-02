package dev.twin.explain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

/**
 * One call to an OpenAI-compatible {@code /chat/completions} endpoint, in JSON mode. Ollama is the default; any
 * compatible provider works by changing three environment variables. No framework: it is one HTTP request.
 *
 * <p>The reply is capped ({@code max_tokens}) because small models in JSON mode can repeat themselves until the
 * timeout. A reply cut off by the cap, an HTTP error, a timeout or an unreachable server all become a
 * {@link LlmException}: for the caller they are one failed attempt.
 */
public final class LlmClient {

    /**
     * @param apiKey sent as a bearer token; Ollama ignores it, hosted providers need it
     */
    public record Config(URI baseUrl, String model, String apiKey, Duration timeout, int maxTokens) {

        /** {@code LLM_BASE_URL}, {@code LLM_MODEL}, {@code LLM_API_KEY}, {@code LLM_TIMEOUT_SECONDS}. */
        public static Config fromEnvironment(Map<String, String> env) {
            return new Config(
                    URI.create(env.getOrDefault("LLM_BASE_URL", "http://localhost:11434/v1")),
                    env.getOrDefault("LLM_MODEL", "llama3.2:3b"),
                    env.getOrDefault("LLM_API_KEY", "ollama"),
                    Duration.ofSeconds(Long.parseLong(env.getOrDefault("LLM_TIMEOUT_SECONDS", "300"))),
                    300);
        }
    }

    /** Any failed attempt. The message says what went wrong in words a CI log reader understands. */
    public static final class LlmException extends Exception {
        public LlmException(String message) {
            super(message);
        }
    }

    private final Config config;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    public LlmClient(Config config) {
        this.config = config;
        this.http =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    public Config config() {
        return config;
    }

    /** Sends one system and one user message and returns the model's reply text (expected to be JSON). */
    public String complete(String system, String user) throws LlmException, InterruptedException {
        ObjectNode body = json.createObjectNode()
                .put("model", config.model())
                .put("temperature", 0) // same input, same label: as repeatable as the model allows
                .put("max_tokens", config.maxTokens());
        body.putObject("response_format").put("type", "json_object");
        var messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", user);

        var request = HttpRequest.newBuilder(URI.create(config.baseUrl() + "/chat/completions"))
                .timeout(config.timeout())
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + config.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new LlmException("no reply within " + config.timeout().toSeconds() + " s");
        } catch (ConnectException e) {
            throw new LlmException("cannot reach the model at " + config.baseUrl() + " (is Ollama running?)");
        } catch (IOException e) {
            throw new LlmException("request failed: " + e.getMessage());
        }
        if (response.statusCode() != 200) {
            throw new LlmException("HTTP " + response.statusCode() + ": " + shorten(response.body()));
        }
        return content(response.body());
    }

    private String content(String responseBody) throws LlmException {
        JsonNode choice;
        try {
            choice = json.readTree(responseBody).path("choices").path(0);
        } catch (IOException e) {
            throw new LlmException("the server's answer is not JSON: " + shorten(responseBody));
        }
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw new LlmException("the reply hit the " + config.maxTokens() + "-token cap and was cut off");
        }
        JsonNode content = choice.path("message").path("content");
        if (!content.isTextual() || content.asText().isBlank()) {
            throw new LlmException("the reply has no content");
        }
        return content.asText();
    }

    private static String shorten(String text) {
        return text.length() <= 200 ? text : text.substring(0, 200) + "...";
    }
}
