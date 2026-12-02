package dev.twin.run;

import dev.twin.diff.DiffGroup;
import dev.twin.explain.Explainer;
import dev.twin.explain.MergeRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Gives every group a label:
 *
 * <ol>
 *   <li>a group a reviewer approved earlier (by its stable id) is {@code approved} and skips the model;
 *   <li>with no model (no ticket or diff given), every group is a probable regression: the no-LLM baseline;
 *   <li>otherwise the explainer decides, one call per group.
 * </ol>
 */
public final class Labeller {

    private final Explainer explainer;
    private final Set<String> approved;

    /** @param explainer null to run without a model */
    public Labeller(Explainer explainer, Set<String> approved) {
        this.explainer = explainer;
        this.approved = approved;
    }

    public List<ReportGroup> label(List<DiffGroup> groups, MergeRequest mr) throws InterruptedException {
        List<ReportGroup> labelled = new ArrayList<>();
        int n = 0;
        for (DiffGroup group : groups) {
            n++;
            if (approved.contains(group.id())) {
                labelled.add(
                        ReportGroup.of(group, ReportGroup.APPROVED, "Approved earlier by a reviewer.", null, 0, 0));
            } else if (explainer == null || mr == null) {
                labelled.add(ReportGroup.of(
                        group,
                        Explainer.REGRESSION,
                        "No model was asked: every difference counts as a probable regression.",
                        null,
                        0,
                        0));
            } else {
                long started = System.nanoTime();
                var e = explainer.explain(group, mr.diff(), mr.ticket());
                double seconds = Math.round((System.nanoTime() - started) / 1e8) / 10.0;
                System.out.printf(
                        "explained group %d/%d (%s): %s in %.1f s%n", n, groups.size(), group.id(), e.label(), seconds);
                String reason = e.error() == null ? e.reason() : e.reason() + " Last error: " + e.error();
                labelled.add(ReportGroup.of(group, e.label(), reason, e.confidence(), e.attempts(), seconds));
            }
        }
        return labelled;
    }
}
