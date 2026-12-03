package com.buildingmanager.subscription.billing;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;
public interface SavedPaymentMethodRepository extends JpaRepository<SavedPaymentMethod,UUID> {
 List<SavedPaymentMethod> findByCustomerIdAndRemovedAtIsNullOrderByConsentAtDesc(Integer customerId);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select m from SavedPaymentMethod m where m.id=:id") Optional<SavedPaymentMethod> lockById(@Param("id") UUID id);
}
