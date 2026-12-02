package dev.twin.run;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.DiffGroup;
import dev.twin.diff.Difference.Kind;
import dev.twin.explain.Explainer;
import dev.twin.explain.MergeRequest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LabellerTest {

    private static DiffGroup group(String id) {
        return new DiffGroup(id, id, "A[*]/TxSts", Kind.CHANGED, "ACCP → RJCT", 3, 2, List.of());
    }

    @Test
    void withoutAModelEveryGroupIsAProbableRegression() throws Exception {
        var groups = new Labeller(null, Set.of()).label(List.of(group("a"), group("b")), null);

        assertThat(groups).extracting(ReportGroup::label).containsOnly(Explainer.REGRESSION);
        assertThat(Report.verdictOf(groups)).isEqualTo(Report.REGRESSION);
    }

    @Test
    void approvedGroupsSkipTheModelAndDoNotBlock() throws Exception {
        // A null explainer would fail if called: the approved group must not reach it.
        var groups = new Labeller(null, Set.of("a")).label(List.of(group("a")), new MergeRequest("d", "t"));

        assertThat(groups.getFirst().label()).isEqualTo(ReportGroup.APPROVED);
        assertThat(groups.getFirst().attempts()).isZero();
        assertThat(Report.verdictOf(groups)).isEqualTo(Report.PASS);
    }

    @Test
    void noGroupsMeansPass() {
        assertThat(Report.verdictOf(List.of())).isEqualTo(Report.PASS);
    }
}
