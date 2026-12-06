package com.cashme.plan;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MonthlyPlanRepository extends JpaRepository<MonthlyPlan, UUID> {

    Optional<MonthlyPlan> findByUserIdAndReferenceMonth(UUID userId, LocalDate referenceMonth);
}
