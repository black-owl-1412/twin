package dev.twin.payment.domain;

import static dev.twin.payment.domain.TestData.batch;
import static dev.twin.payment.domain.TestData.batchFrom;
import static dev.twin.payment.domain.TestData.transfer;
import static dev.twin.payment.domain.TestData.transferTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TransferValidatorTest {

    private final TransferValidator validator = new TransferValidator(TestData.PROPERTIES);

    private Optional<RejectReason> check(Transfer transfer) {
        return validator.validate(batch(transfer), transfer);
    }

    @Test
    void acceptsAValidTransfer() {
        assertThat(check(transfer())).isEmpty();
    }

    @Test
    void rejectsABadCreditorOrDebtorIban() {
        assertThat(check(transferTo("DE89370400440532013001", "DEUTDEFF"))).contains(RejectReason.AC01);
        var badDebtor = batchFrom("FR7630006000011234567890188", "BNPAFRPPXXX");
        assertThat(validator.validate(badDebtor, transfer())).contains(RejectReason.AC01);
    }

    @Test
    void rejectsABadCreditorOrDebtorBic() {
        assertThat(check(transferTo(TestData.CREDITOR_IBAN, "DEUTDE"))).contains(RejectReason.RC01);
        var badDebtor = batchFrom(TestData.DEBTOR_IBAN, "bnpafrpp");
        assertThat(validator.validate(badDebtor, transfer())).contains(RejectReason.RC01);
    }

    @Test
    void reportsTheAccountBeforeTheBank() {
        // Both the IBAN and the BIC are wrong: the order of checks says AC01.
        assertThat(check(transferTo("DE00000000000000000000", "??"))).contains(RejectReason.AC01);
    }

    @ParameterizedTest
    @CsvSource({"SEK", "XXX", "eur", "''"})
    void rejectsCurrenciesOutsideTheAllowlist(String currency) {
        assertThat(check(transfer("100.00", currency))).contains(RejectReason.AM03);
    }

    @ParameterizedTest
    @CsvSource({
        "0.01, EUR", // smallest positive amount
        "1000000.00, EUR", // exactly the maximum
        "100, EUR", // no decimals is fine
        "1500, JPY",
        "1500.00, JPY", // trailing zeros are not real decimals
        "99.9, USD"
    })
    void acceptsAmountsOnTheValidSideOfEachBoundary(String amount, String currency) {
        assertThat(check(transfer(amount, currency))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "0.00, EUR", // zero
        "-5.00, EUR", // negative
        "1000000.01, EUR", // one cent above the maximum
        "10.001, EUR", // three decimals for a two-decimal currency
        "1500.5, JPY" // decimals for a zero-decimal currency
    })
    void rejectsAmountsOnTheInvalidSideOfEachBoundary(String amount, String currency) {
        assertThat(check(transfer(amount, currency))).contains(RejectReason.AM12);
    }
}
