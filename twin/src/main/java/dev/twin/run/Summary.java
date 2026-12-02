package dev.twin.run;

import dev.twin.diff.DiffGroup.Sample;
import java.util.ArrayList;
import java.util.List;

/**
 * The Markdown text posted on the merge request ({@code summary.md}).
 *
 * <p>The model's reasons are untrusted text going into a comment that people read, so they are made inert: no
 * table breaks, no HTML, no {@code @mentions} that would notify someone.
 */
public final class Summary {

    private Summary() {}

    public static String markdown(Report report) {
        List<String> lines = new ArrayList<>();
        lines.add(
                report.verdict().equals(Report.REGRESSION)
                        ? "## Twin: probable regression"
                        : "## Twin: no regression found");
        lines.add("");
        lines.add(String.format(
                "Replayed %d payment files through the last release and this merge request: %d differences in %d"
                        + " groups. Labels by `%s`.",
                report.files(), report.differences(), report.groups().size(), report.model()));
        if (report.groups().isEmpty()) {
            lines.add("");
            lines.add("Both versions produced the same status reports for every file.");
            return String.join("\n", lines) + "\n";
        }
        lines.add("");
        lines.add("| Label | Field | Change | Count | Reason |");
        lines.add("|---|---|---|---|---|");
        for (ReportGroup g : report.groups()) {
            lines.add("| "
                    + String.join(
                            " | ",
                            label(g),
                            "`" + cell(g.pathPattern()) + "`",
                            cell(g.kind().name().toLowerCase() + ": " + g.valuePattern()),
                            String.valueOf(g.count()),
                            cell(g.reason()))
                    + " |");
        }
        lines.add("");
        lines.add("<details><summary>Examples</summary>");
        lines.add("");
        for (ReportGroup g : report.groups()) {
            lines.add("**`" + cell(g.pathPattern()) + "`**");
            for (Sample s : g.samples()) {
                lines.add("- " + cell(s.file()) + ": `" + cell(String.valueOf(s.before())) + "` → `"
                        + cell(String.valueOf(s.after())) + "` ("
                        + cell(s.context().toString()) + ")");
            }
            lines.add("");
        }
        lines.add("</details>");
        return String.join("\n", lines) + "\n";
    }

    private static String label(ReportGroup g) {
        return switch (g.label()) {
            case "probable_regression" -> "**probable regression**";
            case "unexplained" -> "**unexplained** (counts as regression)";
            case "intended_change" -> "intended change";
            default -> g.label();
        };
    }

    /** One table cell of untrusted text. */
    static String cell(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r", " ")
                .replace("\n", " ")
                .replace("|", "\\|")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("@", "@​") // a zero-width space after @ means no one is notified
                .replace("`", "'");
    }
}
