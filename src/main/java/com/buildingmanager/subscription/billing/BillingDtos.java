package com.buildingmanager.subscription.billing;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class BillingDtos {
 private BillingDtos(){}
 public record Checkout(@NotNull Long periodId,@NotNull @Pattern(regexp="VIVA|PAYPAL")String provider,
   @AssertTrue boolean recurringConsent,boolean saveForFuture,@NotNull UUID requestKey){}
 public record CheckoutResult(UUID id,String approvalUrl,String state){}
 public record Method(UUID id,String provider,String state,boolean saveForFuture,String last4,String brand,Integer expiryMonth,Integer expiryYear,
   String paypalEmail,LocalDate nextChargeOn,Instant cancelledAt,Instant consentAt,String planId,String cycle,long amountCents,Long periodId){}
 public record Wallet(boolean vivaAvailable,boolean paypalAvailable,List<Method> methods){}
}
