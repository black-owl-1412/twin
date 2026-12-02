package dev.twin.diff;

import dev.twin.diff.Difference.Kind;
import java.util.List;
import java.util.Map;

/**
 * Differences that are "the same change": same field (indices replaced by {@code *}), same kind, same value pattern.
 *
 * @param id stable across runs (a hash of the key), so a reviewer's approval applies to the next run too
 * @param files how many input files contain at least one of these differences
 * @param samples the first three differences, each with its input context
 */
public record DiffGroup(
        String id, String pathPattern, Kind kind, String valuePattern, int count, int files, List<Sample> samples) {

    /** @param context key fields of the input that produced this difference (amount, currency, dates...) */
    public record Sample(String file, String path, String before, String after, Map<String, String> context) {}
}
