package dev.twin;

import dev.twin.ci.GitLabNote;
import dev.twin.diff.DiffGroup;
import dev.twin.explain.Explainer;
import dev.twin.explain.LlmClient;
import dev.twin.explain.MergeRequest;
import dev.twin.run.Approvals;
import dev.twin.run.Labeller;
import dev.twin.run.Report;
import dev.twin.run.Summary;
import dev.twin.run.TwinRunner;
import dev.twin.run.TwinRunner.Target;
import dev.twin.serve.RunServer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Four commands:
 *
 * <pre>
 * twin run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json
 *          [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]
 * twin explain --report report.json --out labelled.json
 *          [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]
 * twin note --summary summary.md     (in a GitLab merge request pipeline)
 * twin serve [--runs results/runs] [--approvals twin-approvals.json] [--dashboard DIR] [--host H] [--port 8090]
 * </pre>
 *
 * <p>{@code run} replays the corpus and labels the difference groups. {@code explain} labels the groups of an
 * existing report again without replaying, which is what the benchmark does while the prompt is tuned.
 *
 * <p>With a diff and a ticket, each group is labelled by the model ({@code LLM_BASE_URL}, {@code LLM_MODEL},
 * {@code LLM_API_KEY}). Without them, every group counts as a probable regression: the no-LLM baseline. {@code
 * summary.md}, the merge request comment, is written next to the output.
 *
 * <p>Exit code 0: no probable regression. 1: at least one group is a probable regression or unexplained. 2: twin
 * itself failed, e.g. Docker is not running or an image does not start.
 */
public final class TwinApplication {

    private static final DateTimeFormatter RUN_ID =
            DateTimeFormatter.ofPattern("'run-'yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private TwinApplication() {}

    public static void main(String[] args) {
        if (args.length == 0) {
            System.exit(usage("expected a command: run, explain, note or serve"));
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        int code = switch (args[0]) {
            case "run" -> run(options(rest), System.getenv());
            case "explain" -> explain(options(rest), System.getenv());
            case "note" -> note(options(rest), System.getenv());
            case "serve" -> serve(options(rest));
            default -> usage("unknown command " + args[0]);
        };
        System.exit(code);
    }

    static int run(Map<String, String> options, Map<String, String> env) {
        if (missing(options, "--baseline", "--candidate", "--corpus", "--out")) {
            return 2;
        }
        try {
            var baseline = Target.of(options.get("--baseline"));
            var candidate = Target.of(options.get("--candidate"));
            var comparison = new TwinRunner().run(baseline, candidate, Path.of(options.get("--corpus")));
            var replayed = new Report(
                    RUN_ID.format(Instant.now()),
                    baseline.image(),
                    candidate.image(),
                    "none",
                    comparison.files(),
                    comparison.differences(),
                    "",
                    comparison.seconds(),
                    0,
                    List.of());
            return labelAndWrite(replayed, comparison.groups(), options, env);
        } catch (Exception e) {
            System.err.println("twin failed: " + e);
            return 2;
        }
    }

    static int explain(Map<String, String> options, Map<String, String> env) {
        if (missing(options, "--report", "--out")) {
            return 2;
        }
        try {
            Report earlier = Report.read(Path.of(options.get("--report")));
            List<DiffGroup> groups = earlier.groups().stream()
                    .map(g -> new DiffGroup(
                            g.id(),
                            g.cluster(),
                            g.pathPattern(),
                            g.kind(),
                            g.valuePattern(),
                            g.count(),
                            g.files(),
                            g.samples()))
                    .toList();
            return labelAndWrite(earlier, groups, options, env);
        } catch (Exception e) {
            System.err.println("twin failed: " + e);
            return 2;
        }
    }

    /** Serves the dashboard and its API until stopped. Exit 2 if the port cannot be opened. */
    static int serve(Map<String, String> options) {
        String host = options.getOrDefault("--host", "127.0.0.1");
        int port = Integer.parseInt(options.getOrDefault("--port", "8090"));
        try {
            new RunServer(
                            Path.of(options.getOrDefault("--runs", "results/runs")),
                            Path.of(options.getOrDefault("--approvals", "twin-approvals.json")),
                            options.containsKey("--dashboard") ? Path.of(options.get("--dashboard")) : null)
                    .start(host, port);
            System.out.printf("twin serve: http://%s:%d%n", host, port);
            Thread.currentThread().join(); // the server runs on its own threads
            return 0;
        } catch (Exception e) {
            System.err.println("twin failed: " + e);
            return 2;
        }
    }

    /** Posts summary.md on the merge request (GitLab CI). Exit 0 when posted, 2 otherwise. */
    static int note(Map<String, String> options, Map<String, String> env) {
        if (missing(options, "--summary")) {
            return 2;
        }
        try {
            GitLabNote.fromEnvironment(env).post(Files.readString(Path.of(options.get("--summary"))));
            System.out.println("posted the summary on merge request !" + env.get("CI_MERGE_REQUEST_IID"));
            return 0;
        } catch (Exception e) {
            System.err.println("twin failed: " + e.getMessage());
            return 2;
        }
    }

    /** Labels the groups, writes report and summary, and turns the verdict into the exit code. */
    private static int labelAndWrite(
            Report replayed, List<DiffGroup> groups, Map<String, String> options, Map<String, String> env)
            throws Exception {
        if (options.containsKey("--mr-diff") != options.containsKey("--ticket")) {
            return usage("--mr-diff and --ticket go together");
        }
        MergeRequest mr = null;
        Explainer explainer = null;
        String model = "none";
        if (options.containsKey("--mr-diff")) {
            mr = MergeRequest.fromFiles(Path.of(options.get("--mr-diff")), Path.of(options.get("--ticket")));
            var llm = new LlmClient(LlmClient.Config.fromEnvironment(env));
            explainer = new Explainer(llm);
            model = llm.config().model();
        }
        var approved = Approvals.read(options.containsKey("--approvals") ? Path.of(options.get("--approvals")) : null);

        long started = System.nanoTime();
        var labelled = new Labeller(explainer, approved).label(groups, mr);
        double explainSeconds = Math.round((System.nanoTime() - started) / 1e8) / 10.0;

        var report = new Report(
                replayed.runId(),
                replayed.baseline(),
                replayed.candidate(),
                model,
                replayed.files(),
                replayed.differences(),
                Report.verdictOf(labelled),
                replayed.replaySeconds(),
                explainSeconds,
                labelled);
        Path out = Path.of(options.get("--out"));
        report.write(out);
        Files.writeString(out.resolveSibling("summary.md"), Summary.markdown(report), StandardCharsets.UTF_8);
        System.out.printf(
                "%s: %d files, %d differences in %d groups (replay %.1f s, labels %.1f s). Report: %s%n",
                report.verdict(),
                report.files(),
                report.differences(),
                labelled.size(),
                report.replaySeconds(),
                report.explainSeconds(),
                out);
        return report.verdict().equals(Report.PASS) ? 0 : 1;
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        return options;
    }

    private static boolean missing(Map<String, String> options, String... required) {
        for (String name : required) {
            if (!options.containsKey(name)) {
                usage("missing " + name);
                return true;
            }
        }
        return false;
    }

    private static int usage(String problem) {
        System.err.println(problem);
        System.err.println("""
                usage: twin run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json
                                [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]
                       twin explain --report report.json --out labelled.json
                                [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]
                       twin note --summary summary.md
                       twin serve [--runs DIR] [--approvals FILE] [--dashboard DIR] [--host H] [--port N]""");
        return 2;
    }
}
