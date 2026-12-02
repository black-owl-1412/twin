package dev.twin.run;

import dev.twin.diff.DiffGroup;
import dev.twin.explain.Explainer;
import dev.twin.explain.MergeRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gives every group a label:
 *
 * <ol>
 *   <li>a group a reviewer approved earlier (by its stable id) is {@code approved} and skips the model;
 *   <li>with no model (no ticket or diff given), every group is a probable regression: the no-LLM baseline;
 *   <li>otherwise the model first reads the ticket alone: if it asks for no behaviour change (refactoring, cleanup),
 *       every difference is a probable regression. That rule is applied here, in code, not by the model;
 *   <li>otherwise the explainer labels each cluster (one change, possibly seen in several fields) with one call, and
 *       the label applies to all the cluster's groups that are not approved.
 * </ol>
 *
 * <p>Why the split: in tuning, a 3B model asked "is this difference what the ticket wants?" in one step often wrote
 * a reason that contradicted its label. Asked first only about the ticket, it has one small question to answer.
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
        Map<String, List<DiffGroup>> clusters = new LinkedHashMap<>();
        for (DiffGroup g : groups) {
            clusters.computeIfAbsent(g.cluster(), c -> new ArrayList<>()).add(g);
        }
        Map<String, ReportGroup> labelled = new HashMap<>();
        Explainer.TicketReading ticket = null;
        if (explainer != null && mr != null && groups.stream().anyMatch(g -> !approved.contains(g.id()))) {
            ticket = explainer.readTicket(mr.ticket());
            System.out.println(
                    ticket == null
                            ? "could not read the ticket: asking about each change"
                            : "ticket: behaviour change " + ticket.behaviourChange() + ", asks: " + ticket.asks());
        }
        int n = 0;
        for (List<DiffGroup> cluster : clusters.values()) {
            n++;
            List<DiffGroup> open = new ArrayList<>();
            for (DiffGroup g : cluster) {
                if (approved.contains(g.id())) {
                    labelled.put(
                            g.id(),
                            ReportGroup.of(g, ReportGroup.APPROVED, "Approved earlier by a reviewer.", null, 0, 0));
                } else {
                    open.add(g);
                }
            }
            if (open.isEmpty()) {
                continue;
            }
            if (explainer == null || mr == null) {
                for (DiffGroup g : open) {
                    labelled.put(
                            g.id(),
                            ReportGroup.of(
                                    g,
                                    Explainer.REGRESSION,
                                    "No model was asked: every difference counts as a probable regression.",
                                    null,
                                    0,
                                    0));
                }
                continue;
            }
            if (ticket != null && !ticket.behaviourChange()) {
                for (DiffGroup g : open) {
                    labelled.put(
                            g.id(),
                            ReportGroup.of(
                                    g,
                                    Explainer.REGRESSION,
                                    "The ticket asks for no behaviour change (" + ticket.asks()
                                            + "), but the status reports changed.",
                                    null,
                                    0,
                                    0));
                }
                continue;
            }
            long started = System.nanoTime();
            var e = explainer.explain(open, mr.diff(), mr.ticket());
            double seconds = Math.round((System.nanoTime() - started) / 1e8) / 10.0;
            System.out.printf(
                    "explained change %d/%d (%d fields): %s in %.1f s%n",
                    n, clusters.size(), open.size(), e.label(), seconds);
            String reason = e.error() == null ? e.reason() : e.reason() + " Last error: " + e.error();
            for (int i = 0; i < open.size(); i++) {
                // The call's attempts and time are counted once, on the cluster's first group.
                labelled.put(
                        open.get(i).id(),
                        ReportGroup.of(
                                open.get(i),
                                e.label(),
                                reason,
                                e.confidence(),
                                i == 0 ? e.attempts() : 0,
                                i == 0 ? seconds : 0));
            }
        }
        return groups.stream().map(g -> labelled.get(g.id())).toList();
    }
}
