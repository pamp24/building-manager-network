package com.buildingmanager.subscription;
import com.buildingmanager.user.User;
import com.buildingmanager.role.Role;
import com.buildingmanager.pricing.*;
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
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.buildingmanager.subscription.SubscriptionDtos.*;
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false","spring.datasource.url=jdbc:h2:mem:subscriptions;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=MONTH","spring.datasource.driver-class-name=org.h2.Driver","spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.test.context.TestExecutionListeners(listeners={org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class,org.springframework.test.context.transaction.TransactionalTestExecutionListener.class},mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@ContextConfiguration(classes=AdminFinanceJpaTest.Config.class)
class AdminFinanceJpaTest {
 @Configuration @EnableAutoConfiguration @EntityScan("com.buildingmanager") @EnableJpaRepositories(basePackages="com.buildingmanager.subscription") static class Config {}
 @Autowired EntityManager em;
 @Autowired PlatformSubscriptionRepository subscriptions;
 @Autowired SubscriptionReceiptRepository receipts;
 AdminFinanceService service;User admin,customer;UsernamePasswordAuthenticationToken auth;
 final LocalDate today=LocalDate.now(ZoneId.of("Europe/Athens"));
 @BeforeEach void setup(){
  var role=new Role();role.setName("Admin");role.setCreatedDate(today.atStartOfDay());em.persist(role);
  admin=user("Admin","admin@example.test");admin.setRole(role);customer=user("Customer","customer@example.test");
  auth=new UsernamePasswordAuthenticationToken(admin,null,admin.getAuthorities());
  service=new AdminFinanceService(subscriptions,receipts,new PricingCatalogService(new PricingProperties(1500,2400,990,100,2990,7990)),em);
 }
 User user(String name,String email){var u=new User();u.setFirstName(name);u.setLastName("Test");u.setEmail(email);u.setCreatedDate(today.atStartOfDay());em.persist(u);return u;}
 Create request(String plan,String cycle,int apartments,LocalDate date){return new Create(customer.getId(),plan,cycle,1,apartments,date,null,"",UUID.randomUUID());}
 SubscriptionRow create(){return service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today),auth);}
 Receipt payment(long cents,String reference){return new Receipt(cents,today,"BANK",reference,UUID.randomUUID());}
 Overview overview(){return service.overview(today.getYear(),auth);}
 @Test void emptyReportHasTwelveMonthsAndNoInventedRevenue(){var o=overview();assertEquals(0,o.collectedYearCents());assertEquals(0,o.totalSubscriptions());assertEquals(12,o.months().size());assertEquals(6,o.plans().size());}
 @Test void usesPublicAnnualQuoteAndExtraApartments(){var s=service.create(request("INDIVIDUAL_PLUS","ANNUAL",7,today),auth);assertEquals(12138,s.grossCents());assertEquals(today.plusYears(1),s.endDate());assertEquals("PENDING",s.status());assertEquals(0,overview().monthlyEquivalentCents());}
 @Test void businessPriceIncludesVat(){var s=service.create(request("BUSINESS_STARTER","MONTHLY",50,today),auth);assertEquals(3708,s.grossCents());}
 @Test void partialReceiptsActivateOnlyOnFullPaymentAndRetriesDoNotDuplicate(){
  var s=create();var r=payment(400,"PART-1");var first=service.receive(s.id(),r,auth);assertEquals(first.id(),service.receive(s.id(),r,auth).id());
  assertEquals(1,receipts.count());assertEquals(400,overview().collectedThisMonthCents());assertEquals(1,overview().pendingSubscriptions());assertEquals(0,overview().activeSubscriptions());
  service.receive(s.id(),payment(590,"PART-2"),auth);em.flush();em.clear();assertEquals(990,overview().collectedThisMonthCents());assertEquals(1,overview().activeSubscriptions());assertEquals(990,overview().monthlyEquivalentCents());assertEquals(0,overview().pendingSubscriptions());
 }
 @Test void preventsOverpaymentsAndFutureDatedReceipts(){var s=create();assertThrows(ResponseStatusException.class,()->service.receive(s.id(),payment(991,"OVER"),auth));assertThrows(ResponseStatusException.class,()->service.receive(s.id(),new Receipt(100,today.plusDays(1),"BANK","FUTURE",UUID.randomUUID()),auth));assertEquals(0,receipts.count());}
 @Test void duplicateReferencesAndChangedRetriesAreRejected(){var s=create();var r=payment(100,"REF-ONE");service.receive(s.id(),r,auth);assertThrows(ResponseStatusException.class,()->service.receive(s.id(),payment(100,"REF-ONE"),auth));assertThrows(ResponseStatusException.class,()->service.receive(s.id(),new Receipt(101,today,"BANK","REF-ONE",r.requestKey()),auth));assertEquals(1,receipts.count());}
 @Test void creationIsIdempotentAndPeriodsCannotOverlap(){var r=request("INDIVIDUAL_PLUS","MONTHLY",5,today);var s=service.create(r,auth);assertEquals(s.id(),service.create(r,auth).id());assertThrows(ResponseStatusException.class,()->service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today.plusDays(1)),auth));service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,s.endDate()),auth);assertEquals(2,subscriptions.count());assertEquals(1,overview().scheduledSubscriptions());}
 @Test void cancellationStopsRecurringValueButPreservesMoney(){var s=create();service.receive(s.id(),payment(990,"FULL"),auth);service.cancel(s.id(),auth);assertEquals(0,overview().monthlyEquivalentCents());assertEquals(990,overview().collectedYearCents());assertEquals(1,overview().cancelledSubscriptions());assertThrows(ResponseStatusException.class,()->service.receive(s.id(),payment(1,"CANCELLED"),auth));}
 @Test void freePlanDoesNotInventPaidCustomers(){service.create(request("INDIVIDUAL_FREE","MONTHLY",5,today),auth);assertEquals(1,overview().activeSubscriptions());assertEquals(1,overview().freeSubscriptions());assertEquals(0,overview().paidSubscriptions());assertEquals(0,overview().monthlyEquivalentCents());}
 @Test void customPlansRequireAgreedPriceAndPublishedPlansCannotBeOverridden(){assertThrows(ResponseStatusException.class,()->service.create(request("INDIVIDUAL_EXTENDED","MONTHLY",5,today),auth));var r=request("INDIVIDUAL_PLUS","MONTHLY",5,today);assertThrows(ResponseStatusException.class,()->service.create(new Create(r.customerId(),r.planId(),r.cycle(),1,5,today,1L,"",r.requestKey()),auth));var s=service.create(new Create(customer.getId(),"INDIVIDUAL_EXTENDED","MONTHLY",1,5,today,5000L,"Agreed",UUID.randomUUID()),auth);assertEquals(5000,s.grossCents());}
 @Test void expiryBoundaryAndSearchFiltersAreAccurate(){service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today.minusMonths(1)),auth);var s=create();assertEquals(1,overview().expiredSubscriptions());assertEquals(1,service.list("customer@example","PENDING","INDIVIDUAL_PLUS",0,15,auth).getTotalElements());assertEquals(s.id(),service.list("Customer Test","PENDING",null,0,15,auth).getContent().getFirst().id());assertEquals(0,service.list("missing",null,null,0,15,auth).getTotalElements());}
 @Test void onlyAdminCanReadOrWrite(){var ordinary=new UsernamePasswordAuthenticationToken(customer,null,List.of());assertEquals(403,assertThrows(ResponseStatusException.class,()->service.overview(today.getYear(),ordinary)).getStatusCode().value());assertThrows(ResponseStatusException.class,()->service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today),ordinary));assertThrows(ResponseStatusException.class,()->service.list(null,null,null,0,15,ordinary));assertThrows(ResponseStatusException.class,()->service.receipts(0,15,ordinary));assertThrows(ResponseStatusException.class,()->service.receive(1L,payment(100,"DENIED"),ordinary));assertThrows(ResponseStatusException.class,()->service.cancel(1L,ordinary));assertEquals(401,assertThrows(ResponseStatusException.class,()->service.overview(today.getYear(),null)).getStatusCode().value());assertEquals(0,subscriptions.count());}
 @Test void annualReceiptsAppearOnceAndMonthlyValueIsNormalized(){var s=service.create(request("INDIVIDUAL_PLUS","ANNUAL",7,today),auth);service.receive(s.id(),payment(12138,"ANNUAL"),auth);var o=overview();assertEquals(12138,o.collectedYearCents());assertEquals(1012,o.monthlyEquivalentCents());assertEquals(12138,o.months().get(today.getMonthValue()-1).collectedCents());assertEquals(1,o.months().get(today.getMonthValue()-1).newSubscriptions());}
 @Test void previousYearsReceiptsStayOutOfCurrentYear(){var s=create();service.receive(s.id(),new Receipt(100,LocalDate.of(today.getYear()-1,12,31),"BANK","OLD",UUID.randomUUID()),auth);assertEquals(0,overview().collectedYearCents());assertEquals(100,service.overview(today.getYear()-1,auth).collectedYearCents());assertEquals(0,overview().collectedThisMonthCents());}

 UsernamePasswordAuthenticationToken manager(String roleName){
  var role=new Role();role.setName(roleName);role.setCreatedDate(today.atStartOfDay());em.persist(role);customer.setRole(role);
  return new UsernamePasswordAuthenticationToken(customer,null,customer.getAuthorities());
 }
 MemberSubscriptionDtos.Order order(String plan,String cycle){return new MemberSubscriptionDtos.Order(plan,cycle,1,5,UUID.randomUUID());}
 @Test void memberCanOrderPublishedPlanWithoutRecordingIncome(){
  var member=manager("BuildingManager");var r=order("INDIVIDUAL_PLUS","ANNUAL");var period=service.order(r,member);
  assertEquals(10098,period.grossCents());assertEquals("PENDING",period.status());assertEquals(today,period.startDate());assertEquals(0,receipts.count());
  assertEquals(1,overview().pendingSubscriptions());assertEquals(0,overview().collectedThisMonthCents());assertEquals(period.id(),service.order(r,member).id());assertEquals(1,subscriptions.count());
 }
 @Test void memberFreePlanActivatesAndRenewalStartsAfterCurrentPeriod(){
  var member=manager("BuildingManager");var free=service.order(order("INDIVIDUAL_FREE","MONTHLY"),member);assertEquals("ACTIVE",free.status());
  var renewal=order("INDIVIDUAL_PLUS","ANNUAL");var next=service.order(renewal,member);assertEquals(free.endDate(),next.startDate());assertEquals("SCHEDULED",next.status());
  assertEquals(next.id(),service.order(renewal,member).id());assertEquals(free.id(),service.mySubscription(member).current().id());assertEquals(next.id(),service.mySubscription(member).upcoming().id());
  assertThrows(ResponseStatusException.class,()->service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member));
 }
 @Test void memberCannotBypassAudienceQuoteOrPlanLimits(){
  var member=manager("BuildingManager");assertThrows(ResponseStatusException.class,()->service.order(order("BUSINESS_STARTER","MONTHLY"),member));
  assertThrows(ResponseStatusException.class,()->service.order(order("INDIVIDUAL_EXTENDED","MONTHLY"),member));
  assertThrows(ResponseStatusException.class,()->service.order(new MemberSubscriptionDtos.Order("INDIVIDUAL_FREE","MONTHLY",1,6,UUID.randomUUID()),member));assertEquals(0,subscriptions.count());
 }
 @Test void propertyManagerCanOrderOnlyBusinessPlans(){
  var member=manager("PropertyManager");assertEquals("business",service.mySubscription(member).audience());
  assertThrows(ResponseStatusException.class,()->service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member));assertEquals(3708,service.order(order("BUSINESS_STARTER","MONTHLY"),member).grossCents());
 }
 @Test void memberCanCancelOnlyOwnUnpaidRequestAndCannotAffectReceipts(){
  var member=manager("BuildingManager");var first=service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member);
  assertThrows(ResponseStatusException.class,()->service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member));
  assertEquals("CANCELLED",service.cancelMyRequest(first.id(),member).status());assertEquals("CANCELLED",service.cancelMyRequest(first.id(),member).status());
  var second=service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member);service.receive(second.id(),payment(100,"MEMBER-PART"),auth);
  assertFalse(service.mySubscription(member).current().cancellable());assertThrows(ResponseStatusException.class,()->service.cancelMyRequest(second.id(),member));assertEquals(100,overview().collectedThisMonthCents());
 }
 @Test void memberCannotReadOrCancelAnotherCustomersData(){
  var other=user("Other","other@example.test");var foreign=service.create(new Create(other.getId(),"INDIVIDUAL_PLUS","MONTHLY",1,5,today,null,"Admin private note",UUID.randomUUID()),auth);service.receive(foreign.id(),payment(100,"FOREIGN"),auth);
  var member=manager("BuildingManager");assertNull(service.mySubscription(member).current());assertEquals(0,service.myPeriods(0,15,member).getTotalElements());assertEquals(0,service.myReceipts(0,15,member).getTotalElements());
  assertEquals(404,assertThrows(ResponseStatusException.class,()->service.cancelMyRequest(foreign.id(),member)).getStatusCode().value());assertFalse(subscriptions.findById(foreign.id()).orElseThrow().isCancelled());
  var own=service.order(order("INDIVIDUAL_PLUS","MONTHLY"),member);service.receive(own.id(),payment(100,"OWN"),auth);assertEquals(1,service.myPeriods(0,15,member).getTotalElements());assertEquals(1,service.myReceipts(0,15,member).getTotalElements());assertEquals("OWN",service.myReceipts(0,15,member).getContent().getFirst().reference());
 }
 @Test void ordinaryUsersAndAdminsCannotUseMemberEndpoints(){
  var ordinary=new UsernamePasswordAuthenticationToken(customer,null,List.of());
  for(var principal:List.of(ordinary,auth)){
   assertThrows(ResponseStatusException.class,()->service.mySubscription(principal));assertThrows(ResponseStatusException.class,()->service.myPeriods(0,15,principal));assertThrows(ResponseStatusException.class,()->service.myReceipts(0,15,principal));assertThrows(ResponseStatusException.class,()->service.order(order("INDIVIDUAL_FREE","MONTHLY"),principal));assertThrows(ResponseStatusException.class,()->service.cancelMyRequest(1L,principal));
  }
 }
 @Test void changedMemberRetryCannotReuseOriginalRequestKey(){
  var member=manager("BuildingManager");var r=order("INDIVIDUAL_PLUS","MONTHLY");service.order(r,member);
  assertThrows(ResponseStatusException.class,()->service.order(new MemberSubscriptionDtos.Order(r.planId(),r.cycle(),1,7,r.requestKey()),member));assertEquals(1,subscriptions.count());
 }

 SubscriptionAnalyticsService.Report analytics(){return new SubscriptionAnalyticsService(em,new PricingCatalogService(new PricingProperties(1500,2400,990,100,2990,7990))).report(today.getYear(),auth);}
 @Test void analyticsDoesNotInventConversionWhenNoHistoryExists(){var r=analytics();assertEquals(0,r.freeConversion());assertEquals(0,r.paidShare());assertEquals(12,r.months().size());assertEquals(6,r.plans().size());}
 @Test void analyticsCountsUniqueFreeStartersAndConfirmedUpgrades(){
  service.create(request("INDIVIDUAL_FREE","MONTHLY",5,today.minusMonths(2)),auth);
  var first=service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today.minusMonths(1)),auth);service.receive(first.id(),payment(990,"UPGRADE"),auth);
  var next=create();service.receive(next.id(),payment(990,"RENEWAL"),auth);
  var r=analytics();assertEquals(1,r.startedFreeCustomers());assertEquals(1,r.upgradedCustomers());assertEquals(100,r.freeConversion());assertEquals(1,r.activePaidCustomers());assertEquals(1,r.recordedCustomers());assertEquals(1,r.months().stream().mapToLong(SubscriptionAnalyticsService.Month::freeUpgrades).sum());
 }
 @Test void analyticsExcludesUnpaidAndFutureUpgrades(){
  service.create(request("INDIVIDUAL_FREE","MONTHLY",5,today.minusMonths(1)),auth);create();
  var r=analytics();assertEquals(1,r.startedFreeCustomers());assertEquals(0,r.upgradedCustomers());assertEquals(0,r.freeConversion());assertEquals(0,r.activePaidCustomers());
 }
 @Test void analyticsDoesNotClassifyPaidFirstCustomersAsFreeConversions(){
  var first=service.create(request("INDIVIDUAL_PLUS","MONTHLY",5,today.minusMonths(1)),auth);service.receive(first.id(),payment(990,"DIRECT"),auth);
  service.create(request("INDIVIDUAL_FREE","MONTHLY",5,today),auth);var r=analytics();assertEquals(0,r.startedFreeCustomers());assertEquals(1,r.directPaidCustomers());assertEquals(1,r.activeFreeCustomers());
 }

 AdminSubscriptionCustomizationController customization(){return new AdminSubscriptionCustomizationController(em,subscriptions,new PricingCatalogService(new PricingProperties(1500,2400,990,100,2990,7990)));}
 AdminSubscriptionCustomizationController.Customization custom(boolean enabled,long price,LocalDate end){return new AdminSubscriptionCustomizationController.Customization(customer.getId(),"INDIVIDUAL_PLUS","MONTHLY",1,25,today,end,enabled,price,"Custom terms",UUID.randomUUID());}
 @Test void adminCanOverridePriceCapacityAndDates(){var r=custom(true,1700,today.plusMonths(3));var id=customization().create(r,auth).get("id");var saved=subscriptions.findById(id).orElseThrow();assertEquals(1700,saved.getGrossCents());assertEquals(25,saved.getApartments());assertEquals(today.plusMonths(3),saved.getEndDate());assertEquals(id,customization().create(r,auth).get("id"));assertEquals(1,subscriptions.count());assertEquals(0,receipts.count());}
 @Test void adminCanEditPendingButCannotRewritePaidPeriod(){var id=customization().create(custom(true,1700,null),auth).get("id");customization().update(id,custom(true,2000,today.plusMonths(2)),auth);assertEquals(2000,subscriptions.findById(id).orElseThrow().getGrossCents());service.receive(id,payment(2000,"CUSTOM"),auth);assertThrows(ResponseStatusException.class,()->customization().update(id,custom(true,1800,null),auth));assertEquals(2000,subscriptions.findById(id).orElseThrow().getGrossCents());}
 @Test void customSubscriptionRejectsInvalidDatesAndOverlaps(){assertThrows(ResponseStatusException.class,()->customization().create(custom(true,1700,today),auth));customization().create(custom(true,1700,null),auth);assertThrows(ResponseStatusException.class,()->customization().create(custom(true,1800,null),auth));}

 SubscriptionEntitlementService entitlements(){return new SubscriptionEntitlementService(em,new PricingCatalogService(new PricingProperties(1500,2400,990,100,2990,7990)),Clock.fixed(today.atTime(12,0).toInstant(ZoneOffset.UTC),ZoneId.of("Europe/Athens")));}
 com.buildingmanager.building.Building ownedBuilding(){var b=new com.buildingmanager.building.Building();b.setManager(customer);b.setBuildingCode(UUID.randomUUID().toString());b.setActive(true);b.setEnable(true);b.setCreatedDate(today.atStartOfDay());em.persist(b);return b;}
 @Test void noPaidIndividualSubscriptionGetsFreeLimits(){assertEquals(1,entitlements().limits(customer,false).buildings());assertEquals(5,entitlements().limits(customer,false).apartments());}
 @Test void pendingAndExpiredPeriodsDoNotUnlockPaidCapacity(){create();assertEquals("INDIVIDUAL_FREE",entitlements().limits(customer,false).planId());}
 @Test void businessRequiresActivePaidSubscription(){assertThrows(ResponseStatusException.class,()->entitlements().limits(customer,true));}
 @Test void apartmentLimitChecksExistingUsageAndWholeBatch(){var b=ownedBuilding();for(int i=0;i<4;i++){var a=new com.buildingmanager.apartment.Apartment();a.setBuilding(b);a.setNumber("A"+i);a.setActive(true);a.setEnable(true);a.setCreatedDate(today.atStartOfDay());em.persist(a);}em.flush();entitlements().assertApartmentCapacity(b.getId(),1);assertThrows(ResponseStatusException.class,()->entitlements().assertApartmentCapacity(b.getId(),2));}
 @Test void buildingLimitPreventsAdditionalCreation(){ownedBuilding();em.flush();assertThrows(ResponseStatusException.class,()->entitlements().assertBuildingCapacity(customer,false,1));}
 @Test void paidCustomContractControlsCapacity(){var id=customization().create(custom(true,1700,null),auth).get("id");service.receive(id,payment(1700,"CUSTOM-LIMIT"),auth);assertTrue(subscriptions.findById(id).orElseThrow().isCustomized());assertEquals(25,entitlements().limits(customer,false).apartments());}
 @Test void publishedBusinessPlanUsesPublishedCapacity(){var period=service.create(request("BUSINESS_STARTER","MONTHLY",5,today),auth);service.receive(period.id(),payment(period.grossCents(),"BUSINESS-LIMIT"),auth);assertEquals(5,entitlements().limits(customer,true).buildings());assertEquals(50,entitlements().limits(customer,true).apartments());}

 @Test void legacyNegotiatedBusinessCapacityIsPreserved(){var row=service.create(request("BUSINESS_STARTER","MONTHLY",5,today),auth);var period=subscriptions.findById(row.id()).orElseThrow();period.setNetCents(null);period.setBuildings(2);period.setApartments(20);period.setPaidCents(period.getGrossCents());assertEquals(2,entitlements().limits(customer,true).buildings());assertEquals(20,entitlements().limits(customer,true).apartments());}
 @Test void futureAndExpiredPaidPeriodsDoNotGrantAccess(){var row=create();var period=subscriptions.findById(row.id()).orElseThrow();period.setPaidCents(period.getGrossCents());period.setStartDate(today.plusDays(1));period.setEndDate(today.plusMonths(1));assertEquals("INDIVIDUAL_FREE",entitlements().limits(customer,false).planId());period.setStartDate(today.minusMonths(1));period.setEndDate(today);assertEquals("INDIVIDUAL_FREE",entitlements().limits(customer,false).planId());}
 @Test void reactivationCannotBypassApartmentCapacity(){var b=ownedBuilding();b.setActive(false);for(int i=0;i<6;i++){var a=new com.buildingmanager.apartment.Apartment();a.setBuilding(b);a.setNumber("R"+i);a.setActive(true);a.setCreatedDate(today.atStartOfDay());em.persist(a);}em.flush();assertThrows(ResponseStatusException.class,()->entitlements().assertReactivationCapacity(b));}
}

