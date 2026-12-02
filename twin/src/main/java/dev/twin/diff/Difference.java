package dev.twin.diff;

/**
 * One field that differs between the baseline's and the candidate's report for the same input file.
 *
 * @param before the baseline value, null when the field was added
 * @param after the candidate value, null when the field was removed
 */
public record Difference(String file, String path, Kind kind, String before, String after) {

    public enum Kind {
        ADDED,
        REMOVED,
        CHANGED
    }
}
