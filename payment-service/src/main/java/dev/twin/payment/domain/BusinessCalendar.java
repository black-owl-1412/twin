package dev.twin.payment.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Business days: Monday to Friday, except the configured holidays. */
@Component
public class BusinessCalendar {

    private final Set<LocalDate> holidays;

    public BusinessCalendar(PaymentProperties properties) {
        this.holidays = Set.copyOf(properties.holidays());
    }

    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY && !holidays.contains(date);
    }

    /** The first business day strictly after {@code date}. */
    public LocalDate nextBusinessDay(LocalDate date) {
        LocalDate next = date.plusDays(1);
        while (!isBusinessDay(next)) {
            next = next.plusDays(1);
        }
        return next;
    }
}
