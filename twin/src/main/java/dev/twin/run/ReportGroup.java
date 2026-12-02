package dev.twin.run;

import dev.twin.diff.DiffGroup;
import dev.twin.diff.DiffGroup.Sample;
import dev.twin.diff.Difference.Kind;
import dev.twin.explain.Explainer;
import java.util.List;

/**
 * A difference group with its label, as written to report.json and shown on the dashboard.
 *
 * @param label {@code intended_change}, {@code probable_regression}, {@code unexplained} or {@code approved}
 * @param confidence the model's own estimate, null when no model was asked
 * @param cluster groups with the same cluster are one change, labelled by one model call
 * @param attempts model calls made for this cluster, on its first group (0 when approved or without a model)
 */
public record ReportGroup(
        String id,
        String cluster,
        String pathPattern,
        Kind kind,
        String valuePattern,
        int count,
        int files,
        List<Sample> samples,
        String label,
        String reason,
        Double confidence,
        int attempts,
        double seconds) {

    public static final String APPROVED = "approved";

    /** Does this group stop the merge? Regressions and groups the model could not explain do. */
    public boolean blocks() {
        return label.equals(Explainer.REGRESSION) || label.equals(Explainer.UNEXPLAINED);
    }

    static ReportGroup of(DiffGroup g, String label, String reason, Double confidence, int attempts, double seconds) {
        return new ReportGroup(
                g.id(),
                g.cluster(),
                g.pathPattern(),
                g.kind(),
                g.valuePattern(),
                g.count(),
                g.files(),
                g.samples(),
                label,
                reason,
                confidence,
                attempts,
                seconds);
    }
}
