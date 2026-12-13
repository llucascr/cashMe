package com.cashme.account.dtos;

import java.time.LocalDate;
import java.util.UUID;

import com.cashme.account.domain.enums.AccountType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class AccountDtos {

    private AccountDtos() {
    }

    /** initialBalanceDate vazio = hoje. O saldo inicial vale no começo desse dia. */
    public record AccountRequest(
            @NotBlank @Size(max = 80) String name,
            @NotNull AccountType type,
            long initialBalanceCents,
            LocalDate initialBalanceDate,
            boolean archived,
            @PositiveOrZero Long goalCents,
            @Size(max = 120) String description) {
    }

    public record AccountResponse(UUID id, String name, AccountType type, long initialBalanceCents,
            LocalDate initialBalanceDate, boolean archived, long balanceTodayCents, Long goalCents,
            String description) {
    }
}
