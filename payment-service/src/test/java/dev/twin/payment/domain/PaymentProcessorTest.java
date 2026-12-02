package dev.twin.payment.domain;

import static dev.twin.payment.domain.TestData.batch;
import static dev.twin.payment.domain.TestData.transfer;
import static dev.twin.payment.domain.TestData.transferTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.twin.payment.store.ProcessedMessages;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The pipeline with the database mocked; the real duplicate check is in DuplicateFileIntegrationTest. */
class PaymentProcessorTest {

    // Monday 2 March 2026, 11:00 in Paris.
    private final Clock clock = Clock.fixed(Instant.parse("2026-03-02T10:00:00Z"), ZoneOffset.UTC);
    private final ProcessedMessages processedMessages = mock(ProcessedMessages.class);
    private final PaymentProcessor processor = new PaymentProcessor(
            processedMessages,
            new TransferValidator(TestData.PROPERTIES),
            new ExecutionDates(clock, TestData.PROPERTIES, new BusinessCalendar(TestData.PROPERTIES)),
            new FeeCalculator(TestData.PROPERTIES),
            clock);

    @BeforeEach
    void everyFileIsNew() {
        when(processedMessages.recordIfNew(anyString(), any())).thenReturn(true);
    }

    private static PaymentFile file(String numberOfTransactions, String controlSum, PaymentBatch... batches) {
        return new PaymentFile(
                "MSG-1",
                numberOfTransactions,
                controlSum == null ? null : new BigDecimal(controlSum),
                List.of(batches));
    }

    @Test
    void acceptsAValidFileWithFeesAndExecutionDates() {
        var result =
                processor.process(file("2", "300.00", batch(transfer("100.00", "EUR"), transfer("200.00", "USD"))));

        assertThat(result.groupStatus()).isEqualTo(Status.ACCP);
        assertThat(result.transfers())
                .extracting(TransferResult::fee)
                .containsExactly(new BigDecimal("0.00"), new BigDecimal("5.00"));
        assertThat(result.transfers()).extracting(TransferResult::executionDate).containsOnly(LocalDate.of(2026, 3, 3));
    }

    @Test
    void rejectsADuplicateFile() {
        when(processedMessages.recordIfNew(anyString(), any())).thenReturn(false);

        var result = processor.process(file("1", null, batch(transfer())));

        assertThat(result.groupStatus()).isEqualTo(Status.RJCT);
        assertThat(result.groupReason()).isEqualTo(RejectReason.AM05);
        assertThat(result.transfers()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "0", "one", ""})
    void rejectsAWrongNumberOfTransactions(String declared) {
        var result = processor.process(file(declared, null, batch(transfer())));
        assertThat(result.groupReason()).isEqualTo(RejectReason.AM18);
    }

    @Test
    void acceptsANumberOfTransactionsWithLeadingZeros() {
        assertThat(processor.process(file("01", null, batch(transfer()))).groupStatus())
                .isEqualTo(Status.ACCP);
    }

    @Test
    void rejectsAWrongControlSum() {
        var result = processor.process(file("1", "100.01", batch(transfer("100.00", "EUR"))));
        assertThat(result.groupReason()).isEqualTo(RejectReason.AM10);
    }

    @Test
    void controlSumIsComparedByValueNotScale() {
        assertThat(processor
                        .process(file("1", "100", batch(transfer("100.00", "EUR"))))
                        .groupStatus())
                .isEqualTo(Status.ACCP);
    }

    @Test
    void mixedResultsMakeTheGroupPartial() {
        var bad = transferTo("DE00370400440532013000", "DEUTDEFF");
        var result = processor.process(file("2", null, batch(transfer(), bad)));

        assertThat(result.groupStatus()).isEqualTo(Status.PART);
        assertThat(result.transfers()).extracting(TransferResult::reason).containsExactly(null, RejectReason.AC01);
        assertThat(result.transfers().get(1).fee()).isNull();
    }

    @Test
    void aBadDateRejectsEveryTransferOfTheBatch() {
        var saturday = batch(LocalDate.of(2026, 3, 7), false, transfer(), transfer());
        var result = processor.process(file("2", null, saturday));

        assertThat(result.groupStatus()).isEqualTo(Status.RJCT);
        assertThat(result.transfers()).extracting(TransferResult::reason).containsOnly(RejectReason.DT01);
    }

    @Test
    void urgentBatchesPayTheSurcharge() {
        var urgent = batch(LocalDate.of(2026, 3, 3), true, transfer());
        assertThat(processor
                        .process(file("1", null, urgent))
                        .transfers()
                        .getFirst()
                        .fee())
                .isEqualTo(new BigDecimal("1.50"));
    }
}
