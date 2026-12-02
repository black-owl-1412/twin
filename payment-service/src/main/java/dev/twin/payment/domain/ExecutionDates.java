package dev.twin.payment.domain;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import org.springframework.stereotype.Component;

/**
 * Decides when a batch executes, or why its requested date is rejected (DT01).
 *
 * <p>"Now" comes from the injected {@link Clock}, converted to the cut-off zone (Europe/Paris). Using the server's
 * default zone instead would move the cut-off by one or two hours in a container running on UTC.
 */
@Component
public class ExecutionDates {

    private final Clock clock;
    private final PaymentProperties properties;
    private final BusinessCalendar calendar;

    public ExecutionDates(Clock clock, PaymentProperties properties, BusinessCalendar calendar) {
        this.clock = clock;
        this.properties = properties;
        this.calendar = calendar;
    }

    /** Either an effective execution date, or a rejection. */
    public record Decision(LocalDate effectiveDate, RejectReason rejection) {

        static Decision executeOn(LocalDate date) {
            return new Decision(date, null);
        }

        static Decision reject() {
            return new Decision(null, RejectReason.DT01);
        }

        public boolean rejected() {
            return rejection != null;
        }
    }

    public Decision decide(LocalDate requested) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(properties.cutoffZone()));
        LocalDate today = now.toLocalDate();

        if (requested.isBefore(today) || requested.isAfter(today.plusYears(1)) || !calendar.isBusinessDay(requested)) {
            return Decision.reject();
        }
        // Same-day execution only before the cut-off: 15:59:59 is in time, 16:00:00 is not.
        boolean pastCutoff = !now.toLocalTime().isBefore(properties.cutoffTime());
        if (requested.equals(today) && pastCutoff) {
            return Decision.executeOn(calendar.nextBusinessDay(today));
        }
        return Decision.executeOn(requested);
    }
}
