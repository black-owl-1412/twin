package dev.twin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.DiffGroup.Sample;
import dev.twin.diff.Difference.Kind;
import dev.twin.run.Approvals;
import dev.twin.run.Report;
import dev.twin.run.ReportGroup;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TwinApplicationTest {

    @TempDir
    Path dir;

    private Path replayWithOneGroup() throws Exception {
        var group = new ReportGroup(
                "abc123def456",
                "abc123def456",
                "A[*]/TxSts",
                Kind.CHANGED,
                "ACCP → RJCT",
                2,
                2,
                List.of(new Sample("0001.xml", "A[1]/TxSts", "ACCP", "RJCT", Map.of())),
                "probable_regression",
                "not labelled yet",
                null,
                0,
                0);
        var replay = new Report("run-1", "base", "cand", "none", 10, 2, "probable_regression", 12.5, 0, List.of(group));
        Path file = dir.resolve("replay.json");
        replay.write(file);
        return file;
    }

    @Test
    void explainRelabelsASavedReplayWithoutReplaying() throws Exception {
        Path out = dir.resolve("labelled/report.json");
        int code = TwinApplication.explain(
                Map.of("--report", replayWithOneGroup().toString(), "--out", out.toString()), Map.of());

        assertThat(code).isEqualTo(1); // no model: the difference is a probable regression
        var labelled = Report.read(out);
        assertThat(labelled.replaySeconds()).isEqualTo(12.5);
        assertThat(labelled.groups().getFirst().reason()).startsWith("No model was asked");
        assertThat(Files.readString(out.resolveSibling("summary.md"))).startsWith("## Twin: probable regression");
    }

    @Test
    void anApprovedGroupPasses() throws Exception {
        Path replay = replayWithOneGroup();
        Path approvals = dir.resolve("twin-approvals.json");
        Approvals.add(approvals, Report.read(replay).groups().getFirst(), "expected");

        int code = TwinApplication.explain(
                Map.of(
                        "--report",
                        replay.toString(),
                        "--out",
                        dir.resolve("out.json").toString(),
                        "--approvals",
                        approvals.toString()),
                Map.of());

        assertThat(code).isZero();
    }

    @Test
    void missingOptionsAreAUsageError() {
        assertThat(TwinApplication.explain(Map.of("--report", "x.json"), Map.of()))
                .isEqualTo(2);
    }
}
