package com.buildingmanager.subscription.billing;
import com.buildingmanager.user.User;
import com.buildingmanager.role.Role;
import com.buildingmanager.subscription.*;
import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.buildingmanager.subscription.billing.BillingDtos.*;

@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","spring.datasource.url=jdbc:h2:mem:recurring;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=MONTH","spring.datasource.driver-class-name=org.h2.Driver","spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.test.context.TestExecutionListeners(listeners={org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class,org.springframework.test.context.transaction.TransactionalTestExecutionListener.class},mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@ContextConfiguration(classes=RecurringBillingJpaTest.Config.class)
class RecurringBillingJpaTest {
 @Configuration @EnableAutoConfiguration @EntityScan("com.buildingmanager") @EnableJpaRepositories("com.buildingmanager.subscription") static class Config {}
 @Autowired EntityManager em;@Autowired PlatformTransactionManager tm;
 @Autowired BillingAgreementRepository agreements;@Autowired BillingAttemptRepository attempts;@Autowired PlatformSubscriptionRepository periods;@Autowired SubscriptionReceiptRepository receipts;
 RecurringBillingService service;FakeProvider provider;User user;PlatformSubscription period;UsernamePasswordAuthenticationToken auth;
 final LocalDate today=LocalDate.now(ZoneId.of("Europe/Athens"));final ObjectMapper mapper=new ObjectMapper();
 @BeforeEach void setup(){var role=new Role();role.setName("BuildingManager");role.setCreatedDate(today.atStartOfDay());em.persist(role);user=new User();user.setFirstName("Test");user.setEmail("test@example.test");user.setCreatedDate(today.atStartOfDay());user.setRole(role);em.persist(user);auth=new UsernamePasswordAuthenticationToken(user,null,user.getAuthorities());period=period(user);provider=new FakeProvider();service=new RecurringBillingService(agreements,attempts,periods,receipts,provider,em,tm);}
 PlatformSubscription period(User owner){var s=new PlatformSubscription();s.setCustomer(owner);s.setPlanId("INDIVIDUAL_PLUS");s.setCycle("MONTHLY");s.setBuildings(1);s.setApartments(5);s.setStartDate(today);s.setEndDate(today.plusMonths(1));s.setGrossCents(1000);s.setCreatedAt(Instant.now());s.setCreatedBy(owner.getId());s.setRequestKey(UUID.randomUUID().toString());em.persist(s);return s;}
 Checkout request(String gateway){return new Checkout(period.getId(),gateway,true,true,UUID.randomUUID());}
 BillingAgreement start(String gateway){var r=service.checkout(request(gateway),auth);return agreements.findById(r.id()).orElseThrow();}
 String paid(BillingAgreement a,long cents,String currency){String id=UUID.randomUUID().toString();provider.transactions.put(id,new BillingProvider.VerifiedPayment("VIVA",id,null,a.getOrderCode(),"sub:"+a.getId(),cents,currency,Instant.now(),true,true,"1234","visa",12,2030,null));return id;}
 BillingAgreement active(){var a=start("VIVA");service.vivaNotification(paid(a,1000,"978"));return a;}
 void due(BillingAgreement a){period.setStartDate(today.minusMonths(1));period.setEndDate(today);a.setAnchorDate(period.getStartDate());a.setNextChargeOn(today);em.flush();}
 JsonNode paypalEvent(BillingAgreement a,String id,long cents,Instant date)throws Exception{return mapper.readTree("{\"id\":\"event-"+id+"\",\"event_type\":\"PAYMENT.SALE.COMPLETED\",\"resource\":{\"id\":\""+id+"\",\"billing_agreement_id\":\""+a.getExternalId()+"\",\"create_time\":\""+date+"\",\"amount\":{\"total\":\""+java.math.BigDecimal.valueOf(cents,2)+"\",\"currency\":\"EUR\"}}}");}
 @Test void unavailableProviderAndMissingConsentCannotCreateAgreements(){provider.available=false;assertThrows(ResponseStatusException.class,()->service.checkout(request("VIVA"),auth));assertEquals(0,agreements.count());provider.available=true;assertThrows(ResponseStatusException.class,()->service.checkout(new Checkout(period.getId(),"VIVA",false,true,UUID.randomUUID()),auth));assertEquals(0,provider.creates);}
 @Test void checkoutIsOwnedAndIdempotentAndDoesNotActivateOnRedirect(){var r=request("VIVA");var first=service.checkout(r,auth);assertEquals(first.id(),service.checkout(r,auth).id());assertEquals(1,provider.creates);assertEquals(0,period.getPaidCents());assertEquals(0,receipts.count());assertEquals("AWAITING_APPROVAL",service.wallet(auth).methods().getFirst().state());assertThrows(ResponseStatusException.class,()->service.checkout(request("PAYPAL"),auth));}
 @Test void cannotUseAnotherCustomersPeriodOrPaymentSettings(){var other=new User();other.setCreatedDate(today.atStartOfDay());em.persist(other);var foreign=period(other);assertEquals(404,assertThrows(ResponseStatusException.class,()->service.checkout(new Checkout(foreign.getId(),"VIVA",true,true,UUID.randomUUID()),auth)).getStatusCode().value());var a=start("VIVA");a.setCustomer(other);assertTrue(service.wallet(auth).methods().isEmpty());assertThrows(ResponseStatusException.class,()->service.cancel(a.getId(),auth));assertThrows(ResponseStatusException.class,()->service.removeSaved(a.getId(),auth));}
 @Test void invalidAmountCurrencyOrOrderCannotActivateSubscription(){var a=start("VIVA");assertThrows(ResponseStatusException.class,()->service.vivaNotification(paid(a,999,"978")));assertThrows(ResponseStatusException.class,()->service.vivaNotification(paid(a,1000,"USD")));a.setOrderCode("different-order");var id=paid(a,1000,"978");a.setOrderCode("real-order");assertThrows(ResponseStatusException.class,()->service.vivaNotification(id));assertEquals(0,period.getPaidCents());assertEquals(0,receipts.count());}
 @Test void verifiedVivaPaymentActivatesExactlyOnceAndKeepsOnlyMaskedMetadata(){var a=start("VIVA");var id=paid(a,1000,"978");service.vivaNotification(id);service.vivaNotification(id);assertEquals(1,receipts.count());assertEquals(1000,period.getPaidCents());assertEquals("ACTIVE",a.getState());assertEquals(period.getEndDate(),a.getNextChargeOn());assertEquals("1234",service.wallet(auth).methods().getFirst().last4());assertEquals("VIVA",receipts.findAll().getFirst().getMethod());assertEquals(1,a.getCyclesPaid());}
 @Test void zeroVerificationDoesNotInventAReceiptForAlreadyPaidPeriod(){period.setPaidCents(1000);var a=start("VIVA");service.vivaNotification(paid(a,0,"978"));assertEquals(0,receipts.count());assertEquals("ACTIVE",a.getState());assertEquals(1,a.getCyclesPaid());}
 @Test void schedulerCreatesOneRenewalAndOneChargeAfterConfirmedPayment(){var a=active();due(a);service.processViva(a.getId());service.processViva(a.getId());assertEquals(1,provider.charges);assertEquals(2,periods.count());assertEquals(2,receipts.count());assertEquals(1000,a.getLatestPeriod().getPaidCents());assertEquals(today,a.getLatestPeriod().getStartDate());assertEquals(a.getAnchorDate().plusMonths(2),a.getLatestPeriod().getEndDate());assertEquals("ACTIVE",a.getState());assertEquals("SUCCEEDED",attempts.findAll().getFirst().getState());}
 @Test void ambiguousChargeIsNeverRetriedAutomatically(){var a=active();due(a);provider.chargeUnknown=true;service.processViva(a.getId());service.processViva(a.getId());service.runDue();assertEquals(1,provider.charges);assertEquals("REQUIRES_REVIEW",a.getState());assertEquals(1,receipts.count());assertEquals(0,a.getLatestPeriod().getPaidCents());}
 @Test void cancellationPreservesPaidAccessAndStopsNextCharge(){var a=active();var end=period.getEndDate();service.cancel(a.getId(),auth);service.processViva(a.getId());assertEquals("CANCELLED",a.getState());assertEquals(end,period.getEndDate());assertEquals(1000,period.getPaidCents());assertFalse(period.isCancelled());assertEquals(1,receipts.count());assertEquals(0,provider.charges);}
 @Test void savedMethodCannotBeRemovedUntilRenewalIsCancelled(){var a=active();assertThrows(ResponseStatusException.class,()->service.removeSaved(a.getId(),auth));service.cancel(a.getId(),auth);service.removeSaved(a.getId(),auth);assertNull(a.getCardLast4());assertFalse(a.isSaveForFuture());assertEquals(1,receipts.count());}
 @Test void paidAfterCancellationIsRecordedWithoutReenablingRenewal(){var a=start("VIVA");service.cancel(a.getId(),auth);service.vivaNotification(paid(a,1000,"978"));assertEquals(1000,period.getPaidCents());assertEquals("CANCELLED",a.getState());assertNotNull(a.getCancelledAt());}
 @Test void paypalRequiresVerifiedSignatureAndRecordsEachSaleOnce()throws Exception{var a=start("PAYPAL");var event=paypalEvent(a,"SALE-1",1000,Instant.now());provider.signature=false;assertThrows(ResponseStatusException.class,()->service.paypalNotification(event,Map.of()));assertEquals(0,receipts.count());provider.signature=true;service.paypalNotification(event,Map.of());service.paypalNotification(event,Map.of());assertEquals(1,receipts.count());assertEquals(1000,period.getPaidCents());assertEquals("ACTIVE",a.getState());assertEquals("payer@example.test",a.getPaypalEmail());}
 @Test void paypalDoesNotActivateOnApprovalAlone()throws Exception{var a=start("PAYPAL");service.paypalNotification(mapper.readTree("{\"event_type\":\"BILLING.SUBSCRIPTION.ACTIVATED\",\"resource\":{\"id\":\""+a.getExternalId()+"\"}}"),Map.of());assertEquals(0,period.getPaidCents());assertEquals(0,receipts.count());}
 @Test void paypalRenewalExtendsFromPaidPeriodAndDoesNotDoubleChargeLocally()throws Exception{var a=start("PAYPAL");service.paypalNotification(paypalEvent(a,"SALE-1",1000,Instant.now()),Map.of());due(a);service.paypalNotification(paypalEvent(a,"SALE-2",1000,Instant.now()),Map.of());assertEquals(2,receipts.count());assertEquals(2,periods.count());assertEquals(0,provider.charges);assertEquals(today,a.getLatestPeriod().getStartDate());}
 @Test void failedPaypalCancellationRemainsPendingUntilProviderConfirms(){var a=start("PAYPAL");provider.cancelUnknown=true;assertEquals("CANCELLING",service.cancel(a.getId(),auth).state());provider.cancelUnknown=false;service.runDue();assertEquals("CANCELLED",a.getState());assertFalse(period.isCancelled());}
 @Test void nonManagersCannotReadOrChangePaymentSettings(){user.setRole(null);assertThrows(ResponseStatusException.class,()->service.wallet(auth));assertThrows(ResponseStatusException.class,()->service.checkout(request("VIVA"),auth));assertThrows(ResponseStatusException.class,()->service.cancel(UUID.randomUUID(),auth));assertThrows(ResponseStatusException.class,()->service.wallet(null));}
 @Test void unknownSetupOutcomeIsNotRetried(){provider.createUnknown=true;var r=request("VIVA");assertThrows(ResponseStatusException.class,()->service.checkout(r,auth));assertThrows(ResponseStatusException.class,()->service.checkout(r,auth));assertEquals(1,provider.creates);assertEquals("REQUIRES_REVIEW",agreements.findAll().getFirst().getState());}
 @Test void monthEndRenewalKeepsOriginalAnchor(){var a=active();a.setAnchorDate(LocalDate.of(2026,1,31));a.setCyclesPaid(1);period.setStartDate(a.getAnchorDate());period.setEndDate(LocalDate.of(2026,2,28));a.setNextChargeOn(LocalDate.of(2026,2,28));service.processViva(a.getId());assertEquals(LocalDate.of(2026,3,31),a.getLatestPeriod().getEndDate());}
 @Test void renewalPreservesCustomizedCapacity(){period.setCustomized(true);period.setApartments(25);var a=active();due(a);service.processViva(a.getId());assertTrue(a.getLatestPeriod().isCustomized());assertEquals(25,a.getLatestPeriod().getApartments());}
 static class FakeProvider implements BillingProvider {
  boolean available=true,signature=true,chargeUnknown=false,cancelUnknown=false,createUnknown=false;int creates,charges;
  Map<String,VerifiedPayment> transactions=new HashMap<>();Map<String,UUID> remote=new HashMap<>();Set<String> cancelled=new HashSet<>();ObjectMapper json=new ObjectMapper();
  public boolean available(String p){return available;}
  public Approval create(BillingAgreement a){creates++;if(createUnknown)throw new IllegalStateException("timeout");if(a.getProvider().equals("VIVA"))return new Approval(null,"12345","https://demo.vivapayments.com/web/checkout?ref=12345");String id="I-"+a.getId().toString().replace("-","");remote.put(id,a.getId());return new Approval(id,null,"https://www.sandbox.paypal.com/approve?id="+id);}
  public VerifiedPayment vivaTransaction(String id){return transactions.get(id);}
  public String chargeViva(BillingAttempt attempt){charges++;if(chargeUnknown)throw new IllegalStateException("network outcome unknown");String id=UUID.randomUUID().toString();transactions.put(id,new VerifiedPayment("VIVA",id,null,"12345","renew:"+attempt.getId(),attempt.getPeriod().getGrossCents(),"978",Instant.now(),true,true,"1234","visa",12,2030,null));return id;}
  public boolean verifyPaypal(JsonNode e,Map<String,String> h){return signature;}
  public JsonNode paypalSubscription(String id){var n=json.createObjectNode();n.put("custom_id",remote.get(id).toString());n.put("status",cancelled.contains(id)?"CANCELLED":"ACTIVE");n.putObject("subscriber").put("email_address","payer@example.test");return n;}
  public void cancelPaypal(String id){if(cancelUnknown)throw new IllegalStateException("unavailable");cancelled.add(id);}
 }
}
