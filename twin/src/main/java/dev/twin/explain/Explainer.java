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

    /**
     * What the ticket asks for, read once per merge request before any difference is shown.
     *
     * @param behaviourChange false for technical work (refactoring, cleanup, style): then any difference in the
     *     reports is a regression, a rule the code applies, not the model
     */
    public record TicketReading(boolean behaviourChange, String asks, int attempts) {}

    /** Turns a reply into a value, or says what is wrong with it. */
    @FunctionalInterface
    private interface Parser<T> {
        T parse(String reply) throws InvalidReply;
    }

    private record Answer<T>(T value, int attempts, String error) {}

    /** One question, validated, retried once with the validation error. A null value means two failures. */
    private <T> Answer<T> ask(String system, String user, Parser<T> parser) throws InterruptedException {
        String error = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            String message = error == null
                    ? user
                    : user + "\n\nYour previous reply was invalid (" + error + "). Reply with the JSON object only.";
            try {
                return new Answer<>(parser.parse(llm.complete(system, message)), attempt, null);
            } catch (LlmException | InvalidReply e) {
                error = e.getMessage();
            }
        }
        return new Answer<>(null, 2, error);
    }

    public Explanation explain(List<DiffGroup> cluster, String mrDiff, String ticket) throws InterruptedException {
        Answer<Explanation> a = ask(Prompt.SYSTEM, Prompt.user(cluster, mrDiff, ticket), this::parse);
        if (a.value() == null) {
            return new Explanation(UNEXPLAINED, "The model gave no valid answer.", 0, 2, a.error());
        }
        Explanation e = a.value();
        return new Explanation(e.label(), e.reason(), e.confidence(), a.attempts(), null);
    }

    /** @return null if the model gave no valid answer twice; the caller then asks about each change as usual */
    public TicketReading readTicket(String ticket) throws InterruptedException {
        Answer<TicketReading> a = ask(Prompt.TICKET_SYSTEM, Prompt.ticketUser(ticket), this::parseTicket);
        return a.value() == null
                ? null
                : new TicketReading(a.value().behaviourChange(), a.value().asks(), a.attempts());
    }

    TicketReading parseTicket(String reply) throws InvalidReply {
        JsonNode node = object(reply);
        if (!node.path("behaviour_change").isBoolean()) {
            throw new InvalidReply("behaviour_change must be true or false");
        }
        String asks = node.path("asks").asText("").strip();
        if (asks.isEmpty()) {
            throw new InvalidReply("asks is missing");
        }
        return new TicketReading(node.path("behaviour_change").asBoolean(), truncate(asks), 1);
    }

    private JsonNode object(String reply) throws InvalidReply {
        JsonNode node;
        try {
            node = json.readTree(reply);
        } catch (IOException e) {
            throw new InvalidReply("not JSON");
        }
        if (node == null || !node.isObject()) {
            throw new InvalidReply("not a JSON object");
        }
        return node;
    }

    private static String truncate(String text) {
        return text.length() > MAX_REASON_CHARS ? text.substring(0, MAX_REASON_CHARS) + "..." : text;
    }

    Explanation parse(String reply) throws InvalidReply {
        JsonNode node = object(reply);
        String label = node.path("label").asText("");
        if (!LABELS.contains(label)) {
            throw new InvalidReply(
                    "label must be \"intended_change\" or \"probable_regression\", got \"" + label + "\"");
        }
        String reason = node.path("reason").asText("").strip();
        if (reason.isEmpty()) {
            throw new InvalidReply("reason is missing");
        }
        reason = truncate(reason);
        // The model's number is a hint, not a fact: keep it in range, default to "unsure".
        double confidence =
                node.path("confidence").isNumber() ? node.path("confidence").asDouble() : 0.5;
        confidence = Math.max(0, Math.min(1, confidence));
        return new Explanation(label, reason, confidence, 1, null);
    }
}
