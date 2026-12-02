package dev.twin.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class BicTest {

    @ParameterizedTest
    @ValueSource(strings = {"DEUTDEFF", "BNPAFRPPXXX", "NWBKGB2L", "ABNANL2A", "CAIXESBB123"})
    void acceptsEightAndElevenCharacterBics(String bic) {
        assertThat(Bic.isValid(bic)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "DEUTDEF", // 7 characters
                "DEUTDEFF1", // 9 characters
                "DEUTDEFF12", // 10 characters
                "DEUTDEFF1234", // 12 characters
                "DEU1DEFF", // digit in the bank code
                "DEUTD3FF", // digit in the country code
                "deutdeff", // lower case
                "DEUT DEFF"
            })
    void rejectsOtherFormats(String bic) {
        assertThat(Bic.isValid(bic)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsMissingBics(String bic) {
        assertThat(Bic.isValid(bic)).isFalse();
    }
}
