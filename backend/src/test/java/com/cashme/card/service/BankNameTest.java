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
    void achaOBancoNoNomeDoCartao() {
        assertThat(BankName.inCardName("Cartão Físico Nubank")).isEqualTo("Nubank");
        assertThat(BankName.inCardName("cartao virtual NUBANK")).isEqualTo("Nubank");
        assertThat(BankName.inCardName("Itau Click")).isEqualTo("Itaú");
        assertThat(BankName.inCardName("C6 black")).isEqualTo("C6 Bank");
    }

    @Test
    void naoAdivinhaOBanco() {
        assertThat(BankName.inCardName("Cartão principal")).isNull();
        assertThat(BankName.inCardName("Cartão internacional")).isNull();
        assertThat(BankName.inCardName("Nubank e Itaú")).isNull();
        assertThat(BankName.inCardName(null)).isNull();
    }

    @Test
    void vazioNaoEBanco() {
        assertThat(BankName.key(null)).isNull();
        assertThat(BankName.key("  ")).isNull();
    }
}
