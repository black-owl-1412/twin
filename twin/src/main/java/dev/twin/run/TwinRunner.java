package dev.twin.run;

import dev.twin.diff.Differ;
import dev.twin.diff.Difference;
import dev.twin.diff.Flattener;
import dev.twin.diff.Grouper;
import dev.twin.diff.InputContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One twin run: start both versions, replay the corpus through both in manifest order, diff each pair of reports,
 * group the differences.
 *
 * <p>Files go to both services in the same order, so the duplicate-file state (the processed MsgIds) evolves the
 * same way in both databases.
 */
public final class TwinRunner {

    /** An image to run, plus optional extra arguments (tests use them to change one setting). */
    public record Target(String image, List<String> args) {

        public static Target of(String image) {
            return new Target(image, List.of());
        }
    }

    private static final DateTimeFormatter RUN_ID =
            DateTimeFormatter.ofPattern("'run-'yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final HttpClient http = HttpClient.newHttpClient();
    private final Flattener reports = new Flattener();
    // Inputs are flattened without the ignore list, so the file's MsgId is available as context.
    private final Flattener inputs = new Flattener(Flattener.LIST_ELEMENTS, Set.of());

    public Report run(Target baseline, Target candidate, Path corpus) throws IOException, InterruptedException {
        long started = System.nanoTime();
        Manifest manifest = Manifest.read(corpus.resolve("manifest.json"));
        List<Difference> differences = new ArrayList<>();

        try (var base = new ServiceUnderTest(baseline.image(), baseline.args());
                var cand = new ServiceUnderTest(candidate.image(), candidate.args())) {
            base.start();
            cand.start();
            int done = 0;
            for (Manifest.Entry entry : manifest.files()) {
                byte[] input = Files.readAllBytes(corpus.resolve(entry.file()));
                var before = submit(base, input, entry.receivedAt());
                var after = submit(cand, input, entry.receivedAt());
                differences.addAll(Differ.diff(entry.file(), before, after));
                if (++done % 100 == 0) {
                    System.out.printf(
                            "replayed %d/%d files, %d differences so far%n",
                            done, manifest.count(), differences.size());
                }
            }
        }

        Map<String, Manifest.Entry> byFile = manifest.files().stream()
                .collect(Collectors.toMap(Manifest.Entry::file, Function.identity(), (a, b) -> a));
        var groups = Grouper.group(differences, (file, path) -> context(corpus, byFile.get(file), path));
        double seconds = (System.nanoTime() - started) / 1e9;
        return new Report(
                RUN_ID.format(Instant.now()),
                describe(baseline),
                describe(candidate),
                manifest.files().size(),
                differences.size(),
                Math.round(seconds * 10) / 10.0,
                groups);
    }

    /**
     * POSTs one file and flattens the report. A non-200 answer becomes a one-field "report" holding the status, so
     * a candidate that starts failing where the baseline answered shows up as a difference, not as a crash.
     */
    private Map<String, String> submit(ServiceUnderTest service, byte[] input, Instant receivedAt)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(service.paymentsUri())
                .header("Content-Type", "application/xml")
                .header("X-Received-At", receivedAt.toString())
                .POST(HttpRequest.BodyPublishers.ofByteArray(input))
                .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            return Map.of("HTTP status", String.valueOf(response.statusCode()));
        }
        return reports.flatten(response.body());
    }

    /** Read again on demand: only the three samples of each group need it. */
    private Map<String, String> context(Path corpus, Manifest.Entry entry, String path) {
        try {
            var input = inputs.flatten(Files.readAllBytes(corpus.resolve(entry.file())));
            return InputContext.of(input, entry.receivedAt(), path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String describe(Target target) {
        return target.args().isEmpty() ? target.image() : target.image() + " " + String.join(" ", target.args());
    }
}
