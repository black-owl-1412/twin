package dev.twin.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ExecutionDatesTest {

    private final ExecutionDates dates =
            new ExecutionDates(TestData.PROPERTIES, new BusinessCalendar(TestData.PROPERTIES));

    private ExecutionDates.Decision decide(LocalDate requested, String receivedAtUtc) {
        return dates.decide(requested, Instant.parse(receivedAtUtc));
    }

    private static LocalDate date(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    @Test
    void futureBusinessDayExecutesAsRequested() {
        var decision = decide(date(3, 4), "2026-03-02T09:00:00Z");
        assertThat(decision.rejected()).isFalse();
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 4));
    }

    @Test
    void rejectsPastDatesWeekendsHolidaysAndDatesMoreThanAYearAhead() {
        assertThat(decide(date(3, 1), "2026-03-02T09:00:00Z").rejection()).isEqualTo(RejectReason.DT01); // yesterday
        assertThat(decide(date(3, 7), "2026-03-02T09:00:00Z").rejection()).isEqualTo(RejectReason.DT01); // Saturday
        assertThat(decide(date(4, 3), "2026-03-02T09:00:00Z").rejection()).isEqualTo(RejectReason.DT01); // Good Friday
        assertThat(decide(LocalDate.of(2027, 3, 3), "2026-03-02T09:00:00Z").rejection())
                .isEqualTo(RejectReason.DT01);
        assertThat(decide(LocalDate.of(2027, 3, 2), "2026-03-02T09:00:00Z").rejected())
                .isFalse(); // exactly one year ahead
    }

    // Before 29 March 2026 Paris is UTC+1, so the 16:00 cut-off is 15:00 UTC.

    @Test
    void sameDayBeforeCutoffInWinterTime() {
        var decision = decide(date(3, 27), "2026-03-27T14:59:59Z"); // 15:59:59 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 27));
    }

    @Test
    void sameDayAtCutoffMovesToNextBusinessDayInWinterTime() {
        var decision = decide(date(3, 27), "2026-03-27T15:00:00Z"); // 16:00:00 in Paris, a Friday
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 30)); // the following Monday
    }

    // From 29 March 2026 Paris is UTC+2, so the cut-off is 14:00 UTC. A cut-off computed in UTC would be wrong here.

    @Test
    void sameDayBeforeCutoffInSummerTime() {
        var decision = decide(date(3, 30), "2026-03-30T13:59:59Z"); // 15:59:59 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 30));
    }

    @Test
    void sameDayAtCutoffMovesToNextBusinessDayInSummerTime() {
        var decision = decide(date(3, 30), "2026-03-30T14:00:00Z"); // 16:00:00 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 31));
    }

    @Test
    void todayIsJudgedInParisNotInUtc() {
        // 23:30 UTC on 2 March is already 00:30 on 3 March in Paris: 2 March is now in the past.
        assertThat(decide(date(3, 2), "2026-03-02T23:30:00Z").rejected()).isTrue();
        assertThat(decide(date(3, 3), "2026-03-02T23:30:00Z").effectiveDate()).isEqualTo(date(3, 3));
    }

    @Test
    void cutoffOnlyAffectsSameDayRequests() {
        var decision = decide(date(3, 3), "2026-03-02T17:00:00Z"); // after cut-off, but for tomorrow
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 3));
    }
}
