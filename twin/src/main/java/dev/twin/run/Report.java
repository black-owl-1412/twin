package dev.twin.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.twin.diff.DiffGroup;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * What one twin run found, written as {@code report.json}.
 *
 * @param differences the number of individual differences, before grouping
 */
public record Report(
        String runId,
        String baseline,
        String candidate,
        int files,
        int differences,
        double durationSeconds,
        List<DiffGroup> groups) {

    public void write(Path path) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(path.toFile(), this);
    }
}
