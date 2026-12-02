package dev.twin.payment.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.twin.payment.domain.Transfer;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class Pain001ParserTest {

    private final Pain001Parser parser = new Pain001Parser();

    static byte[] fixture(String name) {
        try (InputStream in = Pain001ParserTest.class.getResourceAsStream("/pain001/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void readsHeaderBatchAndTransfer() {
        var file = parser.parse(fixture("single-transfer.xml"));

        assertThat(file.messageId()).isEqualTo("MSG-0001");
        assertThat(file.numberOfTransactions()).isEqualTo("1");
        assertThat(file.controlSum()).isEqualByComparingTo("1250.50");

        var batch = file.batches().getFirst();
        assertThat(batch.paymentInformationId()).isEqualTo("PMT-0001");
        assertThat(batch.requestedExecutionDate()).isEqualTo(LocalDate.of(2026, 3, 3));
        assertThat(batch.urgent()).isFalse();
        assertThat(batch.debtorIban()).isEqualTo("FR7630006000011234567890189");
        assertThat(batch.debtorBic()).isEqualTo("BNPAFRPPXXX");

        Transfer tx = batch.transfers().getFirst();
        assertThat(tx.endToEndId()).isEqualTo("E2E-0001");
        assertThat(tx.currency()).isEqualTo("EUR");
        assertThat(tx.creditorIban()).isEqualTo("DE89370400440532013000");
        assertThat(tx.creditorBic()).isEqualTo("DEUTDEFF");
        assertThat(tx.creditorName()).isEqualTo("Muster GmbH");
        assertThat(tx.remittanceInformation()).isEqualTo("Invoice 2026-118");
    }

    @Test
    void keepsTheExactScaleOfAmounts() {
        var transfers = parser.parse(fixture("two-batches.xml")).transfers();

        // 100.00 and 500 are equal in value to 100 and 500.00, but the scale matters:
        // it decides whether an amount has too many decimals for its currency.
        assertThat(transfers.get(0).amount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(transfers.get(1).amount()).isEqualTo(new BigDecimal("500"));
        assertThat(transfers.get(1).amount().scale()).isZero();
    }

    @Test
    void readsSeveralBatchesAndPriority() {
        var file = parser.parse(fixture("two-batches.xml"));

        assertThat(file.batches()).hasSize(2);
        assertThat(file.batches().get(0).urgent()).isTrue();
        assertThat(file.batches().get(1).urgent()).isFalse();
        assertThat(file.transfers()).extracting(Transfer::endToEndId).containsExactly("E2E-A1", "E2E-A2", "E2E-B1");
    }

    @Test
    void rejectsAFileWithoutAnAmount() {
        assertThatThrownBy(() -> parser.parse(fixture("missing-amount.xml")))
                .isInstanceOf(InvalidPain001Exception.class)
                .hasMessageContaining("InstdAmt");
    }

    @Test
    void rejectsSomethingThatIsNotXml() {
        assertThatThrownBy(() -> parser.parse("hello".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidPain001Exception.class);
    }
}
