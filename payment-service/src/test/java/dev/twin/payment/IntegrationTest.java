package dev.twin.payment;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for tests that start the whole application against a real Postgres in Docker. All subclasses share one
 * Spring context and one container (same configuration = same cached context), so the container starts once.
 */
// Configured like a twin run: a fixed clock, and replay mode so tests can set each file's receipt time.
@SpringBootTest(properties = {"payment.clock.fixed=2026-03-02T10:00:00Z", "payment.replay.enabled=true"})
@AutoConfigureMockMvc
@Import(IntegrationTest.Postgres.class)
public abstract class IntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Postgres {
        /** {@code @ServiceConnection} points the datasource at this container; no URL or password to configure. */
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgres() {
            return new PostgreSQLContainer<>("postgres:17-alpine");
        }
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Each test starts with no file received, so tests don't depend on each other's MsgIds. */
    @BeforeEach
    void forgetProcessedMessages() {
        jdbc.update("DELETE FROM processed_message");
    }
}
