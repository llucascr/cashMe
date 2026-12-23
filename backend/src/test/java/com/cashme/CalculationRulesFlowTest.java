package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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

import com.cashme.recurrence.service.RecurrenceService;
import com.jayway.jsonpath.JsonPath;

/**
 * Regras de cálculo que o {@link ApiFlowTest} não cobre (spec 003, US-03), com os valores da seção 8.1 do plano.
 * O relógio começa em 06/12/2026 12:00 de Brasília e alguns cenários o adiantam.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CalculationRulesFlowTest {

    static final Instant TODAY = Instant.parse("2026-12-06T15:00:00Z");
    static final String PASSWORD = "senha-forte-1";

    /** Clock que o teste pode mudar no meio do cenário. */
    static class MutableClock extends Clock {
        private volatile Instant instant = TODAY;

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    @TestConfiguration
    static class AdjustableClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    RecurrenceService recurrences;

    String email;
    String token;

    @BeforeEach
    void registra() throws Exception {
        clock.set(TODAY);
        email = UUID.randomUUID() + "@teste.com";
        token = JsonPath.read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Teste","email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    @Test
    void diarioCortaParaBaixoEContaOCartaoNoGastoDeHoje() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":130000}"""));
        String cartao = id(call(post("/api/cards"), """
                {"name":"Visa","limitCents":500000,"closingDay":3,"dueDay":10,"paymentAccountId":"%s"}"""
                .formatted(conta)));
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":3000,"occurredOn":"2026-12-06","accountId":"%s"}""".formatted(conta))
                .andExpect(status().isCreated());
        // fecha dia 3: a compra de hoje vai para a fatura de janeiro e não mexe no saldo de dezembro
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":2000,"occurredOn":"2026-12-06","cardId":"%s"}""".formatted(cartao))
                .andExpect(status().isCreated());
        call(put("/api/plans/2026-12"), """
                {"savingsGoalCents":20000}""");

        // (1.270,00 + 30,00 - 200,00) / 26 = 42,307... cortado para 42,30 (arredondado seria 42,31)
        call(get("/api/today"))
                .andExpect(jsonPath("$.balanceTodayCents").value(127000))
                .andExpect(jsonPath("$.endOfMonthBalanceCents").value(127000))
                .andExpect(jsonPath("$.daysRemaining").value(26))
                .andExpect(jsonPath("$.dailyAvailableCents").value(4230))
                .andExpect(jsonPath("$.spentTodayCents").value(5000))
                .andExpect(jsonPath("$.remainingTodayCents").value(-770));
    }

    @Test
    void saldoInicialSoValeAPartirDaData() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":50000,"initialBalanceDate":"2026-12-01"}"""));
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":10000,"occurredOn":"2026-11-30","accountId":"%s"}""".formatted(conta))
                .andExpect(status().isCreated());
        call(post("/api/movements"), """
                {"kind":"EXPENSE","amountCents":5000,"occurredOn":"2026-12-01","accountId":"%s"}""".formatted(conta))
                .andExpect(status().isCreated());

        // a saída de 30/11 é anterior ao saldo inicial e não conta
        call(get("/api/today")).andExpect(jsonPath("$.balanceTodayCents").value(45000));
        call(get("/api/accounts/" + conta)).andExpect(jsonPath("$.balanceTodayCents").value(45000));
    }

    @Test
    void hojeSegueOFusoDoUsuario() throws Exception {
        // 07/12 01:30 UTC = 06/12 22:30 em Brasília
        moveClockTo("2026-12-07T01:30:00Z");
        call(get("/api/today"))
                .andExpect(jsonPath("$.today").value("2026-12-06"))
                .andExpect(jsonPath("$.daysRemaining").value(26));

        call(put("/api/me"), """
                {"name":"Teste","timezone":"UTC"}""").andExpect(status().isOk());
        call(get("/api/today"))
                .andExpect(jsonPath("$.today").value("2026-12-07"))
                .andExpect(jsonPath("$.daysRemaining").value(25));
    }

    @Test
    void rotinaDiariaEstendeOHorizonteDaRecorrencia() throws Exception {
        String conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":0}"""));
        String rec = id(call(post("/api/recurrences"), """
                {"kind":"EXPENSE","amountCents":10000,"description":"Academia","accountId":"%s",
                 "frequency":"MONTHLY","startDate":"2026-12-10"}""".formatted(conta))
                .andExpect(jsonPath("$.generatedUntil").value("2027-12-31")));
        // 10/12/2026 até 10/12/2027
        assertThat(occurrences(rec)).isEqualTo(13);

        moveClockTo("2027-01-01T15:00:00Z");
        recurrences.extendAll();

        call(get("/api/recurrences/" + rec)).andExpect(jsonPath("$.generatedUntil").value("2028-01-31"));
        String lista = call(get("/api/movements?recurrenceId=" + rec)).andReturn().getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(lista, "$.length()")).isEqualTo(14);
        assertThat((String) JsonPath.read(lista, "$[0].occurredOn")).isEqualTo("2028-01-10");
    }

    /** O JwtDecoder usa o mesmo Clock: depois de adiantar o relógio o token antigo vence, então entra de novo. */
    private void moveClockTo(String instant) throws Exception {
        clock.set(Instant.parse(instant));
        token = JsonPath.read(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private int occurrences(String recurrenceId) throws Exception {
        return JsonPath.read(call(get("/api/movements?recurrenceId=" + recurrenceId)).andReturn().getResponse()
                .getContentAsString(), "$.length()");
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
