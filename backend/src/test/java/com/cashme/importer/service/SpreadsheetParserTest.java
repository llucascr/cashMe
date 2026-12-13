package com.cashme.importer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.cashme.importer.domain.enums.ImportColumn;
import com.cashme.importer.service.SpreadsheetParser.ParsedValue;
import com.cashme.importer.service.SpreadsheetParser.Result;

public class SpreadsheetParserTest {

    private static final String[] HEADER = { "Dia", "Entrada", "Saída", "Diário", "Economia", "Cartão", "Saldo previsto" };

    @Test
    void umaAbaPorMesComONomeDoMes() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet jan = wb.createSheet("Janeiro");
            row(jan, 0, 0, (Object[]) HEADER);
            row(jan, 1, 0, 5, 5000, null, 35.5, null, null, 9999);
            row(jan, 2, 0, 10, null, "R$ 1.200,00", null, -300, 89.9);
            row(jan, 3, 0, "Total", 5000, 1200, 35.5, -300, 89.9);
            Sheet fev = wb.createSheet("fev 2028");
            row(fev, 0, 0, (Object[]) HEADER);
            row(fev, 1, 0, 1, null, -100, null, 250);

            Result r = parse(wb, 2027);

            assertThat(r.warnings()).isEmpty();
            assertThat(r.values()).extracting(ParsedValue::date, ParsedValue::column, ParsedValue::amountCents)
                    .containsExactly(
                            tuple(LocalDate.of(2027, 1, 5), ImportColumn.INCOME, 500000L),
                            tuple(LocalDate.of(2027, 1, 5), ImportColumn.DAILY, 3550L),
                            tuple(LocalDate.of(2027, 1, 10), ImportColumn.EXPENSE, 120000L),
                            tuple(LocalDate.of(2027, 1, 10), ImportColumn.SAVING, -30000L),
                            tuple(LocalDate.of(2027, 1, 10), ImportColumn.CARD, 8990L),
                            tuple(LocalDate.of(2028, 2, 1), ImportColumn.EXPENSE, 10000L),
                            tuple(LocalDate.of(2028, 2, 1), ImportColumn.SAVING, 25000L));
            assertThat(r.values().getFirst().cell()).isEqualTo("B2");
        }
    }

    @Test
    void blocosNaMesmaAbaUmEmbaixoDoOutroELadoALado() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("2027");
            // embaixo do outro, com título acima do cabeçalho
            row(s, 0, 0, "Março 2027");
            row(s, 1, 0, (Object[]) HEADER);
            row(s, 2, 0, 3, 100);
            row(s, 4, 0, "abril");
            row(s, 5, 0, (Object[]) HEADER);
            row(s, 6, 0, 3, 200);
            // lado a lado, a partir da coluna I
            row(s, 0, 8, "Maio/27");
            row(s, 1, 8, (Object[]) HEADER);
            row(s, 2, 8, 7, null, 50);

            Result r = parse(wb, 2027);

            assertThat(r.warnings()).isEmpty();
            assertThat(r.values()).extracting(ParsedValue::date, ParsedValue::column, ParsedValue::amountCents)
                    .containsExactlyInAnyOrder(
                            tuple(LocalDate.of(2027, 3, 3), ImportColumn.INCOME, 10000L),
                            tuple(LocalDate.of(2027, 4, 3), ImportColumn.INCOME, 20000L),
                            tuple(LocalDate.of(2027, 5, 7), ImportColumn.EXPENSE, 5000L));
        }
    }

    @Test
    void diaComDataCompletaDispensaOMes() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("Planilha1");
            CellStyle date = wb.createCellStyle();
            date.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
            row(s, 0, 0, "Data", "Entradas", "Saídas");
            Row r1 = row(s, 1, 0, LocalDate.of(2027, 6, 15), 10);
            r1.getCell(0).setCellStyle(date);
            row(s, 2, 0, "16/06/2027", null, 20);

            Result r = parse(wb, 2000);

            assertThat(r.values()).extracting(ParsedValue::date, ParsedValue::column)
                    .containsExactly(tuple(LocalDate.of(2027, 6, 15), ImportColumn.INCOME),
                            tuple(LocalDate.of(2027, 6, 16), ImportColumn.EXPENSE));
        }
    }

    @Test
    void avisaQuandoFaltaOMesOuOValorNaoENumero() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet("Planilha1");
            row(s, 0, 0, (Object[]) HEADER);
            row(s, 1, 0, 3, 100);
            Sheet ok = wb.createSheet("Junho");
            row(ok, 0, 0, (Object[]) HEADER);
            row(ok, 1, 0, 3, "abc");
            row(ok, 2, 0, 31, 10);

            Result r = parse(wb, 2027);

            assertThat(r.values()).isEmpty();
            assertThat(r.warnings()).hasSize(3);
            assertThat(r.warnings().get(0)).contains("não achei o mês");
            assertThat(r.warnings().get(1)).contains("B2").contains("abc");
            assertThat(r.warnings().get(2)).contains("dia que não existe");
        }
    }

    @Test
    void entendeValoresEmTexto() {
        assertThat(SpreadsheetParser.parseMoney("R$ 1.234,56")).isEqualByComparingTo("1234.56");
        assertThat(SpreadsheetParser.parseMoney("-50")).isEqualByComparingTo("-50");
        assertThat(SpreadsheetParser.parseMoney("(50,00)")).isEqualByComparingTo("-50");
        assertThat(SpreadsheetParser.parseMoney("1234.5")).isEqualByComparingTo("1234.5");
        assertThat(SpreadsheetParser.parseMoney("1.234")).isEqualByComparingTo("1234");
        assertThat(SpreadsheetParser.parseMoney("1,234.50")).isEqualByComparingTo("1234.5");
        assertThat(SpreadsheetParser.parseMoney("− 20,5")).isEqualByComparingTo(new BigDecimal("-20.5"));
        assertThat(SpreadsheetParser.parseMoney("mercado")).isNull();
    }

    private static Result parse(XSSFWorkbook wb, int year) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        return SpreadsheetParser.parse(new ByteArrayInputStream(out.toByteArray()), year);
    }

    public static Row row(Sheet s, int r, int firstCol, Object... values) {
        Row row = s.getRow(r) != null ? s.getRow(r) : s.createRow(r);
        for (int i = 0; i < values.length; i++) {
            Object v = values[i];
            if (v == null) {
                continue;
            }
            var cell = row.createCell(firstCol + i);
            switch (v) {
                case Number n -> cell.setCellValue(n.doubleValue());
                case LocalDate d -> cell.setCellValue(d);
                default -> cell.setCellValue(v.toString());
            }
        }
        return row;
    }

    private static org.assertj.core.groups.Tuple tuple(Object... v) {
        return org.assertj.core.groups.Tuple.tuple(v);
    }

}
