package com.cashme.openfinance.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.openfinance.domain.entity.BankBill;

public interface BankBillRepository extends JpaRepository<BankBill, UUID> {

    List<BankBill> findByBankAccountIdIn(Collection<UUID> bankAccountIds);
}
