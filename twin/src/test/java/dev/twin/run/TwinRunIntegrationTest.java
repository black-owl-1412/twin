package dev.twin.run;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.corpus.CorpusGenerator;
import dev.twin.corpus.CorpusWriter;
import dev.twin.diff.DiffGroup;
import dev.twin.diff.Difference.Kind;
import dev.twin.run.TwinRunner.Target;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.images.builder.ImageFromDockerfile;

/**
 * Real twin runs: Docker containers, the real corpus, the real service. Slow (about a minute per run) but they are
 * the proof that the whole chain works.
 */
class TwinRunIntegrationTest {

    @TempDir
    static Path corpus;

    private static String image;

    @BeforeAll
    static void setUp() throws Exception {
        CorpusWriter.write(new CorpusGenerator(42).generate(1000), 42, corpus);
        image = paymentServiceImage();
    }

    /** The jar built earlier in this Maven run, in a small JRE image (the release Dockerfile builds from source). */
    private static String paymentServiceImage() throws Exception {
        Path jar;
        try (var files = Files.list(Path.of("../payment-service/target"))) {
            jar = files.filter(p -> p.getFileName().toString().endsWith("-exec.jar"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("build payment-service first: ./mvnw verify"));
        }
        return new ImageFromDockerfile("twin-test/payment-service", false)
                .withFileFromPath("app.jar", jar)
                .withDockerfileFromBuilder(b -> b.from("eclipse-temurin:21-jre")
                        .copy("app.jar", "/app.jar")
                        .entryPoint("java", "-Xmx256m", "-jar", "/app.jar")
                        .build())
                .get();
    }

    @Test
    void anImageTwinnedWithItselfHasNoDifferences() throws IOException, InterruptedException {
        Report report = new TwinRunner().run(Target.of(image), Target.of(image), corpus);

        assertThat(report.files()).isEqualTo(1000);
        // Proves the normalisation is complete: nothing but generated ids and timestamps varies between runs.
        assertThat(report.differences()).isZero();
        assertThat(report.groups()).isEmpty();
    }

    @Test
    void aFeeChangeShowsUpAsExactlyTheFeeGroup() throws IOException, InterruptedException {
        // USD fees go from 0.15 % to 0.20 %; nothing else changes.
        var candidate = new Target(image, List.of("--payment.fees.USD.rate=0.0020"));

        Report report = new TwinRunner().run(Target.of(image), candidate, corpus);

        assertThat(report.groups()).hasSize(1);
        DiffGroup fees = report.groups().getFirst();
        assertThat(fees.pathPattern()).isEqualTo("OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt");
        assertThat(fees.kind()).isEqualTo(Kind.CHANGED);
        assertThat(fees.valuePattern()).isEqualTo("<number> → <number> (higher)");
        assertThat(fees.samples())
                .hasSize(3)
                .allSatisfy(s -> assertThat(s.context()).containsEntry("currency", "USD"));
        assertThat(report.differences()).isEqualTo(fees.count());
    }
}
