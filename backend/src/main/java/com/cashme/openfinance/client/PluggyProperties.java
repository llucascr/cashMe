package com.cashme.openfinance.client;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração da Pluggy, lida das variáveis {@code PLUGGY_*} (veja o {@code application.yml}). Nenhum valor real fica
 * no repositório: sem client id e secret, o Open Finance fica desligado.
 */
@ConfigurationProperties("cashme.pluggy")
public record PluggyProperties(
        String clientId,
        String clientSecret,
        String webhookSecret,
        boolean includeSandbox,
        String baseUrl,
        Duration processDelay) {

    /** Há credenciais para falar com a Pluggy. */
    public boolean enabled() {
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
    }

    /** Há um segredo combinado para os avisos (webhooks). Sem ele, todo aviso é recusado. */
    public boolean webhookEnabled() {
        return webhookSecret != null && !webhookSecret.isBlank();
    }
}
