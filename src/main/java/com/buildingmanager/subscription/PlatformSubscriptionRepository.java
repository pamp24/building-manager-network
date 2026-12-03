package com.buildingmanager.subscription;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.*;

public interface PlatformSubscriptionRepository extends JpaRepository<PlatformSubscription,Long>, JpaSpecificationExecutor<PlatformSubscription> {
    Optional<PlatformSubscription> findByRequestKey(String requestKey);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from PlatformSubscription s where s.id=:id")
    Optional<PlatformSubscription> lockById(@Param("id") Long id);
    boolean existsByCustomerIdAndCancelledFalseAndStartDateLessThanAndEndDateGreaterThan(Integer userId,LocalDate end,LocalDate start);
    List<PlatformSubscription> findByCancelledFalseAndStartDateLessThanEqualAndEndDateGreaterThan(LocalDate today,LocalDate sameToday);
    List<PlatformSubscription> findByStartDateGreaterThanEqualAndStartDateLessThan(LocalDate from,LocalDate to);
    List<PlatformSubscription> findByCustomerIdAndCancelledFalseAndEndDateGreaterThanOrderByStartDateAsc(Integer customerId,LocalDate today);
    org.springframework.data.domain.Page<PlatformSubscription> findByCustomerIdOrderByStartDateDescIdDesc(Integer customerId,org.springframework.data.domain.Pageable pageable);
    long countByCancelledTrue();
    long countByCancelledFalseAndEndDateLessThanEqual(LocalDate today);
    long countByCancelledFalseAndStartDateGreaterThan(LocalDate today);
}
