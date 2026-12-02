package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Valid example data. Each test changes only the field it is about. */
final class TestData {

    static final String DEBTOR_IBAN = "FR7630006000011234567890189";
    static final String CREDITOR_IBAN = "DE89370400440532013000";

    static final PaymentProperties PROPERTIES = new PaymentProperties(
            Map.of("EUR", 2, "USD", 2, "GBP", 2, "CHF", 2, "JPY", 0),
            new BigDecimal("1000000.00"),
            LocalTime.of(16, 0),
            ZoneId.of("Europe/Paris"),
            List.of(LocalDate.of(2026, 4, 3), LocalDate.of(2026, 4, 6), LocalDate.of(2026, 5, 1)),
            Map.of(
                    "EUR", rule("0", "0.00", "0.00", "1.50"),
                    "USD", rule("0.0015", "5.00", "75.00", "0"),
                    "GBP", rule("0.0015", "5.00", "75.00", "0"),
                    "CHF", rule("0.0015", "5.00", "75.00", "0"),
                    "JPY", rule("0.0015", "700", "10000", "0")));

    private static FeeCalculator.FeeRule rule(String rate, String min, String max, String urgent) {
        return new FeeCalculator.FeeRule(
                new BigDecimal(rate), new BigDecimal(min), new BigDecimal(max), new BigDecimal(urgent));
    }

    private TestData() {}

    static Transfer transfer(String amount, String currency) {
        return new Transfer(
                "E2E-1", new BigDecimal(amount), currency, "Muster GmbH", CREDITOR_IBAN, "DEUTDEFF", "Invoice 1");
    }

    static Transfer transfer() {
        return transfer("100.00", "EUR");
    }

    static Transfer transferTo(String creditorIban, String creditorBic) {
        return new Transfer(
                "E2E-1", new BigDecimal("100.00"), "EUR", "Muster GmbH", creditorIban, creditorBic, "Invoice 1");
    }

    static PaymentBatch batch(LocalDate executionDate, boolean urgent, Transfer... transfers) {
        return new PaymentBatch(
                "PMT-1", executionDate, urgent, "ACME SAS", DEBTOR_IBAN, "BNPAFRPPXXX", List.of(transfers));
    }

    static PaymentBatch batch(Transfer... transfers) {
        return batch(LocalDate.of(2026, 3, 3), false, transfers);
    }

    static PaymentBatch batchFrom(String debtorIban, String debtorBic) {
        return new PaymentBatch(
                "PMT-1", LocalDate.of(2026, 3, 3), false, "ACME SAS", debtorIban, debtorBic, List.of(transfer()));
    }
}
