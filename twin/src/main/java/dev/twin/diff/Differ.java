package dev.twin.diff;

import dev.twin.diff.Difference.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Compares two flattened reports of the same input file, field by field. */
public final class Differ {

    private Differ() {}

    /** Differences in report order: the baseline's fields first, then fields only the candidate has. */
    public static List<Difference> diff(String file, Map<String, String> baseline, Map<String, String> candidate) {
        List<Difference> differences = new ArrayList<>();
        baseline.forEach((path, before) -> {
            String after = candidate.get(path);
            if (after == null) {
                differences.add(new Difference(file, path, Kind.REMOVED, before, null));
            } else if (!Objects.equals(before, after)) {
                differences.add(new Difference(file, path, Kind.CHANGED, before, after));
            }
        });
        candidate.forEach((path, after) -> {
            if (!baseline.containsKey(path)) {
                differences.add(new Difference(file, path, Kind.ADDED, null, after));
            }
        });
        return differences;
    }
}
