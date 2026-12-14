package com.cashme.importer.service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellReference;

import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.importer.domain.enums.ImportColumn;

/**
 * Lê uma planilha no formato da tela Saldos: um bloco por mês com as colunas dia, entrada, saída, diário, economia e
 * cartão (a coluna de saldo é ignorada).
 * <p>
 * Aceita uma aba por mês (o mês vem do nome da aba, como "Janeiro" ou "jan/2027"), vários blocos na mesma aba, um
 * embaixo do outro ou lado a lado (o mês vem de um título acima do cabeçalho), e também a coluna dia com a data
 * completa. Valores podem ser números, fórmulas ou texto como "R$ 1.234,56".
 */
public final class SpreadsheetParser {

    /** Um valor lido de uma célula. Para SAVING o sinal importa (negativo é resgate); nos outros vem sempre positivo. */
    public record ParsedValue(String sheet, String cell, LocalDate date, ImportColumn column, BigDecimal amount,
            String note) {
    }

    public record Result(List<ParsedValue> values, List<String> warnings) {
    }

    private record Header(int row, int dayCol, int endCol, Map<Integer, ImportColumn> columns) {
    }

    private record MonthLabel(int row, int col, YearMonth month) {
    }

    private static final String[] MONTHS = { "janeiro", "fevereiro", "marco", "abril", "maio", "junho", "julho",
            "agosto", "setembro", "outubro", "novembro", "dezembro" };

    private static final Pattern MONTH_NAME = Pattern
            .compile("^(?:mes\\s*(?:de)?\\s*:?\\s*)?([a-z]{3,9})\\.?(?:\\s*(?:/|-|de|\\s)\\s*(\\d{2}|\\d{4}))?$");
    private static final Pattern MONTH_NUMBER = Pattern.compile("^(\\d{1,2})\\s*[/\\-.]\\s*(\\d{4})$");
    private static final Pattern YEAR_MONTH = Pattern.compile("^(\\d{4})\\s*[/\\-.]\\s*(\\d{1,2})$");
    private static final Pattern DAY = Pattern.compile("^(\\d{1,2})(?:\\s*[/\\-.]\\s*(\\d{1,2})(?:\\s*[/\\-.]\\s*(\\d{2}|\\d{4}))?)?$");

    /** Planilhas maiores que isso não são de uso pessoal; evita estourar a memória. */
    private static final int MAX_ROWS = 20_000;

    private final int fallbackYear;
    private int defaultYear;
    private final List<ParsedValue> values = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private SpreadsheetParser(int defaultYear) {
        this.fallbackYear = defaultYear;
        this.defaultYear = defaultYear;
    }

    /** @param defaultYear ano usado quando o título do mês não traz o ano */
    public static Result parse(InputStream in, int defaultYear) {
        SpreadsheetParser p = new SpreadsheetParser(defaultYear);
        try (Workbook wb = WorkbookFactory.create(in)) {
            for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                if (wb.isSheetHidden(i) || wb.isSheetVeryHidden(i)) {
                    continue;
                }
                p.readSheet(wb.getSheetAt(i));
            }
        } catch (EncryptedDocumentException e) {
            throw new BusinessException("A planilha está protegida por senha; salve uma cópia sem senha e tente de novo");
        } catch (IOException | RuntimeException e) {
            if (e instanceof BusinessException be) {
                throw be;
            }
            throw new BusinessException("Não consegui ler o arquivo; envie uma planilha .xlsx");
        }
        if (p.values.isEmpty() && p.warnings.isEmpty()) {
            p.warnings.add("Não achei nenhum cabeçalho com as colunas dia, entrada, saída, diário, economia ou cartão");
        }
        return new Result(List.copyOf(p.values), List.copyOf(p.warnings));
    }

    private void readSheet(Sheet sheet) {
        String name = sheet.getSheetName();
        if (sheet.getLastRowNum() > MAX_ROWS) {
            warnings.add("Aba " + name + ": tem linhas demais, foi ignorada");
            return;
        }
        // aba com o nome de um ano ("2026") vale como ano dos meses sem ano dentro dela
        defaultYear = name.trim().matches("(19|20|21)\\d{2}") ? Integer.parseInt(name.trim()) : fallbackYear;
        YearMonth sheetMonth = monthFromText(name);

        List<Header> headers = new ArrayList<>();
        for (Row row : sheet) {
            headers.addAll(headersIn(row));
        }
        if (headers.isEmpty()) {
            return;
        }

        // títulos de mês ficam fora das linhas de dados
        List<MonthLabel> labels = new ArrayList<>();
        for (Row row : sheet) {
            for (Cell cell : row) {
                YearMonth m = monthFromCell(cell);
                if (m != null && !insideData(headers, sheet, row.getRowNum(), cell.getColumnIndex())) {
                    labels.add(new MonthLabel(row.getRowNum(), cell.getColumnIndex(), m));
                }
            }
        }

        for (Header h : headers) {
            YearMonth month = monthFor(h, labels, sheetMonth);
            int last = lastDataRow(headers, h, sheet);
            boolean missingMonthWarned = false;
            for (int r = h.row() + 1; r <= last; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                LocalDate date = dayOf(row.getCell(h.dayCol()), month);
                boolean hasValues = h.columns().keySet().stream().anyMatch(c -> !isBlank(row.getCell(c)));
                if (date == null) {
                    if (hasValues && hasDayNumber(row.getCell(h.dayCol()))) {
                        if (month == null && !missingMonthWarned) {
                            warnings.add("Aba " + name + ", bloco da linha " + (h.row() + 1)
                                    + ": não achei o mês; ponha o mês no nome da aba ou num título acima do cabeçalho");
                            missingMonthWarned = true;
                        } else if (month != null) {
                            warnings.add(ref(name, row.getCell(h.dayCol())) + ": dia que não existe em " + month);
                        }
                    }
                    continue;
                }
                for (Map.Entry<Integer, ImportColumn> col : h.columns().entrySet()) {
                    readValue(name, row.getCell(col.getKey()), date, col.getValue());
                }
            }
        }
    }

    private void readValue(String sheet, Cell cell, LocalDate date, ImportColumn column) {
        if (isBlank(cell)) {
            return;
        }
        List<BigDecimal> terms = constantTerms(cell);
        if (terms == null) {
            BigDecimal v = number(cell);
            if (v == null) {
                warnings.add(ref(sheet, cell) + ": \"" + text(cell) + "\" não é um valor");
                return;
            }
            terms = List.of(v);
        }
        List<String> notes = notes(cell);
        String ref = new CellReference(cell).formatAsString(false);
        for (int i = 0; i < terms.size(); i++) {
            BigDecimal amount = terms.get(i).setScale(Money.SCALE, RoundingMode.HALF_UP);
            if (amount.signum() == 0) {
                continue;
            }
            if (column != ImportColumn.SAVING) {
                amount = amount.abs();
            }
            // um comentário por parcela da soma (comentário e respostas, na ordem); senão, todos juntos
            String note = notes.isEmpty() ? null
                    : notes.size() == terms.size() ? notes.get(i)
                    : terms.size() == 1 ? String.join("; ", notes) : null;
            values.add(new ParsedValue(sheet, ref, date, column, amount, cut(note)));
        }
        if (terms.size() > 1 && !notes.isEmpty() && notes.size() != terms.size()) {
            // não dá para casar comentário com parcela: vai no primeiro
            int first = values.size() - terms.size();
            ParsedValue v = values.get(first);
            values.set(first, new ParsedValue(v.sheet(), v.cell(), v.date(), v.column(), v.amount(),
                    cut(String.join("; ", notes))));
        }
    }

    private static final Pattern CONSTANT_SUM = Pattern.compile("^[+\\-]?\\s*\\d+(?:\\.\\d+)?(?:\\s*[+\\-]\\s*\\d+(?:\\.\\d+)?)+$");
    private static final Pattern TERM = Pattern.compile("([+\\-]?)\\s*(\\d+(?:\\.\\d+)?)");

    /** Fórmula que é só uma soma de números ("=68.49 + 36.84"): cada número é um lançamento. */
    static List<BigDecimal> constantTerms(Cell cell) {
        if (cell.getCellType() != CellType.FORMULA) {
            return null;
        }
        String f = cell.getCellFormula().trim();
        if (!CONSTANT_SUM.matcher(f).matches()) {
            return null;
        }
        List<BigDecimal> out = new ArrayList<>();
        Matcher m = TERM.matcher(f);
        while (m.find()) {
            BigDecimal v = new BigDecimal(m.group(2));
            out.add("-".equals(m.group(1)) ? v.negate() : v);
        }
        return out;
    }

    // ---------- cabeçalhos ----------

    private List<Header> headersIn(Row row) {
        List<int[]> days = new ArrayList<>();
        Map<Integer, ImportColumn> cols = new LinkedHashMap<>();
        for (Cell cell : row) {
            if (cell.getCellType() != CellType.STRING) {
                continue;
            }
            String t = normalize(cell.getStringCellValue());
            if (t.equals("dia") || t.equals("dias") || t.equals("data")) {
                days.add(new int[] { cell.getColumnIndex() });
            } else {
                ImportColumn c = columnOf(t);
                if (c != null) {
                    cols.put(cell.getColumnIndex(), c);
                }
            }
        }
        if (days.isEmpty() || cols.isEmpty()) {
            return List.of();
        }
        List<Header> out = new ArrayList<>();
        days.sort(Comparator.comparingInt(d -> d[0]));
        for (int i = 0; i < days.size(); i++) {
            int start = days.get(i)[0];
            int end = i + 1 < days.size() ? days.get(i + 1)[0] - 1 : Integer.MAX_VALUE;
            Map<Integer, ImportColumn> mine = new LinkedHashMap<>();
            cols.forEach((c, kind) -> {
                if (c > start && c <= end && !mine.containsValue(kind)) {
                    mine.put(c, kind);
                }
            });
            if (!mine.isEmpty()) {
                int realEnd = end == Integer.MAX_VALUE ? mine.keySet().stream().max(Integer::compare).orElse(start) + 1
                        : end;
                out.add(new Header(row.getRowNum(), start, realEnd, mine));
            }
        }
        return out;
    }

    static ImportColumn columnOf(String normalized) {
        String t = normalized.replaceAll("[^a-z ]", " ").trim().replaceAll("\\s+", " ");
        if (t.isEmpty() || t.startsWith("saldo") || t.startsWith("total")) {
            return null;
        }
        String first = t.split(" ")[0];
        return switch (first) {
            case "entrada", "entradas", "receita", "receitas", "ganho", "ganhos" -> ImportColumn.INCOME;
            case "saida", "saidas", "despesa", "despesas", "conta", "contas" -> ImportColumn.EXPENSE;
            case "diario", "diarios", "diaria", "diarias" -> ImportColumn.DAILY;
            case "economia", "economias", "reserva", "reservas", "poupanca", "investimento", "investimentos" ->
                ImportColumn.SAVING;
            case "cartao", "cartoes", "credito" -> ImportColumn.CARD;
            case "gasto", "gastos" -> t.contains("diario") || t.contains("dia") ? ImportColumn.DAILY : ImportColumn.EXPENSE;
            default -> null;
        };
    }

    /** Linha final dos dados de um bloco: até o próximo cabeçalho que ocupa as mesmas colunas. */
    private static int lastDataRow(List<Header> headers, Header h, Sheet sheet) {
        int last = sheet.getLastRowNum();
        for (Header o : headers) {
            if (o.row() > h.row() && o.row() - 1 < last && overlaps(o, h)) {
                last = o.row() - 1;
            }
        }
        return last;
    }

    private static boolean overlaps(Header a, Header b) {
        return a.dayCol() <= b.endCol() && b.dayCol() <= a.endCol();
    }

    private static boolean insideData(List<Header> headers, Sheet sheet, int row, int col) {
        for (Header h : headers) {
            if (row >= h.row() && row <= lastDataRow(headers, h, sheet) && col >= h.dayCol() && col <= h.endCol()) {
                // linha de dados é a que tem um dia; um título de mês entre dois blocos não é
                Row r = sheet.getRow(row);
                if (row == h.row() || hasDayNumber(r == null ? null : r.getCell(h.dayCol()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** O título mais perto acima do cabeçalho, de preferência nas colunas do próprio bloco. */
    private static YearMonth monthFor(Header h, List<MonthLabel> labels, YearMonth sheetMonth) {
        MonthLabel best = null;
        for (MonthLabel l : labels) {
            if (l.row() > h.row() || l.col() < h.dayCol() - 1 || l.col() > h.endCol()) {
                continue;
            }
            if (l.row() == h.row() && l.col() >= h.dayCol()) {
                continue;
            }
            if (best == null || l.row() > best.row()) {
                best = l;
            }
        }
        if (best != null) {
            return best.month();
        }
        return sheetMonth;
    }

    // ---------- meses e dias ----------

    private YearMonth monthFromCell(Cell cell) {
        if (cell.getCellType() == CellType.STRING) {
            return monthFromText(cell.getStringCellValue());
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return YearMonth.from(cell.getLocalDateTimeCellValue().toLocalDate());
        }
        return null;
    }

    YearMonth monthFromText(String raw) {
        String t = normalize(raw);
        if (t.isEmpty() || t.length() > 30) {
            return null;
        }
        Matcher m = MONTH_NAME.matcher(t);
        if (m.matches()) {
            int month = monthIndex(m.group(1));
            if (month == 0) {
                return null;
            }
            return YearMonth.of(year(m.group(2)), month);
        }
        m = MONTH_NUMBER.matcher(t);
        if (m.matches()) {
            return safeYearMonth(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        }
        m = YEAR_MONTH.matcher(t);
        if (m.matches()) {
            return safeYearMonth(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }
        return null;
    }

    private static int monthIndex(String word) {
        for (int i = 0; i < MONTHS.length; i++) {
            if (word.equals(MONTHS[i]) || (word.length() == 3 && MONTHS[i].startsWith(word))) {
                return i + 1;
            }
        }
        return 0;
    }

    private int year(String s) {
        if (s == null) {
            return defaultYear;
        }
        int y = Integer.parseInt(s);
        return y < 100 ? 2000 + y : y;
    }

    private static YearMonth safeYearMonth(int year, int month) {
        return month >= 1 && month <= 12 && year >= 1900 && year <= 2200 ? YearMonth.of(year, month) : null;
    }

    private LocalDate dayOf(Cell cell, YearMonth month) {
        if (isBlank(cell)) {
            return null;
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        try {
            if (type == CellType.NUMERIC) {
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getLocalDateTimeCellValue().toLocalDate();
                }
                double d = cell.getNumericCellValue();
                if (d != Math.rint(d) || month == null) {
                    return null;
                }
                return month.atDay((int) d);
            }
            if (type == CellType.STRING) {
                String t = cell.getStringCellValue().trim().replaceAll("^[A-Za-zçÇáÁ]{3}\\.?\\s+", "");
                Matcher m = DAY.matcher(t);
                if (!m.matches()) {
                    return null;
                }
                int day = Integer.parseInt(m.group(1));
                if (m.group(2) != null) {
                    int mon = Integer.parseInt(m.group(2));
                    int y = m.group(3) != null ? year(m.group(3)) : month != null ? month.getYear() : defaultYear;
                    return LocalDate.of(y, mon, day);
                }
                return month == null ? null : month.atDay(day);
            }
        } catch (DateTimeException | IllegalStateException e) {
            return null;
        }
        return null;
    }

    private static boolean hasDayNumber(Cell cell) {
        if (isBlank(cell)) {
            return false;
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        if (type == CellType.NUMERIC) {
            return true;
        }
        return type == CellType.STRING && DAY.matcher(cell.getStringCellValue().trim()).matches();
    }

    // ---------- valores ----------

    private static BigDecimal number(Cell cell) {
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        if (type == CellType.NUMERIC) {
            return BigDecimal.valueOf(cell.getNumericCellValue());
        }
        if (type == CellType.STRING) {
            return parseMoney(cell.getStringCellValue());
        }
        return null;
    }

    /** "R$ 1.234,56", "-50", "(50,00)", "1234.5", "− 20". */
    static BigDecimal parseMoney(String raw) {
        String t = raw.trim().replace('−', '-').replace("R$", "").replaceAll("\\s", "");
        boolean negative = false;
        if (t.startsWith("(") && t.endsWith(")")) {
            negative = true;
            t = t.substring(1, t.length() - 1);
        }
        if (t.startsWith("-")) {
            negative = !negative;
            t = t.substring(1);
        } else if (t.startsWith("+")) {
            t = t.substring(1);
        }
        if (!t.matches("[\\d.,]+") || !t.matches(".*\\d.*")) {
            return null;
        }
        int comma = t.lastIndexOf(',');
        int dot = t.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // o separador que aparece por último é o decimal
            t = comma > dot ? t.replace(".", "").replace(',', '.') : t.replace(",", "");
        } else if (comma >= 0) {
            t = t.indexOf(',') == comma && t.length() - comma - 1 <= 2 ? t.replace(',', '.') : t.replace(",", "");
        } else if (dot >= 0 && (t.indexOf('.') != dot || t.length() - dot - 1 == 3)) {
            // "1.234" ou "1.234.567": ponto de milhar
            t = t.replace(".", "");
        }
        try {
            BigDecimal v = new BigDecimal(t);
            return negative ? v.negate() : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Textos do comentário da célula. Comentário encadeado do Excel novo vem como "Comment:" e "Reply:"; cada um vira
     * um texto. Comentário antigo começa com "Autor:", que é tirado.
     */
    static List<String> notes(Cell cell) {
        Comment c = cell.getCellComment();
        if (c == null || c.getString() == null || c.getString().getString() == null) {
            return List.of();
        }
        String s = c.getString().getString().replace("\r", "");
        List<String> out = new ArrayList<>();
        if (s.startsWith("[Threaded comment]")) {
            Matcher m = Pattern.compile("(?m)^(?:Comment|Reply):\\s*\\n((?:[ \\t]+.*(?:\\n|$))+)").matcher(s);
            while (m.find()) {
                String t = m.group(1).trim().replaceAll("\\s*\\n\\s*", " ");
                if (!t.isEmpty()) {
                    out.add(t);
                }
            }
            return out;
        }
        s = s.replaceFirst("^[^:\\n]{1,40}:\\s*\\n", "").trim();
        if (!s.isEmpty()) {
            out.add(s.replaceAll("\\s*\\n\\s*", " "));
        }
        return out;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 200 ? s : s.substring(0, 200);
    }

    private static boolean isBlank(Cell cell) {
        if (cell == null) {
            return true;
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return type == CellType.BLANK || (type == CellType.STRING && cell.getStringCellValue().isBlank());
    }

    private static String text(Cell cell) {
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> cell.getStringCellValue().trim();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case ERROR -> "erro na fórmula";
            default -> "";
        };
    }

    private static String ref(String sheet, Cell cell) {
        return "Aba " + sheet + ", célula " + new CellReference(cell).formatAsString(false);
    }

    static String normalize(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
    }
}
