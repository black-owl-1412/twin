package dev.twin.run;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Groups a reviewer approved as the new baseline, kept in a JSON file in the repository ({@code
 * twin-approvals.json}). A file, not a database: an approval is then a reviewed, versioned change like any other,
 * and CI reads it without a database. Groups are matched by their stable id (a hash of field, kind and value
 * pattern), so an approval keeps working in later runs.
 */
public final class Approvals {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private Approvals() {}

    /** The approved group ids; an absent file means none. */
    public static Set<String> read(Path file) throws IOException {
        Set<String> ids = new LinkedHashSet<>();
        if (file == null || !Files.exists(file)) {
            return ids;
        }
        for (JsonNode entry : JSON.readTree(file.toFile()).path("approved")) {
            ids.add(entry.path("id").asText());
        }
        return ids;
    }

    /** Adds one approval, keeping a readable description of what was approved. Approving twice changes nothing. */
    public static void add(Path file, ReportGroup group, String note) throws IOException {
        ObjectNode root = Files.exists(file) ? (ObjectNode) JSON.readTree(file.toFile()) : JSON.createObjectNode();
        ArrayNode approved = root.has("approved") ? (ArrayNode) root.get("approved") : root.putArray("approved");
        for (JsonNode entry : approved) {
            if (entry.path("id").asText().equals(group.id())) {
                return;
            }
        }
        approved.addObject()
                .put("id", group.id())
                .put("field", group.pathPattern())
                .put("change", group.kind() + " " + group.valuePattern())
                .put("note", note)
                .put("approvedAt", Instant.now().toString());
        JSON.writeValue(file.toFile(), root);
    }
}
