package dev.twin.diff;

import dev.twin.diff.Difference.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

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
        // An attribute of an element that appeared or disappeared says nothing new: "the fee is gone" already covers
        // "the fee's currency is gone", and keeping it would split one change into one group per currency.
        Set<String> appearedOrGone = differences.stream()
                .filter(d -> d.kind() != Kind.CHANGED)
                .map(Difference::path)
                .collect(Collectors.toSet());
        differences.removeIf(d -> d.kind() != Kind.CHANGED
                && d.path().contains("/@")
                && appearedOrGone.contains(d.path().substring(0, d.path().lastIndexOf("/@"))));
        return differences;
    }
}
