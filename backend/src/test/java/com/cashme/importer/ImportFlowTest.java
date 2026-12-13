package com.cashme.importer;

import static com.cashme.importer.service.SpreadsheetParserTest.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.ObjectMapper;

/** Importação da planilha de Saldos contra o PostgreSQL de teste, com o relógio em 06/12/2026. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ImportFlowTest {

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

    final ObjectMapper json = new ObjectMapper();

    String token;
    String conta;

    @BeforeEach
    void prepara() throws Exception {
        String body = """
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}
                """.formatted(UUID.randomUUID());
        token = JsonPath.read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":100000}"""));
        call(post("/api/accounts"), """
                {"name":"Caixinha","type":"RESERVE","initialBalanceCents":50000}""");
        call(post("/api/cards"), """
                {"name":"Visa","limitCents":500000,"closingDay":3,"dueDay":10,"paymentAccountId":"%s"}"""
                .formatted(conta));
    }

    /** Uma aba por ano, meses lado a lado com o título acima, como a planilha do Lucas. */
    private static byte[] planilha() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("2027");
            String[] header = { "Data", "Entrada", "Saída", "Diário", "Economia", "Cartão", "Saldo" };
            row(s, 0, 0, "JANEIRO");
            row(s, 0, 8, "FEVEREIRO");
            row(s, 1, 0, (Object[]) header);
            row(s, 1, 8, (Object[]) header);
            row(s, 2, 0, 5, 260000, null, 30, 1000, 89.9);
            row(s, 3, 0, 6, null, null, null, -200);
            row(s, 2, 8, 5, 2600);
            s.getRow(3).createCell(10).setCellFormula("68.49 + 36.84");
            s.getRow(3).getCell(8, org.apache.poi.ss.usermodel.Row.MissingCellPolicy.CREATE_NULL_AS_BLANK)
                    .setCellValue(6);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void importaUmaVezSoEDepoisSoAcusaDuplicado() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "Planilha Projeção.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", planilha());

        String preview = call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.newItems").value(7))
                .andExpect(jsonPath("$.targets.dailyAccountWillBeCreated").value(true))
                .andExpect(jsonPath("$.targets.savingAccount").value("Caixinha"))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(preview, "$.items");
        assertThat(items).extracting(i -> i.get("date") + " " + i.get("column") + " " + i.get("sheetCents"))
                .containsExactly("2027-01-05 INCOME 26000000", "2027-01-05 DAILY 3000", "2027-01-05 SAVING 100000",
                        "2027-01-05 CARD 8990", "2027-01-06 SAVING -20000", "2027-02-05 INCOME 260000",
                        "2027-02-06 EXPENSE 10533");

        String confirm = json.writeValueAsString(Map.of("items", items));
        call(post("/api/imports/spreadsheet/confirm"), confirm)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(8))
                .andExpect(jsonPath("$.errors.length()").value(0));

        // a soma "=68.49 + 36.84" vira dois lançamentos; o resgate sai da reserva para a conta
        call(get("/api/movements?from=2027-02-06&to=2027-02-06"))
                .andExpect(jsonPath("$.length()").value(2));
        String resgate = call(get("/api/movements?from=2027-01-06&to=2027-01-06")).andReturn().getResponse()
                .getContentAsString();
        assertThat((String) JsonPath.read(resgate, "$[0].destinationAccountId")).isEqualTo(conta);
        call(get("/api/accounts")).andExpect(jsonPath("$[?(@.type=='WALLET')].name").value("Carteira"));

        // mandar de novo não duplica
        call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(jsonPath("$.counts.newItems").value(0))
                .andExpect(jsonPath("$.counts.duplicates").value(7));
        call(post("/api/imports/spreadsheet/confirm"), confirm)
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.duplicates").value(7));
    }

    @Test
    void valorDiferenteSoEntraComADiferencaSeAceitar() throws Exception {
        call(post("/api/movements"), """
                {"kind":"INCOME","amountCents":200000,"occurredOn":"2027-01-05","accountId":"%s"}""".formatted(conta));
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream", planilha());

        String preview = call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(jsonPath("$.items[0].status").value("DIFFERENT"))
                .andExpect(jsonPath("$.items[0].existingCents").value(200000))
                .andExpect(jsonPath("$.items[0].amountCents").value(25800000))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> first = JsonPath.read(preview, "$.items[0]");

        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", List.of(first))))
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.skipped").value(1));
        first.put("acceptDifference", true);
        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", List.of(first))))
                .andExpect(jsonPath("$.created").value(1));
        call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(jsonPath("$.items[0].status").value("DUPLICATE"));
    }

    @Test
    void destinosEscolhidosNaPrevia() throws Exception {
        String outra = id(call(post("/api/accounts"), """
                {"name":"Viagem","type":"RESERVE","initialBalanceCents":0}"""));
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream", planilha());

        String preview = call(multipart("/api/imports/spreadsheet/preview").file(file).param("savingAccountId", outra))
                .andExpect(jsonPath("$.targets.savingAccount").value("Viagem"))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(preview, "$.items[?(@.column=='SAVING')]");
        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", items,
                "destinations", Map.of("savingAccountId", outra))))
                .andExpect(jsonPath("$.created").value(2));
        call(get("/api/movements?accountId=" + outra)).andExpect(jsonPath("$.length()").value(2));

        // reserva não serve para entradas e saídas
        call(multipart("/api/imports/spreadsheet/preview").file(file).param("incomeAndExpenseAccountId", outra))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void semCartaoAColunaCartaoFicaBloqueada() throws Exception {
        registraSoComConta();
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream", planilha());
        call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(jsonPath("$.targets.cardId").doesNotExist())
                .andExpect(jsonPath("$.items[?(@.column=='CARD')].status").value("BLOCKED"))
                .andExpect(jsonPath("$.items[?(@.column=='CARD')].message").value("Falta o cartão das compras"));
    }

    private void registraSoComConta() throws Exception {
        String body = """
                {"name":"Teste","email":"%s@teste.com","password":"senha-forte-1"}
                """.formatted(UUID.randomUUID());
        token = JsonPath.read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse().getContentAsString(), "$.accessToken");
        conta = id(call(post("/api/accounts"), """
                {"name":"Corrente","type":"CHECKING","initialBalanceCents":0}"""));
    }

    @Test
    void mesesPassadosEntramNoSaldoQuandoPedido() throws Exception {
        registraSoComConta();
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream", planilhaPassada());
        String preview = call(multipart("/api/imports/spreadsheet/preview").file(file)).andReturn().getResponse()
                .getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(preview, "$.items");
        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", items,
                "balancesFrom", "2026-11-01")))
                .andExpect(jsonPath("$.created").value(3))
                .andExpect(jsonPath("$.adjusted[0]").value("Corrente"));
        // 0 + 1000 - 200 (novembro) + 50 (dia 2) = 850; a carteira criada também começa em 01/11
        call(get("/api/accounts/" + conta)).andExpect(jsonPath("$.balanceTodayCents").value(85000))
                .andExpect(jsonPath("$.initialBalanceDate").value("2026-11-01"));
    }

    @Test
    void corrigeOSaldoDeUmaImportacaoFeitaSemContarOPassado() throws Exception {
        registraSoComConta();
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream", planilhaPassada());
        String preview = call(multipart("/api/imports/spreadsheet/preview").file(file)).andReturn().getResponse()
                .getContentAsString();
        List<Map<String, Object>> items = JsonPath.read(preview, "$.items");
        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", items)))
                .andExpect(jsonPath("$.created").value(3));
        // sem balancesFrom os meses passados ficam fora do saldo, que começa hoje
        call(get("/api/accounts/" + conta)).andExpect(jsonPath("$.balanceTodayCents").value(0));

        // tudo já lançado: confirmar sem células só para recuar o saldo inicial
        call(post("/api/imports/spreadsheet/confirm"), json.writeValueAsString(Map.of("items", List.of(),
                "balancesFrom", "2026-11-01")))
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.adjusted[0]").value("Corrente"));
        call(get("/api/accounts/" + conta)).andExpect(jsonPath("$.balanceTodayCents").value(85000));
    }

    private static byte[] planilhaPassada() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("2026");
            String[] header = { "Data", "Entrada", "Saída", "Diário", "Economia", "Cartão", "Saldo" };
            row(s, 0, 0, "NOVEMBRO");
            row(s, 0, 8, "DEZEMBRO");
            row(s, 1, 0, (Object[]) header);
            row(s, 1, 8, (Object[]) header);
            row(s, 2, 0, 10, 1000, 200);
            row(s, 2, 8, 2, 50);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void arquivoQueNaoEPlanilhaDaErroClaro() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "p.xlsx", "application/octet-stream",
                "não sou planilha".getBytes());
        call(multipart("/api/imports/spreadsheet/preview").file(file))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não consegui ler o arquivo; envie uma planilha .xlsx"));
    }

    private ResultActions call(AbstractMockHttpServletRequestBuilder<?> req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
    }

    private ResultActions call(MockHttpServletRequestBuilder req, String body) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
