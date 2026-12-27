package com.cashme.recurrence.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cashme.common.BusinessException;
import com.cashme.common.Money;
import com.cashme.common.NotFoundException;
import com.cashme.movement.domain.entity.Movement;
import com.cashme.movement.domain.enums.MovementStatus;
import com.cashme.movement.repository.MovementRepository;
import com.cashme.movement.service.MovementService;
import com.cashme.recurrence.domain.entity.Recurrence;
import com.cashme.recurrence.dtos.RecurrenceDtos.RecurrenceRequest;
import com.cashme.recurrence.dtos.RecurrenceDtos.RecurrenceResponse;
import com.cashme.recurrence.repository.RecurrenceRepository;
import com.cashme.tag.service.TagService;
import com.cashme.user.service.UserService;

@Service
public class RecurrenceService {

    /** Quantos meses à frente os previstos ficam materializados. */
    public static final int HORIZON_MONTHS = 12;

    private static final Logger log = LoggerFactory.getLogger(RecurrenceService.class);

    private final RecurrenceRepository recurrences;
    private final MovementRepository movements;
    private final MovementService movementService;
    private final TagService tags;
    private final UserService users;

    public RecurrenceService(RecurrenceRepository recurrences, MovementRepository movements,
            MovementService movementService, TagService tags, UserService users) {
        this.recurrences = recurrences;
        this.movements = movements;
        this.movementService = movementService;
        this.tags = tags;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<RecurrenceResponse> list(UUID userId) {
        LocalDate today = users.today(userId);
        return recurrences.findByUserIdOrderByDescriptionAsc(userId).stream().map(r -> toResponse(r, today)).toList();
    }

    @Transactional(readOnly = true)
    public RecurrenceResponse get(UUID userId, UUID id) {
        return toResponse(find(userId, id), users.today(userId));
    }

    @Transactional
    public RecurrenceResponse create(UUID userId, RecurrenceRequest req) {
        Recurrence r = new Recurrence();
        r.setUserId(userId);
        apply(userId, r, req);
        recurrences.save(r);
        generate(r, users.today(userId), null);
        return toResponse(r, users.today(userId));
    }

    /**
     * Edita "esta e as próximas": os previstos de hoje em diante são apagados e gerados de novo com a regra nova.
     * O que já passou ou já foi confirmado fica como está. Se o início foi antecipado, as ocorrências passadas entre
     * o início novo e o antigo, que nunca existiram, são geradas (ex.: assinatura criada com a data de hoje e depois
     * corrigida para o dia da compra).
     */
    @Transactional
    public RecurrenceResponse update(UUID userId, UUID id, RecurrenceRequest req) {
        Recurrence r = find(userId, id);
        LocalDate today = users.today(userId);
        LocalDate oldStart = r.getStartDate();
        apply(userId, r, req);
        movements.deleteAll(movements.findPlannedOfRecurrenceFrom(r.getId(), today));
        movements.flush();
        r.setGeneratedUntil(null);
        generate(r, today, today);
        LocalDate gapEnd = oldStart.isBefore(today) ? oldStart : today;
        if (r.getStartDate().isBefore(gapEnd)) {
            backfill(r, gapEnd);
        }
        return toResponse(r, today);
    }

    /** Encerra a recorrência: apaga os previstos de hoje em diante e mantém o histórico. */
    @Transactional
    public void delete(UUID userId, UUID id) {
        Recurrence r = find(userId, id);
        movements.deleteAll(movements.findPlannedOfRecurrenceFrom(r.getId(), users.today(userId)));
        recurrences.delete(r);
    }

    /** Roda todo dia de madrugada para manter 12 meses de previstos à frente. */
    @Scheduled(cron = "${cashme.recurrence.cron:0 15 3 * * *}")
    @Transactional
    public void extendAll() {
        int created = 0;
        for (Recurrence r : recurrences.findByActiveTrue()) {
            created += generate(r, users.today(r.getUserId()), null);
        }
        log.info("Recorrências estendidas: {} lançamentos previstos criados", created);
    }

    /**
     * Gera os previstos que faltam até o horizonte.
     *
     * @param notBefore não gera ocorrências antes dessa data (usado na edição); null gera desde o início.
     */
    int generate(Recurrence r, LocalDate today, LocalDate notBefore) {
        if (!r.isActive()) {
            return 0;
        }
        LocalDate horizon = YearMonth.from(today).plusMonths(HORIZON_MONTHS).atEndOfMonth();
        LocalDate limit = r.getEndDate() != null && r.getEndDate().isBefore(horizon) ? r.getEndDate() : horizon;
        int created = 0;
        for (int n = 0;; n++) {
            LocalDate date = r.occurrence(n);
            if (date.isAfter(limit)) {
                break;
            }
            if (r.getGeneratedUntil() != null && !date.isAfter(r.getGeneratedUntil())) {
                continue;
            }
            if (notBefore != null && date.isBefore(notBefore)) {
                continue;
            }
            if (createOccurrence(r, date)) {
                created++;
            }
        }
        r.setGeneratedUntil(limit);
        return created;
    }

    /** Gera as ocorrências que faltam do início da recorrência até antes de until (respeitando a data final). */
    private void backfill(Recurrence r, LocalDate until) {
        for (int n = 0;; n++) {
            LocalDate date = r.occurrence(n);
            if (!date.isBefore(until) || (r.getEndDate() != null && date.isAfter(r.getEndDate()))) {
                break;
            }
            createOccurrence(r, date);
        }
    }

    /** Cria o previsto de uma ocorrência, se ainda não existe; devolve se criou. */
    private boolean createOccurrence(Recurrence r, LocalDate date) {
        if (movements.existsByRecurrenceIdAndRecurrenceDate(r.getId(), date)) {
            return false;
        }
        Movement m = new Movement();
        m.setUserId(r.getUserId());
        m.setKind(r.getKind());
        m.setStatus(MovementStatus.PLANNED);
        m.setAmount(r.getAmount());
        m.setOccurredOn(date);
        m.setDescription(r.getDescription());
        m.setRecurrenceId(r.getId());
        m.setRecurrenceDate(date);
        m.setTagIds(new HashSet<>(r.getTagIds()));
        try {
            movementService.applySource(r.getUserId(), m, r.getAccountId(), r.getCardId(),
                    r.getDestinationAccountId(), r.getCardNumberId());
        } catch (BusinessException e) {
            // ex.: a ocorrência cairia numa fatura já paga ou a conta foi arquivada
            log.warn("Recorrência {}: ocorrência de {} ignorada: {}", r.getId(), date, e.getMessage());
            return false;
        }
        movements.save(m);
        return true;
    }

    private void apply(UUID userId, Recurrence r, RecurrenceRequest req) {
        if (req.endDate() != null && req.endDate().isBefore(req.startDate())) {
            throw new BusinessException("A data final é anterior à inicial");
        }
        r.setKind(req.kind());
        r.setAmount(req.amount());
        r.setDescription(req.description().trim());
        r.setFrequency(req.frequency());
        r.setIntervalCount((short) (req.intervalCount() == null ? 1 : req.intervalCount()));
        r.setStartDate(req.startDate());
        r.setEndDate(req.endDate());
        r.setTagIds(tags.validate(userId, req.tagIds()));
        // valida a origem com um lançamento de rascunho sem data, que nunca é salvo
        Movement probe = new Movement();
        probe.setKind(req.kind());
        // o cartão atual, para manter o final quando ele não vem no pedido
        probe.setCardId(r.getCardId());
        probe.setCardNumberId(r.getCardNumberId());
        movementService.applySource(userId, probe, req.accountId(), req.cardId(), req.destinationAccountId(),
                req.cardNumberId());
        r.setAccountId(probe.getAccountId());
        r.setCardId(probe.getCardId());
        r.setCardNumberId(probe.getCardNumberId());
        r.setDestinationAccountId(probe.getDestinationAccountId());
    }

    private Recurrence find(UUID userId, UUID id) {
        return recurrences.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Recorrência não encontrada"));
    }

    private static RecurrenceResponse toResponse(Recurrence r, LocalDate today) {
        LocalDate next = null;
        for (int n = 0; n < 10_000; n++) {
            LocalDate d = r.occurrence(n);
            if (r.getEndDate() != null && d.isAfter(r.getEndDate())) {
                break;
            }
            if (!d.isBefore(today)) {
                next = d;
                break;
            }
        }
        return new RecurrenceResponse(r.getId(), r.getKind(), Money.toCents(r.getAmount()), r.getDescription(),
                r.getAccountId(), r.getCardId(), r.getDestinationAccountId(), r.getFrequency(), r.getIntervalCount(),
                r.getStartDate(), r.getEndDate(), r.getGeneratedUntil(), r.isActive(), Set.copyOf(r.getTagIds()),
                next, r.getCardNumberId());
    }
}
