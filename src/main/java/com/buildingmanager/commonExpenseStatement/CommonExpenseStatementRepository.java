package com.buildingmanager.commonExpenseStatement;

import com.buildingmanager.commonExpenseItem.ExpenseCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface CommonExpenseStatementRepository extends JpaRepository<CommonExpenseStatement, Integer> {
    java.util.Optional<CommonExpenseStatement> findByIssueRequestKey(java.util.UUID key);


    @Query("SELECT MAX(s.sequenceNumber) FROM CommonExpenseStatement s WHERE s.building.id = :buildingId")
    Integer findMaxSequenceByBuilding(@Param("buildingId") Integer buildingId);

    List<CommonExpenseStatement> findByBuildingId(Integer buildingId);
    @Query("""
SELECT s
FROM CommonExpenseStatement s
WHERE s.building.id = :buildingId
  AND s.status IN ('ISSUED', 'PAID', 'EXPIRED')
ORDER BY s.startDate DESC
""")
    List<CommonExpenseStatement> findActiveByBuildingId(@Param("buildingId") Integer buildingId);


    @Query("SELECT s FROM CommonExpenseStatement s WHERE s.active = true")
    List<CommonExpenseStatement> getAllActive();

    @Query("""
    SELECT COUNT(s)
    FROM CommonExpenseStatement s
    WHERE s.building.id = :buildingId
      AND s.status = :status
      AND EXTRACT(MONTH FROM s.startDate) = :month
      AND EXTRACT(YEAR FROM s.startDate) = :year
""")
    long countByBuildingMonthYearAndStatus(@Param("buildingId") Integer buildingId,
                                           @Param("month") int month,
                                           @Param("year") int year,
                                           @Param("status") StatementStatus status);

    @Query("""
    SELECT COUNT(s)
    FROM CommonExpenseStatement s
    WHERE s.building.id = :buildingId
      AND s.status IN ('ISSUED', 'PAID', 'EXPIRED')
      AND EXTRACT(MONTH FROM s.startDate) = :month
      AND EXTRACT(YEAR FROM s.startDate) = :year
""")
    long countIssuedExcludingDraftsAndCancelled(
            @Param("buildingId") Integer buildingId,
            @Param("month") int month,
            @Param("year") int year
    );
    @Query("""
    SELECT COUNT(s)
    FROM CommonExpenseStatement s
    WHERE s.building.id = :buildingId
      AND s.status = :status
""")
    long countByBuildingAndStatus(@Param("buildingId") Integer buildingId,
                                  @Param("status") StatementStatus status);

    @Query("""
    SELECT COUNT(s)
    FROM CommonExpenseStatement s
    WHERE s.building.id = :buildingId
      AND s.status IN ('ISSUED', 'PAID', 'EXPIRED')
      AND EXTRACT(YEAR FROM s.startDate) = :year
""")
    long countIssuedExcludingDraftsAndCancelledForYear(
            @Param("buildingId") Integer buildingId,
            @Param("year") int year
    );


    // --- Άθροισμα ποσών (εισπραχθέντα)
    @Query("""
   SELECT COALESCE(SUM(a.paidAmount), 0)
   FROM CommonExpenseAllocation a
   WHERE a.statement.building.id = :buildingId
     AND a.isPaid = TRUE
""")
    BigDecimal sumPaidAmountByBuilding(@Param("buildingId") Integer buildingId);

    // --- Άθροισμα ποσών (ανεξόφλητα)
    @Query("""
           SELECT SUM(a.amount - COALESCE(a.paidAmount,0))
           FROM CommonExpenseAllocation a
           WHERE a.statement.building.id = :buildingId
             AND a.isPaid = FALSE
           """)
    BigDecimal sumUnpaidAmountByBuilding(@Param("buildingId") Integer buildingId);

    @Query("""
SELECT SUM(s.total)
FROM CommonExpenseStatement s
WHERE s.building.id = :buildingId
  AND EXTRACT(MONTH FROM s.startDate) = :month
  AND EXTRACT(YEAR FROM s.startDate) = :year
  AND s.status IN :statuses
""")
    BigDecimal sumByBuildingMonthYearAndStatuses(
            @Param("buildingId") Integer buildingId,
            @Param("month") int month,
            @Param("year") int year,
            @Param("statuses") List<StatementStatus> statuses);



    @Query("""
    SELECT COALESCE(SUM(i.price), 0)
    FROM CommonExpenseItem i
    JOIN i.statement s
    WHERE s.building.id = :buildingId
      AND YEAR(s.startDate) = :year
""")
    BigDecimal sumBuildingExpensesByYear(@Param("buildingId") Integer buildingId,
                                     @Param("year") Integer year);

    List<CommonExpenseStatement> findByBuildingIdOrderByStartDateDesc(Integer buildingId);

    @Query("""
select max(s.startDate)
from CommonExpenseStatement s
where s.building.id = :buildingId
""")
    LocalDateTime findMaxStatementStartDate(@Param("buildingId") Integer buildingId);

    @Query("""
    SELECT COALESCE(SUM(i.price), 0)
    FROM CommonExpenseItem i
    JOIN i.statement s
    WHERE s.building.id = :buildingId
      AND EXTRACT(MONTH FROM s.startDate) = :month
      AND EXTRACT(YEAR FROM s.startDate) = :year
""")
    BigDecimal sumBuildingExpensesByMonthYear(
            @Param("buildingId") Integer buildingId,
            @Param("month") int month,
            @Param("year") int year
    );

    @Query("""
    SELECT COALESCE(SUM(i.price), 0)
    FROM CommonExpenseItem i
    JOIN i.statement s
    WHERE s.building.id = :buildingId
      AND i.category = :category
      AND EXTRACT(MONTH FROM s.startDate) = :month
      AND EXTRACT(YEAR FROM s.startDate) = :year
""")
    BigDecimal sumBuildingExpensesByCategoryMonthYear(
            @Param("buildingId") Integer buildingId,
            @Param("category") ExpenseCategory category,
            @Param("month") int month,
            @Param("year") int year
    );



    @Query("""
select distinct extract(year from s.startDate)
from CommonExpenseStatement s
where s.building.id = :buildingId
order by extract(year from s.startDate)
""")
    List<Integer> findAvailableYears(@Param("buildingId") Integer buildingId);


    @Query("""
select coalesce(max(extract(year from s.startDate)), extract(year from current_date))
from CommonExpenseStatement s
where s.building.id = :buildingId
""")
    Integer findMaxYearForBuilding(@Param("buildingId") Integer buildingId);


    List<CommonExpenseStatement> findByBuilding_IdIn(List<Integer> buildingIds);
    List<CommonExpenseStatement> findByBuilding_Id(Integer buildingId);
}
