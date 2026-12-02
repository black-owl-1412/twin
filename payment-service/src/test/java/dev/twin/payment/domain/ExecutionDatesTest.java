package dev.twin.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ExecutionDatesTest {

    private static ExecutionDates at(String utcInstant) {
        Clock clock = Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC);
        return new ExecutionDates(clock, TestData.PROPERTIES, new BusinessCalendar(TestData.PROPERTIES));
    }

    private static LocalDate date(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    @Test
    void futureBusinessDayExecutesAsRequested() {
        var decision = at("2026-03-02T09:00:00Z").decide(date(3, 4));
        assertThat(decision.rejected()).isFalse();
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 4));
    }

    @Test
    void rejectsPastDatesWeekendsHolidaysAndDatesMoreThanAYearAhead() {
        var dates = at("2026-03-02T09:00:00Z");
        assertThat(dates.decide(date(3, 1)).rejection()).isEqualTo(RejectReason.DT01); // yesterday
        assertThat(dates.decide(date(3, 7)).rejection()).isEqualTo(RejectReason.DT01); // Saturday
        assertThat(dates.decide(date(4, 3)).rejection()).isEqualTo(RejectReason.DT01); // Good Friday
        assertThat(dates.decide(LocalDate.of(2027, 3, 3)).rejection()).isEqualTo(RejectReason.DT01);
        assertThat(dates.decide(LocalDate.of(2027, 3, 2)).rejected()).isFalse(); // exactly one year ahead
    }

    // Before 29 March 2026 Paris is UTC+1, so the 16:00 cut-off is 15:00 UTC.

    @Test
    void sameDayBeforeCutoffInWinterTime() {
        var decision = at("2026-03-27T14:59:59Z").decide(date(3, 27)); // 15:59:59 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 27));
    }

    @Test
    void sameDayAtCutoffMovesToNextBusinessDayInWinterTime() {
        var decision = at("2026-03-27T15:00:00Z").decide(date(3, 27)); // 16:00:00 in Paris, a Friday
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 30)); // the following Monday
    }

    // From 29 March 2026 Paris is UTC+2, so the cut-off is 14:00 UTC. A cut-off computed in UTC would be wrong here.

    @Test
    void sameDayBeforeCutoffInSummerTime() {
        var decision = at("2026-03-30T13:59:59Z").decide(date(3, 30)); // 15:59:59 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 30));
    }

    @Test
    void sameDayAtCutoffMovesToNextBusinessDayInSummerTime() {
        var decision = at("2026-03-30T14:00:00Z").decide(date(3, 30)); // 16:00:00 in Paris
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 31));
    }

    @Test
    void todayIsJudgedInParisNotInUtc() {
        // 23:30 UTC on 2 March is already 00:30 on 3 March in Paris: 2 March is now in the past.
        var dates = at("2026-03-02T23:30:00Z");
        assertThat(dates.decide(date(3, 2)).rejected()).isTrue();
        assertThat(dates.decide(date(3, 3)).effectiveDate()).isEqualTo(date(3, 3));
    }

    @Test
    void cutoffOnlyAffectsSameDayRequests() {
        var decision = at("2026-03-02T17:00:00Z").decide(date(3, 3)); // after cut-off, but for tomorrow
        assertThat(decision.effectiveDate()).isEqualTo(date(3, 3));
    }
}
