package dev.twin.payment.domain;

import static dev.twin.payment.domain.TestData.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FeeCalculatorTest {

    private final FeeCalculator calculator = new FeeCalculator(TestData.PROPERTIES);

    private BigDecimal fee(String amount, String currency, boolean urgent) {
        return calculator.fee(transfer(amount, currency), urgent);
    }

    @Test
    void euroTransfersAreFree() {
        assertThat(fee("2500.00", "EUR", false)).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void urgentEuroTransfersPayTheSurcharge() {
        assertThat(fee("2500.00", "EUR", true)).isEqualTo(new BigDecimal("1.50"));
    }

    @ParameterizedTest
    @CsvSource({
        "1000.00, 5.00", // 1.50 is below the minimum
        "3333.33, 5.00", // 4.999995 is still below the minimum
        "10000.00, 15.00", // 0.15 %
        "50000.00, 75.00", // exactly the maximum
        "900000.00, 75.00" // 1350.00 is capped at the maximum
    })
    void otherCurrenciesPayAPercentageBetweenMinAndMax(String amount, String expectedFee) {
        assertThat(fee(amount, "USD", false)).isEqualTo(new BigDecimal(expectedFee));
    }

    @Test
    void roundsExactHalvesToTheEvenCent() {
        assertThat(fee("8230.00", "GBP", false)).isEqualTo(new BigDecimal("12.34")); // 12.345
        assertThat(fee("8250.00", "GBP", false)).isEqualTo(new BigDecimal("12.38")); // 12.375
        assertThat(fee("8210.00", "GBP", false)).isEqualTo(new BigDecimal("12.32")); // 12.315
    }

    @Test
    void yenFeesHaveNoDecimals() {
        assertThat(fee("1000000", "JPY", false)).isEqualTo(new BigDecimal("1500"));
        assertThat(fee("1000", "JPY", false)).isEqualTo(new BigDecimal("700")); // minimum
    }

    @Test
    void refusesToStartWhenAnAcceptedCurrencyHasNoFeeRule() {
        var properties = new PaymentProperties(
                Map.of("EUR", 2, "SEK", 2),
                TestData.PROPERTIES.maxAmount(),
                TestData.PROPERTIES.cutoffTime(),
                TestData.PROPERTIES.cutoffZone(),
                TestData.PROPERTIES.holidays(),
                TestData.PROPERTIES.fees());
        assertThatThrownBy(() -> new FeeCalculator(properties)).hasMessageContaining("SEK");
    }
}
