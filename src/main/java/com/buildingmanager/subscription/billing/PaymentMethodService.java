package com.buildingmanager.subscription.billing;
import com.buildingmanager.user.User;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import static com.buildingmanager.subscription.billing.PaymentMethodDtos.*;
@Service @RequiredArgsConstructor
public class PaymentMethodService {
 private final SavedPaymentMethodRepository methods;
 private final HttpBillingProvider provider;
 private final BillingProperties config;
 private final EntityManager em;
 private final PlatformTransactionManager transactionManager;
 private <T>T tx(Supplier<T> action){return new TransactionTemplate(transactionManager).execute(status->action.get());}
 public Wallet wallet(Authentication auth){var user=user(auth);return tx(()->new Wallet(config.vivaReady(),config.paypalVaultReady(),false,methods.findByCustomerIdAndRemovedAtIsNullOrderByConsentAtDesc(user.getId()).stream().map(this::dto).toList()));}
 public SetupResult setup(Setup request,Authentication auth){
  var user=user(auth);
  if(!request.saveConsent())throw error(HttpStatus.BAD_REQUEST,"Please agree to save this payment method before continuing.");
  if("VIVA".equals(request.provider())?!config.vivaReady():!config.paypalVaultReady())throw error(HttpStatus.SERVICE_UNAVAILABLE,"The payment provider is not configured yet.");
  var method=tx(()->{
   em.find(User.class,user.getId(),LockModeType.PESSIMISTIC_WRITE);
   var prior=methods.findById(request.requestKey());if(prior.isPresent()){var m=prior.get();if(!m.getCustomer().getId().equals(user.getId())||!m.getProvider().equals(request.provider())||!Objects.equals(m.getLabel(),request.label())||!Objects.equals(m.getHolderName(),request.holderName()))throw error(HttpStatus.CONFLICT,"This request was already used with different details.");return m;}
   var m=new SavedPaymentMethod();m.setId(request.requestKey());m.setCustomer(user);m.setProvider(request.provider());m.setLabel(request.label());m.setHolderName(request.holderName());m.setConsentAt(Instant.now());return methods.saveAndFlush(m);
  });
  if(method.getApprovalUrl()!=null)return new SetupResult(method.getId(),method.getApprovalUrl(),method.getState());
  boolean claimed=tx(()->{var m=methods.lockById(method.getId()).orElseThrow();if(!"PREPARING".equals(m.getState()))return false;m.setState("PENDING_VERIFICATION");return true;});
  if(!claimed)throw error(HttpStatus.CONFLICT,"Payment method setup is awaiting verification. Please do not submit it again.");
  try{var approval=provider.createMethodSetup(method);return tx(()->{var m=methods.lockById(method.getId()).orElseThrow();m.setSetupId(approval.externalId()!=null?approval.externalId():approval.orderCode());m.setApprovalUrl(approval.url());m.setState("AWAITING_APPROVAL");return new SetupResult(m.getId(),m.getApprovalUrl(),m.getState());});}
  catch(Exception failure){tx(()->{methods.lockById(method.getId()).orElseThrow().setState("REQUIRES_REVIEW");return null;});throw error(HttpStatus.BAD_GATEWAY,"Payment method verification could not be started. Please contact support before trying again.");}
 }
 public Method confirmPaypal(UUID id,Authentication auth){var user=user(auth);var method=tx(()->owned(id,user));if(!"PAYPAL".equals(method.getProvider()))throw error(HttpStatus.BAD_REQUEST,"This payment method is not a PayPal account.");if("READY".equals(method.getState()))return tx(()->dto(owned(id,user)));if(method.getSetupId()==null)throw error(HttpStatus.CONFLICT,"PayPal approval has not been confirmed yet.");
  var token=provider.confirmPaypalMethod(method);
  return tx(()->{var m=owned(id,user);m.setTokenId(token.path("id").asText());m.setPaypalEmail(token.path("payment_source").path("paypal").path("email_address").asText());m.setState("READY");m.setVerifiedAt(Instant.now());return dto(m);});
 }
 public boolean vivaNotification(String transactionId){var verified=provider.vivaTransaction(transactionId);if(!verified.correlation().startsWith("method:"))return false;
  UUID id;try{id=UUID.fromString(verified.correlation().substring(7));}catch(Exception bad){throw error(HttpStatus.BAD_REQUEST,"Invalid payment notification.");}
  tx(()->{var m=methods.lockById(id).orElseThrow(()->error(HttpStatus.NOT_FOUND,"The saved payment method was not found."));if(m.getRemovedAt()!=null)return null;
   if(!"VIVA".equals(m.getProvider())||!Objects.equals(m.getSetupId(),verified.orderCode())||!verified.successful()||verified.cents()!=0||!Set.of("EUR","978").contains(verified.currency()))throw error(HttpStatus.BAD_REQUEST,"The verification does not match this payment method.");
   if("READY".equals(m.getState()))return null;
   m.setTokenId(transactionId);m.setLast4(verified.last4());m.setBrand(verified.brand());m.setExpiryMonth(verified.expiryMonth());m.setExpiryYear(verified.expiryYear());m.setState("READY");m.setVerifiedAt(Instant.now());return null;});return true;
 }
 public void remove(UUID id,Authentication auth){var user=user(auth);var m=tx(()->owned(id,user));if("PAYPAL".equals(m.getProvider())&&m.getTokenId()!=null)provider.removePaypalMethod(m.getTokenId());tx(()->{var locked=owned(id,user);locked.setRemovedAt(Instant.now());locked.setState("REMOVED");locked.setLast4(null);locked.setPaypalEmail(null);locked.setHolderName(null);locked.setTokenId(null);return null;});}
 private SavedPaymentMethod owned(UUID id,User user){var m=methods.lockById(id).orElseThrow(()->error(HttpStatus.NOT_FOUND,"The saved payment method was not found."));if(!m.getCustomer().getId().equals(user.getId())||m.getRemovedAt()!=null)throw error(HttpStatus.NOT_FOUND,"The saved payment method was not found.");return m;}
 private Method dto(SavedPaymentMethod m){return new Method(m.getId(),"VIVA".equals(m.getProvider())?"CARD":"PAYPAL",m.getState(),m.getLabel(),m.getHolderName(),m.getLast4(),m.getBrand(),m.getExpiryMonth(),m.getExpiryYear(),m.getPaypalEmail(),m.getVerifiedAt());}
 private User user(Authentication auth){if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof User u)||u.getId()==null||u.isDeleted())throw error(HttpStatus.UNAUTHORIZED,"Please sign in again.");return u;}
 private ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
