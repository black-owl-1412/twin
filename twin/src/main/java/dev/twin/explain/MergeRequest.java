package dev.twin.explain;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What the explainer knows about the merge request: its code diff and its ticket text, nothing else. In the
 * benchmark, the expected label sits next to these files and is never read here.
 */
public record MergeRequest(String diff, String ticket) {

    public static MergeRequest fromFiles(Path diff, Path ticket) throws IOException {
        return new MergeRequest(
                Files.readString(diff, StandardCharsets.UTF_8), Files.readString(ticket, StandardCharsets.UTF_8));
    }
}
