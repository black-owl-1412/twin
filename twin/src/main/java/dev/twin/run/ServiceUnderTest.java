package dev.twin.run;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * One payment-service version with its own empty Postgres, on a private Docker network. Testcontainers handles
 * ports, the wait for the health check, and cleanup if twin crashes.
 *
 * <p>Both twins get the same fixed clock and replay mode, so the only thing that differs between them is the image
 * (and, in tests, extra configuration arguments).
 */
public final class ServiceUnderTest implements AutoCloseable {

    /** "Now" for both twins: Monday 2 March 2026, 11:00 in Paris. Each file's own receipt time overrides it. */
    static final String FIXED_CLOCK = "2026-03-02T10:00:00Z";

    private final Network network = Network.newNetwork();
    private final PostgreSQLContainer<?> database;
    private final GenericContainer<?> service;

    /** @param extraArgs appended to the service's command line, e.g. {@code --payment.fees.USD.rate=0.002} */
    public ServiceUnderTest(String image, List<String> extraArgs) {
        database = new PostgreSQLContainer<>("postgres:17-alpine")
                .withNetwork(network)
                .withNetworkAliases("db");
        service = new GenericContainer<>(image)
                .withNetwork(network)
                .withEnv("DB_URL", "jdbc:postgresql://db:5432/" + database.getDatabaseName())
                .withEnv("DB_USER", database.getUsername())
                .withEnv("DB_PASSWORD", database.getPassword())
                .withEnv("PAYMENT_CLOCK_FIXED", FIXED_CLOCK)
                .withEnv("PAYMENT_REPLAY_ENABLED", "true")
                .withExposedPorts(8080)
                .waitingFor(
                        Wait.forHttp("/actuator/health").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(2)));
        if (!extraArgs.isEmpty()) {
            service.withCommand(extraArgs.toArray(String[]::new));
        }
    }

    public void start() {
        database.start();
        service.start();
    }

    public URI paymentsUri() {
        return URI.create("http://" + service.getHost() + ":" + service.getMappedPort(8080) + "/payments");
    }

    @Override
    public void close() {
        service.stop();
        database.stop();
        network.close();
    }
}
