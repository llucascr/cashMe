package com.cashme.importer.dtos;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.cashme.importer.domain.enums.ImportColumn;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ImportDtos {

    private ImportDtos() {
    }

    public enum ItemStatus {
        /** Nada lançado nesse dia e coluna: vai ser criado. */
        NEW,
        /** Já existe exatamente esse valor nesse dia e coluna: não cria nada. */
        DUPLICATE,
        /** Já existe outro valor; se aceitar, cria só a diferença para bater com a planilha. */
        DIFFERENT,
        /** Não dá para importar (falta conta, reserva ou cartão, ou o app já tem mais que a planilha). */
        BLOCKED
    }

    /** Um lançamento dentro da célula ("=68.49 + 36.84" são dois). Em SAVING, negativo é resgate. */
    public record Part(long amountCents, @Size(max = 200) String description) {
    }

    /**
     * Uma célula (dia + coluna) da planilha. sheetCents é o valor da planilha, existingCents o que o app já tem nesse
     * dia e coluna e amountCents o que a importação vai criar. Em SAVING os valores têm sinal: negativo é resgate.
     */
    public record PreviewItem(LocalDate date, ImportColumn column, long sheetCents, long existingCents,
            long amountCents, ItemStatus status, String message, List<Part> parts, List<String> cells) {
    }

    /**
     * Onde cada coluna vai cair. Nulo quando não existe (a carteira é criada na hora se faltar). Os ids vêm da escolha
     * do usuário ou, sem escolha, da primeira conta corrente, carteira, reserva e cartão.
     */
    public record Targets(UUID incomeAndExpenseAccountId, String incomeAndExpenseAccount, UUID dailyAccountId,
            String dailyAccount, boolean dailyAccountWillBeCreated, UUID savingAccountId, String savingAccount,
            UUID cardId, String card) {
    }

    /**
     * Destinos escolhidos na prévia; todos opcionais. Entradas e saídas: conta que não é reserva nem carteira;
     * diários: carteira; economias: reserva.
     */
    public record DestinationChoice(UUID incomeAndExpenseAccountId, UUID dailyAccountId, UUID savingAccountId,
            UUID cardId) {

        public static final DestinationChoice NONE = new DestinationChoice(null, null, null, null);
    }

    public record Counts(int newItems, int duplicates, int different, int blocked) {
    }

    public record Preview(LocalDate from, LocalDate to, List<PreviewItem> items, List<String> warnings,
            Targets targets, Counts counts) {
    }

    /** Item escolhido na prévia. Mande os itens como vieram; o servidor confere os duplicados de novo. */
    public record ConfirmItem(@NotNull LocalDate date, @NotNull ImportColumn column,
            @NotEmpty @Size(max = 50) List<@Valid Part> parts, boolean acceptDifference) {
    }

    /**
     * balancesFrom: quando a planilha traz meses anteriores ao saldo inicial das contas, o saldo inicial das contas
     * usadas passa a valer desde essa data, para os lançamentos antigos entrarem no saldo (o saldo da planilha começa
     * do zero no primeiro mês). Vazio não mexe nas contas.
     */
    public record ConfirmRequest(@NotNull @Size(max = 5000) List<@Valid ConfirmItem> items,
            DestinationChoice destinations, LocalDate balancesFrom) {
    }

    /** adjusted: contas cujo saldo inicial passou a valer desde balancesFrom. */
    public record ConfirmResult(int created, int duplicates, int skipped, List<String> errors,
            List<String> adjusted) {
    }
}
