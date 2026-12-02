package dev.twin.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BusinessCalendarTest {

    private final BusinessCalendar calendar = new BusinessCalendar(TestData.PROPERTIES);

    @Test
    void weekdaysAreBusinessDays() {
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 3, 2))).isTrue(); // Monday
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 3, 6))).isTrue(); // Friday
    }

    @Test
    void weekendsAndHolidaysAreNot() {
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 3, 7))).isFalse(); // Saturday
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 3, 8))).isFalse(); // Sunday
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 4, 3))).isFalse(); // Good Friday
    }

    @Test
    void nextBusinessDaySkipsWeekendsAndHolidays() {
        assertThat(calendar.nextBusinessDay(LocalDate.of(2026, 3, 2))).isEqualTo(LocalDate.of(2026, 3, 3));
        assertThat(calendar.nextBusinessDay(LocalDate.of(2026, 3, 6))).isEqualTo(LocalDate.of(2026, 3, 9));
        // Thursday before Easter: Friday and Monday are holidays, so Tuesday.
        assertThat(calendar.nextBusinessDay(LocalDate.of(2026, 4, 2))).isEqualTo(LocalDate.of(2026, 4, 7));
    }
}
