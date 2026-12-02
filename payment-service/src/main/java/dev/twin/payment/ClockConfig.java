package dev.twin.payment;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The service never calls {@code LocalDate.now()} directly: it asks this clock. In production it is the real time; in
 * tests and twin runs, {@code payment.clock.fixed} freezes it, so the same file always gets the same result.
 */
@Configuration
public class ClockConfig {

    @Bean
    Clock clock(@Value("${payment.clock.fixed:}") String fixedInstant) {
        if (fixedInstant.isBlank()) {
            return Clock.systemUTC();
        }
        return Clock.fixed(Instant.parse(fixedInstant), ZoneOffset.UTC);
    }
}
