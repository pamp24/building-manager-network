package com.buildingmanager.subscription.billing;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.Map;
public interface BillingProvider {
 record Approval(String externalId,String orderCode,String url){}
 record VerifiedPayment(String provider,String transactionId,String agreementId,String orderCode,String correlation,
     long cents,String currency,Instant occurredAt,boolean successful,boolean recurring,String last4,String brand,
     Integer expiryMonth,Integer expiryYear,String email){}
 boolean available(String provider);
 Approval create(BillingAgreement agreement);
 VerifiedPayment vivaTransaction(String id);
 String chargeViva(BillingAttempt attempt);
 boolean verifyPaypal(JsonNode event,Map<String,String> headers);
 JsonNode paypalSubscription(String id);
 void cancelPaypal(String id);
}
