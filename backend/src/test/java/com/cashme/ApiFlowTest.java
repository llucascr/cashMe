package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

/**
 * Fluxo completo contra um PostgreSQL de verdade (banco cashme_test), com o relógio parado em 06/12/2026 12:00 de
 * Brasília.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiFlowTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-06T15:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;

    String token;

    @BeforeEach
    void registra() throws Exception {
        String body = """
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}
                """.formatted(UUID.randomUUID());
        token = JsonPath.read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
    }

    @Test
    void semTokenNaoEntra() throws Exception {
        mvc.perform(get("/api/accounts")).andExpect(status().isUnauthorized());
    }

    @Test
    void usuarioNaoVeDadosDeOutro() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Conta","type":"CHECKING","initialBalanceCents":1000}"""));
        registra();
        call(get("/api/accounts/" + conta)).andExpect(status().isNotFound());
    }

    @Test
    void saldoProjetadoComCartaoParcelaRecorrenciaEReserva() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":300000}"""));
        String reserva = id(call(post("/api/accounts"), """
                {"name":"Caixinha","type":"RESERVE","initialBalanceCents":0}"""));
        String cartao = id(call(post("/api/cards"), """
                {"name":"Visa","limitCents":500000,"closingDay":3,"dueDay":10,"paymentAccountId":"%s"}"""
                .formatted(conta)));

        // compra de R$ 1.000 em 3x no dia 06/12: fecha dia 3, então as parcelas caem nas faturas de jan, fev e mar
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":100000,"occurredOn":"2026-12-06","description":"TV",
                 "cardId":"%s","installments":3}""".formatted(cartao))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].amountCents").value(33334))
                .andExpect(jsonPath("$[1].amountCents").value(33333));
        call(get("/api/cards/" + cartao + "/invoices"))
                .andExpect(jsonPath("$[0].referenceMonth").value("2027-01"))
                .andExpect(jsonPath("$[0].dueDate").value("2027-01-10"))
                .andExpect(jsonPath("$[0].totalCents").value(33334));
        call(get("/api/cards/" + cartao)).andExpect(jsonPath("$.availableLimitCents").value(400000));

        // gasto de hoje na conta, salário mensal a partir de 05/01 e R$ 200 guardados na reserva dia 20
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":5000,"occurredOn":"2026-12-06","accountId":"%s"}""".formatted(conta));
        call(post("/api/recurrences"), """
                {"kind":"INCOME","amountCents":500000,"description":"Salário","accountId":"%s",
                 "frequency":"MONTHLY","startDate":"2027-01-05"}""".formatted(conta))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.generatedUntil").value("2027-12-31"));
        call(post("/api/movements"), """
                {"kind":"TRANSFER","amountCents":20000,"occurredOn":"2026-12-20","accountId":"%s",
                 "destinationAccountId":"%s"}""".formatted(conta, reserva))
                .andExpect(jsonPath("$[0].status").value("PLANNED"));
        call(put("/api/plans/2026-12"), """
                {"savingsGoalCents":50000}""");

        // Hoje: 3000 - 50 = 2950. Fim do mês: 2950 - 200 (reserva) = 2750.
        // Diário: (2750 + 50 gastos hoje - 500 de meta) / 26 dias = 88,46
        call(get("/api/today"))
                .andExpect(jsonPath("$.balanceTodayCents").value(295000))
                .andExpect(jsonPath("$.endOfMonthBalanceCents").value(275000))
                .andExpect(jsonPath("$.daysRemaining").value(26))
                .andExpect(jsonPath("$.dailyAvailableCents").value(8846))
                .andExpect(jsonPath("$.spentTodayCents").value(38334));

        // Janeiro: +5000 de salário no dia 5, -333,34 de fatura no dia 10
        String proj = call(get("/api/projection?from=2027-01-04&to=2027-01-10")).andReturn().getResponse()
                .getContentAsString();
        assertThat((Integer) JsonPath.read(proj, "$.days[0].balanceCents")).isEqualTo(275000);
        assertThat((Integer) JsonPath.read(proj, "$.days[1].balanceCents")).isEqualTo(775000);
        assertThat((Integer) JsonPath.read(proj, "$.days[6].balanceCents")).isEqualTo(741666);

        call(get("/api/accounts"))
                .andExpect(jsonPath("$[?(@.name=='Corrente')].balanceTodayCents").value(295000));
        call(get("/api/summary/2026-12"))
                .andExpect(jsonPath("$.expenseCents").value(38334))
                .andExpect(jsonPath("$.reserveNetCents").value(20000));
    }

    @Test
    void pagarFaturaTiraElaDaProjecaoEDesfazerVolta() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":100000}"""));
        String cartao = id(call(post("/api/cards"), """
                {"name":"Master","limitCents":100000,"closingDay":1,"dueDay":8,"paymentAccountId":"%s"}"""
                .formatted(conta)));
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":30000,"occurredOn":"2026-12-06","cardId":"%s"}""".formatted(cartao));
        String fatura = JsonPath.read(call(get("/api/cards/" + cartao + "/invoices")).andReturn().getResponse()
                .getContentAsString(), "$[0].id");

        call(get("/api/projection?from=2027-01-08&to=2027-01-08")).andExpect(jsonPath("$.days[0].balanceCents").value(70000));

        call(post("/api/invoices/" + fatura + "/payment"), "{}")
                .andExpect(jsonPath("$.status").value("PAID"));
        // a lista de todas as faturas traz o mesmo total e o pagamento
        call(get("/api/invoices"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(fatura))
                .andExpect(jsonPath("$[0].totalCents").value(30000))
                .andExpect(jsonPath("$[0].status").value("PAID"))
                .andExpect(jsonPath("$[0].paymentMovementId").isNotEmpty());
        call(get("/api/today")).andExpect(jsonPath("$.balanceTodayCents").value(70000));
        call(get("/api/projection?from=2027-01-08&to=2027-01-08")).andExpect(jsonPath("$.days[0].balanceCents").value(70000));
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":100,"occurredOn":"2026-12-07","cardId":"%s"}""".formatted(cartao))
                .andExpect(status().isUnprocessableContent());

        call(delete("/api/invoices/" + fatura + "/payment")).andExpect(jsonPath("$.status").value("OPEN"));
        call(get("/api/today")).andExpect(jsonPath("$.balanceTodayCents").value(100000));
    }

    @Test
    void editarRecorrenciaRegeneraSoOsPrevistosFuturos() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":0,"initialBalanceDate":"2026-01-01"}"""));
        String body = """
                {"kind":"EXPENSE","amountCents":%d,"description":"Aluguel","accountId":"%s",
                 "frequency":"MONTHLY","startDate":"2026-11-10"}""";
        String rec = id(call(post("/api/recurrences"), body.formatted(150000, conta)));

        // 10/11 já passou e fica pendente; confirma ela
        String pendente = JsonPath.read(call(get("/api/movements/pending")).andReturn().getResponse()
                .getContentAsString(), "$[0].id");
        call(post("/api/movements/" + pendente + "/confirm"), "{}").andExpect(jsonPath("$.status").value("DONE"));

        call(put("/api/recurrences/" + rec), body.formatted(160000, conta)).andExpect(status().isOk());
        String lista = call(get("/api/movements?recurrenceId=" + rec)).andReturn().getResponse().getContentAsString();
        // 10/11/2026 até 10/12/2027 = 14 ocorrências; a confirmada mantém o valor antigo
        assertThat((Integer) JsonPath.read(lista, "$.length()")).isEqualTo(14);
        assertThat((Integer) JsonPath.read(lista, "$[13].amountCents")).isEqualTo(150000);
        assertThat((Integer) JsonPath.read(lista, "$[0].amountCents")).isEqualTo(160000);

        call(delete("/api/recurrences/" + rec)).andExpect(status().isNoContent());
        lista = call(get("/api/movements?accountId=" + conta)).andReturn().getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(lista, "$.length()")).isEqualTo(1);
    }

    @Test
    void anteciparInicioDaAssinaturaGeraAsCobrancasQueFaltavam() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":0,"initialBalanceDate":"2026-01-01"}"""));
        String cartao = id(call(post("/api/cards"), """
                {"name":"Nubank","limitCents":500000,"closingDay":5,"dueDay":10,"paymentAccountId":"%s"}"""
                .formatted(conta)));
        String body = """
                {"kind":"EXPENSE","amountCents":4832,"description":"ClearMyMac","cardId":"%s",
                 "frequency":"MONTHLY","startDate":"%s"}""";
        // criada com a data de hoje (06/12) e depois corrigida para a compra de verdade, em 05/12
        String rec = id(call(post("/api/recurrences"), body.formatted(cartao, "2026-12-06")));
        call(put("/api/recurrences/" + rec), body.formatted(cartao, "2026-12-05")).andExpect(status().isOk());

        String lista = call(get("/api/movements?recurrenceId=" + rec)).andReturn().getResponse().getContentAsString();
        // 05/12/2026 até 05/12/2027 = 13 cobranças; a de 05/12 (dia do fechamento) cai na fatura de janeiro
        assertThat((Integer) JsonPath.read(lista, "$.length()")).isEqualTo(13);
        assertThat((String) JsonPath.read(lista, "$[12].occurredOn")).isEqualTo("2026-12-05");
        String fatura = JsonPath.read(lista, "$[12].invoiceId");
        call(get("/api/invoices/" + fatura)).andExpect(jsonPath("$.referenceMonth").value("2027-01"))
                .andExpect(jsonPath("$.dueDate").value("2027-01-10"))
                .andExpect(jsonPath("$.totalCents").value(4832));
    }

    @Test
    void refreshTokenGiraEReusoDerrubaSessao() throws Exception {
        String email = UUID.randomUUID() + "@teste.com";
        String reg = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"A","email":"%s","password":"senha-forte-1"}""".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        String refresh = JsonPath.read(reg, "$.refreshToken");
        String body = "{\"refreshToken\":\"" + refresh + "\"}";
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"errada"}""".formatted(email))).andExpect(status().isUnauthorized());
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
