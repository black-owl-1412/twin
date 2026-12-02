package dev.twin.explain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.twin.diff.DiffGroup;
import dev.twin.explain.LlmClient.LlmException;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Labels one change (a cluster of difference groups) with one model call, validated, retried once.
 *
 * <p>The model only chooses a label and writes a reason; the code decides what a label means (§6 of the
 * architecture). If both attempts fail, the group is {@code unexplained}, which the gate treats as a regression:
 * a pipeline gate must fail safe.
 */
public final class Explainer {

    public static final String INTENDED = "intended_change";
    public static final String REGRESSION = "probable_regression";
    public static final String UNEXPLAINED = "unexplained";

    private static final Set<String> LABELS = Set.of(INTENDED, REGRESSION);
    private static final int MAX_REASON_CHARS = 400;

    /**
     * @param error why the model could not explain the group, when {@code label} is {@code unexplained}
     */
    public record Explanation(String label, String reason, double confidence, int attempts, String error) {}

    /** The reply did not have the expected shape. The message is sent back to the model on the retry. */
    static final class InvalidReply extends Exception {
        InvalidReply(String message) {
            super(message);
        }
    }

    private final LlmClient llm;
    private final ObjectMapper json = new ObjectMapper();

    public Explainer(LlmClient llm) {
        this.llm = llm;
    }

    public Explanation explain(List<DiffGroup> cluster, String mrDiff, String ticket) throws InterruptedException {
        String user = Prompt.user(cluster, mrDiff, ticket);
        String error = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            String message = error == null
                    ? user
                    : user + "\n\nYour previous reply was invalid (" + error + "). Reply with the JSON object only.";
            try {
                Explanation e = parse(llm.complete(Prompt.SYSTEM, message));
                return new Explanation(e.label(), e.reason(), e.confidence(), attempt, null);
            } catch (LlmException | InvalidReply e) {
                error = e.getMessage();
            }
        }
        return new Explanation(UNEXPLAINED, "The model gave no valid answer.", 0, 2, error);
    }

    Explanation parse(String reply) throws InvalidReply {
        JsonNode node;
        try {
            node = json.readTree(reply);
        } catch (IOException e) {
            throw new InvalidReply("not JSON");
        }
        if (node == null || !node.isObject()) {
            throw new InvalidReply("not a JSON object");
        }
        String label = node.path("label").asText("");
        if (!LABELS.contains(label)) {
            throw new InvalidReply(
                    "label must be \"intended_change\" or \"probable_regression\", got \"" + label + "\"");
        }
        String reason = node.path("reason").asText("").strip();
        if (reason.isEmpty()) {
            throw new InvalidReply("reason is missing");
        }
        if (reason.length() > MAX_REASON_CHARS) {
            reason = reason.substring(0, MAX_REASON_CHARS) + "...";
        }
        // The model's number is a hint, not a fact: keep it in range, default to "unsure".
        double confidence =
                node.path("confidence").isNumber() ? node.path("confidence").asDouble() : 0.5;
        confidence = Math.max(0, Math.min(1, confidence));
        return new Explanation(label, reason, confidence, 1, null);
    }
}
