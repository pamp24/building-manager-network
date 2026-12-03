package com.buildingmanager.finance;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface TreasuryEntryRepository extends JpaRepository<TreasuryEntry, Long>, JpaSpecificationExecutor<TreasuryEntry> {
    Optional<TreasuryEntry> findByBuilding_IdAndRequestKey(Integer buildingId, UUID key);
    Optional<TreasuryEntry> findByIdAndBuilding_Id(Long id, Integer buildingId);
    java.util.List<TreasuryEntry> findByPayment_IdAndKindOrderByIdAsc(Integer paymentId, TreasuryModels.Kind kind);
    java.util.List<TreasuryEntry> findByBuilding_IdAndOperationKeyOrderByIdAsc(Integer buildingId, UUID operationKey);
    java.util.List<TreasuryEntry> findByExpenseStatementIdAndKind(Integer statementId, TreasuryModels.Kind kind);
    boolean existsByExpenseItemIdAndKind(Integer itemId, TreasuryModels.Kind kind);
    boolean existsByReceiptId(UUID receiptId);
    boolean existsByReversalOf_Id(Long id);
    boolean existsByPayment_Id(Integer paymentId);
    boolean existsByAllocation_Id(Integer allocationId);

    @Query("select coalesce(sum(e.bankDelta), 0) from TreasuryEntry e where e.building.id = :id")
    BigDecimal bankBalance(@Param("id") Integer id);
    @Query("select coalesce(sum(e.cashDelta), 0) from TreasuryEntry e where e.building.id = :id")
    BigDecimal cashBalance(@Param("id") Integer id);
    @Query("select coalesce(sum(e.incomeDelta), 0) from TreasuryEntry e where e.building.id = :id and e.occurredOn >= :start and e.occurredOn < :end")
    BigDecimal income(@Param("id") Integer id, @Param("start") LocalDate start, @Param("end") LocalDate end);
    @Query("select coalesce(sum(e.expenseDelta), 0) from TreasuryEntry e where e.building.id = :id and e.occurredOn >= :start and e.occurredOn < :end")
    BigDecimal expenses(@Param("id") Integer id, @Param("start") LocalDate start, @Param("end") LocalDate end);
    @Query("select max(e.createdAt) from TreasuryEntry e where e.building.id = :id")
    LocalDateTime lastRecordedAt(@Param("id") Integer id);
}
