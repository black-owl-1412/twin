package dev.twin.diff;

import dev.twin.diff.DiffGroup.Sample;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Groups differences so that one change in the code becomes one group, not hundreds of lines: 214 fee differences
 * become "{@code OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt}, changed, {@code <number> → <number> (higher)}".
 *
 * <p>Numbers and dates are reduced to their shape plus a direction, so all fee increases share a group, while a fee
 * decrease hiding behind an intended increase gets a group of its own. Codes and other text are kept as they are:
 * {@code ACCP → RJCT} and {@code ACCP → PART} are different changes.
 */
public final class Grouper {

    /** Finds the input fields behind a difference, for the samples. */
    @FunctionalInterface
    public interface ContextLookup {
        Map<String, String> contextFor(String file, String path);
    }

    private static final int SAMPLES = 3;
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final String EXEC_DATE = "EXEC_DATE=";

    private Grouper() {}

    public static List<DiffGroup> group(List<Difference> differences, ContextLookup context) {
        Map<String, List<Difference>> byKey = new LinkedHashMap<>();
        for (Difference d : differences) {
            String key = Paths.pattern(d.path()) + "|" + d.kind() + "|" + valuePattern(d);
            byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(d);
        }
        List<DiffGroup> groups = new ArrayList<>();
        byKey.forEach((key, members) -> {
            Difference first = members.getFirst();
            List<Sample> samples = members.stream()
                    .limit(SAMPLES)
                    .map(d -> new Sample(
                            d.file(), d.path(), d.before(), d.after(), context.contextFor(d.file(), d.path())))
                    .toList();
            int files = (int) members.stream().map(Difference::file).distinct().count();
            groups.add(new DiffGroup(
                    id(key),
                    Paths.pattern(first.path()),
                    first.kind(),
                    valuePattern(first),
                    members.size(),
                    files,
                    samples));
        });
        // Biggest groups first; ties by path so the order never depends on the input order.
        groups.sort(Comparator.comparingInt(DiffGroup::count).reversed().thenComparing(DiffGroup::pathPattern));
        return groups;
    }

    static String valuePattern(Difference d) {
        return switch (d.kind()) {
            case ADDED -> "(none) → " + shape(d.after());
            case REMOVED -> shape(d.before()) + " → (none)";
            case CHANGED -> shape(d.before()) + " → " + shape(d.after()) + direction(d.before(), d.after());
        };
    }

    private static String shape(String value) {
        if (NUMBER.matcher(value).matches()) {
            return "<number>";
        }
        if (DATE.matcher(value).matches()) {
            return "<date>";
        }
        if (value.startsWith(EXEC_DATE)
                && DATE.matcher(value.substring(EXEC_DATE.length())).matches()) {
            return EXEC_DATE + "<date>";
        }
        return value;
    }

    private static String direction(String before, String after) {
        if (NUMBER.matcher(before).matches() && NUMBER.matcher(after).matches()) {
            int c = new BigDecimal(after).compareTo(new BigDecimal(before));
            // 700 -> 700.00 is the same amount written differently: a format change, not a price change.
            return c > 0 ? " (higher)" : c < 0 ? " (lower)" : " (same value, different format)";
        }
        String a = before.replace(EXEC_DATE, "");
        String b = after.replace(EXEC_DATE, "");
        if (DATE.matcher(a).matches() && DATE.matcher(b).matches()) {
            // ISO dates compare correctly as text.
            return b.compareTo(a) > 0 ? " (later)" : " (earlier)";
        }
        return "";
    }

    private static String id(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM has SHA-256
        }
    }
}
