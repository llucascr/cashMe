package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.cashme.openfinance.FakePluggyClient;
import com.cashme.openfinance.client.PluggyHttpClient;
import com.cashme.openfinance.client.PluggyProperties;
import com.cashme.openfinance.service.SyncService;
import com.cashme.openfinance.service.WebhookProcessor;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Simulação de compras feitas no banco chegando pela API da Pluggy, de ponta a ponta: uma Pluggy de mentira responde
 * em HTTP com o JSON no formato da documentação (/auth, /items, /accounts, /v2/transactions), o cliente HTTP de
 * verdade lê esse JSON, o aviso entra pelo webhook e o saldo é conferido pela projeção.
 *
 * <p>Relógio parado em 16/12/2026 12:00 de Brasília. Os testes da segunda parte reproduzem os erros do diagnóstico em
 * {@code specs/004-open-finance-compras-nao-chegam} e falhavam antes da correção.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PluggyCompraSimulacaoTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-16T15:00:00Z"), ZoneOffset.UTC);
        }
    }

    static final String SECRET = "segredo-do-webhook";
    static final String ITEM = "6d3ab7d1-0000-4000-8000-000000000001";
    static final String CONTA = "a1b2c3d4-0000-4000-8000-000000000010";
    static final String CARTAO = "a1b2c3d4-0000-4000-8000-000000000020";

    @Autowired
    MockMvc mvc;
    @Autowired
    FakePluggyClient fake;
    @Autowired
    WebhookProcessor processor;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    SyncService sync;

    /** A Pluggy simulada. */
    HttpServer pluggy;
    /** Transações que a Pluggy devolve por conta, no JSON dela. */
    final Map<String, List<String>> transacoes = new LinkedHashMap<>();
    String token;
    String userId;
    /** Pedidos de atualização ({@code PATCH /items}) recebidos e se a Pluggy responde 409. */
    int atualizacoes;
    boolean cedoDemais;

    @BeforeEach
    void sobe() throws Exception {
        fake.reset();
        jdbc.update("delete from pluggy_webhook_event");
        jdbc.update("delete from bank_connection");
        transacoes.clear();
        atualizacoes = 0;
        cedoDemais = false;
        transacoes.put(CONTA, new ArrayList<>());
        transacoes.put(CARTAO, new ArrayList<>());
        novoUsuario();

        pluggy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pluggy.createContext("/", this::responde);
        pluggy.start();
        PluggyProperties props = new PluggyProperties("teste-client-id", "teste-client-secret", SECRET, true,
                "http://127.0.0.1:" + pluggy.getAddress().getPort(), Duration.ofDays(3650));
        fake.delegate = new PluggyHttpClient(props, Clock.systemUTC());
    }

    @AfterEach
    void desce() {
        pluggy.stop(0);
        fake.reset();
    }

    // ------------------------------------------------------------------ o caminho que funciona

    @Test
    @DisplayName("compra no débito chega pelo aviso da Pluggy e baixa o saldo")
    void compraNoDebitoBaixaOSaldo() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        aviso("item/updated");
        ligarConta(nubank);
        assertThat(saldo("2026-12-16")).isEqualTo(100000);

        // compra feita hoje às 11:20 de Brasília
        compra(CONTA, "c1", "2026-12-16T14:20:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        aviso("transactions/created");

        assertThat(outcome("c1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(95410); // 1.000,00 - 45,90
    }

    @Test
    @DisplayName("compra no cartão chega pelo aviso e vira lançamento no cartão")
    void compraNoCartaoViraLancamentoNoCartao() throws Exception {
        String nubank = conta("Nubank", 100000);
        String visa = id(call(post("/api/cards"), """
                {"name":"Visa","limitCents":1000000,"closingDay":3,"dueDay":15,"paymentAccountId":"%s"}"""
                .formatted(nubank)));
        registrar();
        aviso("item/updated");
        call(put("/api/open-finance/accounts/" + contaDoBanco(CARTAO) + "/link"),
                "{\"cardId\":\"%s\"}".formatted(visa)).andExpect(status().isOk());

        compra(CARTAO, "k1", "2026-12-16T13:00:00.000Z", "89.90", "DEBIT", "MERCADO BOM PRECO");
        aviso("transactions/created");

        assertThat(outcome("k1")).isEqualTo("POSTED");
        assertThat(jdbc.queryForObject("""
                select m.card_id::text from bank_transaction t join movement m on m.id = t.movement_id
                where t.pluggy_transaction_id = 'k1'""", String.class)).isEqualTo(visa);
    }

    @Test
    @DisplayName("conta do banco sem ligação: a compra espera e entra quando a conta é ligada")
    void semLigacaoACompraEspera() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        compra(CONTA, "c1", "2026-12-16T14:20:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        aviso("item/updated");

        assertThat(outcome("c1")).isEqualTo("WAITING_LINK");
        assertThat(saldo("2026-12-16")).isEqualTo(100000);

        ligarConta(nubank);
        assertThat(outcome("c1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(95410);
    }

    @Test
    @DisplayName("sem aviso da Pluggy, a rotina de reserva traz a compra feita depois de conectar")
    void rotinaDeReservaTrazACompraSemAviso() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        compra(CONTA, "c1", "2026-12-16T14:20:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        // o aviso da Pluggy se perdeu
        sync.resyncAll();
        assertThat(outcome("c1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(95410);
    }

    @Test
    @DisplayName("faturas e limite do cartão são lidos do JSON da Pluggy, página por página")
    void faturasDoBancoSaoLidas() throws Exception {
        String nubank = conta("Nubank", 100000);
        String visa = id(call(post("/api/cards"), """
                {"name":"Nubank","bank":"Nubank","limitCents":5000,"closingDay":10,"dueDay":20,"paymentAccountId":"%s"}"""
                .formatted(nubank)));
        compra(CARTAO, "k1", "2026-12-16T13:00:00.000Z", "89.90", "DEBIT", "MERCADO BOM PRECO");
        registrar();

        assertThat(jdbc.queryForList("""
                select i.bank_total::text from invoice i where i.card_id = ?::uuid and i.bank_total is not null
                order by i.due_date""", String.class, visa)).containsExactly("100.00", "250.75");
        assertThat(jdbc.queryForMap("""
                select limit_amount::text as limite, bank_available_limit::text as livre, closing_day::int as fecha,
                due_day::int as vence from credit_card where id = ?::uuid""", visa).values().toString())
                .isEqualTo("[10000.00, 9910.10, 3, 15]");
    }

    // ------------------------------------------------------------------ os erros do diagnóstico

    @Test
    @DisplayName("erro 1: ao registrar a conexão, as contas do banco já aparecem para ligar, sem depender do aviso")
    void registrarJaTrazAsContas() throws Exception {
        conta("Nubank", 100000);
        compra(CONTA, "c1", "2026-12-16T14:20:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        String res = registrar().andReturn().getResponse().getContentAsString();
        List<?> contas = JsonPath.read(res, "$.accounts");
        assertThat(contas).as("contas do banco logo depois de conectar").hasSize(2);
        // a compra já está lá, esperando a conta ser ligada
        assertThat(outcome("c1")).isEqualTo("WAITING_LINK");
    }

    @Test
    @DisplayName("erro 2: compra do dia da conexão com data 00:00 UTC (só a data) entra no dia certo")
    void compraComDataSemHoraEntraNoDiaCerto() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        aviso("item/updated");
        ligarConta(nubank);

        // vários bancos do Open Finance mandam só a data: a Pluggy devolve 16/12 00:00 UTC (= 15/12 21:00 em Brasília)
        compra(CONTA, "c1", "2026-12-16T00:00:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        aviso("transactions/created");

        assertThat(jdbc.queryForObject("select occurred_on::text from bank_transaction where pluggy_transaction_id = 'c1'",
                String.class)).isEqualTo("2026-12-16");
        assertThat(outcome("c1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(95410);
    }

    @Test
    @DisplayName("erro 3: uma transação com valor fora do padrão não impede as outras de entrar")
    void transacaoEstranhaNaoDerrubaAsOutras() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        aviso("item/updated");
        ligarConta(nubank);

        compra(CONTA, "c1", "2026-12-16T14:20:00.000Z", "-45.90", "DEBIT", "PADARIA PAO QUENTE");
        compra(CONTA, "c2", "2026-12-16T14:30:00.000Z", "-10.555", "DEBIT", "COMPRA EM DOLAR CONVERTIDA");
        aviso("transactions/created");

        assertThat(outcome("c1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(95410);
        // a transação fora do padrão não foi gravada (dinheiro não é arredondado)
        assertThat(jdbc.queryForObject("select count(*) from bank_transaction where pluggy_transaction_id = 'c2'",
                Long.class)).isZero();
    }

    // ------------------------------------------------------------------ spec 007: pendente na hora

    @Test
    @DisplayName("C1 e C2: compra pendente entra na hora e liquidar não cria outro lançamento")
    void pendenteEntraNaHora() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        pendente("p1", "2026-12-16T13:10:00.000Z", "-9.00", "PADARIA");
        aviso("transactions/created");
        assertThat(outcome("p1")).isEqualTo("POSTED");
        assertThat(saldo("2026-12-16")).isEqualTo(99100);

        sumir("p1");
        compra(CONTA, "p1", "2026-12-16T13:10:00.000Z", "-9.00", "DEBIT", "PADARIA");
        aviso("transactions/updated");
        assertThat(outcome("p1")).isEqualTo("POSTED");
        assertThat(lancamentos()).isEqualTo(1);
        assertThat(saldo("2026-12-16")).isEqualTo(99100);
    }

    @Test
    @DisplayName("C3: compra pendente cancelada some do saldo")
    void pendenteCanceladaSome() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        pendente("p1", "2026-12-16T13:10:00.000Z", "-9.00", "PADARIA");
        aviso("transactions/created");
        assertThat(saldo("2026-12-16")).isEqualTo(99100);

        sumir("p1");
        avisoRemocao("p1");
        assertThat(lancamentos()).isZero();
        assertThat(saldo("2026-12-16")).isEqualTo(100000);
    }

    @Test
    @DisplayName("C5: pendente reconhecida e depois cancelada deixa o lançamento que já existia")
    void canceladaNaoApagaOQueJaExistia() throws Exception {
        String nubank = conta("Nubank", 100000);
        call(post("/api/movements"), """
                {"kind":"EXPENSE","status":"DONE","amountCents":900,"occurredOn":"2026-12-16","accountId":"%s"}"""
                .formatted(nubank)).andExpect(status().isCreated());
        registrar();
        ligarConta(nubank);
        pendente("p1", "2026-12-16T13:10:00.000Z", "-9.00", "PADARIA");
        aviso("transactions/created");
        assertThat(outcome("p1")).isEqualTo("MATCHED");

        sumir("p1");
        avisoRemocao("p1");
        assertThat(lancamentos()).isEqualTo(1);
        assertThat(saldo("2026-12-16")).isEqualTo(99100);
    }

    @Test
    @DisplayName("C6: pendente trocada pela definitiva com outro id fica um lançamento só")
    void pendenteTrocadaPorOutroId() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        pendente("p1", "2026-12-16T13:10:00.000Z", "-9.00", "PADARIA");
        aviso("transactions/created");

        // o usuário muda a descrição do lançamento criado pela pendente
        String m1 = jdbc.queryForObject("select movement_id::text from bank_transaction where pluggy_transaction_id = 'p1'",
                String.class);
        jdbc.update("update movement set description = 'Pão de queijo', updated_at = created_at + interval '1 minute' "
                + "where id = ?::uuid", m1);

        // o banco troca a pendente pela definitiva, sem aviso de remoção
        sumir("p1");
        compra(CONTA, "d1", "2026-12-16T13:10:00.000Z", "-9.00", "DEBIT", "PADARIA");
        aviso("transactions/created");
        assertThat(jdbc.queryForObject("select count(*) from bank_transaction where pluggy_transaction_id = 'p1'",
                Long.class)).isZero();
        assertThat(outcome("d1")).isEqualTo("POSTED");
        assertThat(lancamentos()).isEqualTo(1);
        assertThat(saldo("2026-12-16")).isEqualTo(99100);
        // a definitiva herdou o lançamento, com o que o usuário mudou
        assertThat(jdbc.queryForObject("select movement_id::text from bank_transaction where pluggy_transaction_id = 'd1'",
                String.class)).isEqualTo(m1);
        assertThat(jdbc.queryForObject("select description from movement where id = ?::uuid", String.class, m1))
                .isEqualTo("Pão de queijo");
    }

    @Test
    @DisplayName("pendente liquidada por outro valor: o lançamento acompanha o banco")
    void pendenteLiquidadaPorOutroValor() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        pendente("p1", "2026-12-16T13:10:00.000Z", "-9.00", "POSTO");
        aviso("transactions/created");
        assertThat(saldo("2026-12-16")).isEqualTo(99100);

        sumir("p1");
        compra(CONTA, "p1", "2026-12-16T13:10:00.000Z", "-9.50", "DEBIT", "POSTO");
        aviso("transactions/updated");
        assertThat(lancamentos()).isEqualTo(1);
        assertThat(saldo("2026-12-16")).isEqualTo(99050); // 1.000,00 - 9,50
        // já liquidada, ela não é mais tratada como pendente que some
        assertThat(jdbc.queryForObject("select bank_status from bank_transaction where pluggy_transaction_id = 'p1'",
                String.class)).isEqualTo("POSTED");
    }

    @Test
    @DisplayName("C8: compra do atalho do iPhone é reconhecida quando chega pela Pluggy")
    void compraDoAtalhoEReconhecidaPelaPluggy() throws Exception {
        String nubank = conta("Nubank", 100000);
        registrar();
        ligarConta(nubank);
        String res = call(post("/api/shortcut-keys"), "{\"name\":\"Nubank\",\"accountId\":\"%s\"}"
                .formatted(nubank)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/shortcut/purchases").header("X-CashMe-Key", (String) JsonPath.read(res, "$.key"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":\"R$ 14,90\",\"merchant\":\"Padaria\",\"card\":\"Nubank\"}"))
                .andExpect(status().isOk());
        assertThat(saldo("2026-12-16")).isEqualTo(98510);

        pendente("p1", "2026-12-16T13:20:00.000Z", "-14.90", "PADARIA PAO QUENTE");
        aviso("transactions/created");
        assertThat(outcome("p1")).isEqualTo("MATCHED");
        assertThat(lancamentos()).isEqualTo(1);
        assertThat(saldo("2026-12-16")).isEqualTo(98510);
    }

    // ------------------------------------------------------------------ spec 007: atualização pedida

    @Test
    @DisplayName("pedir a atualização: 200 é aceita e 409 (cedo demais) não é erro")
    void pedirAtualizacao() throws Exception {
        assertThat(fake.delegate.updateItem(ITEM)).isTrue();
        cedoDemais = true;
        assertThat(fake.delegate.updateItem(ITEM)).isFalse();
        assertThat(atualizacoes).isEqualTo(2);
    }

    // ------------------------------------------------------------------ Pluggy simulada

    private void responde(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String query = ex.getRequestURI().getQuery();
        String body;
        if (path.equals("/auth")) {
            body = "{\"apiKey\":\"api-key-simulada\"}";
        } else if (!"api-key-simulada".equals(ex.getRequestHeaders().getFirst("X-API-KEY"))) {
            send(ex, 403, "{\"message\":\"Forbidden\"}");
            return;
        } else if (path.equals("/items/" + ITEM) && ex.getRequestMethod().equals("PATCH")) {
            atualizacoes++;
            if (cedoDemais) {
                send(ex, 409, "{\"code\":409,\"message\":\"CLIENT_IS_UPDATING_BEFORE_ALLOWED_FREQUENCY\"}");
            } else {
                send(ex, 200, "{\"id\":\"" + ITEM + "\",\"status\":\"UPDATING\"}");
            }
            return;
        } else if (path.equals("/items/" + ITEM)) {
            body = """
                    {"id":"%s","connector":{"id":601,"name":"Nubank","imageUrl":"https://cdn.pluggy.ai/nubank.svg",
                    "primaryColor":"8A05BE","type":"PERSONAL_BANK","country":"BR","isOpenFinance":true},
                    "createdAt":"2026-12-16T14:00:00.000Z","updatedAt":"2026-12-16T14:05:00.000Z",
                    "status":"UPDATED","executionStatus":"SUCCESS","lastUpdatedAt":"2026-12-16T14:05:00.000Z",
                    "webhookUrl":null,"error":null,"clientUserId":"%s","consecutiveFailedLoginAttempts":0,
                    "statusDetail":null,"parameter":null,"userAction":null,"nextAutoSyncAt":"2026-12-17T14:05:00.000Z",
                    "autoSyncDisabledAt":null,"consentExpiresAt":"2027-12-16T14:00:00.000Z","products":["ACCOUNTS"]}"""
                    .formatted(ITEM, userId);
        } else if (path.equals("/accounts")) {
            body = """
                    {"total":2,"totalPages":1,"page":1,"results":[
                    {"id":"%s","type":"BANK","subtype":"CHECKING_ACCOUNT","number":"0001/12345-0","name":"Conta Corrente",
                    "marketingName":"NuConta","balance":1000,"currencyCode":"BRL","itemId":"%s","taxNumber":null,
                    "owner":"Fulano","bankData":{"transferNumber":"0001/12345-0","closingBalance":1000},"creditData":null},
                    {"id":"%s","type":"CREDIT","subtype":"CREDIT_CARD","number":"1234","name":"Nubank Ultravioleta",
                    "marketingName":null,"balance":89.9,"currencyCode":"BRL","itemId":"%s","taxNumber":null,
                    "owner":"Fulano","bankData":null,"creditData":{"level":"BLACK","brand":"MASTERCARD",
                    "balanceCloseDate":"2027-01-03","balanceDueDate":"2027-01-15","availableCreditLimit":9910.1,
                    "creditLimit":10000,"minimumPayment":null}}]}"""
                    .formatted(CONTA, ITEM, CARTAO, ITEM);
        } else if (path.equals("/bills")) {
            // duas páginas, com as datas sem fuso, como no exemplo da documentação
            boolean primeira = query.contains("page=1");
            body = """
                    {"page":%d,"total":2,"totalPages":2,"results":[{"id":"%s","dueDate":"%sT00:00:00",
                    "billClosingDate":"%sT00:00:00","totalAmount":%s,"totalAmountCurrencyCode":"BRL",
                    "minimumPaymentAmount":50,"allowsInstallments":true,"financeCharges":[],"payments":[]}]}"""
                    .formatted(primeira ? 1 : 2, primeira ? "bill-11" : "bill-12",
                            primeira ? "2026-11-15" : "2026-12-15", primeira ? "2026-11-03" : "2026-12-03",
                            primeira ? "100" : "250.75");
        } else if (path.equals("/v2/transactions")) {
            String account = query == null ? "" : query.replaceAll(".*accountId=([^&]+).*", "$1");
            body = "{\"results\":[" + String.join(",", transacoes.getOrDefault(account, List.of()))
                    + "],\"next\":null}";
        } else {
            send(ex, 404, "{\"message\":\"Not found\"}");
            return;
        }
        send(ex, 200, body);
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Uma transação no JSON da Pluggy (campos de {@code GET /v2/transactions}). */
    private void compra(String account, String id, String date, String amount, String type, String description) {
        transacao(account, id, date, amount, type, description, "POSTED");
    }

    /** Uma compra no débito que o banco ainda mostra como pendente. */
    private void pendente(String id, String date, String amount, String description) {
        transacao(CONTA, id, date, amount, "DEBIT", description, "PENDING");
    }

    /** A transação deixa de vir da Pluggy. */
    private void sumir(String id) {
        transacoes.values().forEach(list -> list.removeIf(json -> json.contains("\"id\":\"" + id + "\"")));
    }

    private void transacao(String account, String id, String date, String amount, String type, String description,
            String status) {
        String meta = account.equals(CARTAO)
                ? ",\"creditCardMetadata\":{\"installmentNumber\":1,\"totalInstallments\":1,\"totalAmount\":"
                        + amount + ",\"purchaseDate\":\"" + date + "\",\"payeeMCC\":5411}"
                : "";
        transacoes.get(account).add("""
                {"id":"%s","createdAt":"2026-12-16T14:40:00.000Z","updatedAt":"2026-12-16T14:40:00.000Z",
                "description":"%s","descriptionRaw":"%s","currencyCode":"BRL","amount":%s,
                "amountInAccountCurrency":null,"date":"%s","balance":null,"category":"Groceries",
                "categoryId":"07010000","accountId":"%s","providerCode":null,"status":"%s",
                "paymentData":null,"type":"%s","operationType":"COMPRA_CARTAO","merchant":null,"providerId":null%s}"""
                .formatted(id, description, description, amount, date, account, status, type, meta));
    }

    // ------------------------------------------------------------------ ajudantes

    private void aviso(String event) throws Exception {
        mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"event":"%s","eventId":"%s","clientId":"teste-client-id","itemId":"%s","triggeredBy":"SYNC"}"""
                        .formatted(event, UUID.randomUUID(), ITEM)))
                .andExpect(status().isOk());
        processor.processPending();
        String falha = jdbc.query("select last_error from pluggy_webhook_event where status = 'FAILED' limit 1",
                rs -> rs.next() ? rs.getString(1) : null);
        assertThat(falha).as("aviso da Pluggy falhou no processamento").isNull();
    }

    private void avisoRemocao(String... ids) throws Exception {
        String lista = String.join("\",\"", ids);
        mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"event":"transactions/deleted","eventId":"%s","clientId":"teste-client-id","itemId":"%s",
                        "transactionIds":["%s"]}""".formatted(UUID.randomUUID(), ITEM, lista)))
                .andExpect(status().isOk());
        processor.processPending();
    }

    private long lancamentos() {
        return jdbc.queryForObject("select count(*) from movement where user_id = ?::uuid", Long.class, userId);
    }

    private ResultActions registrar() throws Exception {
        return call(post("/api/open-finance/connections"), "{\"itemId\":\"%s\"}".formatted(ITEM))
                .andExpect(status().isCreated());
    }

    private void ligarConta(String accountId) throws Exception {
        call(put("/api/open-finance/accounts/" + contaDoBanco(CONTA) + "/link"),
                "{\"accountId\":\"%s\"}".formatted(accountId)).andExpect(status().isOk());
    }

    private String contaDoBanco(String pluggyAccountId) {
        return jdbc.queryForObject("select id::text from bank_account where pluggy_account_id = ?", String.class,
                pluggyAccountId);
    }

    private String outcome(String pluggyId) {
        return jdbc.queryForObject("select outcome from bank_transaction where pluggy_transaction_id = ?",
                String.class, pluggyId);
    }

    private String conta(String name, long cents) throws Exception {
        return id(call(post("/api/accounts"), """
                {"name":"%s","type":"CHECKING","initialBalanceCents":%d,"initialBalanceDate":"2026-12-01"}"""
                .formatted(name, cents)));
    }

    private long saldo(String date) throws Exception {
        String res = call(get("/api/projection?from=%s&to=%s".formatted(date, date))).andReturn().getResponse()
                .getContentAsString();
        return ((Number) JsonPath.read(res, "$.days[0].balanceCents")).longValue();
    }

    private void novoUsuario() throws Exception {
        String body = """
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}
                """.formatted(UUID.randomUUID());
        String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        token = JsonPath.read(res, "$.accessToken");
        userId = JsonPath.read(res, "$.user.id");
    }

    private ResultActions call(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder req, String json) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
