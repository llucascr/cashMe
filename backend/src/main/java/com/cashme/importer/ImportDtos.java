package com.cashme.importer;

import java.time.LocalDate;
import java.util.List;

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

    /** Como a coluna cartão entra: compra no primeiro cartão ou saída da conta corrente no próprio dia. */
    public enum CardMode {
        PURCHASE, ACCOUNT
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

    /** Onde cada coluna vai cair. Nulo quando não existe (a carteira é criada na hora se faltar). */
    public record Targets(String incomeAndExpenseAccount, String dailyAccount, boolean dailyAccountWillBeCreated,
            String savingAccount, String card) {
    }

    public record Counts(int newItems, int duplicates, int different, int blocked) {
    }

    public record Preview(CardMode cardMode, LocalDate from, LocalDate to, List<PreviewItem> items, List<String> warnings,
            Targets targets, Counts counts) {
    }

    /** Item escolhido na prévia. Mande os itens como vieram; o servidor confere os duplicados de novo. */
    public record ConfirmItem(@NotNull LocalDate date, @NotNull ImportColumn column,
            @NotEmpty @Size(max = 50) List<@Valid Part> parts, boolean acceptDifference) {
    }

    public record ConfirmRequest(@NotEmpty @Size(max = 5000) List<@Valid ConfirmItem> items) {
    }

    public record ConfirmResult(int created, int duplicates, int skipped, List<String> errors) {
    }
}
