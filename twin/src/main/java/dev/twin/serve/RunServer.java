package dev.twin.serve;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.twin.run.Approvals;
import dev.twin.run.Report;
import dev.twin.run.ReportGroup;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * {@code twin serve}: the dashboard's API, plus the built dashboard itself.
 *
 * <pre>
 * GET  /api/runs                                  every report under the runs folder, newest first
 * GET  /api/runs/{id}                             one report, with the approved group ids
 * POST /api/runs/{id}/groups/{groupId}/approve    {"note": "..."}: add the group to twin-approvals.json
 * GET  /anything-else                             the dashboard's files (index.html for its routes)
 * </pre>
 *
 * <p>Runs are the {@code report.json} files twin already writes, so there is no database: the folder is the store.
 * A run's id is its path under the folder, with {@code ~} for {@code /}. Ids and file paths from the request are
 * checked to stay inside their folder.
 *
 * <p>There is no login: this is a local tool. Deployed, it sits behind the platform's authentication (see
 * deploy/azure/README.md), since approving a difference changes what CI lets through.
 */
public final class RunServer {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern RUN = Pattern.compile("^/api/runs/([A-Za-z0-9._~-]+)$");
    private static final Pattern APPROVE =
            Pattern.compile("^/api/runs/([A-Za-z0-9._~-]+)/groups/([0-9a-f]{1,64})/approve$");
    private static final int MAX_NOTE_CHARS = 200;
    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8",
            "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "json", "application/json",
            "svg", "image/svg+xml",
            "ico", "image/x-icon",
            "png", "image/png",
            "txt", "text/plain; charset=utf-8");

    private final Path runs;
    private final Path approvals;
    private final Path dashboard;

    /** @param dashboard the built dashboard ({@code dist/.../browser}), or null to serve the API only */
    public RunServer(Path runs, Path approvals, Path dashboard) {
        this.runs = runs.toAbsolutePath().normalize();
        this.approvals = approvals;
        this.dashboard = dashboard == null ? null : dashboard.toAbsolutePath().normalize();
    }

    public HttpServer start(String host, int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                handle(exchange);
            } catch (Exception e) {
                send(exchange, 500, error("internal error"));
            }
        });
        server.start();
        return server;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        Matcher run = RUN.matcher(path);
        Matcher approve = APPROVE.matcher(path);
        if (path.equals("/api/runs") && method.equals("GET")) {
            send(exchange, 200, list());
        } else if (run.matches() && method.equals("GET")) {
            Report report = read(run.group(1));
            send(
                    exchange,
                    report == null ? 404 : 200,
                    report == null ? error("no such run") : detail(run.group(1), report));
        } else if (approve.matches() && method.equals("POST")) {
            approve(exchange, approve.group(1), approve.group(2));
        } else if (path.startsWith("/api/")) {
            send(exchange, 404, error("no such endpoint"));
        } else if (method.equals("GET") && dashboard != null) {
            serveFile(exchange, path);
        } else {
            send(exchange, 404, error("not found"));
        }
    }

    private ArrayNode list() throws IOException {
        List<ObjectNode> items = new ArrayList<>();
        if (Files.isDirectory(runs)) {
            try (Stream<Path> files = Files.walk(runs)) {
                for (Path file :
                        files.filter(f -> f.toString().endsWith(".json")).toList()) {
                    String id =
                            runs.relativize(file).toString().replace('/', '~').replaceAll("\\.json$", "");
                    Report report = read(id);
                    if (report != null) {
                        items.add(summary(id, report));
                    }
                }
            }
        }
        items.sort(Comparator.comparing((ObjectNode n) -> n.path("runId").asText())
                .reversed()
                .thenComparing(n -> n.path("id").asText()));
        ArrayNode array = JSON.createArrayNode();
        items.forEach(array::add);
        return array;
    }

    private static ObjectNode summary(String id, Report r) {
        ObjectNode node = JSON.createObjectNode()
                .put("id", id)
                .put("runId", r.runId())
                .put("baseline", r.baseline())
                .put("candidate", r.candidate())
                .put("model", r.model())
                .put("files", r.files())
                .put("differences", r.differences())
                .put("groups", r.groups().size())
                .put("verdict", r.verdict());
        Map<String, Integer> labels = new TreeMap<>();
        r.groups().forEach(g -> labels.merge(g.label(), 1, Integer::sum));
        ObjectNode labelCounts = node.putObject("labels");
        labels.forEach(labelCounts::put);
        return node;
    }

    private ObjectNode detail(String id, Report report) throws IOException {
        ObjectNode node = JSON.createObjectNode().put("id", id);
        node.set("report", JSON.valueToTree(report));
        ArrayNode approved = node.putArray("approved");
        Approvals.read(approvals).forEach(approved::add);
        return node;
    }

    private void approve(HttpExchange exchange, String id, String groupId) throws IOException {
        Report report = read(id);
        ReportGroup group = report == null
                ? null
                : report.groups().stream()
                        .filter(g -> g.id().equals(groupId))
                        .findFirst()
                        .orElse(null);
        if (group == null) {
            send(exchange, 404, error("no such run or group"));
            return;
        }
        String note = "";
        try (InputStream body = exchange.getRequestBody()) {
            byte[] bytes = body.readNBytes(4096);
            if (bytes.length > 0) {
                note = JSON.readTree(bytes).path("note").asText("").strip();
            }
        } catch (IOException e) {
            send(exchange, 400, error("the body must be JSON like {\"note\": \"...\"}"));
            return;
        }
        if (note.length() > MAX_NOTE_CHARS) {
            note = note.substring(0, MAX_NOTE_CHARS);
        }
        synchronized (this) { // one writer at a time for the approvals file
            Approvals.add(approvals, group, note.isEmpty() ? "approved from run " + id : note);
        }
        ObjectNode answer = JSON.createObjectNode();
        ArrayNode approved = answer.putArray("approved");
        Approvals.read(approvals).forEach(approved::add);
        send(exchange, 200, answer);
    }

    /** The report for an id, or null if the id leaves the folder or is not a report. */
    Report read(String id) {
        Path file = runs.resolve(id.replace('~', '/') + ".json").normalize();
        if (!file.startsWith(runs) || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonNode node = JSON.readTree(file.toFile());
            return node.has("verdict") && node.has("groups") ? JSON.treeToValue(node, Report.class) : null;
        } catch (IOException | IllegalArgumentException e) {
            return null; // another JSON file (a manifest, a score): not a run
        }
    }

    private void serveFile(HttpExchange exchange, String path) throws IOException {
        Path file = dashboard.resolve(path.substring(1)).normalize();
        if (!file.startsWith(dashboard)) {
            send(exchange, 404, error("not found"));
            return;
        }
        if (!Files.isRegularFile(file)) {
            file = dashboard.resolve("index.html"); // the dashboard's own routes, e.g. /runs/abc
        }
        String name = file.getFileName().toString();
        String type = TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1), "application/octet-stream");
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static ObjectNode error(String message) {
        return JSON.createObjectNode().put("error", message);
    }

    private static void send(HttpExchange exchange, int status, JsonNode body) throws IOException {
        byte[] bytes = JSON.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
