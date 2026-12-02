package dev.twin.serve;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.twin.diff.DiffGroup.Sample;
import dev.twin.diff.Difference.Kind;
import dev.twin.run.Approvals;
import dev.twin.run.Report;
import dev.twin.run.ReportGroup;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path dir;

    private HttpServer server;
    private final HttpClient http = HttpClient.newHttpClient();
    private Path approvals;

    @BeforeEach
    void start() throws Exception {
        var group = new ReportGroup(
                "abc123def456",
                "abc123def456",
                "A[*]/TxSts",
                Kind.CHANGED,
                "ACCP → RJCT",
                2,
                2,
                List.of(new Sample("0001.xml", "A[1]/TxSts", "ACCP", "RJCT", Map.of("amount", "10.00"))),
                "probable_regression",
                "Not in the ticket.",
                0.7,
                1,
                3.2);
        new Report(
                        "run-20261202-100000",
                        "base",
                        "cand",
                        "llama3.2:3b",
                        10,
                        2,
                        "probable_regression",
                        30,
                        3.2,
                        List.of(group))
                .write(dir.resolve("runs/mr-7/report.json"));
        Files.writeString(dir.resolve("runs/mr-7/manifest.json"), "{\"files\": []}"); // not a run
        Files.createDirectories(dir.resolve("dashboard"));
        Files.writeString(dir.resolve("dashboard/index.html"), "<html>dashboard</html>");
        Files.writeString(dir.resolve("secret.txt"), "outside");
        approvals = dir.resolve("twin-approvals.json");
        server = new RunServer(dir.resolve("runs"), approvals, dir.resolve("dashboard")).start("127.0.0.1", 0);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(
                HttpRequest.newBuilder(uri(path))
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    @Test
    void listsEveryReportButNotOtherJsonFiles() throws Exception {
        JsonNode runs = JSON.readTree(get("/api/runs").body());

        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).path("id").asText()).isEqualTo("mr-7~report");
        assertThat(runs.get(0).path("verdict").asText()).isEqualTo("probable_regression");
        assertThat(runs.get(0).path("labels").path("probable_regression").asInt())
                .isEqualTo(1);
    }

    @Test
    void showsOneRunWithItsGroupsAndSamples() throws Exception {
        JsonNode run = JSON.readTree(get("/api/runs/mr-7~report").body());

        JsonNode group = run.path("report").path("groups").get(0);
        assertThat(group.path("reason").asText()).isEqualTo("Not in the ticket.");
        assertThat(group.path("samples").get(0).path("after").asText()).isEqualTo("RJCT");
        assertThat(run.path("approved")).isEmpty();
    }

    @Test
    void approvingWritesTheApprovalsFileThatTheNextRunReads() throws Exception {
        var response = post("/api/runs/mr-7~report/groups/abc123def456/approve", "{\"note\": \"new limit\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Approvals.read(approvals)).containsExactly("abc123def456");
        assertThat(Files.readString(approvals)).contains("new limit");
        assertThat(JSON.readTree(get("/api/runs/mr-7~report").body())
                        .path("approved")
                        .get(0)
                        .asText())
                .isEqualTo("abc123def456");
    }

    @Test
    void unknownRunsGroupsAndPathsOutsideTheFoldersAreNotFound() throws Exception {
        assertThat(get("/api/runs/nope").statusCode()).isEqualTo(404);
        assertThat(get("/api/runs/..~..~secret").statusCode()).isEqualTo(404);
        assertThat(get("/api/runs/mr-7~manifest").statusCode()).isEqualTo(404);
        assertThat(post("/api/runs/mr-7~report/groups/ffff/approve", "").statusCode())
                .isEqualTo(404);
        assertThat(get("/../secret.txt").body()).doesNotContain("outside");
    }

    @Test
    void theDashboardsRoutesGetItsIndexPage() throws Exception {
        var response = get("/runs/mr-7~report");

        assertThat(response.body()).isEqualTo("<html>dashboard</html>");
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html; charset=utf-8");
    }
}
