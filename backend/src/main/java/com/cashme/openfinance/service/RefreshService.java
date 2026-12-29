package com.cashme.openfinance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.cashme.openfinance.client.PluggyClient;
import com.cashme.openfinance.client.PluggyClient.PluggyException;
import com.cashme.openfinance.domain.entity.BankConnection;
import com.cashme.openfinance.domain.enums.ConnectionStatus;
import com.cashme.openfinance.repository.BankConnectionRepository;

/**
 * Pede à Pluggy que busque cada banco de novo em horários fixos do dia (spec 007, US-02). São 6 por dia, que, com a
 * atualização automática da Pluggy, cabem no limite mensal do Open Finance (240 leituras de transações por conta). O
 * resultado chega pelo webhook de sempre.
 */
@Service
public class RefreshService {

    private static final Logger log = LoggerFactory.getLogger(RefreshService.class);

    private final BankConnectionRepository connections;
    private final PluggyClient pluggy;

    public RefreshService(BankConnectionRepository connections, PluggyClient pluggy) {
        this.connections = connections;
        this.pluggy = pluggy;
    }

    @Scheduled(cron = "${cashme.pluggy.refresh-cron:0 0 8,11,14,17,20,23 * * *}", zone = "America/Sao_Paulo")
    public void scheduled() {
        refreshAll();
    }

    /**
     * Pede a atualização de cada conexão que não precisa de reconexão. Uma recusa por ser cedo demais (409) ou uma
     * falha não impede as outras; a próxima tentativa é no próximo horário. Devolve quantas a Pluggy aceitou.
     */
    public int refreshAll() {
        int accepted = 0;
        int tooSoon = 0;
        int failed = 0;
        for (BankConnection c : connections.findAll()) {
            if (c.getStatus() == ConnectionStatus.NEEDS_RECONNECT) {
                continue;
            }
            try {
                if (pluggy.updateItem(c.getPluggyItemId())) {
                    accepted++;
                } else {
                    tooSoon++;
                }
            } catch (PluggyException e) {
                failed++;
                log.warn("Atualização da conexão {} não foi pedida: {}", c.getId(), e.getMessage());
            }
        }
        if (accepted + tooSoon + failed > 0) {
            log.info("Atualização pedida à Pluggy: {} aceitas, {} cedo demais, {} com falha", accepted, tooSoon,
                    failed);
        }
        return accepted;
    }
}
