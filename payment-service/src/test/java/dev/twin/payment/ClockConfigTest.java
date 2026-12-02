package dev.twin.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ClockConfigTest {

    private final ClockConfig config = new ClockConfig();

    @Test
    void fixedClockWhenConfigured() {
        assertThat(config.clock("2026-03-02T10:00:00Z").instant()).isEqualTo(Instant.parse("2026-03-02T10:00:00Z"));
    }

    @Test
    void realClockByDefault() {
        assertThat(config.clock("").instant()).isAfter(Instant.parse("2026-01-01T00:00:00Z"));
    }
}
