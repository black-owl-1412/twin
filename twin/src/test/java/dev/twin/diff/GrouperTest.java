package dev.twin.diff;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.Difference.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GrouperTest {

    private static final String FEE = "OrgnlPmtInfAndSts[%d]/TxInfAndSts[%d]/ChrgsInf/Amt";

    private static Difference fee(String file, int batch, int tx, String before, String after) {
        return new Difference(file, FEE.formatted(batch, tx), Kind.CHANGED, before, after);
    }

    private static List<DiffGroup> group(List<Difference> differences) {
        return Grouper.group(differences, (file, path) -> Map.of("file", file));
    }

    @Test
    void sameFieldAndSameKindOfChangeIsOneGroup() {
        List<Difference> differences = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            differences.add(fee("000" + i + ".xml", 1, i, "5.00", "6.00"));
        }
        differences.add(fee("0001.xml", 2, 1, "7.50", "9.00"));

        var groups = group(differences);

        assertThat(groups).hasSize(1);
        var g = groups.getFirst();
        assertThat(g.pathPattern()).isEqualTo("OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt");
        assertThat(g.valuePattern()).isEqualTo("<number> → <number> (higher)");
        assertThat(g.count()).isEqualTo(6);
        assertThat(g.files()).isEqualTo(5);
        assertThat(g.samples()).hasSize(3);
        assertThat(g.samples().getFirst().context()).containsEntry("file", "0001.xml");
    }

    @Test
    void aDecreaseIsNotGroupedWithAnIncrease() {
        var groups = group(List.of(fee("a.xml", 1, 1, "5.00", "6.00"), fee("b.xml", 1, 1, "6.00", "5.00")));
        assertThat(groups)
                .extracting(DiffGroup::valuePattern)
                .containsExactlyInAnyOrder("<number> → <number> (higher)", "<number> → <number> (lower)");
    }

    @Test
    void theSameAmountWithMoreDecimalsIsAFormatChange() {
        assertThat(Grouper.valuePattern(fee("a.xml", 1, 1, "700", "700.00")))
                .isEqualTo("<number> → <number> (same value, different format)");
    }

    @Test
    void codesAreKeptAsTheyAre() {
        var status = "OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/TxSts";
        var groups = group(List.of(
                new Difference("a.xml", status, Kind.CHANGED, "ACCP", "RJCT"),
                new Difference("b.xml", status, Kind.CHANGED, "ACCP", "RJCT"),
                new Difference("c.xml", "OrgnlGrpInfAndSts/GrpSts", Kind.CHANGED, "ACCP", "PART")));

        assertThat(groups).extracting(DiffGroup::valuePattern).containsExactly("ACCP → RJCT", "ACCP → PART");
        assertThat(groups).extracting(DiffGroup::count).containsExactly(2, 1); // biggest first
    }

    @Test
    void executionDatesKeepTheirDirection() {
        var path = "OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/StsRsnInf[1]/AddtlInf";
        var d = new Difference("a.xml", path, Kind.CHANGED, "EXEC_DATE=2026-03-27", "EXEC_DATE=2026-03-30");
        assertThat(Grouper.valuePattern(d)).isEqualTo("EXEC_DATE=<date> → EXEC_DATE=<date> (later)");
    }

    @Test
    void addedAndRemovedFieldsAreSeparateGroups() {
        var groups = group(List.of(
                new Difference("a.xml", "T[1]/Cd", Kind.ADDED, null, "AC01"),
                new Difference("a.xml", "T[1]/Amt", Kind.REMOVED, "5.00", null)));
        assertThat(groups)
                .extracting(DiffGroup::valuePattern)
                .containsExactlyInAnyOrder("(none) → AC01", "<number> → (none)");
    }

    @Test
    void groupIdsAreStableAcrossRuns() {
        var first = group(List.of(fee("a.xml", 1, 1, "5.00", "6.00")));
        var second = group(List.of(fee("z.xml", 3, 9, "1.00", "2.50")));
        assertThat(first.getFirst().id()).isEqualTo(second.getFirst().id()).hasSize(12);
    }
}
