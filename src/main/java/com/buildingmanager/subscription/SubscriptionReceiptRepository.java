package com.buildingmanager.subscription;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.*;
import java.time.LocalDate;
import java.util.*;

public interface SubscriptionReceiptRepository extends JpaRepository<SubscriptionReceipt,Long> {
    Optional<SubscriptionReceipt> findByRequestKey(String requestKey);
    boolean existsByReference(String reference);
    @EntityGraph(attributePaths={"subscription"})
    Page<SubscriptionReceipt> findBySubscriptionCustomerIdOrderByPaidOnDescIdDesc(Integer customerId,Pageable pageable);
    List<SubscriptionReceipt> findByPaidOnGreaterThanEqualAndPaidOnLessThan(LocalDate from,LocalDate to);
    @EntityGraph(attributePaths={"subscription","subscription.customer"})
    Page<SubscriptionReceipt> findAllByOrderByPaidOnDescIdDesc(Pageable pageable);
}
