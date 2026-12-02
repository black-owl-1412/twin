package dev.twin.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IbanTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                // Published example IBANs, one per country.
                "FR7630006000011234567890189",
                "DE89370400440532013000",
                "ES9121000418450200051332",
                "IT60X0542811101000000123456",
                "NL91ABNA0417164300",
                "BE68539007547034",
                "GB82WEST12345698765432"
            })
    void acceptsValidIbans(String iban) {
        assertThat(Iban.isValid(iban)).isTrue();
    }

    @Test
    void acceptsSpacesAndLowerCase() {
        assertThat(Iban.isValid("FR76 3000 6000 0112 3456 7890 189")).isTrue();
        assertThat(Iban.isValid("gb82west12345698765432")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "FR7630006000011234567890188", // last digit changed: checksum fails
                "DE8937040044053201300", // one character short for Germany
                "DE893704004405320130000", // one character too long
                "XX89370400440532013000", // unknown country
                "DE89-3704-0044-0532-013000", // punctuation is not allowed
                "DE8"
            })
    void rejectsInvalidIbans(String iban) {
        assertThat(Iban.isValid(iban)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsMissingIbans(String iban) {
        assertThat(Iban.isValid(iban)).isFalse();
    }

    @Test
    void normalisesForStorageAndComparison() {
        assertThat(Iban.normalise(" fr76 3000 6000 0112 3456 7890 189")).isEqualTo("FR7630006000011234567890189");
    }
}
