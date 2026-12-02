package dev.twin.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "payment.clock.fixed=2026-03-02T10:00:00Z")
class ClockConfigTest {

    @Autowired
    Clock clock;

    @Test
    void fixedClockComesFromConfiguration() {
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-03-02T10:00:00Z"));
    }

    @Test
    void realClockByDefault() {
        assertThat(new ClockConfig().clock("").instant()).isAfter(Instant.parse("2026-01-01T00:00:00Z"));
    }
}
