package com.buildingmanager.finance;

import com.buildingmanager.commonExpenseAllocation.CommonExpenseAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;

// The statement lifecycle is authoritative: legacy builder-created allocations may have active=false.
public interface TreasuryDebtRepository extends JpaRepository<CommonExpenseAllocation, Integer> {
    @Query("select s from CommonExpenseAllocation s join fetch s.apartment a join fetch s.statement b where a.building.id = :buildingId and b.building.id = :buildingId and b.active = true and b.status <> com.buildingmanager.commonExpenseStatement.StatementStatus.DRAFT order by s.id desc")
    List<CommonExpenseAllocation> findBuildingDebts(@org.springframework.data.repository.query.Param("buildingId") Integer buildingId);
    List<CommonExpenseAllocation> findByStatement_Id(Integer statementId);
}
