package com.cashme.openfinance.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cashme.openfinance.dtos.OpenFinanceDtos.WebhookAck;
import com.cashme.openfinance.service.WebhookService;

import io.swagger.v3.oas.annotations.Hidden;

/**
 * Recebe os avisos da Pluggy. Público (sem JWT), protegido pelo header {@code X-Webhook-Secret} cadastrado no painel
 * da Pluggy (D-05). Só grava e responde 200, bem dentro do prazo da Pluggy. Fora do OpenAPI: não é contrato do web
 * nem do iOS.
 */
@Hidden
@RestController
@RequestMapping("/api/webhooks")
public class PluggyWebhookController {

    private final WebhookService webhooks;

    public PluggyWebhookController(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/pluggy")
    public WebhookAck receive(@RequestHeader(name = "X-Webhook-Secret", required = false) String secret,
            @RequestBody String body) {
        webhooks.receive(secret, body);
        return new WebhookAck(true);
    }
}
