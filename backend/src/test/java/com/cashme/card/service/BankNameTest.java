package com.cashme.card.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BankNameTest {

    @Test
    void ignoraMaiusculasAcentosEEspacos() {
        assertThat(BankName.key("  ITAÚ ")).isEqualTo("itau");
        assertThat(BankName.key("C6   Bank")).isEqualTo("c6 bank");
        assertThat(BankName.key("nubank")).isEqualTo(BankName.key("Nubank"));
    }

    @Test
    void vazioNaoEBanco() {
        assertThat(BankName.key(null)).isNull();
        assertThat(BankName.key("  ")).isNull();
    }
}
