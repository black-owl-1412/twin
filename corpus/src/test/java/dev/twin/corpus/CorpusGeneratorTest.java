package dev.twin.corpus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.twin.payment.domain.BusinessCalendar;
import dev.twin.payment.domain.ExecutionDates;
import dev.twin.payment.domain.FeeCalculator;
import dev.twin.payment.domain.PaymentProcessor;
import dev.twin.payment.domain.PaymentProperties;
import dev.twin.payment.domain.ProcessingResult;
import dev.twin.payment.domain.RejectReason;
import dev.twin.payment.domain.Status;
import dev.twin.payment.domain.TransferResult;
import dev.twin.payment.domain.TransferValidator;
import dev.twin.payment.store.ProcessedMessages;
import dev.twin.payment.xml.Pain001Parser;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

class CorpusGeneratorTest {

    private static List<GeneratedFile> corpus;

    @BeforeAll
    static void generateOnce() {
        corpus = new CorpusGenerator(42).generate(1000);
    }

    @Test
    void sameSeedGivesTheSameBytes(@TempDir Path first, @TempDir Path second) throws Exception {
        CorpusWriter.write(new CorpusGenerator(42).generate(1000), 42, first);
        CorpusWriter.write(new CorpusGenerator(42).generate(1000), 42, second);

        assertThat(hashes(first)).hasSize(1001).isEqualTo(hashes(second)); // 1000 files + manifest
    }

    @Test
    void differentSeedsGiveDifferentFiles() {
        var other = new CorpusGenerator(43).generate(1000);
        long same = 0;
        for (int i = 0; i < corpus.size(); i++) {
            if (corpus.get(i).xml().equals(other.get(i).xml())) {
                same++;
            }
        }
        assertThat(same).isZero();
    }

    @Test
    void hasTheDocumentedMix() {
        Map<String, Long> counts =
                corpus.stream().collect(Collectors.groupingBy(GeneratedFile::scenario, Collectors.counting()));

        assertThat(counts.get("large-batch")).isEqualTo(5);
        assertThat(counts.get("valid")).isEqualTo(695);
        for (String family : CorpusGenerator.EDGE_FAMILIES) {
            assertThat(counts.get(family)).as(family).isGreaterThanOrEqualTo(5);
        }
    }

    @Test
    void manifestListsEveryFileInOrder() {
        String manifest = CorpusWriter.manifest(corpus, 42);
        assertThat(manifest).contains("\"seed\": 42", "\"count\": 1000");
        assertThat(manifest.lines().filter(l -> l.contains("\"file\"")).count()).isEqualTo(1000);
        assertThat(manifest)
                .contains("{\"file\": \"0001.xml\", \"scenario\": \""
                        + corpus.getFirst().scenario());
    }

    @Test
    void everyFileParses() {
        var parser = new Pain001Parser();
        for (GeneratedFile file : corpus) {
            var parsed = parser.parse(file.xml().getBytes(StandardCharsets.UTF_8));
            assertThat(parsed.messageId()).isEqualTo(file.messageId());
        }
    }

    /**
     * Replays the corpus in order through the payment service's real rules and configuration, and checks that each
     * scenario gets the outcome it was designed for. Only the database is replaced, by an in-memory set.
     */
    @Test
    void everyScenarioHasItsIntendedOutcome() throws IOException {
        var processor = paymentProcessor();
        var parser = new Pain001Parser();
        for (GeneratedFile file : corpus) {
            var result =
                    processor.process(parser.parse(file.xml().getBytes(StandardCharsets.UTF_8)), file.receivedAt());
            checkOutcome(file, result);
        }
    }

    private static void checkOutcome(GeneratedFile file, ProcessingResult result) {
        List<RejectReason> reasons =
                result.transfers().stream().map(TransferResult::reason).toList();
        String what = file.name() + " (" + file.scenario() + "), reasons " + reasons;
        List<Status> statuses =
                result.transfers().stream().map(TransferResult::status).toList();
        switch (file.scenario()) {
            case "valid", "large-batch", "iban-formatting", "bic-lengths", "half-cent-fee" ->
                assertThat(result.groupStatus()).as(what).isEqualTo(Status.ACCP);
            case "fee-min-max" ->
                assertThat(result.transfers().subList(0, 4))
                        .as(what)
                        .extracting(TransferResult::fee)
                        .containsExactly(
                                new BigDecimal("5.00"),
                                new BigDecimal("5.00"),
                                new BigDecimal("75.00"),
                                new BigDecimal("75.00"));
            case "iban-checksum", "iban-length" -> assertThat(reasons).as(what).contains(RejectReason.AC01);
            case "bic-invalid" -> assertThat(reasons).as(what).contains(RejectReason.RC01);
            case "currency-not-allowed" -> assertThat(reasons).as(what).contains(RejectReason.AM03);
            case "jpy-decimals", "amount-zero", "amount-decimals" ->
                assertThat(reasons).as(what).contains(RejectReason.AM12);
            case "amount-max" -> {
                assertThat(reasons).as(what).contains(RejectReason.AM12);
                assertThat(statuses)
                        .as(what + ": exactly the maximum is accepted")
                        .contains(Status.ACCP);
            }
            case "weekend-date", "holiday-date", "past-date" ->
                assertThat(reasons).as(what).contains(RejectReason.DT01);
            case "far-future" -> {
                assertThat(reasons).as(what).contains(RejectReason.DT01);
                assertThat(statuses)
                        .as(what + ": up to a year ahead is accepted")
                        .contains(Status.ACCP);
            }
            case "cutoff-winter-before" -> assertFirstExecutesOn(result, LocalDate.of(2026, 3, 27), what);
            case "cutoff-winter-at" -> assertFirstExecutesOn(result, LocalDate.of(2026, 3, 30), what);
            case "cutoff-summer-before" -> assertFirstExecutesOn(result, LocalDate.of(2026, 3, 30), what);
            case "cutoff-summer-at" -> assertFirstExecutesOn(result, LocalDate.of(2026, 3, 31), what);
            case "duplicate-msgid" -> assertThat(result.groupReason()).as(what).isEqualTo(RejectReason.AM05);
            case "ctrlsum-mismatch" -> assertThat(result.groupReason()).as(what).isEqualTo(RejectReason.AM10);
            case "nboftxs-mismatch" -> assertThat(result.groupReason()).as(what).isEqualTo(RejectReason.AM18);
            default -> throw new AssertionError("no expectation for scenario " + file.scenario());
        }
    }

    private static void assertFirstExecutesOn(ProcessingResult result, LocalDate expected, String what) {
        assertThat(result.groupStatus()).as(what).isEqualTo(Status.ACCP);
        assertThat(result.transfers().getFirst().executionDate()).as(what).isEqualTo(expected);
    }

    /** The real rules, configured from payment-service's own application.yml. */
    private static PaymentProcessor paymentProcessor() throws IOException {
        var yaml = new YamlPropertySourceLoader().load("payment-service", new ClassPathResource("application.yml"));
        PaymentProperties properties = new Binder(ConfigurationPropertySources.from(yaml))
                .bind("payment", PaymentProperties.class)
                .get();

        Set<String> seen = new HashSet<>();
        ProcessedMessages store = mock(ProcessedMessages.class);
        when(store.recordIfNew(anyString(), any())).thenAnswer(call -> seen.add(call.getArgument(0)));

        return new PaymentProcessor(
                store,
                new TransferValidator(properties),
                new ExecutionDates(properties, new BusinessCalendar(properties)),
                new FeeCalculator(properties));
    }

    private static Map<String, String> hashes(Path dir) throws Exception {
        Map<String, String> result = new HashMap<>();
        try (var files = Files.list(dir)) {
            for (Path path : files.toList()) {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
                result.put(path.getFileName().toString(), HexFormat.of().formatHex(digest));
            }
        }
        return result;
    }
}
