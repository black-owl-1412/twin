package dev.twin.run;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.DiffGroup.Sample;
import dev.twin.diff.Difference.Kind;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportFilesTest {

    private static ReportGroup group(String label, String reason) {
        return new ReportGroup(
                "abc123def456",
                "abc123def456",
                "OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt",
                Kind.CHANGED,
                "<number> → <number> (higher)",
                12,
                9,
                List.of(new Sample(
                        "0001.xml",
                        "OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/ChrgsInf/Amt",
                        "5.00",
                        "6.00",
                        Map.of("currency", "USD"))),
                label,
                reason,
                0.7,
                1,
                21.5);
    }

    private static Report report(ReportGroup... groups) {
        List<ReportGroup> list = List.of(groups);
        return new Report("run-1", "base", "cand", "llama3.2:3b", 1000, 12, Report.verdictOf(list), 50, 21.5, list);
    }

    @Test
    void reportRoundTripsThroughJson(@TempDir Path dir) throws Exception {
        var report = report(group("probable_regression", "Fees are not in the ticket."));
        report.write(dir.resolve("report.json"));
        assertThat(Report.read(dir.resolve("report.json"))).isEqualTo(report);
    }

    @Test
    void summaryShowsVerdictTableAndExamples() {
        String md = Summary.markdown(report(group("probable_regression", "Fees are not in the ticket.")));
        assertThat(md)
                .startsWith("## Twin: probable regression")
                .contains("| **probable regression** | `OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt` |")
                .contains("| 12 | Fees are not in the ticket. |")
                .contains("- 0001.xml: `5.00` → `6.00`");
    }

    @Test
    void theModelsTextCannotBreakTheTableMentionPeopleOrInjectHtml() {
        String md = Summary.markdown(report(group("intended_change", "ok | <img src=x> @all\nnew line")));
        assertThat(md)
                .contains("ok \\| &lt;img src=x&gt; @​all new line")
                .doesNotContain("<img")
                .doesNotContain("@all");
    }

    @Test
    void noDifferencesIsAShortPass() {
        assertThat(Summary.markdown(report()))
                .startsWith("## Twin: no regression found")
                .contains("same status reports");
    }

    @Test
    void approvalsAreAddedOnceAndReadBack(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("twin-approvals.json");
        assertThat(Approvals.read(file)).isEmpty();

        Approvals.add(file, group("intended_change", "r"), "new USD price list");
        Approvals.add(file, group("intended_change", "r"), "twice");

        assertThat(Approvals.read(file)).containsExactly("abc123def456");
    }
}
