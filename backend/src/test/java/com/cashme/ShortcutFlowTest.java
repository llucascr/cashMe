package com.cashme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

/** Atalho do iPhone (spec 007, US-03), com o relógio parado em 29/12/2026 10:20 de Brasília. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShortcutFlowTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-29T13:20:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;

    String token;
    String userId;
    String nubank;

    @BeforeEach
    void registra() throws Exception {
        novoUsuario();
        nubank = id(call(post("/api/accounts"), """
                {"name":"Nubank","type":"CHECKING","initialBalanceCents":100000,"initialBalanceDate":"2026-12-01"}"""));
    }

    @Test
    void compraDoAtalhoViraSaidaHojeNaContaDaChave() throws Exception {
        // C7: 1.000,00 - 14,90 = 985,10
        String chave = chave("Nubank", nubank);
        compra(chave, "R$ 14,90", "Padaria").andExpect(status().isOk())
                .andExpect(jsonPath("$.recorded").value(true));
        String movimento = jdbc.queryForObject(
                "select id::text from movement where user_id = ?::uuid", String.class, userId);
        call(get("/api/movements/" + movimento))
                .andExpect(jsonPath("$.kind").value("EXPENSE"))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.amountCents").value(1490))
                .andExpect(jsonPath("$.occurredOn").value("2026-12-29"))
                .andExpect(jsonPath("$.description").value("Padaria"))
                .andExpect(jsonPath("$.accountId").value(nubank));
        assertThat(saldo("2026-12-29")).isEqualTo(98510);
    }

    @Test
    void mesmaCompraNoMesmoMinutoLancaUmaVez() throws Exception {
        // C9
        String chave = chave("Nubank", nubank);
        compra(chave, "R$ 14,90", "Padaria").andExpect(jsonPath("$.recorded").value(true));
        compra(chave, "14,90", "Padaria").andExpect(status().isOk()).andExpect(jsonPath("$.recorded").value(false));
        assertThat(lancamentos()).isEqualTo(1);
    }

    @Test
    void chaveAusenteRevogadaOuInventadaNaoLanca() throws Exception {
        String chave = chave("Nubank", nubank);
        mvc.perform(post("/api/shortcut/purchases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":\"9,00\",\"merchant\":\"Café\"}")).andExpect(status().isUnauthorized());
        compra("cm_inventada", "9,00", "Café").andExpect(status().isUnauthorized());
        String id = JsonPath.read(call(get("/api/shortcut-keys")).andReturn().getResponse().getContentAsString(),
                "$[0].id");
        call(delete("/api/shortcut-keys/" + id)).andExpect(status().isNoContent());
        compra(chave, "9,00", "Café").andExpect(status().isUnauthorized());
        call(get("/api/shortcut-keys")).andExpect(jsonPath("$[0].revoked").value(true));
        assertThat(lancamentos()).isZero();
    }

    @Test
    void chaveSoAceitaDestinoDoProprioUsuarioESoServeParaOAtalho() throws Exception {
        String chave = chave("Nubank", nubank);
        // a chave não serve como login na API
        mvc.perform(get("/api/accounts").header("X-CashMe-Key", chave)).andExpect(status().isUnauthorized());
        // a lista não mostra a chave
        call(get("/api/shortcut-keys")).andExpect(jsonPath("$[0].key").doesNotExist());
        // conta e cartão juntos, ou nenhum, é recusado; conta de outro usuário não existe
        call(post("/api/shortcut-keys"), "{\"name\":\"x\"}").andExpect(status().isUnprocessableContent());
        String outra = nubank;
        novoUsuario();
        call(post("/api/shortcut-keys"), "{\"name\":\"x\",\"accountId\":\"%s\"}".formatted(outra))
                .andExpect(status().isNotFound());
    }

    @Test
    void valorInvalidoERecusado() throws Exception {
        String chave = chave("Nubank", nubank);
        compra(chave, "-14,90", "Estorno").andExpect(status().isUnprocessableContent());
        assertThat(lancamentos()).isZero();
    }

    // ---------------------------------------------------------------- ajudantes

    private String chave(String name, String accountId) throws Exception {
        String res = call(post("/api/shortcut-keys"), "{\"name\":\"%s\",\"accountId\":\"%s\"}".formatted(name,
                accountId)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(res, "$.key");
        assertThat(key).startsWith("cm_");
        return key;
    }

    private ResultActions compra(String chave, String amount, String merchant) throws Exception {
        return mvc.perform(post("/api/shortcut/purchases").header("X-CashMe-Key", chave)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount":"%s","merchant":"%s","card":"Nubank"}""".formatted(amount, merchant)));
    }

    private long lancamentos() {
        return jdbc.queryForObject("select count(*) from movement where user_id = ?::uuid", Long.class, userId);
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
