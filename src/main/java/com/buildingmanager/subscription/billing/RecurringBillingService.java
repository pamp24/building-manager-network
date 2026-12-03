package com.buildingmanager.subscription.billing;

import com.buildingmanager.subscription.*;
import com.buildingmanager.user.User;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static com.buildingmanager.subscription.billing.BillingDtos.*;

@Service @RequiredArgsConstructor
public class RecurringBillingService {
 private final BillingAgreementRepository agreements;
 private final BillingAttemptRepository attempts;
 private final PlatformSubscriptionRepository periods;
 private final SubscriptionReceiptRepository receipts;
 private final BillingProvider provider;
 private final EntityManager em;
 private final PlatformTransactionManager transactionManager;
 private <T>T tx(Supplier<T> action){return new TransactionTemplate(transactionManager).execute(status->action.get());}
 private LocalDate today(){return LocalDate.now(ZoneId.of("Europe/Athens"));}
 public Wallet wallet(Authentication auth){var user=manager(auth);return tx(()->new Wallet(provider.available("VIVA"),provider.available("PAYPAL"),agreements.findByCustomerIdOrderByRecurringConsentAtDesc(user.getId()).stream().map(this::method).toList()));}
 public CheckoutResult checkout(Checkout request,Authentication auth){
  var user=manager(auth);
  if(!request.recurringConsent())throw problem(HttpStatus.BAD_REQUEST,"Authorize recurring subscription payments before continuing.");
  if(!provider.available(request.provider()))throw problem(HttpStatus.SERVICE_UNAVAILABLE,"The payment provider is not configured yet.");
  var agreement=tx(()->{
   em.find(User.class,user.getId(),LockModeType.PESSIMISTIC_WRITE);
   var prior=agreements.findById(request.requestKey());
   if(prior.isPresent()){
    var a=prior.get();if(!a.getCustomer().getId().equals(user.getId())||!a.getFirstPeriod().getId().equals(request.periodId())||!a.getProvider().equals(request.provider())||a.isSaveForFuture()!=request.saveForFuture())throw problem(HttpStatus.CONFLICT,"This request was already used with different details.");return a;
   }
   var period=periods.lockById(request.periodId()).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The subscription was not found."));
   if(!period.getCustomer().getId().equals(user.getId()))throw problem(HttpStatus.NOT_FOUND,"The subscription was not found.");
   if(period.isCancelled()||!period.getEndDate().isAfter(today())||period.getGrossCents()<=0)throw problem(HttpStatus.CONFLICT,"Choose a current paid plan before setting up automatic renewal.");
   // Provider renewal intervals must match the initial billing period.
   var standardEnd=period.getCycle().equals("ANNUAL")?period.getStartDate().plusYears(1):period.getStartDate().plusMonths(1);
   if(!standardEnd.equals(period.getEndDate()))throw problem(HttpStatus.CONFLICT,"Automatic billing requires a standard monthly or annual period.");
   if(period.getPaidCents()>0&&period.getPaidCents()<period.getGrossCents())throw problem(HttpStatus.CONFLICT,"Contact support to resolve the existing partial payment first.");
   if(agreements.findByCustomerIdOrderByRecurringConsentAtDesc(user.getId()).stream().anyMatch(a->!"CANCELLED".equals(a.getState())))throw problem(HttpStatus.CONFLICT,"An automatic payment agreement already exists. Review it in your payment settings.");
   var a=new BillingAgreement();a.setId(request.requestKey());a.setCustomer(period.getCustomer());a.setFirstPeriod(period);a.setLatestPeriod(period);a.setProvider(request.provider());a.setRecurringConsentAt(Instant.now());a.setSaveForFuture(request.saveForFuture());a.setAnchorDate(period.getStartDate());a.setCyclesPaid(period.getPaidCents()>=period.getGrossCents()?1:0);a.setNextChargeOn(period.getPaidCents()>=period.getGrossCents()?period.getEndDate():period.getStartDate());a.setCreationAttemptedAt(Instant.now());
   return agreements.saveAndFlush(a);
  });
  if(agreement.getApprovalUrl()!=null)return new CheckoutResult(agreement.getId(),agreement.getApprovalUrl(),agreement.getState());
  if(!"CREATING".equals(agreement.getState()))throw problem(HttpStatus.CONFLICT,"The payment setup is awaiting verification. Do not submit a second payment.");
  // Only the request which committed the claim may contact the provider. A restart or ambiguous response must not create a second checkout.
  boolean claimed=tx(()->{var a=agreements.lockById(agreement.getId()).orElseThrow();if(!"CREATING".equals(a.getState()))return false;a.setState("SETUP_PENDING");return true;});
  if(!claimed)throw problem(HttpStatus.CONFLICT,"The payment setup is awaiting verification. Do not submit a second payment.");
  try{
   var approval=provider.create(agreement);
   return tx(()->{var a=agreements.lockById(agreement.getId()).orElseThrow();a.setExternalId(approval.externalId());a.setOrderCode(approval.orderCode());a.setApprovalUrl(approval.url());if(!"CANCELLED".equals(a.getState()))a.setState("AWAITING_APPROVAL");return new CheckoutResult(a.getId(),a.getApprovalUrl(),a.getState());});
  }catch(Exception error){tx(()->{var a=agreements.lockById(agreement.getId()).orElseThrow();a.setState("REQUIRES_REVIEW");return null;});throw problem(HttpStatus.BAD_GATEWAY,"Payment setup needs verification. Please contact support before trying again.");}
 }
 public Method cancel(UUID id,Authentication auth){var user=manager(auth);var a=tx(()->{var x=agreements.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The payment agreement was not found."));if(!x.getCustomer().getId().equals(user.getId()))throw problem(HttpStatus.NOT_FOUND,"The payment agreement was not found.");if("CANCELLED".equals(x.getState()))return x;x.setCancelledAt(Instant.now());x.setState("PAYPAL".equals(x.getProvider())&&x.getExternalId()!=null?"CANCELLING":"CANCELLED");return x;});
  if("CANCELLING".equals(a.getState()))cancelRemote(a);
  return tx(()->method(agreements.findById(id).orElseThrow()));
 }
 private void cancelRemote(BillingAgreement a){
  try{var remote=provider.paypalSubscription(a.getExternalId());if(!"CANCELLED".equals(remote.path("status").asText())&&!"EXPIRED".equals(remote.path("status").asText()))provider.cancelPaypal(a.getExternalId());tx(()->{var locked=agreements.lockById(a.getId()).orElseThrow();locked.setState("CANCELLED");return null;});}catch(Exception ignored){/* Remain CANCELLING; scheduler retries and UI does not claim remote cancellation succeeded. */}
 }
 public Method removeSaved(UUID id,Authentication auth){var user=manager(auth);return tx(()->{var a=agreements.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The payment agreement was not found."));if(!a.getCustomer().getId().equals(user.getId()))throw problem(HttpStatus.NOT_FOUND,"The payment agreement was not found.");if(!"CANCELLED".equals(a.getState()))throw problem(HttpStatus.CONFLICT,"Cancel automatic renewal before removing its payment method.");a.setSaveForFuture(false);a.setCardLast4(null);a.setCardBrand(null);a.setExpiryMonth(null);a.setExpiryYear(null);a.setPaypalEmail(null);return method(a);});}
 public void vivaNotification(String transactionId){
  var payment=provider.vivaTransaction(transactionId);
  if(!payment.successful())return;
  if(payment.correlation().startsWith("renew:")){
   UUID attemptId=parseUuid(payment.correlation().substring(6));
   tx(()->{var attempt=attempts.lockById(attemptId).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The billing attempt was not found."));var a=agreements.lockById(attempt.getAgreement().getId()).orElseThrow();settle(a,attempt.getPeriod(),payment,attempt);return null;});
  }else if(payment.correlation().startsWith("sub:")){
   UUID id=parseUuid(payment.correlation().substring(4));
   tx(()->{var a=agreements.lockById(id).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The payment agreement was not found."));
    if(!"VIVA".equals(a.getProvider())||a.getOrderCode()==null||!a.getOrderCode().equals(payment.orderCode()))throw problem(HttpStatus.BAD_REQUEST,"The payment does not match this subscription.");
    if(a.getExternalId()!=null&&!a.getExternalId().equals(payment.transactionId()))throw problem(HttpStatus.CONFLICT,"This subscription payment was already confirmed.");
    var period=periods.lockById(a.getFirstPeriod().getId()).orElseThrow();
    if(period.getPaidCents()>=period.getGrossCents()&&payment.cents()==0){validateCurrency(payment);a.setExternalId(payment.transactionId());updateMethod(a,payment);a.setVerifiedAt(Instant.now());if(a.getCancelledAt()==null)a.setState(payment.recurring()?"ACTIVE":"METHOD_REQUIRED");a.setNextChargeOn(period.getEndDate());}
    else {settle(a,period,payment,null);a.setExternalId(payment.transactionId());}
    return null;
   });
  }else throw problem(HttpStatus.BAD_REQUEST,"The payment does not match this subscription.");
 }
 public void paypalNotification(JsonNode event,Map<String,String> headers){
  if(!provider.verifyPaypal(event,headers))throw problem(HttpStatus.UNAUTHORIZED,"Invalid payment notification signature.");
  String type=event.path("event_type").asText();var resource=event.path("resource");
  if("PAYMENT.SALE.COMPLETED".equals(type)){
   String externalId=resource.path("billing_agreement_id").asText();
   var a=tx(()->agreements.findByProviderAndExternalId("PAYPAL",externalId).orElseThrow(()->problem(HttpStatus.NOT_FOUND,"The payment agreement was not found.")));
   var remote=provider.paypalSubscription(externalId);
   if(!a.getId().toString().equals(remote.path("custom_id").asText()))throw problem(HttpStatus.BAD_REQUEST,"The payment does not match this subscription.");
   var amount=resource.path("amount");String txn=resource.path("id").asText();
   var paid=new BillingProvider.VerifiedPayment("PAYPAL",txn,externalId,null,null,new BigDecimal(amount.path("total").asText()).movePointRight(2).longValueExact(),amount.path("currency").asText(),Instant.parse(resource.path("create_time").asText()),true,true,null,null,null,null,remote.path("subscriber").path("email_address").asText());
   tx(()->{var locked=agreements.lockById(a.getId()).orElseThrow();
    if(receipts.existsByReference("PAYPAL:"+txn))return null;
    var period=periods.lockById(locked.getLatestPeriod().getId()).orElseThrow();
    if(period.getPaidCents()>=period.getGrossCents()){
     var eventDate=paid.occurredAt().atZone(ZoneId.of("Europe/Athens")).toLocalDate();
     if(eventDate.isBefore(period.getEndDate()))throw problem(HttpStatus.CONFLICT,"This billing period has already been paid.");
     period=renew(locked);
    }
    settle(locked,period,paid,null);return null;
   });
  }else if(Set.of("BILLING.SUBSCRIPTION.CANCELLED","BILLING.SUBSCRIPTION.EXPIRED","BILLING.SUBSCRIPTION.SUSPENDED","BILLING.SUBSCRIPTION.PAYMENT.FAILED").contains(type)){
   tx(()->{agreements.findByProviderAndExternalId("PAYPAL",resource.path("id").asText()).ifPresent(found->{var a=agreements.lockById(found.getId()).orElseThrow();if(type.endsWith("CANCELLED")||type.endsWith("EXPIRED")){a.setState("CANCELLED");if(a.getCancelledAt()==null)a.setCancelledAt(Instant.now());}else if(a.getCancelledAt()==null)a.setState("PAST_DUE");});return null;});
  }
 }
 private void settle(BillingAgreement a,PlatformSubscription candidate,BillingProvider.VerifiedPayment payment,BillingAttempt attempt){
  validateCurrency(payment);
  if(!a.getProvider().equals(payment.provider())||payment.cents()<=0||payment.cents()!=candidate.getGrossCents()||!payment.successful())throw problem(HttpStatus.BAD_REQUEST,"The payment amount or provider does not match this subscription.");
  String reference=payment.provider()+":"+payment.transactionId();if(receipts.existsByReference(reference))return;
  var period=periods.lockById(candidate.getId()).orElseThrow();
  if(period.getPaidCents()!=0)throw problem(HttpStatus.CONFLICT,"This billing period has already been paid.");
  var r=new SubscriptionReceipt();r.setSubscription(period);r.setAmountCents(payment.cents());r.setPaidOn(payment.occurredAt().atZone(ZoneId.of("Europe/Athens")).toLocalDate());r.setMethod(payment.provider());r.setReference(reference);r.setRequestKey(UUID.nameUUIDFromBytes(reference.getBytes(StandardCharsets.UTF_8)).toString());r.setRecordedAt(Instant.now());r.setRecordedBy(a.getCustomer().getId());receipts.saveAndFlush(r);
  period.setPaidCents(payment.cents());a.setLatestPeriod(period);a.setCyclesPaid(a.getCyclesPaid()+1);a.setNextChargeOn(period.getEndDate());a.setVerifiedAt(Instant.now());
  if(a.getCancelledAt()==null)a.setState(payment.recurring()?"ACTIVE":"METHOD_REQUIRED");
  updateMethod(a,payment);
  if(attempt!=null){attempt.setState("SUCCEEDED");attempt.setTransactionId(payment.transactionId());attempt.setSettledAt(Instant.now());}
 }
 private PlatformSubscription renew(BillingAgreement a){
  var previous=periods.lockById(a.getLatestPeriod().getId()).orElseThrow();
  int interval=previous.getCycle().equals("ANNUAL")?12:1;
  var start=previous.getEndDate();var end=a.getAnchorDate().plusMonths((long)interval*(a.getCyclesPaid()+1));
  if(!end.isAfter(start))throw problem(HttpStatus.CONFLICT,"The renewal period needs review.");
  if(periods.existsByCustomerIdAndCancelledFalseAndStartDateLessThanAndEndDateGreaterThan(a.getCustomer().getId(),end,start))throw problem(HttpStatus.CONFLICT,"Another subscription already covers the renewal period.");
  var s=new PlatformSubscription();s.setCustomer(previous.getCustomer());s.setPlanId(previous.getPlanId());s.setCycle(previous.getCycle());s.setCustomized(previous.isCustomized());s.setBuildings(previous.getBuildings());s.setApartments(previous.getApartments());s.setStartDate(start);s.setEndDate(end);s.setGrossCents(previous.getGrossCents());s.setNetCents(previous.getNetCents());s.setVatCents(previous.getVatCents());s.setCurrency(previous.getCurrency());s.setNotes("");s.setCreatedAt(Instant.now());s.setCreatedBy(a.getCustomer().getId());s.setRequestKey("billing:"+a.getId()+":"+a.getCyclesPaid());
  var saved=periods.saveAndFlush(s);a.setLatestPeriod(saved);return saved;
 }
 public void runDue(){
  var due=provider.available("VIVA")?tx(()->agreements.findTop100ByProviderAndStateAndNextChargeOnLessThanEqualOrderByNextChargeOnAsc("VIVA","ACTIVE",today()).stream().map(BillingAgreement::getId).toList()):List.<UUID>of();
  for(var id:due)processViva(id);
  var pending=tx(()->agreements.findTop100ByStateOrderByRecurringConsentAtAsc("CANCELLING"));for(var a:pending)cancelRemote(a);
 }
 public void processViva(UUID id){
  BillingAttempt claimed;
  try{claimed=tx(()->{
   var a=agreements.lockById(id).orElseThrow();if(!"ACTIVE".equals(a.getState())||a.getCancelledAt()!=null||a.getNextChargeOn()==null||a.getNextChargeOn().isAfter(today()))return null;
   var latest=periods.lockById(a.getLatestPeriod().getId()).orElseThrow();if(latest.isCancelled()){a.setCancelledAt(Instant.now());a.setState("CANCELLED");return null;}var period=latest.getPaidCents()>=latest.getGrossCents()?renew(a):latest;
   if(attempts.findByAgreementIdAndPeriodId(a.getId(),period.getId()).isPresent())return null;
   var attempt=new BillingAttempt();attempt.setId(UUID.randomUUID());attempt.setAgreement(a);attempt.setPeriod(period);attempt.setCreatedAt(Instant.now());attempts.saveAndFlush(attempt);a.setState("PAYMENT_PENDING");return attempt;
  });}catch(Exception conflict){tx(()->{agreements.lockById(id).ifPresent(a->{if(a.getCancelledAt()==null)a.setState("REQUIRES_REVIEW");});return null;});return;}
  if(claimed==null)return;
  try{
   // SENDING is durable before making the financial call. Ambiguous outcomes are never retried automatically.
   String transaction=provider.chargeViva(claimed);
   tx(()->{var a=attempts.lockById(claimed.getId()).orElseThrow();if(!"SUCCEEDED".equals(a.getState()))a.setTransactionId(transaction);return null;});
   vivaNotification(transaction);
  }catch(Exception unknown){tx(()->{var attempt=attempts.lockById(claimed.getId()).orElseThrow();var a=agreements.lockById(id).orElseThrow();if(!"SUCCEEDED".equals(attempt.getState())){attempt.setState("REQUIRES_REVIEW");if(a.getCancelledAt()==null)a.setState("REQUIRES_REVIEW");}return null;});}
 }
 private void updateMethod(BillingAgreement a,BillingProvider.VerifiedPayment p){a.setCardLast4(p.last4());a.setCardBrand(p.brand());a.setExpiryMonth(p.expiryMonth());a.setExpiryYear(p.expiryYear());a.setPaypalEmail(p.email());}
 private void validateCurrency(BillingProvider.VerifiedPayment p){if(!Set.of("EUR","978").contains(p.currency()))throw problem(HttpStatus.BAD_REQUEST,"The payment currency does not match this subscription.");}
 private Method method(BillingAgreement a){var period=a.getLatestPeriod();return new Method(a.getId(),a.getProvider(),a.getState(),a.isSaveForFuture(),a.getCardLast4(),a.getCardBrand(),a.getExpiryMonth(),a.getExpiryYear(),a.getPaypalEmail(),a.getNextChargeOn(),a.getCancelledAt(),a.getRecurringConsentAt(),period.getPlanId(),period.getCycle(),period.getGrossCents(),period.getId());}
 private User manager(Authentication auth){if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User u)||u.getId()==null||u.isDeleted())throw problem(HttpStatus.UNAUTHORIZED,"Please sign in again.");if(u.getRole()==null||!Set.of("BuildingManager","PropertyManager").contains(u.getRole().getName()))throw problem(HttpStatus.FORBIDDEN,"Subscriptions are managed by the building or property manager.");return u;}
 private UUID parseUuid(String id){try{return UUID.fromString(id);}catch(Exception invalid){throw problem(HttpStatus.BAD_REQUEST,"Invalid payment notification.");}}
 private ResponseStatusException problem(HttpStatus code,String message){return new ResponseStatusException(code,message);}
}
