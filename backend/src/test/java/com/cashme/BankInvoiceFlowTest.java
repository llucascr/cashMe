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
import java.util.UUID;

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
import com.cashme.openfinance.client.PluggyClient.Connector;
import com.cashme.openfinance.client.PluggyClient.CreditCardMetadata;
import com.cashme.openfinance.client.PluggyClient.CreditData;
import com.cashme.openfinance.client.PluggyClient.PluggyAccount;
import com.cashme.openfinance.client.PluggyClient.PluggyBill;
import com.cashme.openfinance.client.PluggyClient.PluggyItem;
import com.cashme.openfinance.client.PluggyClient.PluggyTransaction;
import com.cashme.openfinance.service.SyncService;
import com.jayway.jsonpath.JsonPath;

/**
 * Fatura igual à do banco (spec 006), com os valores da seção 4 calculados à mão. Relógio em 16/12/2026 12:00 de
 * Brasília, que é também a data da conexão.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankInvoiceFlowTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-16T15:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    FakePluggyClient pluggy;
    @Autowired
    SyncService sync;
    @Autowired
    JdbcTemplate jdbc;

    String token;
    String userId;
    String conta;
    String nubank;
    final List<PluggyTransaction> compras = new ArrayList<>();

    @BeforeEach
    void prepara() throws Exception {
        pluggy.reset();
        jdbc.update("delete from pluggy_webhook_event");
        jdbc.update("delete from bank_connection");
        novoUsuario();
        conta = id(call(post("/api/accounts"), """
                {"name":"Conta","type":"CHECKING","initialBalanceCents":500000,"initialBalanceDate":"2026-12-01"}"""));
        // o cadastro do usuário não bate com o banco: limite 10.000,00, fecha 3 e vence 10
        nubank = id(call(post("/api/cards"), """
                {"name":"Fatura Nubank","bank":"Nubank","limitCents":1000000,"closingDay":3,"dueDay":10,
                 "paymentAccountId":"%s","numbers":[]}""".formatted(conta)));

        pluggy.items.put("item", new PluggyItem("item", "UPDATED", "SUCCESS", userId, new Connector("Nubank", null), null));
        pluggy.accounts.put("item", List.of(new PluggyAccount("cc", "CREDIT", "CREDIT_CARD", "Ultravioleta", "1111",
                new BigDecimal("1499.75"), "BRL", new CreditData("2027-01-02", "2027-01-09T00:00:00.000Z",
                        new BigDecimal("8000"), new BigDecimal("6500.25")))));
        pluggy.bills.put("cc", List.of(bill("nov", "2026-11-09", "2026-11-02", "500.00"),
                bill("dez", "2026-12-09T00:00:00.000Z", "2026-12-02T00:00:00", "812.34")));
        compras.clear();
        compras.add(tx("n1", "2026-10-20", "500.00", "nov", null, null));
        compras.add(credito("n2", "2026-11-08", "-500.00", "PAGAMENTO_FATURA"));
        compras.add(tx("d1", "2026-11-20", "800.00", "dez", null, null));
        compras.add(credito("d2", "2026-12-09", "-812.34", "PAGAMENTO_FATURA"));
        compras.add(tx("j1", "2026-12-10", "120.00", null, "2027-01", "5162********1111"));
        compras.add(credito("j2", "2026-12-12", "-20.00", "ESTORNO"));
        compras.add(parcela("j3", 1));
        compras.add(parcela("j4", 2));
        compras.add(parcela("j5", 3));
        pluggy.transactions.put("cc", compras);
    }

    @Test
    @DisplayName("a fatura aberta soma só o que está no banco, com pendentes, parcela do mês e estorno")
    void faturaAbertaIgualAoBanco() throws Exception {
        String mercado = compra("Mercado", 12000, "2026-12-10");
        String feira = compra("Feira", 3000, "2026-12-11");
        conectar();

        // 120,00 - 20,00 + 50,00 = 150,00; a feira (30,00) não está no banco
        mes("2027-01").andExpect(jsonPath("$.toPayCents").value(15000))
                .andExpect(jsonPath("$.invoices.length()").value(1))
                .andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(15000))
                .andExpect(jsonPath("$.invoices[0].invoice.closingDate").value("2027-01-02"))
                .andExpect(jsonPath("$.invoices[0].invoice.dueDate").value("2027-01-09"))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("OPEN"))
                .andExpect(jsonPath("$.invoices[0].invoice.bankSynced").value(true))
                .andExpect(jsonPath("$.invoices[0].invoice.bankAdjustmentCents").value(0))
                .andExpect(jsonPath("$.invoices[0].movements.length()").value(4));
        // a compra manual igual foi reconhecida, e não repetida
        assertThat(movimentoDe("j1")).isEqualTo(mercado);
        call(get("/api/movements/" + mercado)).andExpect(jsonPath("$.outsideBank").value(false));
        call(get("/api/movements/" + feira)).andExpect(jsonPath("$.outsideBank").value(true))
                .andExpect(jsonPath("$.amountCents").value(3000));
        call(get("/api/movements/" + movimentoDe("j2"))).andExpect(jsonPath("$.kind").value("INCOME"));
    }

    @Test
    @DisplayName("limite, limite livre, fechamento, vencimento e final do cartão vêm do banco")
    void cadastroVemDoBanco() throws Exception {
        conectar();
        call(get("/api/cards/" + nubank)).andExpect(jsonPath("$.limitCents").value(800000))
                .andExpect(jsonPath("$.availableLimitCents").value(650025))
                .andExpect(jsonPath("$.closingDay").value(2)).andExpect(jsonPath("$.dueDay").value(9))
                .andExpect(jsonPath("$.numbers.length()").value(1))
                .andExpect(jsonPath("$.numbers[0].lastDigits").value("1111"));
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$[0].accounts[0].linkedCardId").value(nubank));
    }

    @Test
    @DisplayName("faturas fechadas têm o total do banco, as compras de antes da conexão e já estão pagas")
    void faturasFechadasIguaisAoBanco() throws Exception {
        conectar();
        mes("2026-12").andExpect(jsonPath("$.toPayCents").value(0))
                .andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(81234))
                .andExpect(jsonPath("$.invoices[0].invoice.bankAdjustmentCents").value(1234))
                .andExpect(jsonPath("$.invoices[0].invoice.closingDate").value("2026-12-02"))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("PAID"))
                .andExpect(jsonPath("$.invoices[0].movements.length()").value(1));
        mes("2026-11").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(50000))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("PAID"));
        // o histórico não mexe no saldo de hoje; em 09/01 sai a fatura aberta (150,00) e em 09/02 a parcela 2 (50,00)
        assertThat(saldo("2026-12-16")).isEqualTo(500000);
        assertThat(saldo("2027-01-09")).isEqualTo(485000);
        assertThat(saldo("2027-02-09")).isEqualTo(480000);
    }

    @Test
    @DisplayName("fatura que já estava no CashMe em aberto e o banco deu por paga ganha o pagamento no vencimento")
    void faturaAntigaEmAbertoFicaPagaSemMudarOSaldo() throws Exception {
        compra("Loja", 80000, "2026-11-20");
        assertThat(saldo("2026-12-16")).isEqualTo(420000);
        conectar();
        mes("2026-12").andExpect(jsonPath("$.invoices[0].invoice.status").value("PAID"))
                .andExpect(jsonPath("$.invoices[0].invoice.paymentMovementId").isNotEmpty())
                .andExpect(jsonPath("$.invoices[0].movements.length()").value(1));
        // 5.000,00 - 812,34, o que o banco cobrou
        assertThat(saldo("2026-12-16")).isEqualTo(418766);
    }

    @Test
    @DisplayName("fatura fechada que vence depois da conexão fica em aberto com o total do banco")
    void faturaFechadaAindaNaoPagaFicaEmAberto() throws Exception {
        pluggy.accounts.put("item", List.of(new PluggyAccount("cc", "CREDIT", "CREDIT_CARD", "Ultravioleta", "1111",
                null, "BRL", null)));
        pluggy.bills.put("cc", List.of(bill("dez", "2026-12-20", "2026-12-13", "300.00")));
        compras.clear();
        compras.add(tx("a", "2026-11-20", "280.00", "dez", null, null));
        compras.add(tx("b", "2026-12-13", "40.00", null, null, null));
        conectar();
        mes("2026-12").andExpect(jsonPath("$.toPayCents").value(30000))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("CLOSED"));
        // compra no dia do fechamento vai para a seguinte
        mes("2027-01").andExpect(jsonPath("$.toPayCents").value(4000));
        assertThat(saldo("2026-12-20")).isEqualTo(470000);
    }

    @Test
    @DisplayName("o que muda ou sai do banco muda na fatura; descrição e tags do usuário ficam")
    void acompanhaAsMudancasDoBanco() throws Exception {
        conectar();
        String j1 = movimentoDe("j1");
        editar(j1, "Mercado da esquina", 12000).andExpect(status().isOk());
        editar(j1, "Mercado da esquina", 9000).andExpect(status().isUnprocessableContent());

        compras.set(4, tx("j1", "2026-12-10", "125.50", null, "2027-01", "5162********1111"));
        String j2 = movimentoDe("j2");
        compras.remove(5);
        conectar();
        // 125,50 + 50,00
        mes("2027-01").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(17550));
        call(get("/api/movements/" + j1)).andExpect(jsonPath("$.description").value("Mercado da esquina"))
                .andExpect(jsonPath("$.amountCents").value(12550));
        // nada é apagado: o estorno retirado fica fora da soma
        call(get("/api/movements/" + j2)).andExpect(jsonPath("$.outsideBank").value(true));

        // o banco devolve o mesmo estorno com outro id
        compras.add(credito("j2-novo", "2026-12-12", "-20.00", "ESTORNO"));
        conectar();
        assertThat(movimentoDe("j2-novo")).isEqualTo(j2);
        mes("2027-01").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(15550));
    }

    @Test
    @DisplayName("sincronizar de novo não muda nada")
    void sincronizarDeNovoNaoRepete() throws Exception {
        compra("Feira", 3000, "2026-12-11");
        conectar();
        String antes = estado();
        conectar();
        assertThat(estado()).isEqualTo(antes);
    }

    @Test
    @DisplayName("parcelamento já lançado é reconhecido, mesmo com os centavos divididos de outro jeito")
    void parcelamentoReconhecido() throws Exception {
        // 150,01 em 3x: 50,01 + 50,00 + 50,00
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":15001,"occurredOn":"2026-12-14","description":"Tênis","cardId":"%s",
                 "installments":3}""".formatted(nubank)).andExpect(status().isCreated());
        conectar();
        assertThat(jdbc.queryForObject("select count(*) from movement where user_id = ?::uuid and installment_number is not null "
                + "and bank_state = 'IN_BANK'", Long.class, userId)).isEqualTo(3);
        mes("2027-01").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(15000));
        mes("2027-03").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(5000));
    }

    @Test
    @DisplayName("fatura futura continua somando o que foi lançado à mão")
    void faturaFuturaSomaOManual() throws Exception {
        compra("Curso", 7000, "2027-01-20");
        conectar();
        mes("2027-02").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(12000))
                .andExpect(jsonPath("$.invoices[0].invoice.bankSynced").value(false));
    }

    @Test
    @DisplayName("fechamento que passa para o outro lado do vencimento mantém cada fatura no mês em que vence")
    void trocaDeDiasMantemOMesDoVencimento() throws Exception {
        call(put("/api/cards/" + nubank), """
                {"name":"Fatura Nubank","bank":"Nubank","limitCents":1000000,"closingDay":28,"dueDay":5,
                 "paymentAccountId":"%s"}""".formatted(conta)).andExpect(status().isOk());
        compra("Curso", 7000, "2027-01-10"); // fecha em 28/01 e vence em 05/02
        compra("Curso", 7000, "2027-02-10"); // vence em 05/03
        conectar();
        mes("2027-02").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(12000))
                .andExpect(jsonPath("$.invoices[0].invoice.referenceMonth").value("2027-02"))
                .andExpect(jsonPath("$.invoices[0].invoice.dueDate").value("2027-02-09"));
        mes("2027-03").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(12000));
    }

    @Test
    @DisplayName("ao desconectar, os lançamentos ficam e a fatura volta a ser a soma deles")
    void desconectar() throws Exception {
        compra("Feira", 3000, "2026-12-11");
        conectar();
        String conexao = JsonPath.read(corpo(call(get("/api/open-finance/connections"))), "$[0].id");
        call(delete("/api/open-finance/connections/" + conexao)).andExpect(status().isNoContent());
        mes("2027-01").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(18000))
                .andExpect(jsonPath("$.invoices[0].invoice.bankSynced").value(false));
        mes("2026-12").andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(80000))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("PAID"));
        // 8.000,00 de limite menos 180,00, 50,00 e 50,00 em aberto
        call(get("/api/cards/" + nubank)).andExpect(jsonPath("$.availableLimitCents").value(772000));
    }

    @Test
    @DisplayName("ligação desfeita pelo usuário não volta sozinha")
    void ligacaoDesfeitaNaoVolta() throws Exception {
        conectar();
        String cartao = JsonPath.read(corpo(call(get("/api/open-finance/connections"))), "$[0].accounts[0].id");
        call(put("/api/open-finance/accounts/" + cartao + "/link"), "{}").andExpect(status().isOk());
        conectar();
        call(get("/api/open-finance/connections")).andExpect(jsonPath("$[0].accounts[0].linkedCardId").isEmpty());
    }

    @Test
    @DisplayName("a compra e a fatura do banco não aparecem para outro usuário")
    void isolamento() throws Exception {
        conectar();
        novoUsuario();
        mes("2027-01").andExpect(jsonPath("$.invoices.length()").value(0));
    }

    @Test
    @DisplayName("resumo do mês: o estorno abate o gasto")
    void resumoAbateOEstorno() throws Exception {
        conectar();
        // dezembro: 120,00 - 20,00 + 50,00
        call(get("/api/summary/2026-12")).andExpect(jsonPath("$.expenseCents").value(15000));
    }

    // ---------------------------------------------------------------- ajudantes

    private void conectar() {
        sync.syncItem("item");
    }

    private ResultActions mes(String month) throws Exception {
        return call(get("/api/invoices/month?month=" + month)).andExpect(status().isOk());
    }

    private String compra(String description, long cents, String date) throws Exception {
        return JsonPath.read(corpo(call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":%d,"occurredOn":"%s","description":"%s","cardId":"%s"}"""
                .formatted(cents, date, description, nubank)).andExpect(status().isCreated())), "$[0].id");
    }

    private ResultActions editar(String id, String description, long cents) throws Exception {
        return call(put("/api/movements/" + id), """
                {"status":"DONE","amountCents":%d,"occurredOn":"2026-12-10","description":"%s","cardId":"%s"}"""
                .formatted(cents, description, nubank));
    }

    private String movimentoDe(String pluggyId) {
        return jdbc.queryForObject("select movement_id::text from bank_transaction where pluggy_transaction_id = ?",
                String.class, pluggyId);
    }

    private String estado() {
        return jdbc.queryForList("""
                select m.id, m.amount, m.occurred_on, m.invoice_id, m.bank_state, m.description, i.status, i.due_date,
                       i.closing_date, i.bank_total, i.bank_synced
                from movement m join invoice i on i.id = m.invoice_id where m.user_id = ?::uuid order by m.id""", userId)
                .toString();
    }

    private long saldo(String date) throws Exception {
        return ((Number) JsonPath.read(corpo(call(get("/api/projection?from=%s&to=%s".formatted(date, date)))),
                "$.days[0].balanceCents")).longValue();
    }

    private static PluggyBill bill(String id, String due, String closing, String total) {
        return new PluggyBill(id, due, closing, new BigDecimal(total));
    }

    /** Compra; sem billId está pendente, como o banco manda as da fatura aberta. */
    private static PluggyTransaction tx(String id, String date, String amount, String bill, String forecast, String card) {
        return new PluggyTransaction(id, "cc", Instant.parse(date + "T15:00:00Z"), "Compra " + id, new BigDecimal(amount),
                "DEBIT", bill == null ? "PENDING" : "POSTED",
                new CreditCardMetadata(null, null, null, null, bill, card, forecast), null, null);
    }

    private static PluggyTransaction credito(String id, String date, String amount, String operation) {
        return new PluggyTransaction(id, "cc", Instant.parse(date + "T15:00:00Z"), "Crédito " + id, new BigDecimal(amount),
                "CREDIT", "POSTED", null, null, operation);
    }

    /** Parcela n de 3 de 50,00, todas com a data da compra (14/12). */
    private static PluggyTransaction parcela(String id, int n) {
        Instant date = Instant.parse("2026-12-14T15:00:00Z");
        return new PluggyTransaction(id, "cc", date, "Tênis", new BigDecimal("50.00"), "DEBIT", "PENDING",
                new CreditCardMetadata(n, 3, null, date, null, null, null), null, null);
    }

    private void novoUsuario() throws Exception {
        String res = corpo(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}""".formatted(UUID.randomUUID()))));
        token = JsonPath.read(res, "$.accessToken");
        userId = JsonPath.read(res, "$.user.id");
    }

    private ResultActions call(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder req, String json) throws Exception {
        return call(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String corpo(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(corpo(result.andExpect(status().isCreated())), "$.id");
    }
}
