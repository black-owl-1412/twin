package dev.twin.diff;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small helpers for flattened paths such as {@code OrgnlPmtInfAndSts[2]/TxInfAndSts[1]/TxSts}. */
public final class Paths {

    private static final Pattern INDEX = Pattern.compile("\\[\\d+]");

    private Paths() {}

    /** {@code A[2]/B[1]/C -> A/B/C}: the path as configured in the ignore list. */
    public static String withoutIndices(String path) {
        return INDEX.matcher(path).replaceAll("");
    }

    /** {@code A[2]/B[1]/C -> A[*]/B[*]/C}: the same field in every transaction, used to group differences. */
    public static String pattern(String path) {
        return INDEX.matcher(path).replaceAll("[*]");
    }

    /** The 1-based index after {@code element} in {@code path}, or 0 if the path does not go through it. */
    public static int indexOf(String path, String element) {
        Matcher m = Pattern.compile("(?:^|/)" + Pattern.quote(element) + "\\[(\\d+)]")
                .matcher(path);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
