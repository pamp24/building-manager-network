package com.buildingmanager.subscription.billing;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.*;
public interface BillingAgreementRepository extends JpaRepository<BillingAgreement,UUID> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from BillingAgreement a where a.id=:id") Optional<BillingAgreement> lockById(@Param("id")UUID id);
 List<BillingAgreement> findByCustomerIdOrderByRecurringConsentAtDesc(Integer id);
 Optional<BillingAgreement> findByProviderAndExternalId(String provider,String id);
 Optional<BillingAgreement> findByProviderAndOrderCode(String provider,String code);
 List<BillingAgreement> findTop100ByProviderAndStateAndNextChargeOnLessThanEqualOrderByNextChargeOnAsc(String provider,String state,LocalDate date);
 List<BillingAgreement> findTop100ByStateOrderByRecurringConsentAtAsc(String state);
 boolean existsByFirstPeriodId(Long id);
}
