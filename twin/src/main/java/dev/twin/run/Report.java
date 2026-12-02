package dev.twin.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * What one twin run found, written as {@code report.json}.
 *
 * @param model the model that labelled the groups, or "none" for the no-LLM baseline
 * @param differences the number of individual differences, before grouping
 * @param verdict {@code probable_regression} if any group blocks the merge, otherwise {@code pass}
 */
public record Report(
        String runId,
        String baseline,
        String candidate,
        String model,
        int files,
        int differences,
        String verdict,
        double replaySeconds,
        double explainSeconds,
        List<ReportGroup> groups) {

    public static final String PASS = "pass";
    public static final String REGRESSION = "probable_regression";

    static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public static String verdictOf(List<ReportGroup> groups) {
        return groups.stream().anyMatch(ReportGroup::blocks) ? REGRESSION : PASS;
    }

    public void write(Path path) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        JSON.writeValue(path.toFile(), this);
    }

    public static Report read(Path path) throws IOException {
        return JSON.readValue(path.toFile(), Report.class);
    }
}
