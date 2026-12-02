package dev.twin.ci;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Against a fake GitLab API on a local port: the right URL, token header and JSON body. */
class GitLabNoteTest {

    private HttpServer gitlab;
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> token = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private int status = 201;

    @BeforeEach
    void startFakeGitLab() throws IOException {
        gitlab = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gitlab.createContext("/api/v4/", exchange -> {
            path.set(
                    exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            token.set(exchange.getRequestHeaders().getFirst("PRIVATE-TOKEN"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"message\":\"401 Unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, status == 201 ? -1 : answer.length);
            if (status != 201) {
                exchange.getResponseBody().write(answer);
            }
            exchange.close();
        });
        gitlab.start();
    }

    @AfterEach
    void stop() {
        gitlab.stop(0);
    }

    private Map<String, String> ciVariables() {
        return Map.of(
                "CI_API_V4_URL", "http://127.0.0.1:" + gitlab.getAddress().getPort() + "/api/v4",
                "CI_PROJECT_ID", "42",
                "CI_MERGE_REQUEST_IID", "7",
                "GITLAB_TOKEN", "glpat-test");
    }

    @Test
    void postsTheSummaryAsAMergeRequestNote() throws Exception {
        GitLabNote.fromEnvironment(ciVariables()).post("## Twin: probable regression\n| a | b |");

        assertThat(path.get()).isEqualTo("POST /api/v4/projects/42/merge_requests/7/notes");
        assertThat(token.get()).isEqualTo("glpat-test");
        assertThat(new ObjectMapper().readTree(body.get()).path("body").asText())
                .isEqualTo("## Twin: probable regression\n| a | b |");
    }

    @Test
    void anErrorFromGitLabFailsWithoutPrintingTheToken() {
        status = 401;
        assertThatThrownBy(() -> GitLabNote.fromEnvironment(ciVariables()).post("x"))
                .hasMessageContaining("HTTP 401")
                .hasMessageNotContaining("glpat-test");
    }

    @Test
    void outsideAMergeRequestPipelineItSaysWhatIsMissing() {
        assertThatThrownBy(() -> GitLabNote.fromEnvironment(Map.of("CI_API_V4_URL", "x")))
                .hasMessageContaining("CI_PROJECT_ID is not set");
    }
}
