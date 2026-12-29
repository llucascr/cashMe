package com.cashme.openfinance.client;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Cliente HTTP da API da Pluggy (D-01 do plano 002: {@code RestClient}, sem o SDK Java). A API key (válida por 2 h) fica
 * em memória e é renovada 5 minutos antes de vencer.
 */
@Component
public class PluggyHttpClient implements PluggyClient {

    private static final Duration API_KEY_TTL = Duration.ofHours(2);
    private static final Duration RENEW_BEFORE = Duration.ofMinutes(5);

    private final PluggyProperties props;
    private final Clock clock;
    private final RestClient http;

    private String apiKey;
    private Instant apiKeyExpiresAt = Instant.EPOCH;

    public PluggyHttpClient(PluggyProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
        // o cliente do JDK, porque o HttpURLConnection não faz PATCH (atualização do item, spec 007)
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().baseUrl(baseUrl()).requestFactory(factory).build();
    }

    @Override
    public String createConnectToken(String clientUserId, String itemId) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (itemId != null) {
            body.put("itemId", itemId);
        }
        // o clientUserId precisa ir dentro de options: na raiz a Pluggy o descarta
        body.put("options", Map.of("clientUserId", clientUserId));
        TokenResponse res = call(() -> http.post().uri("/connect_token").header("X-API-KEY", apiKey())
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(TokenResponse.class));
        return res.accessToken();
    }

    @Override
    public PluggyItem getItem(String itemId) {
        return call(() -> http.get().uri("/items/{id}", itemId).header("X-API-KEY", apiKey()).retrieve()
                .body(PluggyItem.class));
    }

    @Override
    public void deleteItem(String itemId) {
        try {
            http.delete().uri("/items/{id}", itemId).header("X-API-KEY", apiKey()).retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
                throw new PluggyException("Pluggy recusou a remoção do item: HTTP " + e.getStatusCode().value(), e);
            }
        } catch (RestClientException e) {
            throw new PluggyException("Falha ao falar com a Pluggy", e);
        }
    }

    @Override
    public boolean updateItem(String itemId) {
        try {
            http.patch().uri("/items/{id}", itemId).header("X-API-KEY", apiKey())
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of()).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return false;
            }
            throw new PluggyException("Pluggy recusou a atualização do item: HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new PluggyException("Falha ao falar com a Pluggy", e);
        }
    }

    @Override
    public List<PluggyAccount> listAccounts(String itemId) {
        AccountPage page = call(() -> http.get().uri(b -> b.path("/accounts").queryParam("itemId", itemId).build())
                .header("X-API-KEY", apiKey()).retrieve().body(AccountPage.class));
        return page.results() == null ? List.of() : page.results();
    }

    @Override
    public List<PluggyTransaction> listTransactions(String accountId) {
        List<PluggyTransaction> all = new ArrayList<>();
        // a primeira página vem por accountId; as seguintes, pela query string pronta que a Pluggy devolve em "next"
        TransactionPage page = call(() -> http.get()
                .uri(b -> b.path("/v2/transactions").queryParam("accountId", accountId).build())
                .header("X-API-KEY", apiKey()).retrieve().body(TransactionPage.class));
        while (true) {
            if (page.results() != null) {
                all.addAll(page.results());
            }
            String next = page.next();
            if (next == null || next.isBlank()) {
                return all;
            }
            URI uri = URI.create(baseUrl() + "/v2/transactions" + (next.startsWith("?") ? next : "?" + next));
            page = call(() -> http.get().uri(uri).header("X-API-KEY", apiKey()).retrieve()
                    .body(TransactionPage.class));
        }
    }

    @Override
    public List<PluggyBill> listBills(String accountId) {
        List<PluggyBill> all = new ArrayList<>();
        for (int number = 1;; number++) {
            int wanted = number;
            BillPage page = call(() -> http.get()
                    .uri(b -> b.path("/bills").queryParam("accountId", accountId).queryParam("page", wanted).build())
                    .header("X-API-KEY", apiKey()).retrieve().body(BillPage.class));
            if (page.results() != null) {
                all.addAll(page.results());
            }
            if (page.totalPages() == null || number >= page.totalPages()) {
                return all;
            }
        }
    }

    private String baseUrl() {
        return props.baseUrl() == null || props.baseUrl().isBlank() ? "https://api.pluggy.ai" : props.baseUrl();
    }

    private synchronized String apiKey() {
        Instant now = clock.instant();
        if (apiKey == null || !now.isBefore(apiKeyExpiresAt.minus(RENEW_BEFORE))) {
            AuthResponse res = call(() -> http.post().uri("/auth").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("clientId", props.clientId(), "clientSecret", props.clientSecret())).retrieve()
                    .body(AuthResponse.class));
            apiKey = res.apiKey();
            apiKeyExpiresAt = now.plus(API_KEY_TTL);
        }
        return apiKey;
    }

    private <T> T call(java.util.function.Supplier<T> request) {
        try {
            T body = request.get();
            if (body == null) {
                throw new PluggyException("Resposta vazia da Pluggy", null);
            }
            return body;
        } catch (RestClientResponseException e) {
            // só o status: o corpo pode trazer dados do usuário
            throw new PluggyException("Pluggy respondeu HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new PluggyException("Falha ao falar com a Pluggy", e);
        }
    }

    record AuthResponse(String apiKey) {
    }

    record TokenResponse(String accessToken) {
    }

    record AccountPage(List<PluggyAccount> results) {
    }

    record BillPage(List<PluggyBill> results, Integer totalPages) {
    }

    record TransactionPage(List<PluggyTransaction> results, String next) {
    }
}
