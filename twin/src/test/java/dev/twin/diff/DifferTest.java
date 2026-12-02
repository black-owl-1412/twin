package dev.twin.diff;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.Difference.Kind;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DifferTest {

    private static Map<String, String> map(String... pathsAndValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pathsAndValues.length; i += 2) {
            map.put(pathsAndValues[i], pathsAndValues[i + 1]);
        }
        return map;
    }

    @Test
    void identicalReportsHaveNoDifferences() {
        var report = map("A/TxSts", "ACCP", "A/Amt", "5.00");
        assertThat(Differ.diff("f.xml", report, new LinkedHashMap<>(report))).isEmpty();
    }

    @Test
    void detectsChangedRemovedAndAddedFieldsInReportOrder() {
        var baseline = map("Tx[1]/TxSts", "ACCP", "Tx[1]/Amt", "5.00", "Tx[2]/TxSts", "ACCP");
        var candidate = map("Tx[1]/TxSts", "ACCP", "Tx[2]/TxSts", "RJCT", "Tx[2]/Cd", "AC01");

        assertThat(Differ.diff("f.xml", baseline, candidate))
                .containsExactly(
                        new Difference("f.xml", "Tx[1]/Amt", Kind.REMOVED, "5.00", null),
                        new Difference("f.xml", "Tx[2]/TxSts", Kind.CHANGED, "ACCP", "RJCT"),
                        new Difference("f.xml", "Tx[2]/Cd", Kind.ADDED, null, "AC01"));
    }

    @Test
    void anAttributeOfAnElementThatDisappearedIsNotASeparateDifference() {
        var before = Map.of("T[1]/ChrgsInf/Amt", "5.00", "T[1]/ChrgsInf/Amt/@Ccy", "EUR", "T[1]/X/@Ccy", "EUR");
        var after = Map.of("T[1]/X/@Ccy", "USD");

        assertThat(Differ.diff("a.xml", new java.util.TreeMap<>(before), after))
                .extracting(Difference::path)
                .containsExactlyInAnyOrder("T[1]/ChrgsInf/Amt", "T[1]/X/@Ccy");
    }
}
