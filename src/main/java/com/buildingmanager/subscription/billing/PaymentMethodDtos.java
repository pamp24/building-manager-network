package com.buildingmanager.subscription.billing;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
public final class PaymentMethodDtos {
 private PaymentMethodDtos(){}
 public record Setup(@NotNull @Pattern(regexp="VIVA|PAYPAL") String provider,@Size(max=100) String label,
     @Size(max=100) String holderName,@AssertTrue boolean saveConsent,@NotNull UUID requestKey){}
 public record Method(UUID id,String type,String state,String label,String holderName,String last4,String brand,Integer expiryMonth,Integer expiryYear,String paypalEmail,Instant verifiedAt){}
 public record Wallet(boolean cardAvailable,boolean paypalAvailable,boolean inlineCardEntryAvailable,List<Method> methods){}
 public record SetupResult(UUID id,String approvalUrl,String state){}
}
