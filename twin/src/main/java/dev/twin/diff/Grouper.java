package dev.twin.diff;

import dev.twin.diff.DiffGroup.Sample;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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
        Map<String, List<Difference>> membersById = new HashMap<>();
        byKey.forEach((key, members) -> {
            membersById.put(id(key), members);
            Difference first = members.getFirst();
            List<Sample> samples = members.stream()
                    .limit(SAMPLES)
                    .map(d -> new Sample(
                            d.file(), d.path(), d.before(), d.after(), context.contextFor(d.file(), d.path())))
                    .toList();
            int files = (int) members.stream().map(Difference::file).distinct().count();
            groups.add(new DiffGroup(
                    id(key),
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
        return clustered(groups, membersById);
    }

    /**
     * One change in the code usually shows up in several fields of the same transactions: a transfer that is now
     * rejected gets a new status, a reason code and a reason text, and loses its fee. Groups whose differences sit on
     * exactly the same transactions form one cluster, explained in one model call. A file-level group (such as
     * {@code GrpSts}) joins the first transaction cluster that covers all its files.
     *
     * <p>Only exact matches merge: a looser rule ("these transactions are a subset of those") could fold a real
     * regression into a bigger intended change and hide it.
     *
     * <p>Clusters come out biggest first, each with its groups biggest first.
     */
    private static List<DiffGroup> clustered(List<DiffGroup> groups, Map<String, List<Difference>> membersById) {
        Map<Set<String>, String> byTransactions = new HashMap<>();
        Map<String, Set<String>> filesOfCluster = new LinkedHashMap<>();
        Map<Set<String>, String> byFiles = new HashMap<>();
        Map<String, String> clusterOf = new HashMap<>();
        for (DiffGroup g : groups) {
            Set<String> transactions = transactions(membersById.get(g.id()));
            if (transactions != null) {
                String cluster = byTransactions.computeIfAbsent(transactions, t -> g.id());
                clusterOf.put(g.id(), cluster);
                filesOfCluster.computeIfAbsent(cluster, c -> new TreeSet<>()).addAll(files(membersById.get(g.id())));
            }
        }
        for (DiffGroup g : groups) {
            if (!clusterOf.containsKey(g.id())) {
                Set<String> files = files(membersById.get(g.id()));
                String cluster = filesOfCluster.entrySet().stream()
                        .filter(e -> e.getValue().containsAll(files))
                        .map(Map.Entry::getKey)
                        .findFirst()
                        .orElseGet(() -> byFiles.computeIfAbsent(files, f -> g.id()));
                clusterOf.put(g.id(), cluster);
            }
        }
        Map<String, Integer> rank = new HashMap<>();
        for (DiffGroup g : groups) {
            rank.putIfAbsent(clusterOf.get(g.id()), rank.size());
        }
        return groups.stream()
                .map(g -> new DiffGroup(
                        g.id(),
                        clusterOf.get(g.id()),
                        g.pathPattern(),
                        g.kind(),
                        g.valuePattern(),
                        g.count(),
                        g.files(),
                        g.samples()))
                .sorted(Comparator.comparingInt((DiffGroup g) -> rank.get(g.cluster()))) // stable: keeps size order
                .toList();
    }

    /** The transactions these differences sit on ("file#OrgnlPmtInfAndSts[1]/TxInfAndSts[2]"), or null if any is
     * not on a transaction. */
    private static Set<String> transactions(List<Difference> members) {
        Set<String> keys = new TreeSet<>();
        for (Difference d : members) {
            int at = d.path().indexOf("TxInfAndSts[");
            if (at < 0) {
                return null;
            }
            keys.add(d.file() + "#" + d.path().substring(0, d.path().indexOf(']', at) + 1));
        }
        return keys;
    }

    private static Set<String> files(List<Difference> members) {
        Set<String> files = new TreeSet<>();
        members.forEach(d -> files.add(d.file()));
        return files;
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
