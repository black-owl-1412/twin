package dev.twin.explain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.twin.explain.LlmClient.LlmException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LlmClientTest {

    @Test
    void returnsTheReplyAndSendsAJsonModeRequest() throws Exception {
        try (var stub = new StubLlm().reply("{\"label\":\"intended_change\"}")) {
            String reply = stub.client(Duration.ofSeconds(5)).complete("system text", "user text");

            assertThat(reply).isEqualTo("{\"label\":\"intended_change\"}");
            assertThat(stub.requests.getFirst())
                    .contains("\"model\":\"test-model\"")
                    .contains("\"response_format\":{\"type\":\"json_object\"}")
                    .contains("\"max_tokens\":300")
                    .contains("\"temperature\":0")
                    .contains("system text", "user text");
        }
    }

    @Test
    void aServerErrorIsAFailedAttempt() {
        try (var stub = new StubLlm().error(500, "{\"error\":\"token repeat limit reached\"}")) {
            assertThatThrownBy(() -> stub.client(Duration.ofSeconds(5)).complete("s", "u"))
                    .isInstanceOf(LlmException.class)
                    .hasMessageContaining("HTTP 500")
                    .hasMessageContaining("token repeat limit");
        }
    }

    @Test
    void aSlowModelIsATimeoutNotAHang() {
        try (var stub = new StubLlm().slowReply(Duration.ofSeconds(3))) {
            assertThatThrownBy(() -> stub.client(Duration.ofMillis(300)).complete("s", "u"))
                    .isInstanceOf(LlmException.class)
                    .hasMessageContaining("no reply within");
        }
    }

    @Test
    void aReplyCutOffByTheCapIsAFailedAttempt() {
        try (var stub = new StubLlm().reply("{\"label\":\"intended_ch", "length")) {
            assertThatThrownBy(() -> stub.client(Duration.ofSeconds(5)).complete("s", "u"))
                    .isInstanceOf(LlmException.class)
                    .hasMessageContaining("cut off");
        }
    }

    @Test
    void anUnreachableServerSaysSo() {
        var client = new LlmClient(new LlmClient.Config(
                URI.create("http://127.0.0.1:9/v1"), "m", "k", Duration.ofSeconds(2), 300)); // port 9: nothing listens
        assertThatThrownBy(() -> client.complete("s", "u")).isInstanceOf(LlmException.class);
    }

    @Test
    void configurationComesFromTheEnvironmentWithOllamaDefaults() {
        var defaults = LlmClient.Config.fromEnvironment(Map.of());
        assertThat(defaults.baseUrl()).hasToString("http://localhost:11434/v1");
        assertThat(defaults.model()).isEqualTo("llama3.2:3b");

        var hosted = LlmClient.Config.fromEnvironment(Map.of(
                "LLM_BASE_URL", "https://api.example.com/v1", "LLM_MODEL", "big-model", "LLM_API_KEY", "secret"));
        assertThat(hosted.baseUrl()).hasToString("https://api.example.com/v1");
        assertThat(hosted.apiKey()).isEqualTo("secret");
    }
}
