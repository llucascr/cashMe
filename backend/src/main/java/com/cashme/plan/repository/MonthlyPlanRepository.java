package com.cashme.plan.repository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cashme.plan.domain.entity.MonthlyPlan;

public interface MonthlyPlanRepository extends JpaRepository<MonthlyPlan, UUID> {

    Optional<MonthlyPlan> findByUserIdAndReferenceMonth(UUID userId, LocalDate referenceMonth);
}
