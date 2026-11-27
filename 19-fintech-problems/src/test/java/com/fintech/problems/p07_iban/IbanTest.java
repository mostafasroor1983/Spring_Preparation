package com.fintech.problems.p07_iban;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class IbanTest {

    @ParameterizedTest
    @ValueSource(strings = {"GB82 WEST 1234 5698 7654 32", "DE89370400440532013000", "AE070331234567890123456", "nl91abna0417164300", "FR1420041010050500013M02606"})
    void validIbans(String iban) {
        assertThat(Iban.isValid(iban)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GB82WEST12345698765433", "GB82WEST1234569876543", "XX82WEST12345698765432", "GB82WEST1234569876543!", ""})
    void invalidIbans(String iban) {
        assertThat(Iban.isValid(iban)).isFalse();
    }

    @Test
    void transpositionOfAdjacentDigitsIsCaught() {
        assertThat(Iban.isValid("GB82WEST12345698765423")).isFalse();
    }

    @Test
    void generatesCheckDigitsAndFormats() {
        assertThat(Iban.withCheckDigits("GB", "WEST12345698765432")).isEqualTo("GB82WEST12345698765432");
        assertThat(Iban.isValid(Iban.withCheckDigits("DE", "370400440532013000"))).isTrue();
        assertThat(Iban.format("GB82WEST12345698765432")).isEqualTo("GB82 WEST 1234 5698 7654 32");
    }
}
