package com.cashme.movement.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.account.service.AccountService;
import com.cashme.card.domain.entity.CardNumber;
import com.cashme.card.domain.entity.CreditCard;
import com.cashme.card.domain.entity.Invoice;
import com.cashme.card.domain.enums.InvoiceStatus;
import com.cashme.card.repository.CardNumberRepository;
import com.cashme.card.repository.CreditCardRepository;
import com.cashme.card.repository.InvoiceRepository;
import com.cashme.card.service.InvoiceService;
import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.InstallmentGroup;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.BankState;
import com.cashme.movement.domain.enums.MovementKind;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.dtos.MovementDtos.ConfirmRequest;
import com.cashme.movement.dtos.MovementDtos.MovementRequest;
import com.cashme.movement.dtos.MovementDtos.MovementResponse;
import com.cashme.movement.dtos.MovementDtos.MovementUpdateRequest;
import com.cashme.movement.repository.InstallmentGroupRepository;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.tag.service.TagService;
import com.cashme.user.service.UserService;

@Service
public class MovementService {

    private final MovementRepository movements;
    private final InstallmentGroupRepository groups;
    private final AccountService accounts;
    private final CreditCardRepository cards;
    private final CardNumberRepository cardNumbers;
    private final InvoiceService invoiceService;
    private final InvoiceRepository invoices;
    private final TagService tags;
    private final UserService users;

    public MovementService(MovementRepository movements, InstallmentGroupRepository groups, AccountService accounts,
            CreditCardRepository cards, CardNumberRepository cardNumbers, InvoiceService invoiceService, InvoiceRepository invoices,
            TagService tags, UserService users) {
        this.movements = movements;
        this.groups = groups;
        this.accounts = accounts;
        this.cards = cards;
        this.cardNumbers = cardNumbers;
        this.invoiceService = invoiceService;
        this.invoices = invoices;
        this.tags = tags;
        this.users = users;
    }

    /** Filtros da listagem; todos opcionais. */
    public record Filter(LocalDate from, LocalDate to, UUID accountId, UUID cardId, UUID invoiceId,
            MovementStatus status, MovementKind kind, UUID tagId, UUID recurrenceId) {
    }

    @Transactional(readOnly = true)
    public List<MovementResponse> list(UUID userId, Filter f) {
        Specification<Movement> spec = (root, q, cb) -> cb.equal(root.get("userId"), userId);
        if (f.from() != null) {
            spec = spec.and((r, q, cb) -> cb.greaterThanOrEqualTo(r.get("occurredOn"), f.from()));
        }
        if (f.to() != null) {
            spec = spec.and((r, q, cb) -> cb.lessThanOrEqualTo(r.get("occurredOn"), f.to()));
        }
        if (f.accountId() != null) {
            spec = spec.and((r, q, cb) -> cb.or(cb.equal(r.get("accountId"), f.accountId()),
                    cb.equal(r.get("destinationAccountId"), f.accountId())));
        }
        if (f.cardId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("cardId"), f.cardId()));
        }
        if (f.invoiceId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("invoiceId"), f.invoiceId()));
        }
        if (f.status() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), f.status()));
        }
        if (f.kind() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("kind"), f.kind()));
        }
        if (f.recurrenceId() != null) {
            spec = spec.and((r, q, cb) -> cb.equal(r.get("recurrenceId"), f.recurrenceId()));
        }
        if (f.tagId() != null) {
            spec = spec.and((r, q, cb) -> cb.isMember(f.tagId(), r.<Collection<UUID>>get("tagIds")));
        }
        return toResponses(movements.findAll(spec,
                Sort.by(Sort.Order.desc("occurredOn"), Sort.Order.desc("createdAt"))));
    }

    @Transactional(readOnly = true)
    public List<MovementResponse> pending(UUID userId) {
        return toResponses(movements.findPending(userId, users.today(userId)));
    }

    @Transactional(readOnly = true)
    public MovementResponse get(UUID userId, UUID id) {
        return toResponses(List.of(find(userId, id))).getFirst();
    }

    @Transactional
    public List<MovementResponse> create(UUID userId, MovementRequest req) {
        LocalDate today = users.today(userId);
        Set<UUID> tagIds = tags.validate(userId, req.tagIds());
        int n = req.installments() == null ? 1 : req.installments();
        if (n == 1) {
            Movement m = new Movement();
            m.setUserId(userId);
            m.setKind(req.kind());
            m.setAmount(req.amount());
            m.setOccurredOn(req.occurredOn());
            m.setDescription(blankToNull(req.description()));
            m.setStatus(req.status() != null ? req.status() : defaultStatus(req.occurredOn(), today));
            m.setTagIds(tagIds);
            applySource(userId, m, req.accountId(), req.cardId(), req.destinationAccountId(), req.cardNumberId());
            applyChargedCard(userId, m, req.chargedCardId());
            return toResponses(List.of(movements.save(m)));
        }

        if (req.kind() != MovementKind.EXPENSE) {
            throw new BusinessException("Só saídas podem ser parceladas");
        }
        if (req.amount().compareTo(Money.minimumFor(n)) < 0) {
            throw new BusinessException("O valor total é menor que o número de parcelas");
        }
        InstallmentGroup group = new InstallmentGroup();
        group.setUserId(userId);
        group.setDescription(req.description() == null || req.description().isBlank() ? "Compra parcelada"
                : req.description().trim());
        group.setTotalAmount(req.amount());
        group.setInstallmentsCount((short) n);
        group.setPurchaseDate(req.occurredOn());
        groups.save(group);

        // a primeira parcela leva os centavos que sobram da divisão
        List<BigDecimal> parts = Money.split(req.amount(), n);
        List<Movement> created = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Movement m = new Movement();
            m.setUserId(userId);
            m.setKind(MovementKind.EXPENSE);
            m.setAmount(parts.get(i));
            m.setOccurredOn(req.occurredOn().plusMonths(i));
            m.setDescription(group.getDescription() + " (" + (i + 1) + "/" + n + ")");
            m.setInstallmentGroupId(group.getId());
            m.setInstallmentNumber((short) (i + 1));
            m.setTagIds(new java.util.HashSet<>(tagIds));
            // no cartão a compra já aconteceu: todas as parcelas são realizadas e caem nas faturas seguintes
            m.setStatus(req.cardId() != null ? MovementStatus.DONE : defaultStatus(m.getOccurredOn(), today));
            applySource(userId, m, req.accountId(), req.cardId(), null, req.cardNumberId());
            created.add(movements.save(m));
        }
        return toResponses(created);
    }

    @Transactional
    public MovementResponse update(UUID userId, UUID id, MovementUpdateRequest req) {
        Movement m = find(userId, id);
        if (m.getPaidInvoiceId() != null) {
            throw new BusinessException("Pagamento de fatura não pode ser editado; desfaça o pagamento na fatura");
        }
        if (m.getBankState() == BankState.IN_BANK && m.getCardId() != null) {
            return updateBankPurchase(m, req);
        }
        m.setStatus(req.status());
        m.setAmount(req.amount());
        m.setOccurredOn(req.occurredOn());
        m.setDescription(blankToNull(req.description()));
        m.setTagIds(tags.validate(userId, req.tagIds()));
        applySource(userId, m, req.accountId(), req.cardId(), req.destinationAccountId(), req.cardNumberId());
        applyChargedCard(userId, m, req.chargedCardId());
        return toResponses(List.of(movements.save(m))).getFirst();
    }

    /** Compra que está no banco: descrição, tags e final são do usuário; o resto é o que o banco informou (spec 006). */
    private MovementResponse updateBankPurchase(Movement m, MovementUpdateRequest req) {
        if (req.amount().compareTo(m.getAmount()) != 0 || !req.occurredOn().equals(m.getOccurredOn())
                || !m.getCardId().equals(req.cardId())) {
            throw new BusinessException("O valor, a data e a fatura desta compra vêm do banco e não podem ser alterados");
        }
        m.setDescription(blankToNull(req.description()));
        m.setTagIds(tags.validate(m.getUserId(), req.tagIds()));
        if (req.cardNumberId() != null) {
            m.setCardNumberId(cardNumberOf(m.getUserId(), m.getCardId(), req.cardNumberId()));
        }
        return toResponses(List.of(movements.save(m))).getFirst();
    }

    @Transactional
    public MovementResponse confirm(UUID userId, UUID id, ConfirmRequest req) {
        Movement m = find(userId, id);
        if (req != null && req.amount() != null) {
            m.setAmount(req.amount());
        }
        if (req != null && req.occurredOn() != null && !req.occurredOn().equals(m.getOccurredOn())) {
            m.setOccurredOn(req.occurredOn());
            applySource(userId, m, m.getAccountId(), m.getCardId(), m.getDestinationAccountId(), null);
        }
        m.setStatus(MovementStatus.DONE);
        return toResponses(List.of(m)).getFirst();
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        Movement m = find(userId, id);
        if (m.getPaidInvoiceId() != null) {
            invoices.findById(m.getPaidInvoiceId()).ifPresent(i -> i.setStatus(InvoiceStatus.OPEN));
        }
        movements.delete(m);
    }

    @Transactional
    public void deleteInstallmentGroup(UUID userId, UUID groupId) {
        InstallmentGroup group = groups.findByIdAndUserId(groupId, userId)
                .orElseThrow(() -> new NotFoundException("Parcelamento não encontrado"));
        movements.deleteAll(movements.findByInstallmentGroupIdOrderByInstallmentNumberAsc(groupId));
        groups.delete(group);
    }

    private UUID cardNumberOf(UUID userId, UUID cardId, UUID cardNumberId) {
        return cardNumbers.findByIdAndUserId(cardNumberId, userId).filter(n -> n.getCardId().equals(cardId))
                .orElseThrow(() -> new NotFoundException("Cartão não encontrado nesta fatura")).getId();
    }

    private UUID onlyNumberOf(UUID cardId) {
        List<CardNumber> list = cardNumbers.findByCardIdOrderByPositionAsc(cardId);
        return list.size() == 1 ? list.getFirst().getId() : null;
    }

    /**
     * Valida e grava a origem do lançamento: conta, cartão (com a fatura certa para a data) ou transferência.
     * Usado também pela geração de recorrências. Sem data, só valida (não resolve a fatura).
     * Sem {@code cardNumberId}, o final do cartão que já estava no lançamento é mantido se a fatura é a mesma;
     * senão, vale o único cartão da fatura, se ela só tem um.
     */
    public void applySource(UUID userId, Movement m, UUID accountId, UUID cardId, UUID destinationAccountId,
            UUID cardNumberId) {
        UUID previousNumber = Objects.equals(m.getCardId(), cardId) ? m.getCardNumberId() : null;
        m.setCardNumberId(null);
        if (cardNumberId != null && cardId == null) {
            throw new BusinessException("O final do cartão só vale para compra no cartão");
        }
        m.setAccountId(null);
        m.setCardId(null);
        m.setInvoiceId(null);
        m.setDestinationAccountId(null);

        if (m.getKind() == MovementKind.TRANSFER) {
            if (accountId == null || destinationAccountId == null || cardId != null) {
                throw new BusinessException("Transferência precisa de conta de origem e conta de destino");
            }
            if (accountId.equals(destinationAccountId)) {
                throw new BusinessException("Origem e destino da transferência precisam ser contas diferentes");
            }
            m.setAccountId(accounts.getActive(userId, accountId).getId());
            m.setDestinationAccountId(accounts.getActive(userId, destinationAccountId).getId());
            return;
        }
        if (destinationAccountId != null) {
            throw new BusinessException("Conta de destino só vale para transferência");
        }
        if ((accountId == null) == (cardId == null)) {
            throw new BusinessException("Informe a conta ou o cartão do lançamento (um dos dois)");
        }
        if (cardId != null) {
            if (m.getKind() != MovementKind.EXPENSE) {
                throw new BusinessException("No cartão só dá para lançar saídas");
            }
            CreditCard card = cards.findByIdAndUserId(cardId, userId)
                    .orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
            if (card.isArchived()) {
                throw new BusinessException("O cartão " + card.getName() + " está arquivado");
            }
            m.setCardId(card.getId());
            m.setCardNumberId(cardNumberId == null ? previousNumber != null ? previousNumber : onlyNumberOf(cardId)
                    : cardNumberOf(userId, cardId, cardNumberId));
            if (m.getOccurredOn() != null) {
                m.setInvoiceId(invoiceService.invoiceFor(card, m.getOccurredOn()).getId());
            }
            return;
        }
        m.setBankState(BankState.NONE);
        m.setAccountId(accounts.getActive(userId, accountId).getId());
    }

    /**
     * Marca a saída da conta como compra no cartão cobrada no dia. Sem cartão informado, mantém a marca que já
     * existia; ela some quando o lançamento deixa de ser uma saída de conta (vira compra no cartão, entrada etc.).
     */
    private void applyChargedCard(UUID userId, Movement m, UUID chargedCardId) {
        UUID wanted = chargedCardId != null ? chargedCardId : m.getChargedCardId();
        m.setChargedCardId(null);
        if (wanted == null || m.getKind() != MovementKind.EXPENSE || m.getAccountId() == null) {
            if (chargedCardId != null) {
                throw new BusinessException("Compra cobrada no dia precisa ser uma saída de uma conta");
            }
            return;
        }
        if (chargedCardId != null) {
            CreditCard card = cards.findByIdAndUserId(chargedCardId, userId)
                    .orElseThrow(() -> new NotFoundException("Cartão não encontrado"));
            m.setChargedCardId(card.getId());
        } else {
            m.setChargedCardId(wanted);
        }
    }

    public Movement find(UUID userId, UUID id) {
        return movements.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Lançamento não encontrado"));
    }

    public List<MovementResponse> toResponses(List<Movement> list) {
        Set<UUID> groupIds = list.stream().map(Movement::getInstallmentGroupId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, Short> counts = groupIds.isEmpty() ? Map.of()
                : groups.findAllById(groupIds).stream()
                        .collect(Collectors.toMap(InstallmentGroup::getId, InstallmentGroup::getInstallmentsCount));
        Function<Movement, Short> countOf = m -> m.getInstallmentGroupId() == null ? null
                : counts.get(m.getInstallmentGroupId());
        Set<UUID> invoiceIds = list.stream().map(Movement::getInvoiceId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<UUID> synced = invoiceIds.isEmpty() ? new HashSet<>()
                : invoices.findAllById(invoiceIds).stream().filter(Invoice::isBankSynced).map(Invoice::getId)
                        .collect(Collectors.toSet());
        return list.stream().map(m -> MovementResponse.of(m, countOf.apply(m),
                m.outsideBank(synced.contains(m.getInvoiceId())))).toList();
    }

    static MovementStatus defaultStatus(LocalDate date, LocalDate today) {
        return date.isAfter(today) ? MovementStatus.PLANNED : MovementStatus.DONE;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
