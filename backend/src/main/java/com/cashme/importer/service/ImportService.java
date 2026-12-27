package com.cashme.importer.service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.cashme.account.domain.entity.Account;
import com.cashme.account.domain.enums.AccountType;
import com.cashme.account.repository.AccountRepository;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.common.NotFoundException;
import com.cashme.importer.domain.enums.ImportColumn;
import com.cashme.importer.dtos.ImportDtos.ConfirmItem;
import com.cashme.importer.dtos.ImportDtos.ConfirmRequest;
import com.cashme.importer.dtos.ImportDtos.ConfirmResult;
import com.cashme.importer.dtos.ImportDtos.Counts;
import com.cashme.importer.dtos.ImportDtos.DestinationChoice;
import com.cashme.importer.dtos.ImportDtos.ItemStatus;
import com.cashme.importer.dtos.ImportDtos.Part;
import com.cashme.importer.dtos.ImportDtos.Preview;
import com.cashme.importer.dtos.ImportDtos.PreviewItem;
import com.cashme.importer.dtos.ImportDtos.Targets;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.dtos.MovementDtos.MovementRequest;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.user.service.UserService;

/**
 * Importa a planilha de Saldos. Cada célula (dia + coluna) vira um lançamento com as mesmas regras da tela Saldos:
 * entrada e saída na conta corrente, diário na carteira, economia na primeira reserva (negativo é resgate) e cartão
 * como compra no primeiro cartão.
 * <p>
 * Para não duplicar, compara a soma de cada célula com o que o app já tem no mesmo dia e coluna: igual é pulado,
 * diferente só entra se o usuário aceitar criar a diferença.
 */
@Service
public class ImportService {

    static final long MAX_FILE_BYTES = 5L * 1024 * 1024;

    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final MovementRepository movements;
    private final MovementService movementService;
    private final AccountRepository accounts;
    private final CreditCardRepository cards;
    private final UserService users;

    public ImportService(MovementRepository movements, MovementService movementService, AccountRepository accounts,
            CreditCardRepository cards, UserService users) {
        this.movements = movements;
        this.movementService = movementService;
        this.accounts = accounts;
        this.cards = cards;
        this.users = users;
    }

    /** Soma da planilha num dia e coluna. */
    private record Cell(LocalDate date, ImportColumn column) {
    }

    /** Um lançamento dentro da célula, em reais. Em SAVING, negativo é resgate. */
    private record Piece(BigDecimal amount, String description) {

        static Piece of(Part p) {
            return new Piece(Money.fromCents(p.amountCents()), p.description());
        }

        Part toPart() {
            return new Part(Money.toCents(amount), description);
        }
    }

    private record Group(LocalDate date, ImportColumn column, List<Piece> pieces, List<String> cells,
            boolean acceptDifference) {

        BigDecimal total() {
            return pieces.stream().map(Piece::amount).reduce(Money.ZERO, BigDecimal::add);
        }

        List<Part> parts() {
            return pieces.stream().map(Piece::toPart).toList();
        }
    }

    private record Destinations(Account main, Account wallet, Account reserve, CreditCard card) {
    }

    public Preview preview(UUID userId, MultipartFile file, Integer year, DestinationChoice choice) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Envie o arquivo da planilha");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BusinessException("A planilha passa de 5 MB");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.isEmpty() && !name.endsWith(".xlsx") && !name.endsWith(".xlsm") && !name.endsWith(".xls")) {
            throw new BusinessException("Envie uma planilha do Excel (.xlsx)");
        }
        int defaultYear = year != null ? year : users.today(userId).getYear();
        SpreadsheetParser.Result parsed;
        try (InputStream in = file.getInputStream()) {
            parsed = SpreadsheetParser.parse(in, defaultYear);
        } catch (IOException e) {
            throw new BusinessException("Não consegui ler o arquivo enviado");
        }

        Map<Cell, List<SpreadsheetParser.ParsedValue>> byCell = new LinkedHashMap<>();
        for (SpreadsheetParser.ParsedValue v : parsed.values()) {
            byCell.computeIfAbsent(new Cell(v.date(), v.column()), k -> new ArrayList<>()).add(v);
        }
        List<Group> groups = byCell.entrySet().stream().map(e -> new Group(e.getKey().date(), e.getKey().column(),
                e.getValue().stream().map(v -> new Piece(v.amount(), v.note())).toList(),
                e.getValue().stream().map(v -> v.sheet() + "!" + v.cell()).distinct().toList(), false)).toList();

        Destinations dest = destinations(userId, choice);
        List<PreviewItem> items = evaluate(userId, groups, dest);
        LocalDate from = items.stream().map(PreviewItem::date).min(Comparator.naturalOrder()).orElse(null);
        LocalDate to = items.stream().map(PreviewItem::date).max(Comparator.naturalOrder()).orElse(null);
        return new Preview(from, to, items, parsed.warnings(), targets(dest), counts(items));
    }

    /**
     * Cria os lançamentos escolhidos. Cada um é gravado sozinho: se um falhar (por exemplo, fatura já paga), os outros
     * continuam e o erro volta na resposta. Repetir a mesma importação não duplica nada.
     */
    public ConfirmResult confirm(UUID userId, ConfirmRequest req) {
        if (req.items().isEmpty() && req.balancesFrom() == null) {
            throw new BusinessException("Escolha ao menos uma célula para importar");
        }
        Map<Cell, Group> merged = new LinkedHashMap<>();
        for (ConfirmItem i : req.items()) {
            Cell key = new Cell(i.date(), i.column());
            List<Piece> pieces = i.parts().stream().map(Piece::of).filter(p -> p.amount().signum() != 0)
                    .map(p -> new Piece(i.column() == ImportColumn.SAVING ? p.amount() : p.amount().abs(),
                            blankToNull(p.description())))
                    .toList();
            Group old = merged.get(key);
            if (old != null) {
                pieces = java.util.stream.Stream.concat(old.pieces().stream(), pieces.stream()).toList();
            }
            merged.put(key, new Group(i.date(), i.column(), pieces, List.of(),
                    old == null ? i.acceptDifference() : old.acceptDifference() && i.acceptDifference()));
        }
        List<Group> groups = List.copyOf(merged.values());
        Destinations dest = destinations(userId, req.destinations());
        List<PreviewItem> items = evaluate(userId, groups, dest);

        boolean needsWallet = dest.wallet() == null && items.stream().anyMatch(i -> i.column() == ImportColumn.DAILY
                && (i.status() == ItemStatus.NEW || i.status() == ItemStatus.DIFFERENT));
        if (needsWallet) {
            dest = new Destinations(dest.main(), createWallet(userId, req.balancesFrom()), dest.reserve(),
                    dest.card());
        }
        List<String> adjusted = new ArrayList<>();
        if (req.balancesFrom() != null) {
            for (Account a : java.util.Arrays.asList(dest.main(), dest.wallet(), dest.reserve())) {
                if (a != null && a.getInitialBalanceDate().isAfter(req.balancesFrom())) {
                    a.setInitialBalanceDate(req.balancesFrom());
                    accounts.save(a);
                    adjusted.add(a.getName());
                }
            }
        }

        int created = 0;
        int duplicates = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();
        for (int idx = 0; idx < items.size(); idx++) {
            PreviewItem item = items.get(idx);
            Group g = groups.stream().filter(x -> x.date().equals(item.date()) && x.column() == item.column())
                    .findFirst().orElseThrow();
            switch (item.status()) {
                case DUPLICATE -> duplicates++;
                case BLOCKED -> {
                    skipped++;
                    errors.add(label(item) + ": " + item.message());
                }
                case DIFFERENT, NEW -> {
                    if (item.status() == ItemStatus.DIFFERENT && !g.acceptDifference()) {
                        skipped++;
                        continue;
                    }
                    // célula nova vira um lançamento por parcela da soma; diferença vira um só
                    List<Piece> toCreate = item.status() == ItemStatus.NEW ? g.pieces()
                            : List.of(new Piece(Money.fromCents(item.amountCents()), null));
                    for (Piece part : toCreate) {
                        try {
                            movementService.create(userId, request(item.column(), item.date(), part, dest));
                            created++;
                        } catch (BusinessException | NotFoundException e) {
                            skipped++;
                            errors.add(label(item) + ": " + e.getMessage());
                        }
                    }
                }
            }
        }
        return new ConfirmResult(created, duplicates, skipped, errors, adjusted);
    }

    // ---------- comparação com o que já existe ----------

    private List<PreviewItem> evaluate(UUID userId, List<Group> groups, Destinations dest) {
        if (groups.isEmpty()) {
            return List.of();
        }
        LocalDate from = groups.stream().map(Group::date).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate to = groups.stream().map(Group::date).max(Comparator.naturalOrder()).orElseThrow();
        Map<Cell, BigDecimal> existing = existing(userId, from, to);

        List<PreviewItem> out = new ArrayList<>();
        for (Group g : groups) {
            BigDecimal s = g.total();
            BigDecimal e = existing.getOrDefault(new Cell(g.date(), g.column()), Money.ZERO);
            String blocked = missingDestination(g, dest);
            ItemStatus status;
            BigDecimal amount;
            String message;
            if (s.compareTo(e) == 0) {
                status = ItemStatus.DUPLICATE;
                amount = Money.ZERO;
                message = "Já está lançado";
            } else if (blocked != null) {
                status = ItemStatus.BLOCKED;
                amount = Money.ZERO;
                message = blocked;
            } else if (e.signum() == 0) {
                status = ItemStatus.NEW;
                amount = s;
                message = null;
            } else if (g.column() != ImportColumn.SAVING && s.compareTo(e) < 0) {
                status = ItemStatus.BLOCKED;
                amount = Money.ZERO;
                message = "O app já tem " + money(e) + " nesse dia, mais que os " + money(s)
                        + " da planilha; ajuste na tela Saldos";
            } else {
                status = ItemStatus.DIFFERENT;
                amount = s.subtract(e);
                message = "O app já tem " + money(e) + " nesse dia; importar cria só a diferença de " + money(amount);
            }
            out.add(new PreviewItem(g.date(), g.column(), Money.toCents(s), Money.toCents(e), Money.toCents(amount), status,
                    message, g.parts(), g.cells()));
        }
        out.sort(Comparator.comparing(PreviewItem::date).thenComparing(PreviewItem::column));
        return out;
    }

    /** Soma, por dia e coluna, do que o app já mostra na tela Saldos (o pagamento de fatura não conta). */
    private Map<Cell, BigDecimal> existing(UUID userId, LocalDate from, LocalDate to) {
        Map<UUID, AccountType> types = accounts.findByUserIdOrderByArchivedAscNameAsc(userId).stream()
                .collect(Collectors.toMap(Account::getId, Account::getType));
        Specification<Movement> spec = (r, q, cb) -> cb.and(cb.equal(r.get("userId"), userId),
                cb.between(r.get("occurredOn"), from, to));
        Map<Cell, BigDecimal> out = new HashMap<>();
        for (Movement m : movements.findAll(spec)) {
            ImportColumn column;
            BigDecimal signed = m.getAmount();
            boolean fromReserve = m.getAccountId() != null && types.get(m.getAccountId()) == AccountType.RESERVE;
            if (m.getCardId() != null) {
                column = ImportColumn.CARD;
            } else if (m.getPaidInvoiceId() != null) {
                continue;
            } else if (m.getKind() == MovementKind.TRANSFER) {
                boolean toReserve = types.get(m.getDestinationAccountId()) == AccountType.RESERVE;
                if (toReserve == fromReserve) {
                    continue;
                }
                column = ImportColumn.SAVING;
                signed = toReserve ? m.getAmount() : m.getAmount().negate();
            } else if (fromReserve) {
                column = ImportColumn.SAVING;
                signed = m.getKind() == MovementKind.INCOME ? m.getAmount() : m.getAmount().negate();
            } else if (m.getKind() == MovementKind.INCOME) {
                column = ImportColumn.INCOME;
            } else {
                column = types.get(m.getAccountId()) == AccountType.WALLET ? ImportColumn.DAILY : ImportColumn.EXPENSE;
            }
            out.merge(new Cell(m.getOccurredOn(), column), signed, BigDecimal::add);
        }
        return out;
    }

    // ---------- destinos ----------

    private Destinations destinations(UUID userId, DestinationChoice choice) {
        List<Account> active = accounts.findByUserIdOrderByArchivedAscNameAsc(userId).stream()
                .filter(a -> !a.isArchived()).toList();
        DestinationChoice c = choice == null ? DestinationChoice.NONE : choice;
        Destinations auto = automatic(userId, active);
        return new Destinations(
                chosen(active, c.incomeAndExpenseAccountId(), auto.main(),
                        a -> a.getType() != AccountType.RESERVE && a.getType() != AccountType.WALLET,
                        "Entradas e saídas vão para uma conta que não seja reserva nem carteira"),
                chosen(active, c.dailyAccountId(), auto.wallet(), a -> a.getType() == AccountType.WALLET,
                        "Diários vão para uma conta do tipo carteira"),
                chosen(active, c.savingAccountId(), auto.reserve(), a -> a.getType() == AccountType.RESERVE,
                        "Economias vão para um destino da tela Economias"),
                c.cardId() == null ? auto.card()
                        : cards.findByIdAndUserId(c.cardId(), userId).filter(card -> !card.isArchived())
                                .orElseThrow(() -> new BusinessException("Cartão não encontrado ou arquivado")));
    }

    private static Account chosen(List<Account> active, UUID id, Account fallback,
            java.util.function.Predicate<Account> allowed, String rule) {
        if (id == null) {
            return fallback;
        }
        Account a = active.stream().filter(x -> x.getId().equals(id)).findFirst()
                .orElseThrow(() -> new BusinessException("Conta não encontrada ou arquivada"));
        if (!allowed.test(a)) {
            throw new BusinessException(rule);
        }
        return a;
    }

    private Destinations automatic(UUID userId, List<Account> active) {
        Function<AccountType, Account> first = t -> active.stream().filter(a -> a.getType() == t).findFirst()
                .orElse(null);
        Account main = first.apply(AccountType.CHECKING);
        if (main == null) {
            main = active.stream().filter(a -> a.getType() != AccountType.RESERVE && a.getType() != AccountType.WALLET)
                    .findFirst().orElse(null);
        }
        CreditCard card = cards.findByUserIdOrderByArchivedAscNameAsc(userId).stream().filter(c -> !c.isArchived())
                .findFirst().orElse(null);
        return new Destinations(main, first.apply(AccountType.WALLET), first.apply(AccountType.RESERVE), card);
    }

    private static String missingDestination(Group g, Destinations d) {
        return switch (g.column()) {
            case INCOME, EXPENSE -> d.main() == null ? "Falta a conta corrente para entradas e saídas" : null;
            case DAILY -> null;
            case SAVING -> d.reserve() == null ? "Falta o destino das economias"
                    : d.main() == null ? "Falta a conta corrente de onde sai a economia" : null;
            case CARD -> d.card() == null ? "Falta o cartão das compras" : null;
        };
    }

    private Account createWallet(UUID userId, LocalDate balancesFrom) {
        Account wallet = new Account();
        wallet.setUserId(userId);
        wallet.setName("Carteira");
        wallet.setType(AccountType.WALLET);
        wallet.setInitialBalance(Money.ZERO);
        LocalDate today = users.today(userId);
        wallet.setInitialBalanceDate(balancesFrom != null && balancesFrom.isBefore(today) ? balancesFrom : today);
        return accounts.save(wallet);
    }

    private static Targets targets(Destinations d) {
        return new Targets(d.main() == null ? null : d.main().getId(), d.main() == null ? null : d.main().getName(),
                d.wallet() == null ? null : d.wallet().getId(), d.wallet() == null ? "Carteira" : d.wallet().getName(),
                d.wallet() == null, d.reserve() == null ? null : d.reserve().getId(),
                d.reserve() == null ? null : d.reserve().getName(), d.card() == null ? null : d.card().getId(),
                d.card() == null ? null : d.card().getName());
    }

    private static MovementRequest request(ImportColumn column, LocalDate date, Piece part, Destinations d) {
        long cents = Money.toCents(part.amount().abs());
        String description = part.description();
        Set<UUID> noTags = Set.of();
        return switch (column) {
            case INCOME -> new MovementRequest(MovementKind.INCOME, null, cents, date, or(description, "Entrada"),
                    d.main().getId(), null, null, noTags, null, null, null);
            case EXPENSE -> new MovementRequest(MovementKind.EXPENSE, null, cents, date, or(description, "Saída"),
                    d.main().getId(), null, null, noTags, null, null, null);
            case DAILY -> new MovementRequest(MovementKind.EXPENSE, null, cents, date, or(description, "Gasto do dia"),
                    d.wallet().getId(), null, null, noTags, null, null, null);
            case SAVING -> {
                boolean resgate = part.amount().signum() < 0;
                yield new MovementRequest(MovementKind.TRANSFER, null, cents, date,
                        or(description, resgate ? "Resgate" : d.reserve().getName()),
                        resgate ? d.reserve().getId() : d.main().getId(), null,
                        resgate ? d.main().getId() : d.reserve().getId(), noTags, null, null, null);
            }
            case CARD -> new MovementRequest(MovementKind.EXPENSE, null, cents, date,
                    or(description, "Compra no cartão"), null, d.card().getId(), null, noTags, null, null, null);
        };
    }

    private static Counts counts(List<PreviewItem> items) {
        Map<ItemStatus, Long> c = items.stream()
                .collect(Collectors.groupingBy(PreviewItem::status, Collectors.counting()));
        return new Counts(c.getOrDefault(ItemStatus.NEW, 0L).intValue(),
                c.getOrDefault(ItemStatus.DUPLICATE, 0L).intValue(),
                c.getOrDefault(ItemStatus.DIFFERENT, 0L).intValue(), c.getOrDefault(ItemStatus.BLOCKED, 0L).intValue());
    }

    private static String label(PreviewItem i) {
        String col = switch (i.column()) {
            case INCOME -> "entrada";
            case EXPENSE -> "saída";
            case DAILY -> "diário";
            case SAVING -> "economia";
            case CARD -> "cartão";
        };
        return DAY_MONTH.format(i.date()) + " " + col + " " + money(Money.fromCents(i.sheetCents()));
    }

    static String money(BigDecimal value) {
        NumberFormat f = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR"));
        return f.format(value).replace(' ', ' ');
    }

    private static String or(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
