package dev.twin.run;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/** The corpus's {@code manifest.json}: which files to replay, in which order, with which receipt time. */
public record Manifest(long seed, int count, List<Entry> files) {

    public record Entry(String file, String scenario, String msgId, Instant receivedAt) {}

    public static Manifest read(Path path) throws IOException {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .readValue(path.toFile(), Manifest.class);
    }
}
