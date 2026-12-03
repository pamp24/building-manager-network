package com.buildingmanager.subscription.billing;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface BillingAttemptRepository extends JpaRepository<BillingAttempt,UUID> {
 Optional<BillingAttempt> findByAgreementIdAndPeriodId(UUID id,Long periodId);
 Optional<BillingAttempt> findByTransactionId(String id);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from BillingAttempt a where a.id=:id") Optional<BillingAttempt> lockById(@Param("id") UUID id);
}
