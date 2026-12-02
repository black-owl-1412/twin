package dev.twin;

import dev.twin.explain.Explainer;
import dev.twin.explain.LlmClient;
import dev.twin.explain.MergeRequest;
import dev.twin.run.Approvals;
import dev.twin.run.Labeller;
import dev.twin.run.Report;
import dev.twin.run.Summary;
import dev.twin.run.TwinRunner;
import dev.twin.run.TwinRunner.Target;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * {@code java -jar twin.jar run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json
 * [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]}
 *
 * <p>With a diff and a ticket, each difference group is labelled by the model (configured by {@code LLM_BASE_URL},
 * {@code LLM_MODEL}, {@code LLM_API_KEY}). Without them, every group counts as a probable regression: the no-LLM
 * baseline. {@code summary.md}, the merge request comment, is written next to the report.
 *
 * <p>Exit code 0: no probable regression. 1: at least one group is a probable regression or unexplained. 2: twin
 * itself failed, e.g. Docker is not running or an image does not start.
 */
public final class TwinApplication {

    private static final DateTimeFormatter RUN_ID =
            DateTimeFormatter.ofPattern("'run-'yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private TwinApplication() {}

    public static void main(String[] args) {
        if (args.length == 0 || !args[0].equals("run")) {
            System.exit(usage("expected a command: run"));
        }
        System.exit(run(Arrays.copyOfRange(args, 1, args.length), System.getenv()));
    }

    static int run(String[] args, Map<String, String> env) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        for (String required : new String[] {"--baseline", "--candidate", "--corpus", "--out"}) {
            if (!options.containsKey(required)) {
                return usage("missing " + required);
            }
        }
        if (options.containsKey("--mr-diff") != options.containsKey("--ticket")) {
            return usage("--mr-diff and --ticket go together");
        }
        try {
            Path out = Path.of(options.get("--out"));
            var baseline = Target.of(options.get("--baseline"));
            var candidate = Target.of(options.get("--candidate"));
            var comparison = new TwinRunner().run(baseline, candidate, Path.of(options.get("--corpus")));

            MergeRequest mr = null;
            Explainer explainer = null;
            String model = "none";
            if (options.containsKey("--mr-diff")) {
                mr = MergeRequest.fromFiles(Path.of(options.get("--mr-diff")), Path.of(options.get("--ticket")));
                var llm = new LlmClient(LlmClient.Config.fromEnvironment(env));
                explainer = new Explainer(llm);
                model = llm.config().model();
            }
            var approved =
                    Approvals.read(options.containsKey("--approvals") ? Path.of(options.get("--approvals")) : null);

            long started = System.nanoTime();
            var groups = new Labeller(explainer, approved).label(comparison.groups(), mr);
            double explainSeconds = Math.round((System.nanoTime() - started) / 1e8) / 10.0;

            var report = new Report(
                    RUN_ID.format(Instant.now()),
                    baseline.image(),
                    candidate.image(),
                    model,
                    comparison.files(),
                    comparison.differences(),
                    Report.verdictOf(groups),
                    comparison.seconds(),
                    explainSeconds,
                    groups);
            report.write(out);
            Path summary = out.resolveSibling("summary.md");
            Files.writeString(summary, Summary.markdown(report), StandardCharsets.UTF_8);
            System.out.printf(
                    "%s: %d files, %d differences in %d groups (replay %.1f s, labels %.1f s). Report: %s%n",
                    report.verdict(),
                    report.files(),
                    report.differences(),
                    groups.size(),
                    report.replaySeconds(),
                    report.explainSeconds(),
                    out);
            return report.verdict().equals(Report.PASS) ? 0 : 1;
        } catch (Exception e) {
            System.err.println("twin failed: " + e);
            return 2;
        }
    }

    private static int usage(String problem) {
        System.err.println(problem);
        System.err.println("usage: twin run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json"
                + " [--mr-diff change.patch --ticket ticket.md] [--approvals twin-approvals.json]");
        return 2;
    }
}
