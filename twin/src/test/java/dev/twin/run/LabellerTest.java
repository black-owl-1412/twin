package dev.twin.run;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.DiffGroup;
import dev.twin.diff.Difference.Kind;
import dev.twin.explain.Explainer;
import dev.twin.explain.MergeRequest;
import dev.twin.explain.StubLlm;
import java.time.Duration;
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

    @Test
    void aTicketAskingForNoBehaviourChangeMakesEveryDifferenceARegressionWithoutMoreCalls() throws Exception {
        try (var stub = new StubLlm().reply("{\"asks\": \"Rename a constant.\", \"behaviour_change\": false}")) {
            var labeller = new Labeller(new Explainer(stub.client(Duration.ofSeconds(5))), Set.of());

            var groups = labeller.label(List.of(group("a"), group("b")), new MergeRequest("diff", "Refactoring"));

            assertThat(groups).extracting(ReportGroup::label).containsOnly(Explainer.REGRESSION);
            assertThat(groups.getFirst().reason()).startsWith("The ticket asks for no behaviour change (Rename");
            assertThat(stub.requests).hasSize(1); // only the ticket was asked about
        }
    }

    @Test
    void aBehaviourChangeTicketThenGetsOneCallPerChange() throws Exception {
        try (var stub = new StubLlm()
                .reply("{\"asks\": \"Reject larger transfers.\", \"behaviour_change\": true}")
                .reply("{\"label\": \"intended_change\", \"reason\": \"As asked.\"}")) {
            var labeller = new Labeller(new Explainer(stub.client(Duration.ofSeconds(5))), Set.of());

            var groups = labeller.label(List.of(group("a")), new MergeRequest("diff", "Lower the limit"));

            assertThat(groups.getFirst().label()).isEqualTo(Explainer.INTENDED);
            assertThat(stub.requests).hasSize(2);
        }
    }

    @Test
    void anUnreadableTicketFallsBackToAskingAboutEachChange() throws Exception {
        try (var stub = new StubLlm()
                .reply("{\"asks\": \"?\"}")
                .reply("{\"asks\": \"?\", \"behaviour_change\": \"maybe\"}")
                .reply("{\"label\": \"probable_regression\", \"reason\": \"Not asked for.\"}")) {
            var labeller = new Labeller(new Explainer(stub.client(Duration.ofSeconds(5))), Set.of());

            var groups = labeller.label(List.of(group("a")), new MergeRequest("diff", "ticket"));

            assertThat(groups.getFirst().reason()).isEqualTo("Not asked for.");
            assertThat(stub.requests.get(1)).contains("behaviour_change must be true or false");
        }
    }
}
