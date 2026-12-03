package com.buildingmanager.finance;

import com.buildingmanager.building.Building;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface TreasuryBuildingRepository extends JpaRepository<Building, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Building b where b.id = :id")
    Optional<Building> findForTreasuryUpdate(@Param("id") Integer id);

    @Query("""
        select distinct b from Building b
        left join b.members m left join b.apartments a
        left join b.company c left join c.propertyManager pm
        where (m.user.id = :userId and m.removedAt is null and m.status = com.buildingmanager.buildingMember.BuildingMemberStatus.JOINED)
           or b.manager.id = :userId or b.propertyManager.id = :userId
           or a.owner.id = :userId or a.resident.id = :userId
           or pm.id = :userId or c.id = :companyId
        order by b.id
        """)
    List<Building> findAccessibleForTreasury(@Param("userId") Integer userId, @Param("companyId") Integer companyId);
}
