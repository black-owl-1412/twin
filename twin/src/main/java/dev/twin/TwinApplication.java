package dev.twin;

import dev.twin.run.Report;
import dev.twin.run.TwinRunner;
import dev.twin.run.TwinRunner.Target;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * {@code java -jar twin.jar run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json}
 *
 * <p>Exit code 0: no difference. 1: differences found (until the explainer exists, every difference counts as a
 * probable regression). 2: twin itself failed, e.g. Docker is not running or an image does not start.
 */
public final class TwinApplication {

    private TwinApplication() {}

    public static void main(String[] args) {
        if (args.length == 0 || !args[0].equals("run")) {
            System.exit(usage("expected a command: run"));
        }
        System.exit(run(Arrays.copyOfRange(args, 1, args.length)));
    }

    static int run(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            options.put(args[i], args[i + 1]);
        }
        for (String required : new String[] {"--baseline", "--candidate", "--corpus", "--out"}) {
            if (!options.containsKey(required)) {
                return usage("missing " + required);
            }
        }
        try {
            Report report = new TwinRunner()
                    .run(
                            Target.of(options.get("--baseline")),
                            Target.of(options.get("--candidate")),
                            Path.of(options.get("--corpus")));
            report.write(Path.of(options.get("--out")));
            System.out.printf(
                    "%d files, %d differences in %d groups, %.1f s. Report: %s%n",
                    report.files(),
                    report.differences(),
                    report.groups().size(),
                    report.durationSeconds(),
                    options.get("--out"));
            return report.differences() == 0 ? 0 : 1;
        } catch (Exception e) {
            System.err.println("twin failed: " + e);
            return 2;
        }
    }

    private static int usage(String problem) {
        System.err.println(problem);
        System.err.println("usage: twin run --baseline IMAGE --candidate IMAGE --corpus DIR --out report.json");
        return 2;
    }
}
