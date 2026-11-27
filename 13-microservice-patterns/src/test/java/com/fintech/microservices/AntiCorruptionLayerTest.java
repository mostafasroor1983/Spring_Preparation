package com.fintech.microservices;

import com.fintech.microservices.p02_payments.p03_acl.CoreBankingAntiCorruptionLayer;
import com.fintech.microservices.p02_payments.p03_acl.LegacyCoreBanking;
import com.fintech.microservices.p02_payments.p01_domain.Account;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AntiCorruptionLayerTest {

    private final CoreBankingAntiCorruptionLayer acl = new CoreBankingAntiCorruptionLayer(new LegacyCoreBanking());

    @Test
    void translatesLegacyShapesIntoTheDomainModel() {
        Account a = acl.findAccount("ACC-123").orElseThrow();
        assertThat(a.id()).isEqualTo("ACC-123");
        assertThat(a.currency()).isEqualTo(Currency.getInstance("EUR"));     // numeric 978
        assertThat(a.balance()).isEqualByComparingTo("125.50");              // 12550 minor units, 2 digits
        assertThat(a.balance().scale()).isEqualTo(2);
        assertThat(a.status()).isEqualTo(Account.Status.ACTIVE);
        assertThat(a.openedOn()).isEqualTo(LocalDate.of(2019, 3, 1));
    }

    @Test
    void respectsCurrencyMinorUnits() {
        Account jpy = acl.findAccount("ACC-777").orElseThrow();
        assertThat(jpy.currency().getCurrencyCode()).isEqualTo("JPY");
        assertThat(jpy.balance()).isEqualByComparingTo("150000");            // JPY has no minor unit
        assertThat(jpy.status()).isEqualTo(Account.Status.FROZEN);
    }

    @Test
    void rejectsCorruptLegacyDataAtTheBoundary() {
        assertThatThrownBy(() -> acl.findAccount("ACC-999")).isInstanceOf(CoreBankingAntiCorruptionLayer.LegacyDataException.class)
                .hasMessageContaining("001");
        assertThatThrownBy(() -> acl.findAccount("IBAN-DE00")).isInstanceOf(IllegalArgumentException.class);
        assertThat(acl.findAccount("ACC-5")).isEmpty();
    }
}
