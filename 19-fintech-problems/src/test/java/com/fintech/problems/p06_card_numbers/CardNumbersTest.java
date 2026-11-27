package com.fintech.problems.p06_card_numbers;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardNumbersTest {

    @ParameterizedTest
    @CsvSource({
            "4111 1111 1111 1111, true, VISA",
            "5555555555554444, true, MASTERCARD",
            "2223003122003222, true, MASTERCARD",
            "378282246310005, true, AMEX",
            "4111111111111112, false, VISA",
            "6011111111111117, true, UNKNOWN"})
    void luhnAndBrand(String pan, boolean valid, CardNumbers.Brand brand) {
        assertThat(CardNumbers.luhn(pan)).isEqualTo(valid);
        assertThat(CardNumbers.brand(pan)).isEqualTo(brand);
    }

    @Test
    void maskingAndInputValidation() {
        assertThat(CardNumbers.mask("4111-1111-1111-1111")).isEqualTo("411111******1111");
        assertThat(CardNumbers.mask("378282246310005")).isEqualTo("378282*****0005");
        assertThatThrownBy(() -> CardNumbers.luhn("4111abcd")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CardNumbers.luhn("12345")).isInstanceOf(IllegalArgumentException.class);
    }
}
