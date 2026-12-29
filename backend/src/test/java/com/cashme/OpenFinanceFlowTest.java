package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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
import com.cashme.openfinance.client.PluggyClient.Connector;
import com.cashme.openfinance.client.PluggyClient.CreditCardMetadata;
import com.cashme.openfinance.client.PluggyClient.ItemError;
import com.cashme.openfinance.client.PluggyClient.PluggyAccount;
import com.cashme.openfinance.client.PluggyClient.PluggyItem;
import com.cashme.openfinance.client.PluggyClient.PluggyTransaction;
import com.cashme.openfinance.service.WebhookProcessor;
import com.jayway.jsonpath.JsonPath;

/**
 * Open Finance (spec 002) pela API, com a Pluggy trocada pelo {@link FakePluggyClient} e o relógio parado em
 * 16/12/2026 12:00 de Brasília. Os valores esperados são os da seção 8.1 do plano.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenFinanceFlowTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-16T15:00:00Z"), ZoneOffset.UTC);
        }
    }

    static final String SECRET = "segredo-do-webhook";

    @Autowired
    MockMvc mvc;
    @Autowired
    FakePluggyClient pluggy;
    @Autowired
    WebhookProcessor processor;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.cashme.openfinance.service.RefreshService refresh;

    String token;
    String userId;

    @BeforeEach
    void registra() throws Exception {
        pluggy.reset();
        jdbc.update("delete from pluggy_webhook_event");
        // os ids dos itens do fake se repetem entre os testes
        jdbc.update("delete from bank_connection");
        novoUsuario();
    }

    // ---------------------------------------------------------------- US-01

    @Test
    void connectTokenEhPedidoEmNomeDoUsuarioDoToken() throws Exception {
        call(post("/api/open-finance/connect-token"), "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("token-de-teste-1"))
                .andExpect(jsonPath("$.includeSandbox").value(true));
        assertThat(pluggy.tokenCalls).containsExactly(new FakePluggyClient.TokenCall(userId, null));
    }

    @Test
    void pluggyForaDoArDaMensagemAmigavel() throws Exception {
        pluggy.failing = true;
        call(post("/api/open-finance/connect-token"), "{}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Open Finance indisponível no momento."));
    }

    @Test
    void registrarConexaoGuardaADataDeCorteDeHoje() throws Exception {
        pluggy.items.put("item-1", item("item-1", userId, "UPDATING"));
        String id = id(call(post("/api/open-finance/connections"), "{\"itemId\":\"item-1\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SYNCING"))
                .andExpect(jsonPath("$.connectorName").value("Banco Teste"))
                .andExpect(jsonPath("$.cutoffDate").value("2026-12-16")));
        // registrar de novo devolve a mesma conexão
        call(post("/api/open-finance/connections"), "{\"itemId\":\"item-1\"}")
                .andExpect(jsonPath("$.id").value(id));
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void itemDeOutroUsuarioNaoERegistrado() throws Exception {
        pluggy.items.put("item-x", item("item-x", UUID.randomUUID().toString(), "UPDATED"));
        call(post("/api/open-finance/connections"), "{\"itemId\":\"item-x\"}").andExpect(status().isNotFound());
    }

    @Test
    void usuarioNaoVeConexaoDeOutro() throws Exception {
        String conexao = conectar("item-a");
        novoUsuario();
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$.length()").value(0));
        call(delete("/api/open-finance/connections/" + conexao)).andExpect(status().isNotFound());
        call(post("/api/open-finance/connect-token"), "{\"connectionId\":\"%s\"}".formatted(conexao))
                .andExpect(status().isNotFound());
        call(post("/api/open-finance/connections"), "{\"itemId\":\"item-a\"}").andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- US-02

    @Test
    void webhookSemSegredoERecusado() throws Exception {
        mvc.perform(post("/api/webhooks/pluggy").contentType(MediaType.APPLICATION_JSON)
                .content(evento("item/updated", "item-1"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", "errado")
                .contentType(MediaType.APPLICATION_JSON).content(evento("item/updated", "item-1")))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from pluggy_webhook_event", Long.class)).isZero();
    }

    @Test
    void mesmoAvisoDuasVezesEGravadoUmaVez() throws Exception {
        // C6
        String body = evento("item/updated", "item-1");
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", SECRET)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.received").value(true));
        }
        assertThat(jdbc.queryForObject("select count(*) from pluggy_webhook_event", Long.class)).isEqualTo(1);
    }

    @Test
    void avisoAntesDoRegistroCriaAConexaoEContasETransacoesChegam() throws Exception {
        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(contaCorrente("acc-1", "4210.55")));
        pluggy.transactions.put("acc-1", new ArrayList<>(List.of(
                tx("t1", "acc-1", "2026-12-13T15:00:00Z", "-152.37", "DEBIT"),
                tx("t2", "acc-1", "2026-12-14T02:30:00Z", "20.00", "DEBIT"))));
        webhook("item/updated", "item-1");
        assertThat(processor.processPending()).isEqualTo(1);

        String conexoes = call(get("/api/open-finance/connections"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("UPDATED"))
                .andExpect(jsonPath("$[0].cutoffDate").value("2026-12-16"))
                .andExpect(jsonPath("$[0].accounts[0].balanceCents").value(421055)) // C4
                .andExpect(jsonPath("$[0].accounts[0].numberEnding").value("1234"))
                .andReturn().getResponse().getContentAsString();
        String contaBanco = JsonPath.read(conexoes, "$[0].accounts[0].id");

        call(get("/api/open-finance/transactions?bankAccountId=" + contaBanco))
                .andExpect(jsonPath("$.length()").value(2))
                // C2: 14/12 02:30 UTC é 13/12 em Brasília; C1 e C3: 152,37 de saída em 13/12
                .andExpect(jsonPath("$[?(@.amountCents==2000)].occurredOn").value("2026-12-13"))
                .andExpect(jsonPath("$[?(@.amountCents==15237)].occurredOn").value("2026-12-13"))
                .andExpect(jsonPath("$[?(@.amountCents==15237)].direction").value("DEBIT"));

        // C5: sincronizar de novo não duplica; o banco remove uma transação
        webhook("transactions/created", "item-1");
        processor.processPending();
        assertThat(jdbc.queryForObject("select count(*) from bank_transaction where user_id = ?::uuid", Long.class,
                userId)).isEqualTo(2);
        mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"event":"transactions/deleted","eventId":"%s","itemId":"item-1","transactionIds":["t2"]}"""
                        .formatted(UUID.randomUUID()))).andExpect(status().isOk());
        processor.processPending();
        call(get("/api/open-finance/transactions?bankAccountId=" + contaBanco))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void avisoQueFalhaETentadoDeNovo() throws Exception {
        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.failing = true;
        webhook("item/updated", "item-1");
        assertThat(processor.processPending()).isZero();
        assertThat(jdbc.queryForObject("select status from pluggy_webhook_event", String.class)).isEqualTo("FAILED");
        pluggy.failing = false;
        assertThat(processor.processPending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from pluggy_webhook_event", String.class)).isEqualTo("DONE");
    }

    // ---------------------------------------------------------------- US-03

    @Test
    void ligacoesValidamTipoDonoEArquivamento() throws Exception {
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String cartao = cartao("Visa", nubank, 3, 15);
        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(contaCorrente("acc-1", "0.00"), cartaoBanco("cc-1")));
        conectar("item-1");
        String contaBanco = contaDoBanco("acc-1");
        String cartaoBanco = contaDoBanco("cc-1");

        link(contaBanco, "{\"cardId\":\"%s\"}".formatted(cartao)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Ligue cartões a cartões e contas a contas."));
        link(cartaoBanco, "{\"accountId\":\"%s\"}".formatted(nubank)).andExpect(status().isUnprocessableContent());
        link(contaBanco, "{\"accountId\":\"%s\"}".formatted(nubank)).andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedAccountId").value(nubank));
        link(cartaoBanco, "{\"cardId\":\"%s\"}".formatted(cartao)).andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedCardId").value(cartao));
        link(contaBanco, "{}").andExpect(jsonPath("$.linkedAccountId").isEmpty());

        String arquivada = id(call(post("/api/accounts"), """
                {"name":"Velha","type":"CHECKING","initialBalanceCents":0,"archived":true}"""));
        link(contaBanco, "{\"accountId\":\"%s\"}".formatted(arquivada)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Esta conta do CashMe não pode receber lançamentos do banco."));

        novoUsuario();
        link(contaBanco, "{}").andExpect(status().isNotFound());
    }

    @Test
    void transacoesEsperamALigacaoEEntramQuandoEleAcontece() throws Exception {
        // C24
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String contaBanco = cenarioConta(List.of(tx("d1", "acc-1", "2026-12-13T15:00:00Z", "-152.37", "DEBIT")),
                null);
        assertThat(outcome(contaBanco, "d1")).isEqualTo("WAITING_LINK");
        link(contaBanco, "{\"accountId\":\"%s\"}".formatted(nubank)).andExpect(status().isOk());
        assertThat(outcome(contaBanco, "d1")).isEqualTo("POSTED");
    }

    // ---------------------------------------------------------------- US-04

    @Test
    void lancaODeDepoisDoCorteSemMexerNoQueJaExiste() throws Exception {
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String entradaManual = movimento("INCOME", 120000, "2026-12-14", nubank, "DONE");
        String saidaManual = movimento("EXPENSE", 4500, "2026-12-14", nubank, "DONE");
        String netflix = movimento("EXPENSE", 5590, "2026-12-15", nubank, "PLANNED");
        String antes = estado(entradaManual) + estado(saidaManual) + estado(netflix);
        assertThat(saldo("2026-12-16")).isEqualTo(209910);

        String contaBanco = cenarioConta(List.of(
                tx("c7", "acc-1", "2026-12-05T15:00:00Z", "2500.00", "CREDIT"),   // C7: antes do corte
                tx("c8", "acc-1", "2026-12-13T15:00:00Z", "-152.37", "DEBIT"),    // C8: novo
                tx("c9", "acc-1", "2026-12-14T15:00:00Z", "1200.00", "CREDIT"),   // C9: igual à manual
                tx("c10", "acc-1", "2026-12-16T15:00:00Z", "-55.90", "DEBIT"),    // C10: igual ao previsto
                tx("c11", "acc-1", "2026-12-14T16:00:00Z", "-40.00", "DEBIT")),   // C11: valor diferente
                nubank);

        assertThat(outcome(contaBanco, "c7")).isEqualTo("BEFORE_CUTOFF");
        assertThat(outcome(contaBanco, "c8")).isEqualTo("POSTED");
        assertThat(outcome(contaBanco, "c9")).isEqualTo("MATCHED");
        assertThat(outcome(contaBanco, "c10")).isEqualTo("MATCHED");
        assertThat(outcome(contaBanco, "c11")).isEqualTo("POSTED");
        assertThat(movementOf(contaBanco, "c9")).isEqualTo(entradaManual);
        assertThat(movementOf(contaBanco, "c10")).isEqualTo(netflix);

        // o que já existia continua idêntico, inclusive o previsto
        assertThat(estado(entradaManual) + estado(saidaManual) + estado(netflix)).isEqualTo(antes);
        call(get("/api/movements/" + netflix)).andExpect(jsonPath("$.status").value("PLANNED"))
                .andExpect(jsonPath("$.occurredOn").value("2026-12-15"));
        call(get("/api/movements/" + movementOf(contaBanco, "c8")))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.kind").value("EXPENSE"))
                .andExpect(jsonPath("$.amountCents").value(15237))
                .andExpect(jsonPath("$.occurredOn").value("2026-12-13"))
                .andExpect(jsonPath("$.accountId").value(nubank));

        // C12: 2.099,10 - 152,37 - 40,00 = 1.906,73; em 13/12: 1.000,00 - 152,37 = 847,63
        assertThat(saldo("2026-12-16")).isEqualTo(190673);
        assertThat(saldo("2026-12-13")).isEqualTo(84763);

        // sincronizar de novo não cria nada
        long lancamentos = contarLancamentos();
        sincronizar("item-1");
        assertThat(contarLancamentos()).isEqualTo(lancamentos);
        assertThat(saldo("2026-12-16")).isEqualTo(190673);
    }

    @Test
    void duasComprasIguaisEUmaManualViramUmReconhecimentoEUmLancamento() throws Exception {
        // C13
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        movimento("EXPENSE", 800, "2026-12-14", nubank, "DONE");
        String contaBanco = cenarioConta(List.of(
                tx("p1", "acc-1", "2026-12-14T13:00:00Z", "-8.00", "DEBIT"),
                tx("p2", "acc-1", "2026-12-14T14:00:00Z", "-8.00", "DEBIT")), nubank);
        assertThat(List.of(outcome(contaBanco, "p1"), outcome(contaBanco, "p2")))
                .containsExactlyInAnyOrder("MATCHED", "POSTED");
        assertThat(jdbc.queryForObject("""
                select count(*) from movement where user_id = ?::uuid and amount = 8.00 and occurred_on = '2026-12-14'
                """, Long.class, userId)).isEqualTo(2);
    }

    @Test
    void pendenteJaViraLancamentoEAgendadoEspera() throws Exception {
        // spec 007: pendente de 15/12 entra na hora; Pix agendado para 18/12 espera a data
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        PluggyTransaction pendente = new PluggyTransaction("pd", "acc-1", Instant.parse("2026-12-15T15:00:00Z"),
                "Mercado", new BigDecimal("-30.00"), "DEBIT", "PENDING", null, null, null);
        PluggyTransaction agendado = new PluggyTransaction("ag", "acc-1", Instant.parse("2026-12-18T15:00:00Z"),
                "Pix agendado", new BigDecimal("-50.00"), "DEBIT", "PENDING", null, null, null);
        String contaBanco = cenarioConta(new ArrayList<>(List.of(pendente, agendado)), nubank);
        assertThat(outcome(contaBanco, "pd")).isEqualTo("POSTED");
        assertThat(outcome(contaBanco, "ag")).isEqualTo("WAITING_BANK");
        long lancamentos = contarLancamentos();
        // o banco liquida a compra: a mesma transação, agora definitiva, não cria outro lançamento
        pluggy.transactions.put("acc-1", new ArrayList<>(List.of(
                tx("pd", "acc-1", "2026-12-15T15:00:00Z", "-30.00", "DEBIT"), agendado)));
        sincronizar("item-1");
        assertThat(outcome(contaBanco, "pd")).isEqualTo("POSTED");
        assertThat(contarLancamentos()).isEqualTo(lancamentos);
    }

    @Test
    void comprasNoCartaoCaemNaFaturaCertaEParcelaJaLancadaEReconhecida() throws Exception {
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String visa = cartao("Visa", nubank, 3, 15);
        // parcelamento já lançado: 999,00 em 10x a partir de 10/10 → parcela 3 (99,90) na fatura de 2027-01
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":99900,"occurredOn":"2026-10-10","description":"Geladeira",
                 "cardId":"%s","installments":10}""".formatted(visa)).andExpect(status().isCreated());

        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(cartaoBanco("cc-1")));
        pluggy.transactions.put("cc-1", List.of(
                tx("k14", "cc-1", "2026-12-13T15:00:00Z", "300.00", "DEBIT"),                     // C14
                cardTx("k15", "2026-12-13T16:00:00Z", "99.90", 3, 10, null),                      // C15
                cardTx("k16", "2026-12-13T17:00:00Z", "50.00", 1, 4, "2026-12-13T17:00:00Z"),     // C16
                cardTx("k17", "2026-12-14T15:00:00Z", "70.00", 5, 6, "2026-08-10T15:00:00Z"),     // C17
                tx("k21", "cc-1", "2026-12-14T15:00:00Z", "-35.00", "CREDIT")));                  // C21
        conectarComCorte("item-1");
        String cartaoBanco = contaDoBanco("cc-1");
        // o estorno (C21) abate na fatura (spec 006): nada fica para o usuário decidir
        link(cartaoBanco, "{\"cardId\":\"%s\"}".formatted(visa)).andExpect(status().isOk())
                .andExpect(jsonPath("$.needsAttentionCount").value(0));
        sincronizar("item-1");

        assertThat(outcome(cartaoBanco, "k14")).isEqualTo("POSTED");
        assertThat(outcome(cartaoBanco, "k15")).isEqualTo("MATCHED");
        assertThat(outcome(cartaoBanco, "k16")).isEqualTo("POSTED");
        assertThat(outcome(cartaoBanco, "k17")).isEqualTo("POSTED");
        assertThat(outcome(cartaoBanco, "k21")).isEqualTo("POSTED");

        // fatura 2027-01 (spec 006): 99,90 + 300,00 + 50,00 + 70,00 (parcela de compra antiga) - 35,00 = 484,90
        call(get("/api/cards/" + visa + "/invoices"))
                .andExpect(jsonPath("$[?(@.referenceMonth=='2027-01')].totalCents").value(48490));
        // C16: só a parcela 1, sem gerar as outras
        assertThat(jdbc.queryForObject("select count(*) from movement where user_id = ?::uuid and amount = 50.00",
                Long.class, userId)).isEqualTo(1);
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$[0].accounts[0].needsAttentionCount").value(0));
    }

    @Test
    void debitoDoValorDaFaturaPagaAFaturaSemSaidaEmDobro() throws Exception {
        // C18 e C20
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String visa = cartao("Visa", nubank, 3, 15);
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":80000,"occurredOn":"2026-11-20","cardId":"%s"}""".formatted(visa))
                .andExpect(status().isCreated());
        String fatura = JsonPath.read(call(get("/api/cards/" + visa + "/invoices")).andReturn().getResponse()
                .getContentAsString(), "$[0].id");
        call(get("/api/invoices/" + fatura)).andExpect(jsonPath("$.referenceMonth").value("2026-12"))
                .andExpect(jsonPath("$.dueDate").value("2026-12-15"));
        long antes = saldo("2026-12-16");

        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(contaCorrente("acc-1", "0.00"), cartaoBanco("cc-1")));
        pluggy.transactions.put("acc-1", List.of(tx("f18", "acc-1", "2026-12-15T15:00:00Z", "-800.00", "DEBIT")));
        pluggy.transactions.put("cc-1", List.of(tx("f20", "cc-1", "2026-12-15T15:00:00Z", "-800.00", "CREDIT")));
        conectarComCorte("item-1");
        String contaBanco = contaDoBanco("acc-1");
        String cartaoBanco = contaDoBanco("cc-1");
        link(cartaoBanco, "{\"cardId\":\"%s\"}".formatted(visa));
        link(contaBanco, "{\"accountId\":\"%s\"}".formatted(nubank));
        sincronizar("item-1");

        assertThat(outcome(contaBanco, "f18")).isEqualTo("POSTED");
        assertThat(outcome(cartaoBanco, "f20")).isEqualTo("NOT_POSTABLE");
        call(get("/api/invoices/" + fatura)).andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.paymentMovementId").value(movementOf(contaBanco, "f18")));
        assertThat(saldo("2026-12-16")).isEqualTo(antes);
    }

    @Test
    void faturaJaPagaEReconhecida() throws Exception {
        // C19
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String visa = cartao("Visa", nubank, 3, 15);
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":80000,"occurredOn":"2026-11-20","cardId":"%s"}""".formatted(visa));
        String fatura = JsonPath.read(call(get("/api/cards/" + visa + "/invoices")).andReturn().getResponse()
                .getContentAsString(), "$[0].id");
        call(post("/api/invoices/" + fatura + "/payment"), "{\"paidOn\":\"2026-12-14\"}").andExpect(status().isOk());
        long lancamentos = contarLancamentos();

        String contaBanco = cenarioConta(List.of(tx("f19", "acc-1", "2026-12-15T15:00:00Z", "-800.00", "DEBIT")),
                nubank);
        assertThat(outcome(contaBanco, "f19")).isEqualTo("MATCHED");
        assertThat(contarLancamentos()).isEqualTo(lancamentos);
    }

    @Test
    void economiaViraUmaTransferenciaParaACaixinha() throws Exception {
        // C22
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String caixinha = conta("Caixinha", "RESERVE", 0, "2026-12-01");
        long antes = saldo("2026-12-16");

        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(contaCorrente("acc-1", "0.00"),
                new PluggyAccount("sav-1", "BANK", "SAVINGS_ACCOUNT", "Poupança", "0001-5678", BigDecimal.ZERO,
                        "BRL", null)));
        pluggy.transactions.put("acc-1", List.of(tx("e1", "acc-1", "2026-12-14T15:00:00Z", "-500.00", "DEBIT")));
        pluggy.transactions.put("sav-1", List.of(tx("e2", "sav-1", "2026-12-14T15:00:00Z", "500.00", "CREDIT")));
        conectarComCorte("item-1");
        String corrente = contaDoBanco("acc-1");
        String poupanca = contaDoBanco("sav-1");
        // a primeira ligação não lança a metade da economia: ela espera a outra conta ser ligada
        link(poupanca, "{\"accountId\":\"%s\"}".formatted(caixinha));
        assertThat(outcome(poupanca, "e2")).isEqualTo("WAITING_LINK");
        link(corrente, "{\"accountId\":\"%s\"}".formatted(nubank));

        assertThat(outcome(corrente, "e1")).isEqualTo("POSTED");
        assertThat(outcome(poupanca, "e2")).isEqualTo("POSTED");
        String transferencia = movementOf(corrente, "e1");
        assertThat(movementOf(poupanca, "e2")).isEqualTo(transferencia);
        call(get("/api/movements/" + transferencia)).andExpect(jsonPath("$.kind").value("TRANSFER"))
                .andExpect(jsonPath("$.accountId").value(nubank))
                .andExpect(jsonPath("$.destinationAccountId").value(caixinha))
                .andExpect(jsonPath("$.amountCents").value(50000));
        assertThat(saldo("2026-12-16")).isEqualTo(antes - 50000);
    }

    @Test
    void lancamentoExcluidoPeloUsuarioNaoVolta() throws Exception {
        // C25
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        String contaBanco = cenarioConta(List.of(tx("c8", "acc-1", "2026-12-13T15:00:00Z", "-152.37", "DEBIT")),
                nubank);
        String lancamento = movementOf(contaBanco, "c8");
        call(delete("/api/movements/" + lancamento)).andExpect(status().isNoContent());
        sincronizar("item-1");
        assertThat(outcome(contaBanco, "c8")).isEqualTo("POSTED");
        assertThat(movementOf(contaBanco, "c8")).isNull();
        assertThat(contarLancamentos()).isZero();
    }

    // ---------------------------------------------------------------- US-05

    @Test
    void erroNoBancoPedeReconexaoSemMudarACorte() throws Exception {
        String conexao = conectar("item-1");
        pluggy.items.put("item-1", new PluggyItem("item-1", "LOGIN_ERROR", "ERROR", userId,
                new Connector("Banco Teste", null), new ItemError("INVALID_CREDENTIALS", "Senha alterada")));
        webhook("item/error", "item-1");
        processor.processPending();
        call(get("/api/open-finance/connections"))
                .andExpect(jsonPath("$[0].status").value("NEEDS_RECONNECT"))
                .andExpect(jsonPath("$[0].statusMessage").value("Senha alterada"))
                .andExpect(jsonPath("$[0].cutoffDate").value("2026-12-16"));
        call(post("/api/open-finance/connect-token"), "{\"connectionId\":\"%s\"}".formatted(conexao))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updateItem").value("item-1"));
        assertThat(pluggy.tokenCalls).containsExactly(new FakePluggyClient.TokenCall(userId, "item-1"));
    }

    @Test
    void desconectarApagaOsDadosDoBancoEMantemOsLancamentos() throws Exception {
        // C26
        String nubank = conta("Nubank", "CHECKING", 100000, "2026-12-01");
        cenarioConta(List.of(
                tx("a", "acc-1", "2026-12-13T15:00:00Z", "-10.00", "DEBIT"),
                tx("b", "acc-1", "2026-12-14T15:00:00Z", "-20.00", "DEBIT"),
                tx("c", "acc-1", "2026-12-15T15:00:00Z", "30.00", "CREDIT"),
                tx("d", "acc-1", "2026-12-01T15:00:00Z", "-99.00", "DEBIT")), nubank);
        long saldo = saldo("2026-12-16");
        assertThat(contarLancamentos()).isEqualTo(3);
        String conexao = JsonPath.read(call(get("/api/open-finance/connections")).andReturn().getResponse()
                .getContentAsString(), "$[0].id");

        call(delete("/api/open-finance/connections/" + conexao)).andExpect(status().isNoContent());

        assertThat(pluggy.deleted).containsExactly("item-1");
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$.length()").value(0));
        assertThat(jdbc.queryForObject("select count(*) from bank_account where user_id = ?::uuid", Long.class,
                userId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from bank_transaction where user_id = ?::uuid", Long.class,
                userId)).isZero();
        assertThat(contarLancamentos()).isEqualTo(3);
        assertThat(saldo("2026-12-16")).isEqualTo(saldo);
    }

    // ---------------------------------------------------------------- spec 007, US-02

    @Test
    void atualizacaoDoDiaPulaQuemPrecisaReconectarESegueDepoisDeUmaRecusa() throws Exception {
        pluggy.items.put("item-ok", item("item-ok", userId, "UPDATED"));
        pluggy.items.put("item-cedo", item("item-cedo", userId, "UPDATED"));
        pluggy.items.put("item-login", item("item-login", userId, "LOGIN_ERROR"));
        conectar("item-cedo");
        conectar("item-ok");
        conectar("item-login");
        pluggy.tooSoon.add("item-cedo");

        assertThat(refresh.refreshAll()).isEqualTo(1);
        assertThat(pluggy.updates).containsExactlyInAnyOrder("item-cedo", "item-ok");
        // a recusa por ser cedo demais não muda a conexão
        call(get("/api/open-finance/connections"))
                .andExpect(jsonPath("$[?(@.connectorName=='Banco Teste' && @.status=='NEEDS_RECONNECT')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.status=='ERROR')]").isEmpty());
    }

    // ---------------------------------------------------------------- ajudantes

    private void novoUsuario() throws Exception {
        String body = """
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}
                """.formatted(UUID.randomUUID());
        String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        token = JsonPath.read(res, "$.accessToken");
        userId = JsonPath.read(res, "$.user.id");
    }

    /** Conta corrente do banco ligada (ou não) à conta do CashMe, conexão com corte em 12/12 e transações. */
    private String cenarioConta(List<PluggyTransaction> transacoes, String contaCashMe) throws Exception {
        pluggy.items.put("item-1", item("item-1", userId, "UPDATED"));
        pluggy.accounts.put("item-1", List.of(contaCorrente("acc-1", "0.00")));
        pluggy.transactions.put("acc-1", transacoes);
        conectarComCorte("item-1");
        String contaBanco = contaDoBanco("acc-1");
        if (contaCashMe != null) {
            link(contaBanco, "{\"accountId\":\"%s\"}".formatted(contaCashMe)).andExpect(status().isOk());
        }
        sincronizar("item-1");
        return contaBanco;
    }

    /** Registra a conexão (corte hoje, 16/12) e sincroniza. */
    private String conectar(String itemId) throws Exception {
        String id = registrar(itemId);
        sincronizar(itemId);
        return id;
    }

    /**
     * Registra a conexão, põe a data de corte em 12/12 (os casos da seção 8.1) e só então sincroniza as transações. O
     * registro já sincroniza (spec 004), então as transações ficam escondidas até a corte mudar.
     */
    private String conectarComCorte(String itemId) throws Exception {
        Map<String, List<PluggyTransaction>> guardadas = new java.util.LinkedHashMap<>(pluggy.transactions);
        pluggy.transactions.clear();
        String id = registrar(itemId);
        cortarEm("2026-12-12");
        pluggy.transactions.putAll(guardadas);
        sincronizar(itemId);
        return id;
    }

    private String registrar(String itemId) throws Exception {
        pluggy.items.putIfAbsent(itemId, item(itemId, userId, "UPDATED"));
        return id(call(post("/api/open-finance/connections"), "{\"itemId\":\"%s\"}".formatted(itemId))
                .andExpect(status().isCreated()));
    }

    private void sincronizar(String itemId) throws Exception {
        webhook("item/updated", itemId);
        assertThat(processor.processPending()).isEqualTo(1);
    }

    private void cortarEm(String date) {
        jdbc.update("update bank_connection set cutoff_date = ?::date where user_id = ?::uuid", date, userId);
    }

    private void webhook(String event, String itemId) throws Exception {
        mvc.perform(post("/api/webhooks/pluggy").header("X-Webhook-Secret", SECRET)
                .contentType(MediaType.APPLICATION_JSON).content(evento(event, itemId)))
                .andExpect(status().isOk());
    }

    private static String evento(String event, String itemId) {
        return """
                {"event":"%s","eventId":"%s","clientId":"teste-client-id","itemId":"%s","triggeredBy":"SYNC"}"""
                .formatted(event, UUID.randomUUID(), itemId);
    }

    private String contaDoBanco(String pluggyAccountId) {
        return jdbc.queryForObject("select id::text from bank_account where pluggy_account_id = ?", String.class,
                pluggyAccountId);
    }

    private ResultActions link(String bankAccountId, String json) throws Exception {
        return call(put("/api/open-finance/accounts/" + bankAccountId + "/link"), json);
    }

    private Map<String, Object> transacao(String bankAccountId, String pluggyId) {
        return jdbc.queryForMap("""
                select outcome, movement_id::text as movement_id from bank_transaction
                where bank_account_id = ?::uuid and pluggy_transaction_id = ?""", bankAccountId, pluggyId);
    }

    private String outcome(String bankAccountId, String pluggyId) {
        return (String) transacao(bankAccountId, pluggyId).get("outcome");
    }

    private String movementOf(String bankAccountId, String pluggyId) {
        return (String) transacao(bankAccountId, pluggyId).get("movement_id");
    }

    private String conta(String name, String type, long cents, String date) throws Exception {
        return id(call(post("/api/accounts"), """
                {"name":"%s","type":"%s","initialBalanceCents":%d,"initialBalanceDate":"%s"}"""
                .formatted(name, type, cents, date)));
    }

    private String cartao(String name, String paymentAccount, int closing, int due) throws Exception {
        return id(call(post("/api/cards"), """
                {"name":"%s","limitCents":1000000,"closingDay":%d,"dueDay":%d,"paymentAccountId":"%s"}"""
                .formatted(name, closing, due, paymentAccount)));
    }

    private String movimento(String kind, long cents, String date, String account, String status) throws Exception {
        String res = call(post("/api/movements"), """
                {"kind":"%s","status":"%s","amountCents":%d,"occurredOn":"%s","accountId":"%s"}"""
                .formatted(kind, status, cents, date, account)).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return JsonPath.read(res, "$[0].id");
    }

    /** O lançamento inteiro, para conferir que nada mudou. */
    private String estado(String movementId) {
        return jdbc.queryForMap("select * from movement where id = ?::uuid", movementId).toString();
    }

    private long contarLancamentos() {
        return jdbc.queryForObject("select count(*) from movement where user_id = ?::uuid", Long.class, userId);
    }

    private long saldo(String date) throws Exception {
        String res = call(get("/api/projection?from=%s&to=%s".formatted(date, date))).andReturn().getResponse()
                .getContentAsString();
        return ((Number) JsonPath.read(res, "$.days[0].balanceCents")).longValue();
    }

    private static PluggyItem item(String id, String clientUserId, String status) {
        return new PluggyItem(id, status, "SUCCESS", clientUserId, new Connector("Banco Teste", null), null);
    }

    private static PluggyAccount contaCorrente(String id, String balance) {
        return new PluggyAccount(id, "BANK", "CHECKING_ACCOUNT", "Conta Corrente", "0001-1234",
                new BigDecimal(balance), "BRL", null);
    }

    private static PluggyAccount cartaoBanco(String id) {
        return new PluggyAccount(id, "CREDIT", "CREDIT_CARD", "Visa", "9876", BigDecimal.ZERO, "BRL", null);
    }

    private static PluggyTransaction tx(String id, String accountId, String date, String amount, String type) {
        return new PluggyTransaction(id, accountId, Instant.parse(date), "Transação " + id, new BigDecimal(amount),
                type, "POSTED", null, null, null);
    }

    private static PluggyTransaction cardTx(String id, String date, String amount, int n, int total,
            String purchaseDate) {
        return new PluggyTransaction(id, "cc-1", Instant.parse(date), "Parcela " + id, new BigDecimal(amount),
                "DEBIT", "POSTED", new CreditCardMetadata(n, total, null,
                        purchaseDate == null ? null : Instant.parse(purchaseDate), null, null, null), null, null);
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
