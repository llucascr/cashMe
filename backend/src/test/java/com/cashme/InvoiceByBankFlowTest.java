package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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

import com.cashme.card.service.BankInvoiceOrganizer;
import com.jayway.jsonpath.JsonPath;

/** Uma fatura por banco (spec 005), com os valores da seção 8.1 do plano. Hoje é 27/12/2026. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InvoiceByBankFlowTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-27T15:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    BankInvoiceOrganizer organizer;

    String token;
    String conta;

    @BeforeEach
    void registra() throws Exception {
        token = novoUsuario();
        conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":100000,"initialBalanceDate":"2026-12-01"}"""));
    }

    // US-01

    @Test
    void doisCartoesDoMesmoBancoCaemNaMesmaFatura() throws Exception {
        String nubank = nubankComDoisFinais();
        compra(nubank, final_(nubank, 0), 18640, "2026-12-10", "Mercado");
        compra(nubank, final_(nubank, 1), 6430, "2026-12-17", "Farmácia");

        call(get("/api/cards/" + nubank + "/invoices"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].referenceMonth").value("2027-01"))
                .andExpect(jsonPath("$[0].dueDate").value("2027-01-15"))
                .andExpect(jsonPath("$[0].totalCents").value(25070));
    }

    @Test
    void naoCriaDuasFaturasDoMesmoBanco() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        fatura("Itaú", 3, 10);
        call(post("/api/cards"), corpo("Outro", " NUBANK ", 8, 15, "")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "Já existe uma fatura do Nubank. Coloque o cartão nela ou junte as duas."));
        String semBanco = fatura(null, 8, 15);
        call(put("/api/cards/" + semBanco), corpo("Outro", "nubank", 8, 15, ""))
                .andExpect(status().isUnprocessableContent());
        // salvar a própria fatura com o mesmo banco continua valendo
        call(put("/api/cards/" + nubank), corpo("Nubank", "Nubank", 8, 15, "")).andExpect(status().isOk());
    }

    @Test
    void editarOsCartoesMantemAsComprasNaFatura() throws Exception {
        String nubank = nubankComDoisFinais();
        String fica = final_(nubank, 0);
        String sai = final_(nubank, 1);
        String mercado = compra(nubank, fica, 18640, "2026-12-10", "Mercado");
        String farmacia = compra(nubank, sai, 6430, "2026-12-17", "Farmácia");

        call(put("/api/cards/" + nubank), corpo("Nubank", "Nubank", 8, 15, """
                ,"numbers":[{"id":"%s","lastDigits":"9999","virtual":false},{"lastDigits":"1111","virtual":true}]"""
                .formatted(fica))).andExpect(status().isOk())
                .andExpect(jsonPath("$.numbers.length()").value(2))
                .andExpect(jsonPath("$.numbers[0].id").value(fica))
                .andExpect(jsonPath("$.numbers[1].lastDigits").value("1111"))
                .andExpect(jsonPath("$.lastDigits").value("9999"));

        call(get("/api/movements/" + mercado)).andExpect(jsonPath("$.cardNumberId").value(fica));
        call(get("/api/movements/" + farmacia)).andExpect(jsonPath("$.cardNumberId").isEmpty())
                .andExpect(jsonPath("$.cardId").value(nubank));
    }

    @Test
    void clienteAntigoContinuaFuncionando() throws Exception {
        // sem bank nem numbers, como o iOS de hoje
        String cartao = id(call(post("/api/cards"), """
                {"name":"Visa","limitCents":500000,"closingDay":8,"dueDay":15,"paymentAccountId":"%s",
                 "lastDigits":"3108","virtual":false}""".formatted(conta)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.lastDigits").value("3108"))
                .andExpect(jsonPath("$.numbers[0].lastDigits").value("3108")));
        String numero = final_(cartao, 0);
        call(put("/api/cards/" + cartao), corpo("Nubank", "Nubank", 8, 15, "")).andExpect(status().isOk());
        String m = compra(cartao, numero, 1000, "2026-12-10", "Café");

        call(put("/api/movements/" + m), """
                {"status":"DONE","amountCents":1200,"occurredOn":"2026-12-10","description":"Café","cardId":"%s"}"""
                .formatted(cartao)).andExpect(status().isOk()).andExpect(jsonPath("$.cardNumberId").value(numero));
        call(put("/api/cards/" + cartao), """
                {"name":"Roxinho","limitCents":500000,"closingDay":8,"dueDay":15,"paymentAccountId":"%s",
                 "lastDigits":"3109","virtual":false}""".formatted(conta)).andExpect(status().isOk())
                .andExpect(jsonPath("$.bank").value("Nubank"))
                .andExpect(jsonPath("$.numbers.length()").value(1))
                .andExpect(jsonPath("$.numbers[0].id").value(numero))
                .andExpect(jsonPath("$.numbers[0].lastDigits").value("3109"));
    }

    @Test
    void compraSemCartaoInformadoUsaOUnicoDaFatura() throws Exception {
        String umSo = id(call(post("/api/cards"), corpo("Itaú", "Itaú", 3, 10, """
                ,"numbers":[{"lastDigits":"7741","virtual":false}]""")));
        String semCartao = """
                {"kind":"EXPENSE","amountCents":1000,"occurredOn":"2026-12-10","description":"Café","cardId":"%s"}""";
        call(post("/api/movements"), semCartao.formatted(umSo)).andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].cardNumberId").value(final_(umSo, 0)));
        // com dois cartões não dá para saber qual foi
        call(post("/api/movements"), semCartao.formatted(nubankComDoisFinais())).andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].cardNumberId").isEmpty());
    }

    @Test
    void finalDeOutraFaturaERecusado() throws Exception {
        String nubank = nubankComDoisFinais();
        String itau = fatura("Itaú", 3, 10);
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":100,"occurredOn":"2026-12-10","cardId":"%s","cardNumberId":"%s"}"""
                .formatted(itau, final_(nubank, 0))).andExpect(status().isNotFound());
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":100,"occurredOn":"2026-12-10","accountId":"%s","cardNumberId":"%s"}"""
                .formatted(conta, final_(nubank, 0))).andExpect(status().isUnprocessableContent());
    }

    @Test
    void assinaturaLevaOFinalParaOsPrevistos() throws Exception {
        String nubank = nubankComDoisFinais();
        String virtual = final_(nubank, 1);
        String rec = assinatura(nubank, virtual);
        String lista = body(call(get("/api/movements?recurrenceId=" + rec)));
        assertThat((List<String>) JsonPath.read(lista, "$[*].cardNumberId")).isNotEmpty().containsOnly(virtual);
        call(get("/api/recurrences/" + rec)).andExpect(jsonPath("$.cardNumberId").value(virtual));
    }

    // US-02

    @Test
    void mesMostraFaturasPeloVencimentoEQuantoFaltaPagar() throws Exception {
        String nubank = nubankComDoisFinais();
        String itau = fatura("Itaú", 3, 10);
        String c6 = fatura("C6 Bank", 2, 8);
        compra(nubank, null, 119170, "2026-12-20", "Notebook");
        compra(itau, null, 67710, "2026-12-13", "Passagem");
        compra(c6, null, 51035, "2026-12-14", "Mercado");

        // sem mês: abre no da primeira fatura não paga
        String mes = body(call(get("/api/invoices/month")).andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-01"))
                .andExpect(jsonPath("$.toPayCents").value(237915)));
        assertThat((List<String>) JsonPath.read(mes, "$.invoices[*].invoice.cardId")).containsExactly(c6, itau, nubank);

        String faturaC6 = JsonPath.read(mes, "$.invoices[0].invoice.id");
        call(post("/api/invoices/" + faturaC6 + "/payment"), "{}").andExpect(status().isOk());
        call(get("/api/invoices/month?month=2027-01"))
                .andExpect(jsonPath("$.toPayCents").value(186880))
                .andExpect(jsonPath("$.invoices.length()").value(3))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("PAID"));
    }

    @Test
    void mesTrazAsContasEOSubtotalPorCartao() throws Exception {
        String nubank = nubankComDoisFinais();
        compra(nubank, final_(nubank, 0), 18640, "2026-12-10", "Mercado");
        compra(nubank, final_(nubank, 1), 6430, "2026-12-17", "Farmácia");
        call(get("/api/invoices/month?month=2027-01"))
                .andExpect(jsonPath("$.invoices[0].invoice.totalCents").value(25070))
                .andExpect(jsonPath("$.invoices[0].movements[0].description").value("Mercado"))
                .andExpect(jsonPath("$.invoices[0].movements[1].description").value("Farmácia"))
                .andExpect(jsonPath("$.invoices[0].numbers[0].lastDigits").value("3108"))
                .andExpect(jsonPath("$.invoices[0].numbers[0].totalCents").value(18640))
                .andExpect(jsonPath("$.invoices[0].numbers[1].lastDigits").value("0592"))
                .andExpect(jsonPath("$.invoices[0].numbers[1].totalCents").value(6430))
                .andExpect(jsonPath("$.invoices[0].numbers[1].count").value(1));
    }

    @Test
    void faturaQueFechaEmDezembroEVenceEmJaneiroApareceEmJaneiro() throws Exception {
        String c6 = fatura("C6 Bank", 28, 5);
        compra(c6, null, 1000, "2026-12-20", "Café");
        call(get("/api/invoices/month?month=2027-01"))
                .andExpect(jsonPath("$.invoices[0].invoice.referenceMonth").value("2026-12"))
                .andExpect(jsonPath("$.invoices[0].invoice.dueDate").value("2027-01-05"));
        call(get("/api/invoices/month?month=2026-12")).andExpect(jsonPath("$.invoices.length()").value(0));
    }

    @Test
    void semFaturaNenhumaAbreNoMesAtual() throws Exception {
        call(get("/api/invoices/month")).andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.toPayCents").value(0));
    }

    // US-03

    @Test
    void juntarMoveAsNaoPagasEMantemAsPagas() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        String virtual = id(call(post("/api/cards"), corpo("Nubank virtual", null, 12, 20,
                ",\"numbers\":[{\"lastDigits\":\"0592\",\"virtual\":true}]")).andExpect(status().isCreated()));
        String numero = final_(virtual, 0);
        String antiga = compra(virtual, numero, 3000, "2026-11-05", "Livro");
        String faturaPaga = JsonPath.read(body(call(get("/api/movements/" + antiga))), "$.invoiceId");
        String pagamento = JsonPath.read(body(call(post("/api/invoices/" + faturaPaga + "/payment"),
                "{\"paidOn\":\"2026-11-20\"}").andExpect(status().isOk())), "$.paymentMovementId");
        String farmacia = compra(virtual, numero, 6430, "2026-12-10", "Farmácia");
        String faturaVelha = JsonPath.read(body(call(get("/api/movements/" + farmacia))), "$.invoiceId");
        String rec = assinatura(virtual, numero);
        String debito = id(call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":100,"occurredOn":"2026-11-10","accountId":"%s","chargedCardId":"%s"}"""
                .formatted(conta, virtual)), "$[0].id");
        call(get("/api/invoices/" + faturaVelha)).andExpect(jsonPath("$.dueDate").value("2026-12-20"));

        call(post("/api/cards/" + virtual + "/merge"), "{\"targetCardId\":\"%s\"}".formatted(nubank))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nubank))
                .andExpect(jsonPath("$.numbers[0].id").value(numero));

        String depois = body(call(get("/api/movements/" + farmacia))
                .andExpect(jsonPath("$.cardId").value(nubank))
                .andExpect(jsonPath("$.cardNumberId").value(numero))
                .andExpect(jsonPath("$.description").value("Farmácia"))
                .andExpect(jsonPath("$.amountCents").value(6430))
                .andExpect(jsonPath("$.occurredOn").value("2026-12-10")));
        call(get("/api/invoices/" + JsonPath.read(depois, "$.invoiceId")))
                .andExpect(jsonPath("$.dueDate").value("2027-01-15"));
        call(get("/api/invoices/" + faturaVelha)).andExpect(status().isNotFound());
        // a paga e o pagamento ficam no cadastro antigo, arquivado
        call(get("/api/invoices/" + faturaPaga)).andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.totalCents").value(3000))
                .andExpect(jsonPath("$.paymentMovementId").value(pagamento));
        call(get("/api/cards/" + virtual)).andExpect(jsonPath("$.archived").value(true));
        call(get("/api/recurrences/" + rec)).andExpect(jsonPath("$.cardId").value(nubank));
        assertThat((List<String>) JsonPath.read(body(call(get("/api/movements?recurrenceId=" + rec))), "$[*].cardId"))
                .containsOnly(nubank);
        call(get("/api/movements/" + debito)).andExpect(jsonPath("$.chargedCardId").value(nubank));
    }

    @Test
    void juntarMudaSoODiaEmQueOSaldoCai() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        String virtual = fatura(null, 12, 20);
        compra(virtual, null, 6430, "2026-12-10", "Farmácia");
        saldo("2026-12-20", 93570);
        saldo("2027-01-15", 93570);
        call(post("/api/cards/" + virtual + "/merge"), "{\"targetCardId\":\"%s\"}".formatted(nubank))
                .andExpect(status().isOk());
        saldo("2026-12-20", 100000);
        saldo("2027-01-14", 100000);
        saldo("2027-01-15", 93570);
    }

    @Test
    void juntarLevaALigacaoComOBanco() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        String virtual = fatura(null, 12, 20);
        UUID user = jdbc.queryForObject("select user_id from credit_card where id = ?::uuid", UUID.class, nubank);
        UUID conn = UUID.randomUUID();
        jdbc.update("insert into bank_connection (id, user_id, pluggy_item_id, status, cutoff_date) "
                + "values (?, ?, ?, 'UPDATED', '2026-12-01')", conn, user, conn.toString());
        jdbc.update("insert into bank_account (user_id, connection_id, pluggy_account_id, type, linked_card_id) "
                + "values (?, ?, ?, 'CREDIT', ?::uuid)", user, conn, conn.toString(), virtual);
        call(post("/api/cards/" + virtual + "/merge"), "{\"targetCardId\":\"%s\"}".formatted(nubank))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select linked_card_id::text from bank_account where connection_id = ?",
                String.class, conn)).isEqualTo(nubank);
    }

    @Test
    void juntarNumaFaturaPagaERecusadoENadaMuda() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        String virtual = fatura(null, 12, 20);
        String mercado = compra(nubank, null, 1000, "2026-12-15", "Mercado");
        String paga = JsonPath.read(body(call(get("/api/movements/" + mercado))), "$.invoiceId");
        call(post("/api/invoices/" + paga + "/payment"), "{}").andExpect(status().isOk());
        String cedo = compra(virtual, null, 500, "2026-11-20", "Cinema");
        String farmacia = compra(virtual, null, 6430, "2026-12-10", "Farmácia");

        String erro = body(call(post("/api/cards/" + virtual + "/merge"), "{\"targetCardId\":\"%s\"}".formatted(nubank))
                .andExpect(status().isUnprocessableContent()));
        assertThat((String) JsonPath.read(erro, "$.detail")).contains("2027-01").contains("Nubank");
        call(get("/api/movements/" + cedo)).andExpect(jsonPath("$.cardId").value(virtual));
        call(get("/api/movements/" + farmacia)).andExpect(jsonPath("$.cardId").value(virtual));
        call(get("/api/cards/" + virtual)).andExpect(jsonPath("$.archived").value(false));
    }

    @Test
    void juntarRecusaDestinosInvalidos() throws Exception {
        String nubank = fatura("Nubank", 8, 15);
        String itau = fatura("Itaú", 3, 10);
        String semBanco = fatura(null, 3, 10);
        String outroSemBanco = fatura(null, 3, 10);
        juntar(nubank, nubank).andExpect(status().isUnprocessableContent());
        juntar(itau, nubank).andExpect(status().isUnprocessableContent());
        juntar(semBanco, outroSemBanco).andExpect(status().isUnprocessableContent());
        juntar(semBanco, nubank).andExpect(status().isOk());
        juntar(semBanco, nubank).andExpect(status().isUnprocessableContent());
        juntar(outroSemBanco, semBanco).andExpect(status().isUnprocessableContent());
    }

    @Test
    void usuarioNaoVeNemJuntaFaturasDeOutro() throws Exception {
        String nubank = nubankComDoisFinais();
        String numero = final_(nubank, 0);
        compra(nubank, numero, 1000, "2026-12-10", "Café");
        token = novoUsuario();
        conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":0}"""));
        String meu = fatura("Nubank", 8, 15);
        call(get("/api/invoices/month?month=2027-01")).andExpect(jsonPath("$.invoices.length()").value(0));
        juntar(nubank, meu).andExpect(status().isNotFound());
        juntar(meu, nubank).andExpect(status().isNotFound());
        call(put("/api/cards/" + meu), corpo("Nubank", "Nubank", 8, 15,
                ",\"numbers\":[{\"id\":\"%s\",\"lastDigits\":\"1111\"}]".formatted(numero)))
                .andExpect(status().isNotFound());
    }

    // RF-09

    @Test
    void cadastrosAntigosDoMesmoBancoViramUmaFaturaSo() throws Exception {
        String virtual = antigo("Cartão Virtual Nubank", "0592", true, 5, 10, 30000);
        String fisico = antigo("Cartão Físico Nubank", "3108", false, 5, 10, 80000);
        String outro = antigo("Cartão da loja", "1234", false, 5, 10, 10000);
        compra(fisico, null, 43657, "2026-12-21", "Mercado");
        compra(virtual, null, 20171, "2026-12-21", "Jornal");

        organizer.organize();
        organizer.organize();

        call(get("/api/cards/" + fisico)).andExpect(jsonPath("$.bank").value("Nubank"))
                .andExpect(jsonPath("$.name").value("Nubank"))
                .andExpect(jsonPath("$.limitCents").value(80000))
                .andExpect(jsonPath("$.numbers[0].lastDigits").value("3108"))
                .andExpect(jsonPath("$.numbers[1].lastDigits").value("0592"));
        call(get("/api/cards/" + virtual)).andExpect(jsonPath("$.archived").value(true));
        call(get("/api/cards/" + outro)).andExpect(jsonPath("$.bank").isEmpty())
                .andExpect(jsonPath("$.archived").value(false));
        call(get("/api/invoices/month?month=2027-01")).andExpect(jsonPath("$.toPayCents").value(63828))
                .andExpect(jsonPath("$.invoices.length()").value(1))
                .andExpect(jsonPath("$.invoices[0].numbers[0].totalCents").value(43657))
                .andExpect(jsonPath("$.invoices[0].numbers[1].totalCents").value(20171));
    }

    @Test
    void cadastrosAntigosComVencimentoDiferenteEsperamOUsuario() throws Exception {
        String fisico = antigo("Nubank", "3108", false, 5, 10, 80000);
        String virtual = antigo("Nubank virtual", "0592", true, 5, 20, 80000);
        organizer.organize();
        call(get("/api/cards/" + fisico)).andExpect(jsonPath("$.bank").value("Nubank"));
        call(get("/api/cards/" + virtual)).andExpect(jsonPath("$.bank").isEmpty())
                .andExpect(jsonPath("$.archived").value(false));
    }

    @Test
    void cadastroAntigoQueNaoPodeSerJuntadoFicaComoEsta() throws Exception {
        String fisico = antigo("Nubank", "3108", false, 5, 10, 80000);
        String virtual = antigo("Nubank virtual", "0592", true, 5, 10, 90000);
        String mercado = compra(fisico, null, 1000, "2026-12-15", "Mercado");
        String paga = JsonPath.read(body(call(get("/api/movements/" + mercado))), "$.invoiceId");
        call(post("/api/invoices/" + paga + "/payment"), "{}").andExpect(status().isOk());
        String farmacia = compra(virtual, null, 6430, "2026-12-20", "Farmácia");
        organizer.organize();
        call(get("/api/movements/" + farmacia)).andExpect(jsonPath("$.cardId").value(virtual));
        call(get("/api/cards/" + virtual)).andExpect(jsonPath("$.archived").value(false));
        call(get("/api/cards/" + fisico)).andExpect(jsonPath("$.limitCents").value(80000));
    }

    private String antigo(String nome, String fim, boolean virtual, int fecha, int vence, int limite) throws Exception {
        return id(call(post("/api/cards"), """
                {"name":"%s","limitCents":%d,"closingDay":%d,"dueDay":%d,"paymentAccountId":"%s","lastDigits":"%s",
                 "virtual":%s}""".formatted(nome, limite, fecha, vence, conta, fim, virtual))
                .andExpect(status().isCreated()));
    }

    private ResultActions juntar(String origem, String destino) throws Exception {
        return call(post("/api/cards/" + origem + "/merge"), "{\"targetCardId\":\"%s\"}".formatted(destino));
    }

    private void saldo(String dia, int centavos) throws Exception {
        call(get("/api/projection?from=" + dia + "&to=" + dia))
                .andExpect(jsonPath("$.days[0].balanceCents").value(centavos));
    }

    private String nubankComDoisFinais() throws Exception {
        return id(call(post("/api/cards"), corpo("Nubank", "Nubank", 8, 15, """
                ,"numbers":[{"lastDigits":"3108","virtual":false},{"lastDigits":"0592","virtual":true}]"""))
                .andExpect(status().isCreated()));
    }

    private String fatura(String banco, int fecha, int vence) throws Exception {
        return id(call(post("/api/cards"), corpo(banco == null ? "Sem banco" : banco, banco, fecha, vence, ""))
                .andExpect(status().isCreated()));
    }

    private String corpo(String nome, String banco, int fecha, int vence, String extra) {
        return """
                {"name":"%s","bank":%s,"limitCents":500000,"closingDay":%d,"dueDay":%d,"paymentAccountId":"%s"%s}"""
                .formatted(nome, banco == null ? "null" : "\"" + banco + "\"", fecha, vence, conta, extra);
    }

    private String final_(String cartao, int i) throws Exception {
        return JsonPath.read(body(call(get("/api/cards/" + cartao))), "$.numbers[" + i + "].id");
    }

    private String compra(String cartao, String numero, int centavos, String dia, String nome) throws Exception {
        return id(call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":%d,"occurredOn":"%s","description":"%s","cardId":"%s","cardNumberId":%s}"""
                .formatted(centavos, dia, nome, cartao, numero == null ? "null" : "\"" + numero + "\""))
                .andExpect(status().isCreated()), "$[0].id");
    }

    private String assinatura(String cartao, String numero) throws Exception {
        return id(call(post("/api/recurrences"), """
                {"kind":"EXPENSE","amountCents":5590,"description":"Netflix","cardId":"%s","cardNumberId":"%s",
                 "frequency":"MONTHLY","startDate":"2027-01-15"}""".formatted(cartao, numero))
                .andExpect(status().isCreated()));
    }

    private String novoUsuario() throws Exception {
        return JsonPath.read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}""".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions call(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder req, String json) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static String body(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String id(ResultActions r) throws Exception {
        return id(r, "$.id");
    }

    private static String id(ResultActions r, String path) throws Exception {
        return JsonPath.read(body(r), path);
    }
}
